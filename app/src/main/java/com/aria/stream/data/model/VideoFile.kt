package com.aria.stream.data.model

/**
 * One playable stream, whatever produced it: an extension episode or
 * a downloaded file. This is the app-wide stream model the player,
 * downloads and quality sheet all speak, so it lives in a neutral
 * package, not under any one source. Subtitles are burned into the
 * video or carried by the extension session itself; a stream file
 * never carries external subtitle tracks of its own.
 */
data class VideoFile(
    val url: String,
    val resolution: Int,
    val size: Long,                     // bytes (0 if unknown)
    val sizeString: String = "",        // original string e.g. "1.2GB"
    val season: Int,                    // 0 for movies
    val episode: Int,                   // 0 for movies
    val resourceId: String,
    val codec: String? = null,
    val duration: Int = 0,              // seconds
    val sourceUrl: String? = null,
    val streamType: String = "mp4",
    val cookie: String? = null,
    val headers: Map<String, String>? = null
) {
    /**
     * Returns a human-readable size string. Falls back to sizeString if
     * sizeBytes is 0.
     */
    fun formattedSize(): String {
        if (sizeString.isNotEmpty()) return sizeString
        if (size <= 0) return ""
        return com.aria.stream.utils.formatSizeWithUnit(size)
    }
}
