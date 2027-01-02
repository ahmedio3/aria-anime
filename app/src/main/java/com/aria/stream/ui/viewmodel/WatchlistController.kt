package com.aria.stream.ui.viewmodel

import com.aria.stream.data.local.EpisodeWatchStatusEntity
import com.aria.stream.data.local.WatchlistEntity
import com.aria.stream.data.repository.MovieRepository
import com.aria.stream.utils.WorkKeys
import com.aria.stream.utils.WorkRouting
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Watchlist entries and per-episode watched status. Owned by
 * [MovieViewModel]. The watchlist is local only — it has no
 * cloud sync — so this app starts with an empty list.
 */
class WatchlistController(
    private val repository: MovieRepository,
    private val scope: CoroutineScope,
    private val defaultStatus: () -> String,
    @Suppress("unused") private val currentLang: () -> String
) {

    /**
     * Every operation is read-then-write; without serialization a
     * fast double tap reads the same row twice and both writes
     * agree, so the second tap (meant to undo the first) is lost,
     * and a delete racing a restore can resurrect or re-delete.
     */
    private val mutex = Mutex()

    /** The row for this work, keyed by the work id itself. */
    private suspend fun find(id: String, mediaType: String): WatchlistEntity? =
        repository.getWatchlistById(WorkKeys.keyFor(id, mediaType))

    fun toggleWatchlist(id: String, title: String, posterPath: String, mediaType: String, rating: Double) {
        // Only MAL/extension works can be opened here; anything
        // else would be a dead row.
        if (!WorkRouting.isSupportedWorkId(id)) return
        scope.launch { mutex.withLock {
            val existing = find(id, mediaType)
            val now = System.currentTimeMillis()
            val isVisible = existing?.let { !it.isDeleted } ?: false
            if (existing != null && isVisible) {
                // ضغطة ثانية = soft-delete
                repository.softDeleteWatchlist(existing.id, now)
            } else {
                // upsert (جديد أو معاد تفعيله بعد حذف)
                repository.addToWatchlist(
                    mergedWatchlistRow(
                        existing = existing,
                        id = WorkKeys.keyFor(id, mediaType), title = title,
                        posterPath = posterPath,
                        mediaType = mediaType, rating = rating,
                        status = existing?.status ?: defaultStatus(),
                        now = now
                    )
                )
            }
        } }
    }

    fun saveToWatchlistWithStatus(id: String, title: String, posterPath: String, mediaType: String, rating: Double, status: String) {
        if (!WorkRouting.isSupportedWorkId(id)) return
        scope.launch { mutex.withLock {
            val existing = find(id, mediaType)
            val now = System.currentTimeMillis()
            repository.addToWatchlist(
                mergedWatchlistRow(
                    existing = existing,
                    id = WorkKeys.keyFor(id, mediaType), title = title,
                    posterPath = posterPath,
                    mediaType = mediaType, rating = rating,
                    status = status,
                    now = now
                )
            )
        } }
    }

    fun deleteFromWatchlist(id: String) {
        scope.launch { mutex.withLock {
            repository.softDeleteWatchlist(id, System.currentTimeMillis())
        } }
    }

    /** Undo a watchlist removal, keeping status and added date. */
    fun restoreToWatchlist(item: WatchlistEntity) {
        scope.launch { mutex.withLock {
            // Restore the row as it stands now, not the snapshot the
            // undo snackbar captured: a status change made between
            // the delete and the undo must not be rolled back.
            val current = repository.getWatchlistById(item.id) ?: item
            repository.addToWatchlist(
                current.copy(
                    isDeleted = false,
                    updatedAt = System.currentTimeMillis()
                )
            )
        } }
    }

    fun isItemInWatchlist(id: String, mediaType: String = ""): Flow<Boolean> =
        repository.isItemInWatchlistFlow(WorkKeys.keyFor(id, mediaType))
            .map { it != null && !it.isDeleted }

    // EPISODE WATCH STATUS
    fun toggleEpisodeWatchStatus(workId: String, season: Int, episode: Int) {
        scope.launch { mutex.withLock {
            val current = repository.getEpisodeWatchStatus(workId, season, episode)
            val now = System.currentTimeMillis()
            repository.upsertEpisodeWatchStatus(
                EpisodeWatchStatusEntity(
                    workId = workId,
                    season = season,
                    episode = episode,
                    watched = current?.watched != true, // true → false flip
                    updatedAt = now
                )
            )
        } }
    }

    fun markAllEpisodesAsWatched(workId: String, season: Int) {
        scope.launch { mutex.withLock {
            val existingForSeason = withContext(Dispatchers.IO) {
                repository.getEpisodeWatchStatusForSeason(workId, season).first()
            }
            if (existingForSeason.isNotEmpty()) {
                val updated = existingForSeason.map { it.copy(watched = true, updatedAt = System.currentTimeMillis()) }
                repository.upsertEpisodeWatchStatusBatch(updated)
            }
        } }
    }

    fun markAllEpisodesAsUnwatched(workId: String, season: Int) {
        scope.launch { mutex.withLock {
            val existingForSeason = withContext(Dispatchers.IO) {
                repository.getEpisodeWatchStatusForSeason(workId, season).first()
            }
            if (existingForSeason.isNotEmpty()) {
                val updated = existingForSeason.map { it.copy(watched = false, updatedAt = System.currentTimeMillis()) }
                repository.upsertEpisodeWatchStatusBatch(updated)
            }
        } }
    }
}

/**
 * The row a save writes, merged with what is already stored. A
 * details page can be saved from before it finishes loading, when
 * the caller carries a blank poster and a zero rating; writing
 * that snapshot blindly erased the good values an earlier save
 * had stored. Blank/zero incoming fields keep the stored ones.
 */
internal fun mergedWatchlistRow(
    existing: WatchlistEntity?,
    id: String,
    title: String,
    posterPath: String,
    mediaType: String,
    rating: Double,
    status: String,
    now: Long
): WatchlistEntity = WatchlistEntity(
    id = id,
    title = title.ifBlank { existing?.title.orEmpty() },
    posterPath = posterPath.ifBlank { existing?.posterPath.orEmpty() },
    mediaType = mediaType,
    rating = if (rating > 0.0) rating else existing?.rating ?: 0.0,
    status = status,
    isDeleted = false,
    addedAt = existing?.addedAt ?: now,
    updatedAt = now
)
