package com.aria.stream

import android.content.Context
import android.content.SharedPreferences
import androidx.room.Room
import com.aria.stream.data.local.ContinueWatchingItem
import com.aria.stream.data.local.LocalDataMigration
import com.aria.stream.data.local.MovieDatabase
import com.aria.stream.data.local.PlaybackPositionStore
import com.aria.stream.data.local.WatchStatsStore
import com.aria.stream.data.local.WatchStatsTables
import com.aria.stream.data.repository.MovieRepository
import com.aria.stream.ui.viewmodel.ContinueWatchingStore
import com.aria.stream.ui.viewmodel.LikedShowsStore
import com.aria.stream.ui.viewmodel.RecentHistoryStore
import com.aria.stream.utils.AriaPrefs
import com.aria.stream.utils.JsonPrefsBackup
import com.aria.stream.utils.PrefsKeys
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * Phase D guards: the SharedPreferences JSON stores migrate to Room behind
 * per-store flags, least risky first and statistics last, dual-reading and
 * dual-writing so the legacy keys survive this release untouched and a
 * rollback loses nothing.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PhaseDTest {

    private val context: Context get() = RuntimeEnvironment.getApplication()
    private val scope = CoroutineScope(Dispatchers.Unconfined)

    private fun freshPrefs(tag: String): SharedPreferences =
        context.getSharedPreferences("phase_d_${tag}_${System.nanoTime()}", Context.MODE_PRIVATE)

    private fun freshDb(): MovieDatabase =
        Room.inMemoryDatabaseBuilder(context, MovieDatabase::class.java)
            .allowMainThreadQueries()
            .build()

    private fun awaitTrue(description: String, condition: () -> Boolean) = runBlocking {
        val deadline = System.currentTimeMillis() + 10_000L
        while (!condition()) {
            if (System.currentTimeMillis() > deadline) {
                throw AssertionError("timed out waiting for: $description")
            }
            delay(25L)
        }
    }

    @Test
    fun freshSchemaHasTheStoreTablesAndNoDeletedOnes() {
        // The anime-only database starts clean at version 1 under
        // its own name; there is no migration chain to match, so
        // the guard is the table set Room creates.
        val db = freshDb()
        val tables = mutableSetOf<String>()
        db.openHelper.writableDatabase
            .query("SELECT name FROM sqlite_master WHERE type = 'table'")
            .use { cursor ->
                while (cursor.moveToNext()) tables.add(cursor.getString(0))
            }
        for (expected in listOf(
            "recent_searches", "recent_viewed", "liked_shows",
            "continue_watching", "playback_positions", "work_refs",
            "watchlist", "downloads", "watch_stats_totals",
            "watch_stats_sessions"
        )) {
            assertTrue("$expected missing from $tables", expected in tables)
        }
        // Nothing survives for the deleted film/series features.
        assertTrue(
            tables.none { "subtitle" in it || "override" in it }
        )
        db.close()
    }

    @Test
    fun recentMigrationKeepsLegacyJsonAndDualReadsRoom() = runBlocking {
        val prefs = freshPrefs("recent")
        val searchesJson = """["naruto","attack on titan"]"""
        val viewedJson =
            // A legacy row may still carry the deleted isMovieBox
            // field; the parser ignores it.
            """[{"id":"ext_mal16498","title":"Attack on Titan","posterPath":"/a.jpg",""" +
                """"mediaType":"tv","year":"2013","rating":8.5,"isMovieBox":false,""" +
                """"viewedAt":123}]"""
        prefs.edit()
            .putString(PrefsKeys.RECENT_SEARCH_QUERIES, searchesJson)
            .putString(PrefsKeys.RECENT_VIEWED_SHOWS, viewedJson)
            .commit()
        val db = freshDb()
        val store = RecentHistoryStore(prefs, db.localDataDao, scope)

        assertTrue(store.syncWithRoom())
        assertTrue(prefs.getBoolean(PrefsKeys.ROOM_MIGRATED_RECENT, false))
        // The legacy keys are neither deleted nor rewritten by migration.
        assertEquals(searchesJson, prefs.getString(PrefsKeys.RECENT_SEARCH_QUERIES, null))
        assertEquals(viewedJson, prefs.getString(PrefsKeys.RECENT_VIEWED_SHOWS, null))
        assertEquals(
            listOf("naruto", "attack on titan"),
            db.localDataDao.allRecentSearches().map { it.query }
        )
        assertEquals("Attack on Titan", db.localDataDao.allRecentViewed().single().title)

        // Dual-read: with the flag set, Room is the source even if the
        // mirror is gone.
        prefs.edit()
            .remove(PrefsKeys.RECENT_SEARCH_QUERIES)
            .remove(PrefsKeys.RECENT_VIEWED_SHOWS)
            .commit()
        val reopened = RecentHistoryStore(prefs, db.localDataDao, scope)
        assertTrue(reopened.recentSearches.value.isEmpty())
        assertTrue(reopened.syncWithRoom())
        assertEquals(
            listOf("naruto", "attack on titan"),
            reopened.recentSearches.value.map { it.query }
        )
        assertEquals("Attack on Titan", reopened.recentViewedShows.value.single().title)
        db.close()
    }

    @Test
    fun likedAndContinueMigrateWithMirrorsIntact() = runBlocking {
        val prefs = freshPrefs("stores")
        val likedJson =
            """[{"mediaKey":"tv_mal16498","workId":"ext_mal16498","mediaType":"tv",""" +
                """"title":"Attack on Titan","posterPath":"/a.jpg","likedAt":99}]"""
        val continueJson =
            """[{"id":"ext_mal16498-s1-e2","parentId":"ext_mal16498",""" +
                """"title":"Attack on Titan","episodeTitle":"That Day",""" +
                """"posterPath":"/a.jpg","imagePath":"/b.jpg","mediaType":"tv",""" +
                """"season":1,"episode":2,"positionMs":600000,"durationMs":3600000,""" +
                """"updatedAt":555,"localFilePath":"","isMovieBox":false}]"""
        prefs.edit()
            .putString(PrefsKeys.LIKED_SHOWS, likedJson)
            .putString(PrefsKeys.CONTINUE_WATCHING, continueJson)
            .commit()
        val db = freshDb()

        val liked = LikedShowsStore(prefs, db.localDataDao, scope)
        val shelf = ContinueWatchingStore(prefs, db.localDataDao, scope)
        assertTrue(liked.syncWithRoom())
        assertTrue(shelf.syncWithRoom())

        assertTrue(prefs.getBoolean(PrefsKeys.ROOM_MIGRATED_LIKED, false))
        assertTrue(prefs.getBoolean(PrefsKeys.ROOM_MIGRATED_CONTINUE, false))
        assertEquals(likedJson, prefs.getString(PrefsKeys.LIKED_SHOWS, null))
        assertEquals(continueJson, prefs.getString(PrefsKeys.CONTINUE_WATCHING, null))

        val likedRow = db.localDataDao.allLikedShows().single()
        assertEquals("Attack on Titan", likedRow.title)
        assertEquals("ext_mal16498", likedRow.workId)
        val shelfRow = db.localDataDao.allContinueWatching().single()
        assertEquals(600_000L, shelfRow.positionMs)
        assertEquals("That Day", shelfRow.episodeTitle)

        // A change after migration dual-writes: Room and the JSON mirror.
        liked.remove("tv_mal16498")
        awaitTrue("liked removal reaches Room") {
            runBlocking { db.localDataDao.allLikedShows().isEmpty() }
        }
        assertEquals("[]", prefs.getString(PrefsKeys.LIKED_SHOWS, null))
        db.close()
    }

    @Test
    fun corruptJsonBackupSurvivesMigration() = runBlocking {
        val prefs = freshPrefs("corrupt")
        val corrupt = """[{"id":"""
        prefs.edit().putString(PrefsKeys.CONTINUE_WATCHING, corrupt).commit()
        val db = freshDb()
        val shelf = ContinueWatchingStore(prefs, db.localDataDao, scope)
        assertTrue(shelf.continueWatching.value.isEmpty())
        assertEquals(
            corrupt,
            prefs.getString(JsonPrefsBackup.backupKey(PrefsKeys.CONTINUE_WATCHING), null)
        )

        assertTrue(shelf.syncWithRoom())
        // The live key self-heals to empty once the damaged value is
        // preserved, so later loads neither fail nor report it again;
        // the backup keeps the damaged value itself.
        assertEquals("[]", prefs.getString(PrefsKeys.CONTINUE_WATCHING, null))
        assertEquals(
            corrupt,
            prefs.getString(JsonPrefsBackup.backupKey(PrefsKeys.CONTINUE_WATCHING), null)
        )
        db.close()
    }

    @Test
    fun statsBlobRoundTripsThroughTables() {
        val blob = JSONObject(
            """
            {"totalMs":7200000,"totalEpisodes":3,
             "episodes":{"ext_mal16498-s1-e1":"2026-12-20","ext_mal16498-s1-e2":"2026-12-20","ext_mal52991-s1-e1":"2026-12-21"},
             "days":{"2026-12-20":{"ms":3600000,"episodes":2},"2026-12-21":{"ms":3600000,"episodes":1}},
             "titles":{"ext_mal16498":{"title":"Attack on Titan","type":"tv","poster":"/a.jpg","ms":3600000,"episodes":2,"last":111},
                       "ext_mal52991":{"title":"Frieren","type":"tv","ms":3600000,"episodes":1,"last":222}},
             "sessions":[
               {"id":"ext_mal16498-s1-e1","t":"Attack on Titan","k":"ext_mal16498","ty":"tv","s":1,"e":1,"p":"/a.jpg","a":1000,"b":2000,"w":1800000,"c":true,"src":"ext:Anime3rb","q":"720p","tf":900},
               {"id":"ext_mal52991-s1-e1","t":"Frieren","k":"ext_mal52991","ty":"tv","a":3000,"b":4000,"w":3600000,"c":true,"fu":"https://x/y","fr":"host — 403"}
             ]}
            """.trimIndent()
        )
        val composed = WatchStatsTables.compose(WatchStatsTables.decompose(blob))
        val tables = WatchStatsTables.decompose(composed)
        assertEquals(7_200_000L, tables.totals.totalMs)
        assertEquals(3, tables.totals.totalEpisodes)
        assertEquals(2, tables.days.size)
        assertEquals(2, tables.titles.size)
        assertEquals(3, tables.episodes.size)
        assertEquals(2, tables.sessions.size)
        // Session order and optional fields survive exactly.
        assertEquals("ext_mal16498-s1-e1", tables.sessions[0].mediaId)
        assertEquals("ext:Anime3rb", tables.sessions[0].source)
        assertEquals(900L, tables.sessions[0].ttffMs)
        assertEquals("", tables.sessions[1].posterPath)
        assertEquals("host — 403", tables.sessions[1].failedReason)
        val sessionsJson = composed.getJSONArray("sessions")
        assertFalse(sessionsJson.getJSONObject(1).has("s"))
        assertFalse(sessionsJson.getJSONObject(1).has("p"))
        assertTrue(sessionsJson.getJSONObject(0).has("src"))
    }

    @Test
    fun statsMigrateAndLoadBackFromRoom() = runBlocking {
        val prefs = freshPrefs("stats")
        val blob =
            """{"totalMs":3600000,"totalEpisodes":1,"episodes":{"ext_mal52991-s1-e1":"2026-12-21"},""" +
                """"days":{"2026-12-21":{"ms":3600000,"episodes":1}},""" +
                """"titles":{"ext_mal52991":{"title":"Frieren","type":"tv","ms":3600000,"episodes":1,"last":222}},""" +
                """"sessions":[{"id":"ext_mal52991-s1-e1","t":"Frieren","k":"ext_mal52991","ty":"tv","s":1,"e":1,"a":3000,"b":4000,"w":3600000,"c":true}]}"""
        prefs.edit().putString(PrefsKeys.WATCH_STATS, blob).commit()
        val db = freshDb()
        val store = WatchStatsStore(prefs, db.localDataDao, scope)
        // The blob parses in the background now, not on Main.
        awaitTrue("stats blob parsed") { store.loaded.value }
        assertEquals(3_600_000L, store.stats.value.totalWatchedMs)

        assertTrue(store.syncWithRoom())
        assertTrue(prefs.getBoolean(PrefsKeys.ROOM_MIGRATED_STATS, false))
        assertEquals(blob, prefs.getString(PrefsKeys.WATCH_STATS, null))
        assertEquals(3_600_000L, db.localDataDao.watchStatsTotals()!!.totalMs)
        assertEquals(1, db.localDataDao.allWatchStatsSessions().size)

        // Dual-read: mirror gone, flag set, Room restores the same numbers
        // and the cloud snapshot keeps its shape.
        prefs.edit().remove(PrefsKeys.WATCH_STATS).commit()
        val reopened = WatchStatsStore(prefs, db.localDataDao, scope)
        assertFalse(reopened.stats.value.hasAnything)
        assertTrue(reopened.syncWithRoom())
        assertEquals(3_600_000L, reopened.stats.value.totalWatchedMs)
        assertEquals(1, reopened.stats.value.totalEpisodes)
        val snapshot = JSONObject(reopened.snapshotJson())
        assertEquals(3_600_000L, snapshot.getLong("totalMs"))
        assertEquals(1, snapshot.getJSONArray("sessions").length())
        db.close()
    }

    @Test
    fun playbackPositionsUnifyLegacyKeysAndShelf() = runBlocking {
        resetPlaybackPositionStore()
        val playerPrefs =
            context.getSharedPreferences(PrefsKeys.FILE_PLAYER, Context.MODE_PRIVATE)
        val mainPrefs = AriaPrefs.get(context)
        playerPrefs.edit().clear().commit()
        mainPrefs.edit().remove(PrefsKeys.ROOM_MIGRATED_POSITIONS).commit()
        playerPrefs.edit()
            .putLong(PrefsKeys.playerPosition("ext_mal52991"), 45_000L)
            .putLong(PrefsKeys.playerDuration("ext_mal52991"), 3_600_000L)
            .putLong(PrefsKeys.playerPosition("ext_mal16498-s1-e2"), 600_000L)
            .commit()

        PlaybackPositionStore.init(context)
        val shelf = listOf(
            ContinueWatchingItem(
                id = "ext_abc123-s2-e1", parentId = "ext_abc123",
                title = "Shelf Only",
                mediaType = "tv", season = 2, episode = 1,
                positionMs = 120_000L, durationMs = 1_800_000L, updatedAt = 42L
            )
        )
        assertTrue(PlaybackPositionStore.migrateIfNeeded(shelf))
        assertTrue(mainPrefs.getBoolean(PrefsKeys.ROOM_MIGRATED_POSITIONS, false))
        // Legacy keys stay; the shelf-only position joined the same store.
        assertEquals(45_000L, playerPrefs.getLong(PrefsKeys.playerPosition("ext_mal52991"), 0L))
        assertEquals(45_000L, PlaybackPositionStore.position("ext_mal52991"))
        assertEquals(3_600_000L, PlaybackPositionStore.duration("ext_mal52991"))
        assertEquals(120_000L, PlaybackPositionStore.position("ext_abc123-s2-e1"))

        val dao = MovieDatabase.getDatabase(context).localDataDao
        val rows = dao.allPlaybackPositions().associateBy { it.mediaId }
        assertEquals(45_000L, rows["ext_mal52991"]!!.positionMs)
        assertEquals(600_000L, rows["ext_mal16498-s1-e2"]!!.positionMs)
        assertEquals(120_000L, rows["ext_abc123-s2-e1"]!!.positionMs)

        // One write path: cache, legacy mirror and Room all move together.
        PlaybackPositionStore.put("ext_mal52991", 50_000L, 3_600_000L)
        assertEquals(50_000L, PlaybackPositionStore.position("ext_mal52991"))
        assertEquals(50_000L, playerPrefs.getLong(PrefsKeys.playerPosition("ext_mal52991"), 0L))
        awaitTrue("position write reaches Room") {
            runBlocking {
                dao.allPlaybackPositions()
                    .firstOrNull { it.mediaId == "ext_mal52991" }?.positionMs == 50_000L
            }
        }

        // Clearing drops the position, keeps the duration, as removing the
        // old pos_ key did.
        PlaybackPositionStore.clearPosition("ext_mal52991")
        assertEquals(0L, PlaybackPositionStore.position("ext_mal52991"))
        assertEquals(3_600_000L, PlaybackPositionStore.duration("ext_mal52991"))
        assertFalse(playerPrefs.contains(PrefsKeys.playerPosition("ext_mal52991")))
    }

    @Test
    fun migrationRunsLeastRiskyFirstAndStatsLast() = runBlocking {
        resetPlaybackPositionStore()
        val prefs = freshPrefs("order")
        prefs.edit()
            .putString(PrefsKeys.RECENT_SEARCH_QUERIES, """["naruto"]""")
            .putString(PrefsKeys.WATCH_STATS, """{"totalMs":1000,"totalEpisodes":0}""")
            .commit()
        val mainPrefs = AriaPrefs.get(context)
        mainPrefs.edit().remove(PrefsKeys.ROOM_MIGRATED_POSITIONS).commit()
        PlaybackPositionStore.init(context)

        val db = freshDb()
        val done = LocalDataMigration.runAll(
            recentHistory = RecentHistoryStore(prefs, db.localDataDao, scope),
            likedShows = LikedShowsStore(prefs, db.localDataDao, scope),
            continueWatching = ContinueWatchingStore(prefs, db.localDataDao, scope),
            watchStats = WatchStatsStore(prefs, db.localDataDao, scope),
            watchlist = MovieRepository(db.movieDao)
        )
        assertEquals(
            listOf(
                "recent",
                "liked_shows",
                "continue_watching",
                "playback_positions",
                "watchlist_keys",
                "watch_stats"
            ),
            done
        )
        // Every legacy key is still exactly where it was.
        assertEquals("""["naruto"]""", prefs.getString(PrefsKeys.RECENT_SEARCH_QUERIES, null))
        assertEquals(
            """{"totalMs":1000,"totalEpisodes":0}""",
            prefs.getString(PrefsKeys.WATCH_STATS, null)
        )
        db.close()
    }

    /** The position store is a process singleton; tests start it clean. */
    private fun resetPlaybackPositionStore() {
        val clazz = PlaybackPositionStore::class.java
        for (field in listOf("playerPrefs", "appContext", "dao")) {
            clazz.getDeclaredField(field).apply {
                isAccessible = true
                set(PlaybackPositionStore, null)
            }
        }
        clazz.getDeclaredField("mutatedIds").apply {
            isAccessible = true
            (get(PlaybackPositionStore) as MutableSet<*>).clear()
        }
        @Suppress("UNCHECKED_CAST")
        val positions = clazz.getDeclaredField("_positions").apply { isAccessible = true }
            .get(PlaybackPositionStore)
                as kotlinx.coroutines.flow.MutableStateFlow<
                    Map<String, com.aria.stream.data.local.PlaybackPositionEntity>>
        positions.value = emptyMap()
    }

    @Test
    fun watchStatsQueuesProgressReportedBeforeInitialParse() {
        val prefs = freshPrefs("stats-queue")
        prefs.edit().putString(
            PrefsKeys.WATCH_STATS,
            """{"totalMs":1000,"totalEpisodes":1,"episodes":{},"days":{},""" +
                """"titles":{},"sessions":[]}"""
        ).commit()
        val store = WatchStatsStore(prefs, null, scope)
        // Reported before the background parse lands: it must apply
        // on top of the stored blob, not replace or be replaced.
        store.recordProgress(
            mediaId = "ext_mal52991-s1-e1", title = "Frieren",
            mediaType = "tv", parentKey = "ext_mal52991", posterPath = "",
            positionMs = 900L, durationMs = 1000L
        )
        awaitTrue("queued progress applied") {
            store.loaded.value && store.stats.value.totalEpisodes == 2
        }
        assertEquals(1000L, store.stats.value.totalWatchedMs)
    }
}
