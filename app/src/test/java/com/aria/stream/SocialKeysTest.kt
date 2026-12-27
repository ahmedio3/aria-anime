package com.aria.stream

import com.aria.stream.data.social.SocialRepository
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Like keys in the anime-only catalogue: a MAL work keys as
 * `tv_mal<id>` and an extension work as `tv_ext_<hash>`, so the two
 * namespaces never collide in the shared account data. (The stored
 * Firestore field keeps its legacy name; only the Kotlin field is
 * `workId` now.)
 */
class SocialKeysTest {

    @Test
    fun malAndExtensionWorksKeyApart() {
        assertEquals(
            "tv_mal52991",
            SocialRepository.mediaKeyForWork("tv", "ext_mal52991")
        )
        assertEquals(
            "movie_mal52991",
            SocialRepository.mediaKeyForWork("movie", "ext_mal52991")
        )
        assertEquals(
            "tv_ext_0123456789abcdef",
            SocialRepository.mediaKeyForWork("tv", "ext_0123456789abcdef")
        )
        assertEquals(
            "tv_ext_mal52991",
            SocialRepository.mediaKey("tv", "ext_mal52991")
        )
    }
}
