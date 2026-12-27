package com.aria.stream

import com.aria.stream.utils.ShareLinks
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Guards for share links and the deep-link parser behind them. */
class ShareLinksTest {

    @Test
    fun malShareLinkIsExplicitAndDistinct() {
        assertEquals(
            "https://wacher-app.vercel.app/anime/show/mal/52991",
            ShareLinks.malWebUrl(52991)
        )
        assertEquals(ShareLinks.malWebUrl(52991), ShareLinks.webUrl("mal", "52991"))
        // Films and series are not shareable from the anime-only app.
        assertEquals("", ShareLinks.webUrl("tv", "1399"))
        assertEquals("", ShareLinks.webUrl("movie", "693134"))
    }

    @Test
    fun deepLinksRouteToMalOnly() {
        assertEquals(
            "mal_details/52991",
            ShareLinks.parseDeepLink("aria-anime", "show", listOf("mal", "52991"))
        )
        assertEquals(
            "mal_details/52991",
            ShareLinks.parseDeepLink(
                "https", "www.${ShareLinks.HOST}",
                listOf("anime", "show", "mal", "52991")
            )
        )
        // The original app's links open nothing here.
        assertNull(
            ShareLinks.parseDeepLink("aria", "show", listOf("mal", "52991"))
        )
        assertNull(
            ShareLinks.parseDeepLink(
                "https", ShareLinks.HOST, listOf("show", "mal", "52991")
            )
        )
        assertNull(
            ShareLinks.parseDeepLink("aria-anime", "show", listOf("movie", "693134"))
        )
        assertNull(
            ShareLinks.parseDeepLink("aria-anime", "show", listOf("tv", "1399"))
        )
    }

    @Test
    fun invalidDeepLinksOpenNothing() {
        // MAL ids must be positive ints: Kitsu-only works (negative in
        // the app) have no shareable MAL page.
        for (bad in listOf("0", "-12", "abc", "", "99999999999999999999", "12a")) {
            assertNull(
                ShareLinks.parseDeepLink("aria-anime", "show", listOf("mal", bad))
            )
        }
        assertNull(ShareLinks.parseDeepLink("aria-anime", "show", listOf("book", "12")))
        assertNull(
            ShareLinks.parseDeepLink(
                "https", "example.com", listOf("anime", "show", "mal", "12")
            )
        )
        assertNull(
            ShareLinks.parseDeepLink(
                "https", ShareLinks.HOST, listOf("anime", "other", "mal", "12")
            )
        )
        assertNull(ShareLinks.parseDeepLink(null, null, emptyList()))
    }

    @Test
    fun extensionDeepLinkRoundTrips() {
        val link = ShareLinks.extensionUrl(
            "Anime3rb", "https://example.com/title 1", "عمل"
        )
        val query = link.substringAfter('?').split('&').associate {
            val (key, value) = it.split('=', limit = 2)
            key to java.net.URLDecoder.decode(value, "UTF-8")
        }
        val route = ShareLinks.parseDeepLink("aria-anime", "ext", emptyList(), query)
        assertEquals(
            "ext_details?provider=Anime3rb" +
                "&url=https%3A%2F%2Fexample.com%2Ftitle+1" +
                "&title=%D8%B9%D9%85%D9%84&posterUrl=",
            route
        )
        // No provider or a non-web url opens nothing.
        assertNull(
            ShareLinks.parseDeepLink(
                "aria-anime", "ext", emptyList(), mapOf("url" to "https://x.co/a")
            )
        )
        assertNull(
            ShareLinks.parseDeepLink(
                "aria-anime", "ext", emptyList(),
                mapOf("provider" to "P", "url" to "file:///etc/passwd")
            )
        )
    }
}
