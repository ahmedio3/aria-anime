package com.aria.stream

import com.aria.stream.data.local.ContinueWatchingItem
import com.aria.stream.data.local.WatchlistEntity
import com.aria.stream.ui.viewmodel.InitialSyncAction
import com.aria.stream.ui.viewmodel.cloudPositionsToSeed
import com.aria.stream.ui.viewmodel.initialSyncAction
import com.aria.stream.ui.viewmodel.mergedWatchlistRow
import com.aria.stream.ui.viewmodel.parseCloudShelf
import com.aria.stream.utils.ShareLinks
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Audit round (5), my list + continue watching + sync: the cloud
 * shelf must seed resume positions, a failed or corrupt account
 * copy must never be pushed over, a blank save must not erase a
 * stored row, and only a positive MAL id has a share link.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class MyListSyncAuditTest {

    private fun episode(number: Int, positionMs: Long, updatedAt: Long) =
        ContinueWatchingItem(
            id = "ext_mal16498-s1-e$number",
            parentId = "ext_mal16498",
            title = "Shingeki no Kyojin",
            mediaType = "tv",
            season = 1,
            episode = number,
            positionMs = positionMs,
            durationMs = 1_440_000L,
            updatedAt = updatedAt
        )

    @Test
    fun remoteWinnerSeedsResumePositionOnNewDevice() {
        val remote = listOf(episode(5, positionMs = 720_000L, updatedAt = 500L))
        val seeds = cloudPositionsToSeed(
            local = emptyList(),
            remote = remote,
            merged = remote,
            stored = emptyMap()
        )
        assertEquals(remote, seeds)
    }

    @Test
    fun localWinnerSeedsNothing() {
        val local = listOf(episode(6, positionMs = 60_000L, updatedAt = 600L))
        val remote = listOf(episode(5, positionMs = 720_000L, updatedAt = 500L))
        val seeds = cloudPositionsToSeed(local, remote, local, emptyMap())
        assertTrue(seeds.isEmpty())
    }

    @Test
    fun unknownAgeStoredPositionIsNeverOverwritten() {
        val remote = listOf(episode(5, positionMs = 720_000L, updatedAt = 500L))
        // A legacy-mirror position has no age (updatedAt 0): keep it.
        val seeds = cloudPositionsToSeed(
            local = emptyList(),
            remote = remote,
            merged = remote,
            stored = mapOf(remote[0].id to (300_000L to 0L))
        )
        assertTrue(seeds.isEmpty())
        // A provably older stored position does give way.
        val older = cloudPositionsToSeed(
            local = emptyList(),
            remote = remote,
            merged = remote,
            stored = mapOf(remote[0].id to (300_000L to 400L))
        )
        assertEquals(remote, older)
    }

    @Test
    fun failedOrCorruptAccountCopyHoldsEveryPush() {
        assertEquals(
            InitialSyncAction.HOLD,
            initialSyncAction(pullFailed = true, remoteJson = null, mergedJson = null)
        )
        assertEquals(
            InitialSyncAction.HOLD,
            initialSyncAction(pullFailed = false, remoteJson = "{bad", mergedJson = null)
        )
        assertEquals(
            InitialSyncAction.PUSH_LOCAL,
            initialSyncAction(pullFailed = false, remoteJson = null, mergedJson = null)
        )
        assertEquals(
            InitialSyncAction.PUSH_MERGED,
            initialSyncAction(pullFailed = false, remoteJson = "{}", mergedJson = "{}")
        )
    }

    @Test
    fun corruptShelfShapesParseAsUnusableNotEmpty() {
        assertNull(parseCloudShelf("""{"items":"nope","deleted":{}}"""))
        assertNull(parseCloudShelf("""{"something":1}"""))
        assertNull(parseCloudShelf("not json"))
    }

    @Test
    fun cloudEpisodeIdentityComesFromTheId() {
        // An older/other client stored the episode as a "movie":
        // the id itself says season 1 episode 5 of ext_mal16498.
        val json = """
            {"items":[{"id":"ext_mal16498-s1-e5","parentId":"ext_mal16498",
            "title":"T","mediaType":"movie","season":0,"episode":0,
            "positionMs":10,"durationMs":100,"updatedAt":42}],
            "deleted":{}}
        """.trimIndent()
        val item = parseCloudShelf(json)!!.first.single()
        assertEquals("tv", item.mediaType)
        assertEquals(1, item.season)
        assertEquals(5, item.episode)
        assertEquals("ext_mal16498", item.parentId)
    }

    @Test
    fun blankSaveKeepsStoredTitlePosterAndRating() {
        val existing = WatchlistEntity(
            id = "ext_mal52991", title = "Frieren",
            posterPath = "poster.jpg", mediaType = "tv", rating = 9.0,
            addedAt = 100L, status = "WATCHING",
            isDeleted = false, updatedAt = 200L
        )
        // Saved from a details page that had not loaded yet.
        val row = mergedWatchlistRow(
            existing = existing,
            id = "ext_mal52991", title = "", posterPath = "",
            mediaType = "tv", rating = 0.0,
            status = "COMPLETED", now = 300L
        )
        assertEquals("Frieren", row.title)
        assertEquals("poster.jpg", row.posterPath)
        assertEquals(9.0, row.rating, 0.0)
        assertEquals("COMPLETED", row.status)
        assertEquals(100L, row.addedAt)
        // Real incoming values still win.
        val updated = mergedWatchlistRow(
            existing = existing,
            id = "ext_mal52991", title = "Frieren 2",
            posterPath = "new.jpg", mediaType = "tv", rating = 8.5,
            status = "WATCHING", now = 400L
        )
        assertEquals("Frieren 2", updated.title)
        assertEquals("new.jpg", updated.posterPath)
        assertEquals(8.5, updated.rating, 0.0)
    }

    @Test
    fun onlyPositiveMalIdsHaveShareLinks() {
        assertEquals("", ShareLinks.malWebUrl(-123))
        assertEquals("", ShareLinks.malWebUrl(0))
        assertEquals("", ShareLinks.webUrl("mal", "-123"))
        assertTrue(ShareLinks.malWebUrl(52991).endsWith("/anime/show/mal/52991"))
    }
}
