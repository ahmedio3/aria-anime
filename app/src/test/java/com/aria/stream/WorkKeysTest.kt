package com.aria.stream

import androidx.room.Room
import com.aria.stream.data.local.MovieDatabase
import com.aria.stream.data.local.WatchlistEntity
import com.aria.stream.data.repository.MovieRepository
import com.aria.stream.ui.viewmodel.WatchlistController
import com.aria.stream.utils.WorkKeys
import com.aria.stream.utils.WorkRouting
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * Work identity in the anime-only catalogue: every work already
 * names its own namespace in its id (`ext_mal<id>` for a MAL work,
 * `ext_<hash>` for an extension work), so a watchlist key is the id
 * itself — no type prefix is added or stripped — and only those
 * works can enter the watchlist at all.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class WorkKeysTest {

    @Test
    fun keyIsTheIdItselfWhateverTheType() {
        assertEquals("ext_mal52991", WorkKeys.keyFor("ext_mal52991", "tv"))
        assertEquals("ext_mal52991", WorkKeys.keyFor("ext_mal52991", "movie"))
        assertEquals(
            "ext_0123456789abcdef",
            WorkKeys.keyFor("ext_0123456789abcdef", "tv")
        )
        // Trimmed, and nothing else is rewritten: a legacy typed key
        // stays exactly as stored rather than being guessed at.
        assertEquals("ext_mal52991", WorkKeys.keyFor("  ext_mal52991  ", "tv"))
        assertEquals("tv:693134", WorkKeys.keyFor("tv:693134", "tv"))
        assertEquals("693134", WorkKeys.keyFor("693134", ""))
    }

    @Test
    fun rawIdIsTheTrimmedId() {
        assertEquals("ext_mal52991", WorkKeys.rawId("ext_mal52991"))
        assertEquals("ext_mal52991", WorkKeys.rawId("  ext_mal52991  "))
        assertEquals("tv:693134", WorkKeys.rawId("tv:693134"))
    }

    @Test
    fun matchesIsExactIdEquality() {
        assertTrue(WorkKeys.matches("ext_mal52991", "tv", "ext_mal52991", "tv"))
        assertTrue(WorkKeys.matches("ext_mal52991", "tv", " ext_mal52991 ", "movie"))
        // A different work never matches, whatever the types say.
        assertFalse(WorkKeys.matches("ext_mal52991", "tv", "ext_mal16498", "tv"))
        assertFalse(WorkKeys.matches("693134", "movie", "ext_mal693134", "movie"))
    }

    @Test
    fun legacyKeysRouteNowhere() {
        for (legacy in listOf("movie:693134", "tv:693134", "693134")) {
            assertEquals(
                legacy,
                WorkRouting.Route(WorkRouting.Kind.UNKNOWN, legacy),
                WorkRouting.routeFor(legacy)
            )
            assertEquals("", WorkRouting.kindNameFor(legacy))
        }
        assertEquals(
            WorkRouting.Route(WorkRouting.Kind.MAL, "52991"),
            WorkRouting.routeFor("ext_mal52991")
        )
        assertEquals("mal", WorkRouting.kindNameFor("ext_mal52991"))
    }

    private fun freshRepository(): MovieRepository {
        val db = Room.inMemoryDatabaseBuilder(
            RuntimeEnvironment.getApplication(),
            MovieDatabase::class.java
        ).allowMainThreadQueries().build()
        return MovieRepository(db.movieDao)
    }

    private fun awaitTrue(description: String, condition: suspend () -> Boolean) =
        runBlocking {
            val deadline = System.currentTimeMillis() + 10_000L
            while (!condition()) {
                if (System.currentTimeMillis() > deadline) {
                    throw AssertionError("timed out waiting for: $description")
                }
                delay(20)
            }
        }

    @Test
    fun malAndExtensionWorksCoexistInTheWatchlist() {
        val repository = freshRepository()
        val controller = WatchlistController(
            repository,
            CoroutineScope(Dispatchers.Unconfined),
            { "PLAN_TO_WATCH" },
            { "en" }
        )
        controller.toggleWatchlist("ext_mal52991", "Frieren", "", "tv", 9.0)
        awaitTrue("mal row saved") {
            repository.getWatchlistById("ext_mal52991") != null
        }
        controller.toggleWatchlist(
            "ext_0123456789abcdef", "Extension Show", "", "tv", 8.0
        )
        awaitTrue("extension row saved") {
            repository.getWatchlistById("ext_0123456789abcdef") != null
        }
        // Toggling one off leaves the other alone.
        controller.toggleWatchlist("ext_mal52991", "Frieren", "", "tv", 9.0)
        awaitTrue("mal row soft-deleted") {
            repository.getWatchlistById("ext_mal52991")?.isDeleted == true
        }
        runBlocking {
            assertFalse(controller.isItemInWatchlist("ext_mal52991", "tv").first())
            assertTrue(
                controller.isItemInWatchlist("ext_0123456789abcdef", "tv").first()
            )
            assertEquals(
                "Extension Show",
                repository.getWatchlistById("ext_0123456789abcdef")?.title
            )
        }
    }

    @Test
    fun legacyIdNeverEntersTheWatchlist() = runBlocking {
        val repository = freshRepository()
        val controller = WatchlistController(
            repository,
            CoroutineScope(Dispatchers.Unconfined),
            { "PLAN_TO_WATCH" },
            { "en" }
        )
        // A legacy film/series id would be a dead row here.
        controller.toggleWatchlist("693134", "Film", "", "movie", 8.0)
        controller.toggleWatchlist("tv:1399", "Series", "", "tv", 9.0)
        delay(200)
        assertNull(repository.getWatchlistById("693134"))
        assertNull(repository.getWatchlistById("tv:1399"))
        assertTrue(repository.getAllWatchlistItems().isEmpty())
    }

    @Test
    fun softDeletedRowRevivesKeepingStatusAndAddedDate() = runBlocking {
        val repository = freshRepository()
        repository.addToWatchlist(
            WatchlistEntity(
                id = "ext_mal52991", title = "Frieren", posterPath = "",
                mediaType = "tv", rating = 9.0,
                addedAt = 100L, status = "COMPLETED",
                isDeleted = true, updatedAt = 200L
            )
        )
        val controller = WatchlistController(
            repository,
            CoroutineScope(Dispatchers.Unconfined),
            { "PLAN_TO_WATCH" },
            { "en" }
        )
        assertFalse(controller.isItemInWatchlist("ext_mal52991", "tv").first())
        controller.toggleWatchlist("ext_mal52991", "Frieren", "", "tv", 9.0)
        awaitTrue("row revived") {
            repository.getWatchlistById("ext_mal52991")?.isDeleted == false
        }
        val revived = repository.getWatchlistById("ext_mal52991")!!
        assertEquals(100L, revived.addedAt)
        assertEquals("COMPLETED", revived.status)
        assertFalse(revived.isDeleted)
    }
}
