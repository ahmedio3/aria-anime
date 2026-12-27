package com.aria.stream.data.remote

import com.aria.stream.data.local.MovieDao
import com.aria.stream.data.local.SkipSegmentEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * One segment of an episode that can be skipped: an opening, a recap
 * or the credits. Times are milliseconds from the start of the file;
 * a null start means "from the beginning" and a null end means
 * "until the end".
 */
data class SkipRange(
    val startMs: Long? = null,
    val endMs: Long? = null
)

/** Skip timings for one episode, in the shape the player consumes. */
data class SkipTimes(
    val episode: Int? = null,
    val intro: List<SkipRange>? = null,
    val recap: List<SkipRange>? = null,
    val credits: List<SkipRange>? = null
)

/**
 * Opening, recap and credits timings from AniSkip, keyed by MAL id.
 *
 * Playback never waits on this: the lookup has a short budget of its
 * own, a failure is simply "no segments", and an answer is kept
 * twice — for the session in memory, and on the device in Room. The
 * stored copy is what lets a downloaded episode skip its opening
 * with no network at all.
 */
object SkipSegments {

    private const val TIMEOUT_MS = 5_000L
    private const val MAX_ENTRIES = 200

    /** Stored timings are refreshed once they are this old. */
    internal const val STORED_TTL_MS = 90L * 24 * 60 * 60 * 1000

    /** At most one network call a second, however many episodes are queued. */
    private const val MIN_REQUEST_GAP_MS = 1_000L
    private val networkGate = Mutex()
    private var lastRequestAt = 0L

    private val cache =
        object : LinkedHashMap<String, Pair<SkipTimes, Long>>(16, 0.75f, true) {
            override fun removeEldestEntry(
                eldest: MutableMap.MutableEntry<String, Pair<SkipTimes, Long>>?
            ): Boolean = size > MAX_ENTRIES
        }

    /**
     * AniSkip timings for one episode of a MAL entry. The episode
     * length is part of the request and AniSkip refuses it without
     * one (400), so an unknown duration is answered here, before any
     * request is made. A 404 — nobody submitted this episode — is
     * just "no segments".
     *
     * The Room row is keyed by the negative MAL id (-malId) with
     * season 0, because a MAL entry is one season and the episode
     * number is the entry's own.
     */
    suspend fun loadAniSkip(
        malId: Int,
        episode: Int,
        durationMs: Long,
        dao: MovieDao? = null
    ): SkipTimes? = withContext(Dispatchers.IO) {
        if (malId <= 0 || episode <= 0 || durationMs <= 1_000L) {
            return@withContext null
        }
        val storedId = -malId
        val key = "mal-$malId-$episode"
        cachedOrStored(key, storedId, season = 0, episode = episode, dao)
            ?.let { return@withContext it }

        val answer = gatedCall {
            RetrofitClient.aniSkipService.skipTimes(
                malId = malId,
                episode = episode,
                episodeLengthSeconds = durationMs / 1_000.0
            ).toSkipTimes(episode)
        }
        if (answer != null) {
            remember(key, storedId, season = 0, episode = episode, answer, dao)
        }
        answer
    }

    /** The session copy first, then the one stored on the device. */
    private suspend fun cachedOrStored(
        key: String,
        storedId: Int,
        season: Int,
        episode: Int,
        dao: MovieDao?
    ): SkipTimes? {
        synchronized(cache) {
            val hit = cache[key]
            if (hit != null && isFresh(hit.second)) {
                hit.first
            } else {
                if (hit != null) cache.remove(key)
                null
            }
        }?.let { return it }
        val onDevice = try {
            dao?.skipSegment(storedId, season, episode)
        } catch (caught: Exception) {
            if (caught is kotlinx.coroutines.CancellationException &&
                caught !is kotlinx.coroutines.TimeoutCancellationException) throw caught
            null
        } ?: return null
        // A stored answer older than the TTL is not served: falling
        // through to the network refreshes it (and remember() below
        // overwrites the row), instead of stale timings living forever.
        if (!isFresh(onDevice.fetchedAt)) return null
        val mapped = onDevice.toSkipTimes()
        synchronized(cache) { cache[key] = mapped to onDevice.fetchedAt }
        return mapped
    }

    /** One network call inside the shared rate gate and time budget. */
    private suspend fun gatedCall(
        call: suspend () -> SkipTimes?
    ): SkipTimes? = try {
        networkGate.withLock {
            val wait = MIN_REQUEST_GAP_MS - (System.currentTimeMillis() - lastRequestAt)
            if (wait > 0) delay(wait)
            lastRequestAt = System.currentTimeMillis()
        }
        withTimeoutOrNull(TIMEOUT_MS) { call() }
    } catch (caught: Exception) {
        if (caught is kotlinx.coroutines.CancellationException &&
            caught !is kotlinx.coroutines.TimeoutCancellationException) throw caught
        null
    }

    private suspend fun remember(
        key: String,
        storedId: Int,
        season: Int,
        episode: Int,
        answer: SkipTimes,
        dao: MovieDao?
    ) {
        synchronized(cache) { cache[key] = answer to System.currentTimeMillis() }
        try {
            dao?.putSkipSegment(answer.toEntity(storedId, season, episode))
        } catch (caught: Exception) {
            if (caught is kotlinx.coroutines.CancellationException &&
                caught !is kotlinx.coroutines.TimeoutCancellationException) throw caught
            // A cache that cannot be written is not worth failing a screen over.
        }
    }

    internal fun isFresh(fetchedAt: Long, nowMs: Long = System.currentTimeMillis()): Boolean =
        fetchedAt > 0L && nowMs - fetchedAt < STORED_TTL_MS

    private fun SkipSegmentEntity.toSkipTimes(): SkipTimes = SkipTimes(
        episode = episode,
        intro = segment(introStart, introEnd)?.let { listOf(it) },
        recap = segment(recapStart, recapEnd)?.let { listOf(it) },
        credits = segment(creditsStart, creditsEnd)?.let { listOf(it) }
    )

    private fun segment(start: Long?, end: Long?): SkipRange? =
        if (start == null && end == null) null else SkipRange(startMs = start, endMs = end)

    private fun SkipTimes.toEntity(storedId: Int, season: Int, episode: Int): SkipSegmentEntity {
        val intro = intro?.firstOrNull()
        val recap = recap?.firstOrNull()
        val credits = credits?.firstOrNull()
        return SkipSegmentEntity(
            workId = storedId,
            season = season,
            episode = episode,
            introStart = intro?.startMs,
            introEnd = intro?.endMs,
            recapStart = recap?.startMs,
            recapEnd = recap?.endMs,
            creditsStart = credits?.startMs,
            creditsEnd = credits?.endMs,
            fetchedAt = System.currentTimeMillis()
        )
    }
}
