package com.aria.stream.utils

/** How the player must open a stream link. */
enum class StreamKind { HLS, DASH, PROGRESSIVE }

/**
 * The extension already classified the stream, so a known declared
 * type decides alone: a signed HLS link whose token happens to
 * contain ".mpd" (or a DASH link containing ".m3u8") must not be
 * reclassified by spelling. URL sniffing is only the fallback for
 * links whose declared type says nothing (WitAnime serves its HLS
 * playlist as index-v1-a1.txt, so the declared type is what saves
 * it there).
 */
object StreamKinds {
    fun classify(declaredType: String, url: String): StreamKind =
        when (declaredType.lowercase()) {
            "hls", "m3u8" -> StreamKind.HLS
            "dash", "mpd" -> StreamKind.DASH
            "mp4", "mkv", "webm", "progressive" -> StreamKind.PROGRESSIVE
            else -> when {
                url.contains(".m3u8") -> StreamKind.HLS
                url.contains(".mpd") || url.contains("/dash/") -> StreamKind.DASH
                else -> StreamKind.PROGRESSIVE
            }
        }
}
