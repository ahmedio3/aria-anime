package com.aria.stream.utils

/**
 * Media-id shapes shared by the player, downloads and continue
 * watching. An episode id is `<parent>-s<season>-e<episode>` with an
 * optional source suffix on download rows ("-ext" for an extension,
 * legacy "-afy"); the canonical id drops the suffix so playback
 * position and the shelf never split by source.
 */
object MediaIds {

    /** Parsed `<parent>-s<season>-e<episode>` id for TV episodes. */
    data class TvMediaInfo(val parentId: String, val season: Int, val episode: Int)

    // Strict on purpose: local file paths/content URIs often contain "-s" in
    // their own names and must stay movies unless they end exactly like an
    // episode id.
    private val TV_MEDIA_ID_REGEX =
        Regex("""^(.+)-s(\d+)-e(\d+)(-afy|-ext)?$""", RegexOption.IGNORE_CASE)

    /** Returns TV info only for ids shaped exactly like `<parent>-s<season>-e<episode>`. */
    fun parseTvMediaId(mediaId: String): TvMediaInfo? {
        val match = TV_MEDIA_ID_REGEX.matchEntire(mediaId) ?: return null
        val parent = match.groupValues[1]
        val season = match.groupValues[2].toIntOrNull() ?: return null
        val episode = match.groupValues[3].toIntOrNull() ?: return null
        if (parent.isBlank()) return null
        return TvMediaInfo(parent, season, episode)
    }

    fun isTvMediaId(mediaId: String): Boolean = parseTvMediaId(mediaId) != null

    /** The one identity a work/episode has for position and continue watching. */
    fun canonicalMediaId(mediaId: String): String =
        mediaId.removeSuffix("-ext").removeSuffix("-afy")

    /** Parent work id for any media/download id, source suffix included or not. */
    fun parentMediaId(mediaId: String): String =
        parseTvMediaId(mediaId)?.parentId ?: canonicalMediaId(mediaId)
}
