package com.aria.stream.data.local

import com.aria.stream.data.repository.MovieRepository
import com.aria.stream.ui.viewmodel.ContinueWatchingStore
import com.aria.stream.ui.viewmodel.LikedShowsStore
import com.aria.stream.ui.viewmodel.RecentHistoryStore
import com.aria.stream.utils.CrashReporter

/**
 * Syncs each JSON-mirrored store with Room, least risky first
 * and statistics last because they carry a cloud mirror that
 * must keep working throughout. Each store syncs behind its
 * own flag and verifies its Room write before setting it; one
 * store failing never blocks the others. On a fresh install
 * every store is empty and this is a harmless no-op pass.
 */
object LocalDataMigration {

    /**
     * Runs every store's Room sync in order. Returns the names
     * of the stores that completed, in the order they ran, so
     * tests can hold the order (statistics last) instead of
     * trusting this comment.
     */
    suspend fun runAll(
        recentHistory: RecentHistoryStore,
        likedShows: LikedShowsStore,
        continueWatching: ContinueWatchingStore,
        watchStats: WatchStatsStore,
        watchlist: MovieRepository? = null
    ): List<String> {
        val done = mutableListOf<String>()
        suspend fun step(name: String, block: suspend () -> Boolean) {
            try {
                if (block()) done.add(name)
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException &&
                    e !is kotlinx.coroutines.TimeoutCancellationException
                ) throw e
                CrashReporter.nonFatal(e, "local data migration: $name")
            }
        }

        step("recent") { recentHistory.syncWithRoom() }
        step("liked_shows") { likedShows.syncWithRoom() }
        step("continue_watching") { continueWatching.syncWithRoom() }
        step("playback_positions") {
            PlaybackPositionStore.migrateIfNeeded(continueWatching.continueWatching.value)
        }
        // Watchlist rows are keyed by the work id itself; there
        // is nothing to re-key, only a read to prove the table
        // answers.
        step("watchlist_keys") {
            watchlist?.let { it.getAllWatchlistItems(); true } ?: false
        }
        // Last, because of the cloud mirror.
        step("watch_stats") { watchStats.syncWithRoom() }
        return done
    }
}
