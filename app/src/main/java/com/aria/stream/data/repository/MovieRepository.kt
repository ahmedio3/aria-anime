package com.aria.stream.data.repository

import com.aria.stream.data.local.DownloadEntity
import com.aria.stream.data.local.EpisodeWatchStatusEntity
import com.aria.stream.data.local.MovieDao
import com.aria.stream.data.local.WatchlistEntity
import kotlinx.coroutines.flow.Flow

/**
 * Local data only: the watchlist, downloads and episode watched
 * status. The anime catalog itself comes from MAL and the installed
 * extensions; there is no film/series remote source in this app.
 */
class MovieRepository(private val movieDao: MovieDao) {

    // ---- WATCHLIST ----
    val watchlist: Flow<List<WatchlistEntity>> = movieDao.getWatchlist()

    suspend fun addToWatchlist(item: WatchlistEntity) {
        movieDao.insertWatchlist(item)
    }

    suspend fun softDeleteWatchlist(id: String, now: Long = System.currentTimeMillis()) {
        movieDao.softDeleteWatchlistById(id, now)
    }

    /** Removes the row outright; only for retiring a legacy bare-id row. */
    suspend fun hardDeleteWatchlist(id: String) {
        movieDao.deleteWatchlistById(id)
    }

    fun isItemInWatchlistFlow(id: String): Flow<WatchlistEntity?> {
        return movieDao.getWatchlistByIdFlow(id)
    }

    suspend fun isItemInWatchlist(id: String): Boolean {
        return movieDao.getWatchlistById(id)?.let { !it.isDeleted } ?: false
    }

    suspend fun getWatchlistById(id: String): WatchlistEntity? {
        return movieDao.getWatchlistById(id)
    }

    suspend fun getAllWatchlistItems(): List<WatchlistEntity> {
        return movieDao.getAllWatchlistItems()
    }

    // ---- DOWNLOADS ----
    val downloads: Flow<List<DownloadEntity>> = movieDao.getDownloads()

    suspend fun addDownload(item: DownloadEntity) {
        movieDao.insertDownload(item)
    }

    suspend fun removeDownload(id: String) {
        movieDao.deleteDownloadById(id)
    }

    suspend fun getDownload(id: String): DownloadEntity? {
        return movieDao.getDownloadById(id)
    }

    // ---- EPISODE WATCH STATUS ----
    suspend fun upsertEpisodeWatchStatus(item: EpisodeWatchStatusEntity) {
        movieDao.upsertEpisodeWatchStatus(item)
    }

    fun getEpisodeWatchStatusForSeason(workId: String, season: Int): Flow<List<EpisodeWatchStatusEntity>> {
        return movieDao.getEpisodeWatchStatusForSeason(workId, season)
    }

    suspend fun getEpisodeWatchStatus(workId: String, season: Int, episode: Int): EpisodeWatchStatusEntity? {
        return movieDao.getEpisodeWatchStatus(workId, season, episode)
    }

    fun getWatchedCountForTvShow(workId: String): Flow<Int> {
        return movieDao.getWatchedCountForTvShow(workId)
    }

    suspend fun getAllEpisodeWatchStatus(): List<EpisodeWatchStatusEntity> {
        return movieDao.getAllEpisodeWatchStatus()
    }

    suspend fun upsertEpisodeWatchStatusBatch(items: List<EpisodeWatchStatusEntity>) {
        movieDao.upsertEpisodeWatchStatusBatch(items)
    }
}
