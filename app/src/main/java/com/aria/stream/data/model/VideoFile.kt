package com.aria.stream.data.model

/**
 * One playable stream, whatever produced it: an extension episode, a
 * downloaded file, or (in the original app) a MovieBox resource. This is
 * the app-wide stream model the player, downloads and quality sheet all
 * speak, so it lives in a neutral package, not under any one source.
 */
data class VideoFile(
    val url: String,
    val resolution: Int,
    val size: Long,                     // bytes (0 if unknown)
    val sizeString: String = "",        // original string e.g. "1.2GB"
    val season: Int,                    // 0 for movies
    val episode: Int,                   // 0 for movies
    val resourceId: String,
    val subtitlesAvailable: Boolean,
    val hasArabicSubtitle: Boolean,
    val arabicSubtitleUrl: String?,
    val allSubtitles: List<Subtitle>,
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

/** One external subtitle track carried alongside a [VideoFile]. */
data class Subtitle(
    val languageCode: String,
    val languageName: String,
    val url: String,
    val size: Int = 0,
    val delay: Int = 0
)
