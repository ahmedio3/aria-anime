package com.aria.stream

import com.aria.stream.extensions.ExtensionManager
import com.aria.stream.utils.QualityLabels
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ExtensionAuditTest {

    @Test
    fun `file host page urls are rejected before the quality list`() {
        // aria-anime issues #11-#13 (1.1.7.2): AnimeWitcher published
        // MediaFire file pages as 480p links; the player got HTML.
        assertFalse(
            ExtensionManager.isPlayableLinkUrl(
                "https://www.mediafire.com/file/4gdvimyvrml5uzo/" +
                    "Sousou+no+Frieren+001+480p.mp4/file"
            )
        )
        // Issue #7: a Streamtape watch page published as mp4.
        assertFalse(
            ExtensionManager.isPlayableLinkUrl(
                "https://streamtape.com/v/926rZWr1G1U9jQ/" +
                    "Shingeki_no_Kyojin_001_480p.mp4"
            )
        )
        assertFalse(
            ExtensionManager.isPlayableLinkUrl(
                "https://streamtape.com/e/926rZWr1G1U9jQ"
            )
        )
        assertFalse(
            ExtensionManager.isPlayableLinkUrl(
                "https://krakenfiles.com/view/abc123/file.html"
            )
        )
    }

    @Test
    fun `direct file host links stay playable`() {
        assertTrue(
            ExtensionManager.isPlayableLinkUrl(
                "https://download1234.mediafire.com/abc/file.mp4"
            )
        )
        assertTrue(
            ExtensionManager.isPlayableLinkUrl(
                "https://dl.krakenfiles.com/file.mp4"
            )
        )
        assertTrue(
            ExtensionManager.isPlayableLinkUrl(
                "https://cdn.example.com/video.mp4"
            )
        )
        assertTrue(
            ExtensionManager.isPlayableLinkUrl(
                "http://127.0.0.1:40197/stream/abc"
            )
        )
    }

    @Test
    fun `named quality in link name reads as its height`() {
        assertEquals(1080, QualityLabels.heightFromName("Server FHD"))
        assertEquals(2160, QualityLabels.heightFromName("UHD"))
        assertEquals(720, QualityLabels.heightFromName("HD Server"))
        assertEquals(480, QualityLabels.heightFromName("SD"))
        assertEquals("1080p", QualityLabels.compactLabel("FHD", 400))
        // An explicit 400p in the name is a real height; the
        // numeric sentinel alone still means unknown.
        assertEquals(400, QualityLabels.heightFromName("Server 400p"))
        assertEquals("400p", QualityLabels.compactLabel("Server 400p", 400))
        assertEquals("الجودة", QualityLabels.compactLabel("Server", 400))
    }
}
