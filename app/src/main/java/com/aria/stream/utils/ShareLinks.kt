package com.aria.stream.utils

/**
 * One place for every share link this anime-only app produces.
 *
 * The links are deliberately distinct from the original ARIA app's:
 * scheme `aria-anime` (not `aria`) and https paths under `/anime/`
 * (not `/show/`), so an anime share link opens this app and the
 * original app's links keep opening the original app.
 */
object ShareLinks {
    /** Share landing site (host only, no scheme). */
    const val HOST: String = "wacher-app.vercel.app"

    /** Custom scheme that opens the same paths inside this app. */
    const val SCHEME: String = "aria-anime"

    const val PACKAGE_NAME: String = "com.aria.stream.anime"

    /** https://<host>/anime/show/mal/<malId> — only MAL works are shareable. */
    fun webUrl(mediaType: String, id: String): String =
        if (mediaType == "mal") malWebUrl(id.toIntOrNull() ?: 0) else ""

    /**
     * https://<host>/anime/show/mal/<malId> — only a positive MAL id
     * is shareable. A Kitsu-only work carries a negative id and has
     * no MAL page; building the URL anyway produced a dead link
     * (.../mal/-123) that this file's own parser refuses to open.
     */
    fun malWebUrl(malId: Int): String =
        if (malId > 0) "https://$HOST/anime/show/mal/$malId" else ""

    /**
     * aria-anime://ext?provider=<provider>&url=<detail url> — an extension
     * work has no landing page, so the link names the provider and its own
     * detail url; the app opens the same page the sender was on.
     */
    fun extensionUrl(providerName: String, detailUrl: String, title: String = ""): String {
        fun enc(value: String) = java.net.URLEncoder.encode(value, "UTF-8")
        return "$SCHEME://ext?provider=${enc(providerName)}&url=${enc(detailUrl)}" +
            if (title.isNotBlank()) "&title=${enc(title)}" else ""
    }

    /**
     * The one deep-link parser, pure so tests can hold it: a share link
     * (https landing page or aria-anime scheme) to the navigation route it
     * opens, or null when it names nothing this app can open.
     *
     * - anime/show/mal/<positive int>: the MAL detail page. Zero, negative,
     *   non-numeric and overflowing ids open nothing.
     * - ext?provider=&url=: an extension detail page, http(s) urls only.
     * The original app's links (aria://, /show/...) open nothing here.
     */
    fun parseDeepLink(
        scheme: String?,
        host: String?,
        pathSegments: List<String>,
        query: Map<String, String> = emptyMap(),
    ): String? {
        if (scheme == SCHEME && host == "ext") {
            val provider = query["provider"]?.takeIf { it.isNotBlank() } ?: return null
            val url = query["url"]?.takeIf {
                it.startsWith("https://") || it.startsWith("http://")
            } ?: return null
            fun enc(value: String) = java.net.URLEncoder.encode(value, "UTF-8")
            return "ext_details?provider=${enc(provider)}&url=${enc(url)}" +
                "&title=${enc(query["title"].orEmpty())}&posterUrl="
        }
        val segments: List<String> = when {
            scheme == "https" && (host == HOST || host == "www.$HOST") -> {
                if (pathSegments.getOrNull(0) != "anime" ||
                    pathSegments.getOrNull(1) != "show"
                ) return null
                listOf(pathSegments.getOrNull(2) ?: "", pathSegments.getOrNull(3) ?: "")
            }
            scheme == SCHEME && host == "show" ->
                listOf(pathSegments.getOrNull(0) ?: "", pathSegments.getOrNull(1) ?: "")
            else -> return null
        }
        val mediaType = segments[0]
        val id = segments[1]
        if (mediaType != "mal") return null
        val malId = id.toIntOrNull()?.takeIf { it > 0 } ?: return null
        return "mal_details/$malId"
    }

    /** intent://show/mal/<id>#Intent;scheme=aria-anime;package=...;end */
    fun intentUrl(mediaType: String, id: String): String =
        "intent://show/$mediaType/$id#Intent;scheme=$SCHEME;package=$PACKAGE_NAME;end"
}
