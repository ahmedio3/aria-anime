package com.aria.stream

import com.aria.stream.mal.MalClient
import com.aria.stream.mal.MalEpisode
import com.aria.stream.ui.viewmodel.keepingPreviousResults
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Audit round 4 (home/search/details): duplicate Kitsu episode
 * numbers must not reach the detail list (rows key by number), and
 * one extension's search results must not stay on screen under
 * another extension's name while its search loads.
 */
class HomeSearchDetailsAuditTest {

    private fun episode(number: Int, title: String? = null) =
        MalEpisode(number, title, null, null)

    @Test
    fun duplicateEpisodeNumbersCollapseToFirstCopy() {
        val normalized = MalClient.normalizeEpisodes(
            listOf(
                episode(2, "second"),
                episode(1, "first"),
                episode(2, "special filed as 2"),
                episode(3),
            )
        )
        assertEquals(listOf(1, 2, 3), normalized.map { it.number })
        assertEquals("second", normalized[1].title)
    }

    @Test
    fun previousResultsStayOnlyForTheSameEntry() {
        // Same extension refreshing: keep showing its results.
        assertTrue(
            keepingPreviousResults(
                mode = "ext:Anime3rb",
                resultsMode = "ext:Anime3rb",
                hasResults = true,
            )
        )
        // A different extension was picked: the old provider's
        // results must not pose as the new one's.
        assertFalse(
            keepingPreviousResults(
                mode = "ext:WitAnime",
                resultsMode = "ext:Anime3rb",
                hasResults = true,
            )
        )
        // MAL is a single entry; its results always may stay.
        assertTrue(
            keepingPreviousResults(
                mode = "mal",
                resultsMode = "ext:Anime3rb",
                hasResults = true,
            )
        )
        // Nothing shown: nothing to keep, whatever the entry.
        assertFalse(
            keepingPreviousResults(
                mode = "ext:Anime3rb",
                resultsMode = "ext:Anime3rb",
                hasResults = false,
            )
        )
    }
}
