package com.aria.stream.utils

import android.content.Context
import android.content.SharedPreferences

/**
 * Every SharedPreferences file name and key the app uses, in one place.
 *
 * The values are the exact strings earlier builds already wrote to disk, so
 * renaming a constant here is safe but changing a value would orphan the
 * data stored under the old name. Keys that embed an id are built by the
 * functions at the bottom, again producing the exact historical string.
 */
object PrefsKeys {

    // Preference files.
    const val FILE_MAIN = "aria_prefs"
    const val FILE_LEGACY_MAIN = "watchera_prefs"
    const val FILE_PLAYER = "player_prefs"
    const val FILE_QUALITY = "quality_prefs"
    const val FILE_SERIES_SEASON = "series_season_prefs"

    // Keys in FILE_MAIN.
    const val LEGACY_COPIED = "legacy_prefs_copied"
    const val DARK_MODE = "dark_mode"
    const val FLOATING_MENU_STYLE = "floating_menu_style"
    const val HAPTICS_ENABLED = "haptics_enabled"
    const val SHOW_DOWNLOAD_FAB = "show_dl_fab"
    const val FAB_X = "fab_x"
    const val FAB_Y = "fab_y"
    const val DEFAULT_WATCH_STATUS = "default_watch_status"
    const val HOME_SHOW_CONTINUE = "home_show_continue"
    const val HOME_SHOW_MY_LIST = "home_show_mylist"
    const val FIRST_RUN_HINTS_DONE = "first_run_hints_done"
    const val FIRST_RUN_HINT_HOME = "first_run_hint_home"
    const val FIRST_RUN_HINT_DOWNLOADS_ICON = "first_run_hint_downloads_icon"
    const val FIRST_RUN_HINT_EPISODE_LONG_PRESS = "first_run_hint_episode_long_press"
    const val FIRST_RUN_HINT_DOWNLOADED_SERIES_LONG_PRESS = "first_run_hint_downloaded_series_long_press"
    const val SEARCH_QUERY = "search_query"
    const val SEARCH_MODE = "search_mode"
    // Set once the user accepted the extension trust warning (external
    // code running with the app's permissions); never asked again.
    const val EXTENSIONS_TRUST_ACK = "extensions_trust_ack"
    // Per-provider episode order on extension detail pages: some
    // providers list newest first, and the viewer flips it once.
    const val EXTENSION_EPISODES_REVERSED_PREFIX = "ext_episodes_reversed_"
    // Saved MAL title -> extension entry match, one key per
    // (malId, provider); value is "manual|title|url" or "auto|title|url".
    const val MAL_MATCH_PREFIX = "mal_match_"
    // Cached MAL related_anime response per entry, for the watch
    // order; value is "<epochMillis>|<raw JSON>".
    const val MAL_RELATIONS_PREFIX = "mal_relations_"
    // Wide (one work per row) instead of the poster grid, shared by
    // search results and the extensions section so the choice is one.
    const val WIDE_LIST_MODE = "wide_list_mode"
    const val LIKED_SHOWS = "liked_shows_v1"
    const val RECENT_SEARCH_QUERIES = "recent_search_queries"
    // Search mode per recent query ({"query":"mal"}), beside the
    // queries array so the array itself keeps its old shape.
    const val RECENT_SEARCH_MODES = "recent_search_modes"
    const val RECENT_VIEWED_SHOWS = "recent_viewed_shows"
    const val CONTINUE_WATCHING = "continue_watching_v1"
    // Shelf deletions, so a removed/finished work does not come back
    // from the account copy on another device ({"tv:<parent>":ts}).
    const val CONTINUE_WATCHING_DELETED = "continue_watching_deleted_v1"
    const val WATCH_STATS = "watch_stats_v1"

    // Playback and download settings (1.4.3). Read and written only through
    // PlaybackSettings, so the defaults live in one place too.
    const val DEFAULT_PLAYBACK_SPEED = "default_playback_speed"
    const val WIFI_ONLY_DOWNLOADS = "wifi_only_downloads"
    const val AUTO_PLAY_NEXT_EPISODE = "auto_play_next_episode"
    const val AUTO_SKIP_INTRO = "auto_skip_intro"

    // Episode source settings. Read and written only through
    // SourceSettings, so the defaults live in one place too. The
    // provider values are provider names ("Anime3rb"), and the
    // fallback order is those names one per line, in try order.
    const val SOURCE_OPEN_MODE = "source_open_mode"
    const val SOURCE_DEFAULT_PROVIDER = "source_default_provider"
    const val SOURCE_AUTO_FALLBACK = "source_auto_fallback"
    const val SOURCE_FALLBACK_ORDER = "source_fallback_order"

    // One flag per store, set only after its JSON data was written
    // to Room and read back verified. While a flag is unset the
    // JSON key above is the source; once set, Room is, and the
    // JSON key becomes a dual-written mirror.
    const val ROOM_MIGRATED_RECENT = "room_migrated_recent_v1"
    const val ROOM_MIGRATED_LIKED = "room_migrated_liked_shows_v1"
    const val ROOM_MIGRATED_CONTINUE = "room_migrated_continue_watching_v1"
    const val ROOM_MIGRATED_POSITIONS = "room_migrated_playback_positions_v1"
    const val ROOM_MIGRATED_STATS = "room_migrated_watch_stats_v1"

    // Keys that embed an id, exactly as earlier builds formed them.
    fun likesMigrated(uid: String): String = "likes_migrated_$uid"
    fun season(seriesId: String): String = "season_$seriesId"
    fun quality(movieTitle: String): String = "q_${movieTitle.replace(" ", "_")}"
    fun playerPosition(itemId: String): String = "pos_$itemId"
    fun playerDuration(itemId: String): String = "dur_$itemId"
    fun defaultQuality(source: String): String = "default_quality_$source"
}

/**
 * The app's preferences file, under its own name now.
 *
 * A phone that ran the previous build keeps its settings: the old file is read
 * once and every value copied across, then a flag stops it from happening again.
 * The old file is left untouched so nothing is destroyed if the copy is cut
 * short.
 */
object AriaPrefs {

    const val NAME = PrefsKeys.FILE_MAIN

    fun get(context: Context): SharedPreferences {
        val prefs = context.getSharedPreferences(NAME, Context.MODE_PRIVATE)
        if (!prefs.getBoolean(PrefsKeys.LEGACY_COPIED, false)) {
            // The flag is set only when the copy actually landed:
            // marking a failed copy as done would orphan the old
            // file's settings forever, with no retry on later runs.
            if (copyLegacy(context, prefs)) {
                prefs.edit().putBoolean(PrefsKeys.LEGACY_COPIED, true).apply()
            }
        }
        // Retired choice: floating menus always match the back
        // button, so an old saved value must never resurrect it.
        if (prefs.contains(PrefsKeys.FLOATING_MENU_STYLE)) {
            prefs.edit()
                .remove(PrefsKeys.FLOATING_MENU_STYLE)
                .apply()
        }
        return prefs
    }

    /** True when there was nothing to copy or the copy committed. */
    private fun copyLegacy(context: Context, prefs: SharedPreferences): Boolean {
        return try {
            val legacy = context.getSharedPreferences(PrefsKeys.FILE_LEGACY_MAIN, Context.MODE_PRIVATE)
            val values = legacy.all
            if (values.isEmpty()) return true
            prefs.edit().apply {
                values.forEach { (key, value) ->
                    when (value) {
                        is String -> putString(key, value)
                        is Int -> putInt(key, value)
                        is Long -> putLong(key, value)
                        is Float -> putFloat(key, value)
                        is Boolean -> putBoolean(key, value)
                        is Set<*> -> putStringSet(key, value.filterIsInstance<String>().toSet())
                    }
                }
            }.commit()
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException &&
                e !is kotlinx.coroutines.TimeoutCancellationException) throw e
            CrashReporter.nonFatal(context, e, "legacy preferences copy")
            false
        }
    }
}
