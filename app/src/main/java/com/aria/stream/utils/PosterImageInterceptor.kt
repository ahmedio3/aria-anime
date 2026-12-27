package com.aria.stream.utils

import coil.intercept.Interceptor
import coil.request.ImageResult

/**
 * Poster urls are plain http urls from MAL or an extension, so
 * there is nothing to rewrite: the url a page was given is the
 * url that loads, at the size its source serves. These helpers
 * stay as the one place image urls pass through, so every list
 * asks for a poster the same way and Coil keeps one file per
 * poster across home, history, downloads, watchlist, likes and
 * stats.
 */
fun fullQualityImageUrl(url: String): String = url.trim()

/** The one canonical form of a locally kept image: the url itself, trimmed. */
fun canonicalSharedImageUrl(raw: String): String = raw.trim()

/** Stable identity of a shared image. */
fun sharedImageCacheKey(raw: String): String = "shared-image:${canonicalSharedImageUrl(raw)}"

/**
 * Keeps one on-disk file per poster across the whole app by
 * pinning the disk cache key to the shared identity above.
 */
class PosterImageInterceptor : Interceptor {
    override suspend fun intercept(chain: Interceptor.Chain): ImageResult {
        val request = chain.request
        val data = request.data
        if (data is String && data.isNotBlank()) {
            val canonical = canonicalSharedImageUrl(data)
            if (canonical != data) return chain.proceed(
                request.newBuilder()
                    .data(canonical)
                    .diskCacheKey(sharedImageCacheKey(data))
                    .build()
            )
        }
        return chain.proceed(request)
    }
}
