package com.aria.stream.utils

/**
 * Work identity for the anime-only catalogue.
 *
 * Every work already names its own namespace in its id
 * (`ext_mal<id>` for a MAL work, `ext_<hash>` for an extension
 * work), so a key is the id itself: no type prefix is added and
 * none is stripped. The [mediaType] parameters stay so callers
 * that carry a type need no special case.
 */
object WorkKeys {

    /** The watchlist key for [id]: the trimmed id itself. */
    fun keyFor(id: String, mediaType: String): String = id.trim()

    /** The id itself, trimmed; nothing is stripped. */
    fun rawId(id: String): String = id.trim()

    /** Whether a stored row is the work [id]: exact id equality. */
    fun matches(rowId: String, rowType: String, id: String, mediaType: String): Boolean =
        rowId == id.trim()
}
