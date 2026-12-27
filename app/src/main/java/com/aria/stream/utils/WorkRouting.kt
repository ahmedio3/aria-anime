package com.aria.stream.utils

/**
 * Which detail page one parent id belongs to.
 *
 * Parent ids arrive from every list the app keeps — watchlist,
 * continue watching, liked, statistics, downloads, recently
 * viewed — and each list historically guessed the page its own
 * way. This is the one guess, pure so it can be held by tests:
 *
 * - `ext_mal<id>` is a MAL work; the page's own id is the number
 *   after the prefix (negative for a Kitsu-only work, which its
 *   MAL page reads back from Kitsu).
 * - `ext_<hash>` is an extension work; reopening it needs the
 *   saved work description (provider + detail url), so the
 *   caller looks that up before navigating.
 * - Anything else is unknown until a saved work description
 *   names its kind as "mal" or "extension". In particular a
 *   legacy film/series id restored from the account (a bare
 *   number, or a prefixed legacy form) opens nothing here.
 */
object WorkRouting {

    enum class Kind { MAL, EXTENSION, UNKNOWN }

    /** [id] is the page's own id: the MAL number, or the parent id. */
    data class Route(val kind: Kind, val id: String)

    fun routeFor(parentId: String, savedKind: String? = null): Route {
        val id = parentId.trim()
        if (id.isEmpty()) return Route(Kind.UNKNOWN, id)
        when {
            id.startsWith("ext_mal") -> {
                val malId = id.removePrefix("ext_mal")
                if (malId.toIntOrNull()?.let { it != 0 } == true) {
                    return Route(Kind.MAL, malId)
                }
                return Route(Kind.UNKNOWN, id)
            }
            id.startsWith("ext_") -> return Route(Kind.EXTENSION, id)
        }
        // The id alone says nothing; a saved description may.
        return when (savedKind) {
            "mal" -> Route(Kind.MAL, id)
            "extension" -> Route(Kind.EXTENSION, id)
            else -> Route(Kind.UNKNOWN, id)
        }
    }

    /** The work-description kind for a parent id, for writers that only have the id. */
    fun kindNameFor(parentId: String): String = when (routeFor(parentId).kind) {
        Kind.MAL -> "mal"
        Kind.EXTENSION -> "extension"
        Kind.UNKNOWN -> ""
    }

    /**
     * Whether [parentId] names a work this app can open. Rows
     * restored from the account that fail this (legacy film/series
     * entries) are kept out of the local stores; the account copy
     * itself is never deleted by that filtering.
     */
    fun isSupportedWorkId(parentId: String): Boolean =
        routeFor(parentId).kind != Kind.UNKNOWN
}
