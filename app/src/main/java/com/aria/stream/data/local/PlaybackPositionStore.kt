package com.aria.stream.data.local

import android.content.Context
import android.content.SharedPreferences
import com.aria.stream.utils.CrashReporter
import com.aria.stream.utils.PrefsKeys
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * The one source of truth for where playback stopped, per media id.
 *
 * The continue-watching shelf, the player and the download rows
 * all read and write here, backed by the `playback_positions`
 * Room table, so they can never disagree about a resume point.
 *
 * Reads are synchronous (the player seeks on open, rows draw a
 * bar while composing), so an in-memory cache fronts the table.
 * The `pos_`/`dur_` keys in player_prefs are dual-written as a
 * mirror and dual-read behind the migration flag.
 */
object PlaybackPositionStore {

    private val _positions =
        MutableStateFlow<Map<String, PlaybackPositionEntity>>(emptyMap())
    val positions: StateFlow<Map<String, PlaybackPositionEntity>> =
        _positions.asStateFlow()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val roomMutex = Mutex()

    // Write order per media id: launched writes do not take
    // roomMutex in launch order, so an older position could land
    // in Room after a newer one and win on the next start.
    private val writeSeq = java.util.concurrent.atomic.AtomicLong(0L)
    private val latestSeqById = java.util.concurrent.ConcurrentHashMap<String, Long>()

    @Volatile
    private var playerPrefs: SharedPreferences? = null

    // Only migrateIfNeeded needs the main prefs file, and it runs
    // on IO. Resolving it in init would read AriaPrefs on the
    // caller's thread — Application.onCreate, i.e. Main — and the
    // first read waits for the whole file (watch-stats blob and
    // all) to parse before the first frame.
    @Volatile
    private var appContext: Context? = null

    @Volatile
    private var dao: LocalDataDao? = null

    /** Ids written since init; the async Room load must not overwrite them. */
    private val mutatedIds = mutableSetOf<String>()

    /**
     * Wires the store to disk and fills the cache: legacy keys first (they
     * are the dual-written mirror, so they are never older), then Room rows
     * for anything the mirror does not know. Idempotent.
     */
    fun init(context: Context) {
        if (playerPrefs != null) return
        synchronized(this) {
            if (playerPrefs != null) return
            val app = context.applicationContext
            appContext = app
            playerPrefs = app.getSharedPreferences(PrefsKeys.FILE_PLAYER, Context.MODE_PRIVATE)
            dao = MovieDatabase.getDatabase(app).localDataDao
        }
        scope.launch {
            try {
                val legacy = scanLegacyPositions()
                mergeIntoCache(legacy)
                val rows = dao?.allPlaybackPositions().orEmpty()
                mergeIntoCache(rows)
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException &&
                    e !is kotlinx.coroutines.TimeoutCancellationException
                ) throw e
                CrashReporter.nonFatal(e, "playback positions load")
            }
        }
    }

    // Position identity ignores the download source suffix: an
    // episode downloaded from an extension ("...-ext") and the same
    // episode streamed are one place to resume from. Rows saved
    // under the suffixed id by older builds are still read.
    private fun canonical(mediaId: String): String =
        com.aria.stream.utils.MediaIds.canonicalMediaId(mediaId)

    /** Saved position for [mediaId], or 0 when there is none. */
    fun position(mediaId: String): Long {
        val id = canonical(mediaId)
        return _positions.value[id]?.positionMs
            ?: _positions.value[mediaId]?.positionMs
            ?: playerPrefs?.getLong(PrefsKeys.playerPosition(id), 0L)
                ?.takeIf { it > 0L }
            ?: playerPrefs?.getLong(PrefsKeys.playerPosition(mediaId), 0L)
            ?: 0L
    }

    /** Saved duration for [mediaId], or 0 when none was recorded. */
    fun duration(mediaId: String): Long {
        val id = canonical(mediaId)
        return _positions.value[id]?.durationMs
            ?: _positions.value[mediaId]?.durationMs
            ?: playerPrefs?.getLong(PrefsKeys.playerDuration(id), 0L)
                ?.takeIf { it > 0L }
            ?: playerPrefs?.getLong(PrefsKeys.playerDuration(mediaId), 0L)
            ?: 0L
    }

    /**
     * Where a saved position may resume from: a stop inside the last
     * five seconds (or past 95%) is a finished work, and resuming
     * there only replays the tail and ends again — it restarts at 0.
     */
    internal fun resumePositionMs(positionMs: Long, durationMs: Long): Long {
        val position = positionMs.coerceAtLeast(0L)
        if (durationMs <= 0L || position <= 0L) return position
        val atEnd = position >= durationMs - 5_000L ||
            position * 100L >= durationMs * 95L
        return if (atEnd) 0L else position
    }

    /**
     * Records where playback stopped. A non-positive [durationMs] keeps the
     * duration already known, matching the player's old behaviour of only
     * writing `dur_` when it had a real duration.
     */
    fun put(rawMediaId: String, positionMs: Long, durationMs: Long) {
        if (rawMediaId.isBlank()) return
        val mediaId = canonical(rawMediaId)
        val knownDuration = if (durationMs > 0L) durationMs else duration(mediaId)
        val entry = PlaybackPositionEntity(
            mediaId = mediaId,
            positionMs = resumePositionMs(positionMs, knownDuration),
            durationMs = knownDuration,
            updatedAt = System.currentTimeMillis()
        )
        // The player tick reports the same position twice — once
        // directly, once through updatePlaybackProgress — so every
        // save used to copy the whole positions map, rewrite the
        // player_prefs file and upsert Room twice. An identical
        // rewrite of an id this process already wrote changes
        // nothing anywhere; ids not yet written still go through,
        // so a first put still heals the legacy mirror.
        val existing = _positions.value[mediaId]
        if (existing != null &&
            existing.positionMs == entry.positionMs &&
            existing.durationMs == entry.durationMs &&
            synchronized(mutatedIds) { mediaId in mutatedIds }
        ) {
            return
        }
        synchronized(mutatedIds) { mutatedIds.add(mediaId) }
        _positions.value = _positions.value + (mediaId to entry)
        // Dual-write the legacy mirror this release, so a rollback to the
        // previous build still resumes where this one stopped.
        playerPrefs?.edit()?.apply {
            putLong(PrefsKeys.playerPosition(mediaId), entry.positionMs)
            if (durationMs > 0L) putLong(PrefsKeys.playerDuration(mediaId), durationMs)
        }?.apply()
        val d = dao ?: return
        val seq = writeSeq.incrementAndGet()
        latestSeqById[mediaId] = seq
        scope.launch {
            roomMutex.withLock {
                if (latestSeqById[mediaId] != seq) return@withLock
                try {
                    d.upsertPlaybackPosition(entry)
                } catch (e: Exception) {
                    if (e is kotlinx.coroutines.CancellationException &&
                        e !is kotlinx.coroutines.TimeoutCancellationException
                    ) throw e
                    CrashReporter.nonFatal(e, "playback position write")
                }
            }
        }
    }

    /**
     * Drops the saved position but keeps the duration, exactly what removing
     * the old `pos_` key did (the episode-switch cleanup relies on it).
     */
    fun clearPosition(mediaId: String) {
        if (mediaId.isBlank()) return
        put(mediaId, 0L, 0L)
        playerPrefs?.edit()
            ?.remove(PrefsKeys.playerPosition(canonical(mediaId)))
            ?.remove(PrefsKeys.playerPosition(mediaId))
            ?.apply()
    }

    /**
     * One-time migration behind its flag: every legacy `pos_`/`dur_` pair,
     * plus shelf entries the legacy keys never knew, lands in Room and is
     * verified before the flag is set. The legacy keys stay untouched.
     * Returns true when positions are migrated (already were, or now are).
     */
    suspend fun migrateIfNeeded(shelf: List<ContinueWatchingItem>): Boolean {
        val d = dao ?: return false
        val app = appContext ?: return false
        val prefs = com.aria.stream.utils.AriaPrefs.get(app)
        if (prefs.getBoolean(PrefsKeys.ROOM_MIGRATED_POSITIONS, false)) return true
        return roomMutex.withLock {
            if (prefs.getBoolean(PrefsKeys.ROOM_MIGRATED_POSITIONS, false)) {
                return@withLock true
            }
            val legacy = scanLegacyPositions()
            val known = legacy.mapTo(mutableSetOf()) { it.mediaId }
            val fromShelf = shelf
                .filter { it.id.isNotBlank() && it.id !in known && it.positionMs > 0L }
                .map {
                    PlaybackPositionEntity(
                        mediaId = it.id,
                        positionMs = it.positionMs,
                        durationMs = it.durationMs,
                        updatedAt = it.updatedAt
                    )
                }
            val all = legacy + fromShelf
            d.upsertPlaybackPositions(all)
            mergeIntoCache(all)
            val stored = d.countPlaybackPositions()
            if (stored >= all.size) {
                // commit(), not apply(): the flag is the record that Room
                // now holds this data; it must survive a crash right after.
                prefs.edit().putBoolean(PrefsKeys.ROOM_MIGRATED_POSITIONS, true).commit()
                true
            } else {
                false
            }
        }
    }

    /** Every `pos_`/`dur_` pair in player_prefs, as entities. */
    private fun scanLegacyPositions(): List<PlaybackPositionEntity> {
        val prefs = playerPrefs ?: return emptyList()
        val positions = mutableMapOf<String, Long>()
        val durations = mutableMapOf<String, Long>()
        for ((key, value) in prefs.all) {
            val long = value as? Long ?: continue
            when {
                key.startsWith("pos_") -> positions[key.removePrefix("pos_")] = long
                key.startsWith("dur_") -> durations[key.removePrefix("dur_")] = long
            }
        }
        return (positions.keys + durations.keys).map { id ->
            PlaybackPositionEntity(
                mediaId = id,
                positionMs = positions[id] ?: 0L,
                durationMs = durations[id] ?: 0L,
                updatedAt = 0L
            )
        }
    }

    private fun mergeIntoCache(rows: List<PlaybackPositionEntity>) {
        if (rows.isEmpty()) return
        val mutated = synchronized(mutatedIds) { mutatedIds.toSet() }
        val next = _positions.value.toMutableMap()
        for (row in rows) {
            if (row.mediaId in mutated) continue
            val existing = next[row.mediaId]
            // A dated row never replaces a newer dated entry; the
            // legacy mirror carries no date (0) and keeps its
            // documented never-older standing.
            if (existing != null && existing.updatedAt > 0L &&
                row.updatedAt in 1 until existing.updatedAt
            ) continue
            // A row with no duration must not erase a duration already known.
            next[row.mediaId] = if (row.durationMs <= 0L && existing != null) {
                row.copy(durationMs = existing.durationMs)
            } else {
                row
            }
        }
        _positions.value = next
    }
}
