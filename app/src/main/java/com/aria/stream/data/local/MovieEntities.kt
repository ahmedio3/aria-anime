package com.aria.stream.data.local

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "watchlist")
data class WatchlistEntity(
    @PrimaryKey val id: String, // ext_mal<id> or ext_<hash>
    val title: String,
    val posterPath: String,
    val mediaType: String, // "movie" or "tv" (a MAL film is "movie")
    val rating: Double,
    val addedAt: Long = System.currentTimeMillis(),
    val status: String = "PLAN_TO_WATCH", // PLAN_TO_WATCH | WATCHING | COMPLETED
    val isDeleted: Boolean = false,       // soft-delete للمزامنة السحابية
    val updatedAt: Long = System.currentTimeMillis() // timestamp لكل تعديل
)

@Entity(
    tableName = "episode_watch_status",
    primaryKeys = ["workId", "season", "episode"]
)
data class EpisodeWatchStatusEntity(
    val workId: String,
    val season: Int,
    val episode: Int,
    val watched: Boolean = false,
    val updatedAt: Long = System.currentTimeMillis()
)


data class LocalVideoFile(
    val id: String,          // file path hash
    val name: String,        // display name
    val filePath: String,    // absolute path
    val size: Long = 0L,     // file size in bytes
    val durationMs: Long = 0L,
    val playlistId: String = ""  // "" if not in a playlist
)

data class LocalPlaylist(
    val id: String,
    val name: String,
    val videoIds: List<String> = emptyList(),
    val createdAt: Long = System.currentTimeMillis()
)

// Simple JSON serialization for user-picked files (list of path strings)
object UserPickedFileList {
    fun toJson(paths: List<String>): String {
        val arr = org.json.JSONArray(paths)
        return arr.toString()
    }
    fun fromJson(json: String): List<String> {
        val arr = org.json.JSONArray(json)
        val result = mutableListOf<String>()
        for (i in 0 until arr.length()) result.add(arr.getString(i))
        return result
    }
}

// Simple JSON serialization for playlists
object LocalPlaylistList {
    fun toJson(playlists: List<LocalPlaylist>): String {
        val arr = org.json.JSONArray()
        playlists.forEach { pl ->
            val obj = org.json.JSONObject()
            obj.put("id", pl.id)
            obj.put("name", pl.name)
            obj.put("createdAt", pl.createdAt)
            val vids = org.json.JSONArray(pl.videoIds)
            obj.put("videoIds", vids)
            arr.put(obj)
        }
        return arr.toString()
    }
    fun fromJson(json: String): List<LocalPlaylist> {
        val arr = org.json.JSONArray(json)
        val result = mutableListOf<LocalPlaylist>()
        for (i in 0 until arr.length()) {
            val obj = arr.getJSONObject(i)
            val vids = mutableListOf<String>()
            val vidsArr = obj.getJSONArray("videoIds")
            for (j in 0 until vidsArr.length()) vids.add(vidsArr.getString(j))
            result.add(LocalPlaylist(
                id = obj.getString("id"),
                name = obj.getString("name"),
                videoIds = vids,
                createdAt = obj.optLong("createdAt", System.currentTimeMillis())
            ))
        }
        return result
    }
}


@Entity(tableName = "downloads")
data class DownloadEntity(
    @PrimaryKey val id: String, // work id + optional suffix for episodes
    val mediaId: String, // parent work id
    val title: String,
    val posterPath: String,
    val stillPath: String = "",   // episode-level still image (16:9), when the source has one
    val mediaType: String, // "movie" or "tv"
    val season: Int = 0, // 0 if movie
    val episode: Int = 0, // 0 if movie
    val progress: Int = 0, // 0 to 100
    val status: String, // "downloading" or "paused" or "completed"
    val localFilePath: String = "",
    val quality: String = "1080p",
    val downloadedBytes: Long = 0L,
    val totalBytes: Long = 0L,
    val downloadSpeed: String = "",
    val addedAt: Long = System.currentTimeMillis(),
    val sourceUrl: String = "",
    // "ext:<name>" for extension downloads; "" when untagged.
    @ColumnInfo(defaultValue = "") val source: String = ""
)

data class RecentViewedItem(
    val id: String,
    val title: String,
    val posterPath: String,
    val mediaType: String,
    val year: String = "",
    val rating: Double = 0.0,
    val viewedAt: Long = System.currentTimeMillis()
)

/**
 * One resumable entry for the "Continue Watching" shelf.
 * A film uses its work id as [id]; a series uses the episode
 * id (`<parentId>-sX-eY`).
 */
data class ContinueWatchingItem(
    val id: String,
    val parentId: String,
    val title: String,
    val episodeTitle: String = "",
    val posterPath: String = "",
    val imagePath: String = "",
    val mediaType: String = "movie",
    val season: Int = 0,
    val episode: Int = 0,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val updatedAt: Long = 0L,
    val localFilePath: String = ""
)

@Entity(tableName = "saved_images")
data class SavedImageEntity(
    @PrimaryKey val id: String,
    val title: String,
    val kind: String,                    // "poster" or "backdrop"
    val sourceUrl: String,
    val localFilePath: String,
    val savedAt: Long = System.currentTimeMillis()
)
