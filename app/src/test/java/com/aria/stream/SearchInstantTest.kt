package com.aria.stream

import com.aria.stream.ui.components.navigation.malBadgeLabel
import com.aria.stream.ui.viewmodel.isCurrentSearch
import com.aria.stream.ui.viewmodel.resolveSearchMode
import com.aria.stream.ui.viewmodel.searchDebounceMillis
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Instant search guards: the typing pause per entry, the stale-answer
 * check that keeps an older query/mode from publishing, the legacy
 * saved-mode fallback, and the MAL poster badge rule.
 */
class SearchInstantTest {

    @Test
    fun malSearchesAfterAShortPauseExtensionsWaitLonger() {
        assertEquals(300L, searchDebounceMillis("mal"))
        assertEquals(500L, searchDebounceMillis("ext:Anime3rb"))
    }

    private fun current(
        query: String = "naruto",
        mode: String = "mal",
        generation: Int = 3
    ) = isCurrentSearch(
        capturedQuery = "naruto",
        capturedMode = "mal",
        currentQuery = query,
        currentMode = mode,
        capturedGeneration = 3,
        currentGeneration = generation
    )

    @Test
    fun answerPublishesOnlyForTheCurrentQueryAndMode() {
        assertTrue(current())
        assertFalse(current(query = "naruto shippuden"))
        assertFalse(current(mode = "ext:Anime3rb"))
        // A newer search or a clear invalidates even the same query+mode.
        assertFalse(current(generation = 4))
    }

    @Test
    fun deletedExtensionModeFallsBackOnlyAfterLoadSettles() {
        // Gone provider, load settled: MAL, so a recent search for a
        // deleted extension cannot loop on an impossible retry.
        assertEquals(
            "mal",
            resolveSearchMode("ext:Gone", loadFinished = true, listOf("Alive")),
        )
        // Still loading: the saved choice is not judged yet.
        assertEquals(
            "ext:Gone",
            resolveSearchMode("ext:Gone", loadFinished = false, emptyList()),
        )
        // Present provider and the MAL entry pass through.
        assertEquals(
            "ext:Alive",
            resolveSearchMode("ext:Alive", loadFinished = true, listOf("Alive")),
        )
        assertEquals(
            "mal",
            resolveSearchMode("mal", loadFinished = true, emptyList()),
        )
    }

    @Test
    fun legacySavedModesResolveToMal() {
        // Modes saved by older versions name entries that no longer
        // exist; they open as MAL instead of a dead picker entry.
        assertEquals(
            "mal",
            resolveSearchMode("tmdb", loadFinished = true, emptyList()),
        )
        assertEquals(
            "mal",
            resolveSearchMode("moviebox", loadFinished = true, emptyList()),
        )
        assertEquals(
            "mal",
            resolveSearchMode("nonsense", loadFinished = true, emptyList()),
        )
        assertEquals(
            "mal",
            resolveSearchMode("", loadFinished = false, emptyList()),
        )
    }

    @Test
    fun malBadgeOnlyForDistinguishingTypes() {
        assertNull(malBadgeLabel("TV"))
        assertNull(malBadgeLabel(null))
        assertNull(malBadgeLabel(""))
        assertNull(malBadgeLabel("CM"))
        assertEquals("فيلم", malBadgeLabel("Movie"))
        assertEquals("OVA", malBadgeLabel("OVA"))
        assertEquals("ONA", malBadgeLabel("ONA"))
        assertEquals("خاص", malBadgeLabel("Special"))
        assertEquals("موسيقى", malBadgeLabel("Music"))
        assertEquals("فيلم", malBadgeLabel(" movie "))
    }
}
