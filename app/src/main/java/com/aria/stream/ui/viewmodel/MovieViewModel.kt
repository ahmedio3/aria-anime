package com.aria.stream.ui.viewmodel

import android.Manifest
import android.app.Application
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.aria.stream.data.local.ContinueWatchingItem
import com.aria.stream.data.local.DownloadEntity
import com.aria.stream.data.local.EpisodeWatchStatusEntity
import com.aria.stream.data.local.LocalDataMigration
import com.aria.stream.data.local.MovieDatabase
import com.aria.stream.data.local.PlaybackPositionStore
import com.aria.stream.data.local.RecentViewedItem
import com.aria.stream.data.local.WatchlistEntity
import com.aria.stream.data.local.WatchStats
import com.aria.stream.data.local.WatchStatsStore
import com.aria.stream.data.remote.SkipSegments
import com.aria.stream.data.remote.SkipTimes
import com.aria.stream.data.repository.MovieRepository
import com.aria.stream.data.social.LikedShowDoc
import com.aria.stream.data.social.SocialRepository
import com.aria.stream.extensions.ExtensionSearchItem
import com.aria.stream.mal.MalAnime
import com.aria.stream.mal.MalClient
import com.aria.stream.utils.MediaIds
import com.aria.stream.utils.PrefsKeys
import com.google.firebase.auth.FirebaseAuth
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

sealed interface RequestState<out T> {
    object Idle : RequestState<Nothing>
    object Loading : RequestState<Nothing>
    data class Success<out T>(val data: T) : RequestState<T>
    data class Error(val message: String) : RequestState<Nothing>
}

/**
 * The one view model behind the anime-only app: the MAL home rails
 * and search, the installed extensions' search, and everything kept
 * on the device or the account — My List, continue watching, likes,
 * history, watch statistics and downloads.
 */
class MovieViewModel(
    application: Application
) : AndroidViewModel(application) {

    private val repository: MovieRepository

    // Settings Configuration
    private val sharedPrefs = com.aria.stream.utils.AriaPrefs.get(application)

    /** Room access for the phase D stores, captured where application is in scope. */
    private val localDataDao = MovieDatabase.getDatabase(application).localDataDao

    // Default watch status (used by tap on a detail page)
    private val _defaultWatchStatus = MutableStateFlow(sharedPrefs.getString(PrefsKeys.DEFAULT_WATCH_STATUS, "PLAN_TO_WATCH") ?: "PLAN_TO_WATCH")
    val defaultWatchStatus: StateFlow<String> = _defaultWatchStatus.asStateFlow()

    fun setDefaultWatchStatus(status: String) {
        sharedPrefs.edit().putString(PrefsKeys.DEFAULT_WATCH_STATUS, status).apply()
        _defaultWatchStatus.value = status
    }

    // Which shelves the home screen shows
    private val _showContinueWatching = MutableStateFlow(sharedPrefs.getBoolean(PrefsKeys.HOME_SHOW_CONTINUE, true))
    val showContinueWatching: StateFlow<Boolean> = _showContinueWatching.asStateFlow()

    fun setShowContinueWatching(enabled: Boolean) {
        sharedPrefs.edit().putBoolean(PrefsKeys.HOME_SHOW_CONTINUE, enabled).apply()
        _showContinueWatching.value = enabled
    }

    private val _showMyList = MutableStateFlow(sharedPrefs.getBoolean(PrefsKeys.HOME_SHOW_MY_LIST, true))
    val showMyList: StateFlow<Boolean> = _showMyList.asStateFlow()

    fun setShowMyList(enabled: Boolean) {
        sharedPrefs.edit().putBoolean(PrefsKeys.HOME_SHOW_MY_LIST, enabled).apply()
        _showMyList.value = enabled
    }

    // Dark mode toggle
    private val _isDarkMode = MutableStateFlow(sharedPrefs.getBoolean(PrefsKeys.DARK_MODE, false))
    val isDarkMode: StateFlow<Boolean> = _isDarkMode.asStateFlow()

    fun setDarkMode(enabled: Boolean) {
        sharedPrefs.edit().putBoolean(PrefsKeys.DARK_MODE, enabled).apply()
        _isDarkMode.value = enabled
    }

    // Catalogue titles, descriptions and posters are always English; the
    // app interface itself remains formal Arabic.
    private val currentLang: String = "en"

    // Reactively observe local database Watchlist and Downloads
    val watchlist: StateFlow<List<WatchlistEntity>>
    /**
     * False until Room's first watchlist emission lands. The flow
     * starts as an empty list, so without this the home screen
     * flashes its empty/offline state at every cold start for
     * viewers whose list simply has not loaded yet.
     */
    private val _watchlistSettled = MutableStateFlow(false)
    val watchlistSettled: StateFlow<Boolean> = _watchlistSettled.asStateFlow()
    val downloads: StateFlow<List<DownloadEntity>>

    // Episode watch tracking — MUST cache to prevent infinite recomposition loop
    private val episodeStatusMap = mutableMapOf<String, StateFlow<List<EpisodeWatchStatusEntity>>>()
    fun getEpisodeWatchStatusForSeason(workId: String, season: Int): StateFlow<List<EpisodeWatchStatusEntity>> {
        val key = "$workId-$season"
        return episodeStatusMap.getOrPut(key) {
            repository.getEpisodeWatchStatusForSeason(workId, season)
                .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
        }
    }

    val watchedCountMap = mutableMapOf<String, StateFlow<Int>>()
    fun getWatchedCountForTvShow(workId: String): StateFlow<Int> {
        return watchedCountMap.getOrPut(workId) {
            repository.getWatchedCountForTvShow(workId)
                .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)
        }
    }

    // ---------------------------------------------------------------- MAL home

    /**
     * The three MAL rankings of the home screen, one state per
     * ranking: currently airing (its head is the featured carousel),
     * top rated and most popular.
     * A ranking still in [MalClient]'s cache seeds the state, so
     * returning Home draws at once instead of flashing skeletons.
     */
    private val _malFeatured = MutableStateFlow<RequestState<List<MalAnime>>>(
        MalClient.cachedRanking("airing")
            ?.let { RequestState.Success(it) } ?: RequestState.Idle
    )
    val malFeatured: StateFlow<RequestState<List<MalAnime>>> =
        _malFeatured.asStateFlow()

    private val _malTopRated = MutableStateFlow<RequestState<List<MalAnime>>>(
        MalClient.cachedRanking("all")
            ?.let { RequestState.Success(it) } ?: RequestState.Idle
    )
    val malTopRated: StateFlow<RequestState<List<MalAnime>>> =
        _malTopRated.asStateFlow()

    private val _malPopular = MutableStateFlow<RequestState<List<MalAnime>>>(
        MalClient.cachedRanking("bypopularity")
            ?.let { RequestState.Success(it) } ?: RequestState.Idle
    )
    val malPopular: StateFlow<RequestState<List<MalAnime>>> =
        _malPopular.asStateFlow()

    /** True while a home fetch is in flight. Tapped retries used to stack a
     *  new set of requests on top of the running ones, which on a slow link
     *  made the wait longer instead of shorter. Touched from the main
     *  thread only. */
    private var malHomeFetchRunning = false

    /**
     * (Re)loads the MAL home rails. Rails already on screen stay
     * while a refresh runs; only a rail with nothing to show falls
     * back to its skeleton, and a failed refresh never replaces a
     * loaded rail with an error. [MalClient] itself answers from
     * its ten-minute cache while a ranking is still fresh, so a
     * retry tap right after a load costs no request.
     */
    fun fetchMalHome() {
        if (malHomeFetchRunning) return
        malHomeFetchRunning = true
        viewModelScope.launch {
            try {
                // Join all three children: the guard must not reset
                // the moment they are launched, or every retry tap
                // starts another fetch over the running one.
                kotlinx.coroutines.coroutineScope {
                    launch { loadMalRail("airing", _malFeatured) }
                    launch { loadMalRail("all", _malTopRated) }
                    launch { loadMalRail("bypopularity", _malPopular) }
                }
            } finally {
                malHomeFetchRunning = false
            }
        }
    }

    private suspend fun loadMalRail(
        type: String,
        state: MutableStateFlow<RequestState<List<MalAnime>>>
    ) {
        if (state.value !is RequestState.Success) {
            state.value = RequestState.Loading
        }
        MalClient.ranking(type, limit = 20)
            .onSuccess { state.value = RequestState.Success(it) }
            .onFailure { error ->
                if (error is kotlinx.coroutines.CancellationException &&
                    error !is kotlinx.coroutines.TimeoutCancellationException
                ) throw error
                if (state.value !is RequestState.Success) {
                    state.value =
                        RequestState.Error(MalClient.errorMessage(error))
                }
            }
    }

    // ---------------------------------------------------------------- search

    // Search state and logic (owned by SearchController, created
    // lazily; init starts its debounced instant search). A saved
    // mode from before the anime-only cut resolves to MAL inside
    // the controller, so the stored value passes through as-is.
    private val search: SearchController by lazy {
        SearchController(
            scope = viewModelScope,
            onRecentSearch = { query, mode -> addRecentSearch(query, mode) },
            initialQuery = sharedPrefs.getString(PrefsKeys.SEARCH_QUERY, "") ?: "",
            initialMode = sharedPrefs.getString(PrefsKeys.SEARCH_MODE, null) ?: "mal",
            extensionSearch = { providerName, query, page ->
                com.aria.stream.extensions.ExtensionHost
                    .manager(getApplication<Application>())
                    .search(providerName, query, page)
                    .map { it.items }
            }
        )
    }

    val searchQuery: StateFlow<String>
        get() = search.searchQuery

    /** "mal" | "ext:<provider>" — the search entry picker. */
    val searchMode: StateFlow<String>
        get() = search.searchMode

    val isMalSearchMode: Boolean
        get() = search.isMalSearchMode

    val extensionSearchResults:
        StateFlow<RequestState<List<ExtensionSearchItem>>>
        get() = search.extensionSearchResults

    val malSearchResults:
        StateFlow<RequestState<List<MalAnime>>>
        get() = search.malSearchResults

    val searchHasNext: StateFlow<Boolean>
        get() = search.searchHasNext

    val searchLoadingMore: StateFlow<Boolean>
        get() = search.searchLoadingMore

    val searchLoadMoreError: StateFlow<String?>
        get() = search.searchLoadMoreError

    fun loadMoreSearchResults() = search.loadMoreSearchResults()

    val isSearchActive: StateFlow<Boolean>
        get() = search.isSearchActive

    fun openSearch() = search.openSearch()

    fun closeSearch() = search.closeSearch()

    fun updateSearchMode(mode: String) = search.updateSearchMode(mode)

    fun setSearchQueryOnly(query: String) = search.setSearchQueryOnly(query)

    fun onSearchQueryChange(query: String) = search.setSearchQueryOnly(query)

    fun triggerSearch() = search.triggerSearch()

    fun performSearch(
        query: String,
        saveToHistory: Boolean = false
    ) = search.performSearch(query, saveToHistory)

    // ------------------------------------------------------------- downloads

    private val _downloadErrorDetails = MutableStateFlow<String?>(null)
    val downloadErrorDetails: StateFlow<String?> = _downloadErrorDetails.asStateFlow()

    private val _showDownloadErrorDialog = MutableStateFlow(false)
    val showDownloadErrorDialog: StateFlow<Boolean> = _showDownloadErrorDialog.asStateFlow()

    data class BackgroundQueueItem(
        val downloadId: String,
        val mediaId: String,
        val videoUrl: String,
        val headers: Map<String, String>?,
        val quality: String
    )

    private val _backgroundScrapeQueue = MutableStateFlow<BackgroundQueueItem?>(null)
    val backgroundScrapeQueue: StateFlow<BackgroundQueueItem?> = _backgroundScrapeQueue.asStateFlow()

    fun completeBackgroundScrape(queueItem: BackgroundQueueItem, customUrl: String) {
        viewModelScope.launch {
            _backgroundScrapeQueue.value = null
            downloadController.triggerNetworkDownload(queueItem.downloadId, queueItem.quality, customUrl, queueItem.headers)
        }
    }

    fun failedBackgroundScrape(queueItem: BackgroundQueueItem, reason: String) {
        viewModelScope.launch {
            _backgroundScrapeQueue.value = null
            val dbg = """
                [تفاصيل تشخيص فشل التنزيل المسبق للرابط للبث المباشر - من الخارج]
                * رقم التنزيل (ID): ${queueItem.downloadId}
                * السبب: $reason
                * الرجاء التأكد من الاتصال أو المحاولة باختيار مصدر آخر.
            """.trimIndent()
            _downloadErrorDetails.value = dbg
            _showDownloadErrorDialog.value = true
        }
    }

    fun dismissDownloadErrorDialog() {
        _showDownloadErrorDialog.value = false
    }

    // ------------------------------------------------- filler and skip times

    /** Filler classification per absolute episode, asked for once per show. */
    // Keyed by id and title: the downloads page can ask before it knows the show's
    // real name, and that answer must not stand in for the proper one.
    private val fillerCache = com.aria.stream.utils.BoundedCache<String, Map<Int, String>>(32)
    /** The dao, captured where the constructor's application is in scope. */
    private val appDao by lazy { MovieDatabase.getDatabase(application).movieDao }

    private val animeFiller by lazy {
        com.aria.stream.data.remote.AnimeFillerSource(
            application,
            MovieDatabase.getDatabase(application).movieDao
        )
    }

    /**
     * Skip segments for one episode, from AniSkip: its timings are
     * submitted per MAL entry and absolute episode, so [season]
     * does not take part in the lookup. A work without a MAL id
     * has no timings to ask for.
     */
    suspend fun skipSegmentsFor(
        isTv: Boolean,
        @Suppress("UNUSED_PARAMETER") season: Int,
        episode: Int,
        durationMs: Long,
        malId: Int = 0
    ): SkipTimes? = try {
        // AniSkip timings are per episode of a series; a MAL film is
        // not episode 1 and must never be asked as one.
        if (isTv && malId > 0 && episode > 0) {
            SkipSegments.loadAniSkip(
                malId = malId,
                episode = episode,
                durationMs = durationMs,
                dao = appDao
            )
        } else {
            null
        }
    } catch (caught: Exception) {
        if (caught is kotlinx.coroutines.CancellationException &&
            caught !is kotlinx.coroutines.TimeoutCancellationException) throw caught
        null
    }

    suspend fun fillerFor(workId: Int, title: String): Map<Int, String> {
        val key = "$workId|${title.trim().lowercase()}"
        fillerCache[key]?.let { return it }
        val map = try {
            animeFiller.fillerMap(workId, title)
        } catch (caught: Exception) {
            if (caught is kotlinx.coroutines.CancellationException &&
                caught !is kotlinx.coroutines.TimeoutCancellationException) throw caught
            emptyMap()
        }
        fillerCache[key] = map
        return map
    }

    init {
        val database = MovieDatabase.getDatabase(application)
        repository = MovieRepository(database.movieDao)

        watchlist = repository.watchlist
            .onEach { _watchlistSettled.value = true }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

        downloads = repository.downloads
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

        // Fetch the MAL home rails on startup.
        fetchMalHome()

        search.startDebouncedSearch()
    }

    // Recent search queries and recently viewed shows (stored in RecentHistoryStore)
    private val recentHistory = RecentHistoryStore(sharedPrefs, localDataDao, viewModelScope)

    val recentSearches: StateFlow<List<RecentSearch>> = recentHistory.recentSearches

    fun addRecentSearch(query: String, mode: String = "") =
        recentHistory.addRecentSearch(query, mode)

    fun removeRecentSearch(query: String) = recentHistory.removeRecentSearch(query)

    fun clearRecentSearches() = recentHistory.clearRecentSearches()

    val recentViewedShows: StateFlow<List<RecentViewedItem>> = recentHistory.recentViewedShows

    fun recordRecentView(item: RecentViewedItem) = recentHistory.recordRecentView(item)

    fun clearRecentViewedShows() = recentHistory.clearRecentViewedShows()

    // Continue watching (stored in ContinueWatchingStore)
    private val continueWatchingStore = ContinueWatchingStore(sharedPrefs, localDataDao, viewModelScope)

    private val likedShowsStore = LikedShowsStore(sharedPrefs, localDataDao, viewModelScope)
    val likedShows: StateFlow<List<LikedShow>> = likedShowsStore.liked

    // Runs after the stores above are built, so it can read the local cache.
    init {
        startLikesSync()
        startContinueWatchingSync()
        // The search word and its mode are kept on disk, so the system killing
        // the process does not put an empty box back. Typing waits 400 ms before
        // it becomes a write.
        viewModelScope.launch {
            search.searchQuery.debounce(400).collect { query ->
                sharedPrefs.edit().putString(PrefsKeys.SEARCH_QUERY, query).apply()
            }
        }
        viewModelScope.launch {
            search.searchMode.collect { mode ->
                sharedPrefs.edit().putString(PrefsKeys.SEARCH_MODE, mode).apply()
            }
        }
    }

    fun recordLike(mediaKey: String, workId: String, mediaType: String, title: String, posterPath: String?) {
        likedShowsStore.put(
            LikedShow(
                mediaKey = mediaKey,
                workId = workId,
                mediaType = mediaType,
                title = title,
                posterPath = posterPath.orEmpty(),
                likedAt = System.currentTimeMillis()
            )
        )
    }

    fun forgetLike(mediaKey: String) = likedShowsStore.remove(mediaKey)

    /**
     * Keeps "أعجبني" in step with the account's cloud mirror: the local list is
     * only a cache, the mirror under users/{uid}/likedShows is the truth. The
     * pre-mirror likes of this device are pushed up once, and the local copy is
     * only replaced after the upload succeeds.
     */
    private fun startLikesSync() {
        viewModelScope.launch {
            authUidFlow().collectLatest { uid ->
                if (uid == null) return@collectLatest
                try {
                    if (!likedShowsStore.hasMigrated(uid)) {
                        val local = likedShowsStore.all()
                        if (local.isNotEmpty()) {
                            SocialRepository.migrateLikes(
                                accountUid = uid,
                                rows = local.map {
                                    LikedShowDoc(
                                        mediaKey = it.mediaKey,
                                        workId = it.workId,
                                        mediaType = it.mediaType,
                                        title = it.title,
                                        posterPath = it.posterPath,
                                        likedAt = it.likedAt
                                    )
                                }
                            )
                        }
                        likedShowsStore.markMigrated(uid)
                    }
                } catch (caught: Exception) {
                    if (caught is kotlinx.coroutines.CancellationException &&
                        caught !is kotlinx.coroutines.TimeoutCancellationException) throw caught
                    // Offline: keep the local copy and try again next launch.
                }
                try {
                    SocialRepository.observeLikedShows(uid).collect { rows ->
                        likedShowsStore.replaceAll(
                            rows.map {
                                LikedShow(
                                    mediaKey = it.mediaKey,
                                    workId = it.workId,
                                    mediaType = it.mediaType,
                                    title = it.title,
                                    posterPath = it.posterPath,
                                    likedAt = it.likedAt
                                )
                            }
                        )
                    }
                } catch (caught: Exception) {
                    if (caught is kotlinx.coroutines.CancellationException &&
                        caught !is kotlinx.coroutines.TimeoutCancellationException) throw caught
                    // The listener ends when the account signs out; the cache stays.
                }
            }
        }
    }

    /**
     * Keeps the continue-watching shelf on the account: on sign-in the
     * account copy merges with this device's (union, newest wins,
     * deletions stay deleted) and the merged shelf is pushed back; after
     * that, local changes push debounced and account changes merge in
     * live. Signed out, the shelf is local exactly as before.
     */
    private fun startContinueWatchingSync() {
        viewModelScope.launch {
            authUidFlow().collectLatest { uid ->
                if (uid == null) return@collectLatest
                var lastPushed: String? = null
                // No push of any kind until the account copy is known:
                // a failed fetch or an unparsable document used to be
                // treated as "no account shelf", and this device's
                // shelf was pushed over the other device's entries
                // and tombstones. The live listener below can still
                // settle it if the fetch failed.
                var syncReady = false
                try {
                    val pull = SocialRepository.pullContinueWatching()
                    val remote = pull.getOrNull()
                    val merged = remote?.let { continueWatchingStore.mergeCloud(it) }
                    when (initialSyncAction(pull.isFailure, remote, merged)) {
                        InitialSyncAction.PUSH_LOCAL -> {
                            syncReady = true
                            val snapshot = continueWatchingStore.cloudSnapshotJson()
                            if (SocialRepository.pushContinueWatching(snapshot)) {
                                lastPushed = snapshot
                            }
                        }
                        InitialSyncAction.PUSH_MERGED -> {
                            syncReady = true
                            if (SocialRepository.pushContinueWatching(merged!!)) {
                                lastPushed = merged
                            }
                        }
                        InitialSyncAction.HOLD -> Unit
                    }
                } catch (caught: Exception) {
                    if (caught is kotlinx.coroutines.CancellationException &&
                        caught !is kotlinx.coroutines.TimeoutCancellationException) throw caught
                    // Offline: the local shelf stands, next launch retries.
                }
                launch {
                    try {
                        SocialRepository.observeContinueWatching(uid).collect { json ->
                            if (json == null || json == lastPushed) return@collect
                            val merged = continueWatchingStore.mergeCloud(json)
                                ?: return@collect
                            syncReady = true
                            if (merged != json &&
                                SocialRepository.pushContinueWatching(merged)
                            ) {
                                lastPushed = merged
                            }
                        }
                    } catch (caught: Exception) {
                        if (caught is kotlinx.coroutines.CancellationException &&
                            caught !is kotlinx.coroutines.TimeoutCancellationException) throw caught
                    }
                }
                // Local changes (progress, removal, a finished film) push
                // after a short quiet window, so playback is not a write
                // every few seconds but a deletion lands promptly.
                continueWatchingStore.continueWatching.collectLatest {
                    delay(3_000L)
                    // Held until the account copy is known (above):
                    // the merged shelf replaces this value when it
                    // lands, and that change pushes then.
                    if (!syncReady) return@collectLatest
                    val snapshot = continueWatchingStore.cloudSnapshotJson()
                    if (snapshot != lastPushed &&
                        SocialRepository.pushContinueWatching(snapshot)
                    ) {
                        lastPushed = snapshot
                    }
                }
            }
        }
    }

    private fun authUidFlow(): Flow<String?> = callbackFlow {
        val auth = FirebaseAuth.getInstance()
        trySend(auth.currentUser?.uid)
        val listener = FirebaseAuth.AuthStateListener { trySend(it.currentUser?.uid) }
        auth.addAuthStateListener(listener)
        awaitClose { auth.removeAuthStateListener(listener) }
    }
    val continueWatching: StateFlow<List<ContinueWatchingItem>> = continueWatchingStore.continueWatching

    // ------------------------------------------------------------- watch stats

    private val watchStatsStore = WatchStatsStore(sharedPrefs, localDataDao, viewModelScope)
    val watchStats: StateFlow<WatchStats> = watchStatsStore.stats
    private var statsSyncJob: Job? = null
    private var statsRestoreAttempted = false

    /** The stats page reads this; it never waits on the network. */
    fun refreshWatchStats() = watchStatsStore.refresh()

    /**
     * Deletes works from the statistics for good: their title rows and
     * every watch-log session go locally, and the pruned blob is pushed
     * to the account at once so the cloud copy loses them too.
     */
    fun deleteWatchStatsTitles(mediaKeys: Set<String>) {
        if (mediaKeys.isEmpty()) return
        viewModelScope.launch {
            watchStatsStore.awaitLoaded()
            watchStatsStore.deleteTitles(mediaKeys)
            // Serializing the blob is background work, not Main's.
            val snapshot = withContext(Dispatchers.Default) {
                watchStatsStore.snapshotJson()
            }
            SocialRepository.pushWatchStats(snapshot)
        }
    }

    /**
     * Fills the store from the account once per launch, and only when this device
     * has nothing of its own, so a reinstall gets its history back without ever
     * overwriting fresher local numbers.
     */
    fun ensureWatchStatsRestored() {
        if (statsRestoreAttempted) return
        statsRestoreAttempted = true
        viewModelScope.launch {
            // The stored blob parses in the background now; asking
            // hasAnything before it lands would mistake a full
            // history for an empty device and restore over it.
            watchStatsStore.awaitLoaded()
            if (watchStatsStore.stats.value.hasAnything) return@launch
            val remote = SocialRepository.pullWatchStats() ?: return@launch
            watchStatsStore.restoreFrom(remote)
        }
    }

    /**
     * Pushes the blob to the account at most once every 20 seconds while the
     * player keeps reporting, so a long episode is one write, not hundreds.
     */
    private fun scheduleStatsSync() {
        if (statsSyncJob?.isActive == true) return
        statsSyncJob = viewModelScope.launch {
            delay(20_000L)
            val snapshot = withContext(Dispatchers.Default) {
                watchStatsStore.snapshotJson()
            }
            SocialRepository.pushWatchStats(snapshot)
        }
    }

    // Phase D: migrate the JSON stores to Room, least risky first and the
    // watch statistics last (cloud mirror). Each store dual-reads behind
    // its flag and dual-writes its JSON mirror this release, so this runs
    // quietly in the background and a failure only retries next launch.
    init {
        viewModelScope.launch(Dispatchers.IO) {
            LocalDataMigration.runAll(
                recentHistory = recentHistory,
                likedShows = likedShowsStore,
                continueWatching = continueWatchingStore,
                watchStats = watchStatsStore,
                watchlist = repository
            )
        }
    }

    /** How this playback started, for the watch log's session entry. */
    fun notePlayback(source: String, quality: String, ttffMs: Long) =
        watchStatsStore.notePlayback(source, quality, ttffMs)

    /** The stream that failed, for the watch log's session entry. */
    fun notePlaybackFailure(url: String, host: String, reason: String) =
        watchStatsStore.notePlaybackFailure(url, host, reason)

    /**
     * Poster/title of the page the user pressed play from, keyed by
     * parent id: the shelf entry is built from these when the work
     * has no entry yet.
     */
    private data class PlaybackSource(
        val title: String,
        val posterPath: String
    )

    private val playbackSources = mutableMapOf<String, PlaybackSource>()

    /** Registers the artwork of a details page before playback starts. */
    fun rememberPlaybackSource(
        parentId: String,
        title: String,
        posterPath: String
    ) {
        if (parentId.isBlank() || title.isBlank()) return
        playbackSources[parentId] = PlaybackSource(title, posterPath)
        if (playbackSources.size > 60) {
            playbackSources.remove(playbackSources.keys.first())
        }
    }

    /** Removes one show from the continue-watching shelf (long-press menu). */
    fun removeFromContinueWatching(mediaId: String) {
        continueWatchingStore.remove(mediaId)
    }

    /**
     * Called periodically by the player. Keeps one entry per series (latest episode)
     * and one per movie, and drops entries that are effectively finished.
     */
    fun updatePlaybackProgress(
        rawMediaId: String,
        playbackTitle: String,
        positionMs: Long,
        durationMs: Long
    ) {
        // Continue watching and positions use the source-less
        // identity; only the download row keeps its "-ext" suffix.
        val mediaId = MediaIds.canonicalMediaId(rawMediaId)
        // Opening an episode records it at once, even before five
        // seconds play or the stream reports a duration: the old
        // guards here are why a just-opened episode often never
        // reached the shelf at all.
        if (mediaId.isBlank() || positionMs < 0L) return

        val tvInfo = MediaIds.parseTvMediaId(mediaId)
        val isTv = tvInfo != null
        val parentId = tvInfo?.parentId ?: mediaId
        val season = tvInfo?.season ?: 0
        val episode = tvInfo?.episode ?: 0

        val current = continueWatchingStore.continueWatching.value
        val existing = current.firstOrNull { it.id == mediaId }
        // Opening an episode reports duration 0 before the stream
        // loads; that must not erase the duration the shelf already
        // knows, or its progress bar vanishes until a later play
        // succeeds. PlaybackPositionStore.put already guards this.
        val effectiveDurationMs = if (durationMs > 0L) {
            durationMs
        } else {
            existing?.durationMs?.takeIf { it > 0L }
                ?: PlaybackPositionStore.duration(mediaId)
        }
        val progress = if (effectiveDurationMs > 0L) {
            positionMs.toFloat() / effectiveDurationMs.toFloat()
        } else {
            0f
        }
        val seriesEntry = if (isTv) {
            current.firstOrNull { it.mediaType == "tv" && it.parentId == parentId }
        } else {
            existing
        }
        val download = downloads.value.firstOrNull {
            it.status == "completed" &&
                (it.id == mediaId || it.id == "$mediaId-ext" || it.id == "$mediaId-afy") &&
                completedDownloadFileExists(it)
        }

        // Statistics are recorded before the shelf cleanup below, because a
        // finished episode is still a watched one. Time is added as it plays, so
        // a session that crosses 06:00 lands on both days by itself.
        watchStatsStore.recordProgress(
            mediaId = mediaId,
            title = seriesEntry?.title?.takeIf { it.isNotBlank() }
                ?: playbackSources[parentId]?.title?.takeIf { it.isNotBlank() }
                ?: playbackTitle,
            mediaType = if (isTv) "tv" else "movie",
            parentKey = parentId,
            posterPath = seriesEntry?.posterPath?.takeIf { it.isNotBlank() }
                ?: playbackSources[parentId]?.posterPath.orEmpty(),
            positionMs = positionMs,
            durationMs = durationMs,
            season = season,
            episode = episode
        )
        scheduleStatsSync()

        // The one pos/dur source of truth: the shelf, the player resume and
        // the download rows all read the position written here.
        PlaybackPositionStore.put(mediaId, positionMs, durationMs)

        // Finished or almost finished. A film leaves the shelf; a
        // series stays, pointing at the next episode unstarted —
        // deleting the whole series here, then refusing to record
        // the next episode until it had played five seconds with
        // a known duration, is what made works vanish.
        val finished = durationMs > 0L && progress >= 0.80f
        if (finished) {
            val rest = current.filterNot {
                if (isTv) it.mediaType == "tv" && it.parentId == parentId
                else it.id == mediaId
            }
            val base = seriesEntry ?: ContinueWatchingItem(
                id = mediaId,
                parentId = parentId,
                title = playbackSources[parentId]?.title
                    ?.takeIf { it.isNotBlank() }
                    ?: playbackTitle.substringBefore(" - ").trim()
                        .ifBlank { playbackTitle.trim() },
                episodeTitle = "",
                posterPath = playbackSources[parentId]?.posterPath
                    .orEmpty(),
                imagePath = "",
                mediaType = if (isTv) "tv" else "movie",
                season = season,
                episode = episode,
                positionMs = positionMs,
                durationMs = durationMs,
                updatedAt = System.currentTimeMillis(),
                localFilePath = ""
            )
            val updated = if (isTv) {
                listOf(
                    nextEpisodeEntry(
                        base.copy(
                            id = mediaId,
                            season = season,
                            episode = episode
                        ),
                        System.currentTimeMillis()
                    )
                ) + rest
            } else {
                rest
            }
            continueWatchingStore.replace(
                shapeContinueWatching(updated),
                tombstoneKeys = if (isTv) emptySet()
                else setOf("movie:$mediaId")
            )
            return
        }

        // The detail page that started playback registered the work's
        // title and poster; an existing shelf entry for the series
        // already carries them. There is no catalogue lookup behind
        // this any more.
        val source = playbackSources[parentId]
        val resolvedTitle = seriesEntry?.title?.takeIf { it.isNotBlank() }
            ?: source?.title?.takeIf { it.isNotBlank() }
            ?: if (isTv) {
                playbackTitle.substringBefore(" - ").trim()
                    .ifBlank { playbackTitle.trim() }
            } else {
                playbackTitle.trim()
            }.ifBlank { parentId }
        val poster = seriesEntry?.posterPath?.takeIf { it.isNotBlank() }
            ?: source?.posterPath?.takeIf { it.isNotBlank() }
            ?: download?.posterPath?.takeIf { it.isNotBlank() }
            ?: recentHistory.recentViewedShows.value
                .firstOrNull { it.id == parentId }?.posterPath
            ?: ""
        // Never carry an episode still or resume file from a different episode.
        val episodeTitle = if (existing?.id == mediaId) existing.episodeTitle else ""
        val image = (if (existing?.id == mediaId) existing.imagePath else "")
            .ifBlank {
                if (isTv && !download?.stillPath.isNullOrBlank()) {
                    download?.stillPath.orEmpty()
                } else {
                    download?.posterPath ?: poster
                }
            }

        val item = ContinueWatchingItem(
            id = mediaId,
            parentId = parentId,
            title = resolvedTitle,
            episodeTitle = if (isTv) episodeTitle else "",
            posterPath = poster,
            imagePath = image,
            mediaType = if (isTv) "tv" else "movie",
            season = season,
            episode = episode,
            positionMs = positionMs,
            durationMs = effectiveDurationMs,
            updatedAt = System.currentTimeMillis(),
            // An existing entry for this same episode may keep its
            // file only while that file is still on disk.
            localFilePath = download?.localFilePath
                ?: existing?.localFilePath?.takeIf {
                    it.isNotBlank() && File(it).exists()
                } ?: ""
        )

        val updated = buildList {
            add(item)
            addAll(
                current.filterNot {
                    if (isTv) it.mediaType == "tv" && it.parentId == parentId
                    else it.id == mediaId
                }
            )
        }

        continueWatchingStore.replace(shapeContinueWatching(updated))
    }

    fun logActivity(action: String, title: String) {
        android.util.Log.d("MovieViewModel", "Activity: $action - $title")
    }

    // -------------------------------------------------------------- watchlist

    // Watchlist + episode watched status (logic lives in WatchlistController)
    private val watchlistController: WatchlistController by lazy {
        WatchlistController(repository, viewModelScope, { _defaultWatchStatus.value }, { currentLang })
    }

    fun toggleWatchlist(id: String, title: String, posterPath: String, mediaType: String, rating: Double) {
        rememberWorkRef(id, title, posterPath, mediaType)
        watchlistController.toggleWatchlist(id, title, posterPath, mediaType, rating)
    }

    /**
     * Keeps a work's description when it is saved to the list, so the
     * list can reopen it later whatever its origin. The merge in the
     * store preserves provider/detail url written by its detail page.
     */
    private fun rememberWorkRef(id: String, title: String, posterPath: String, mediaType: String) {
        if (id.isBlank()) return
        val parentId = com.aria.stream.utils.WorkKeys.keyFor(
            MediaIds.parentMediaId(id), mediaType
        )
        com.aria.stream.data.local.WorkRefStore.putAsync(
            getApplication(),
            com.aria.stream.data.local.WorkRefEntity(
                parentId = parentId,
                kind = com.aria.stream.utils.WorkRouting.kindNameFor(parentId),
                malId = parentId.removePrefix("ext_mal").toIntOrNull() ?: 0,
                title = title,
                posterUrl = posterPath,
                mediaType = mediaType
            )
        )
    }

    fun saveToWatchlistWithStatus(id: String, title: String, posterPath: String, mediaType: String, rating: Double, status: String) {
        rememberWorkRef(id, title, posterPath, mediaType)
        watchlistController.saveToWatchlistWithStatus(id, title, posterPath, mediaType, rating, status)
    }

    fun deleteFromWatchlist(id: String) = watchlistController.deleteFromWatchlist(id)

    fun restoreToWatchlist(item: WatchlistEntity) =
        watchlistController.restoreToWatchlist(item)

    fun isItemInWatchlist(id: String, mediaType: String = ""): Flow<Boolean> =
        watchlistController.isItemInWatchlist(id, mediaType)

    fun toggleEpisodeWatchStatus(workId: String, season: Int, episode: Int) =
        watchlistController.toggleEpisodeWatchStatus(workId, season, episode)

    fun markAllEpisodesAsWatched(workId: String, season: Int) =
        watchlistController.markAllEpisodesAsWatched(workId, season)

    fun markAllEpisodesAsUnwatched(workId: String, season: Int) =
        watchlistController.markAllEpisodesAsUnwatched(workId, season)

    // -------------------------------------------------------------- downloads

    // Downloads (queue logic lives in DownloadController, which outlives the screen)
    private val downloadController: DownloadController by lazy {
        DownloadController.shared(getApplication<Application>(), repository)
    }

    // The first download asks for the notification permission the foreground
    // service needs; MainActivity listens and shows the system dialog.
    private val _notificationPermissionRequests = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val notificationPermissionRequests: SharedFlow<Unit> = _notificationPermissionRequests.asSharedFlow()

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        val granted = ContextCompat.checkSelfPermission(
            getApplication<Application>(),
            Manifest.permission.POST_NOTIFICATIONS
        ) == PackageManager.PERMISSION_GRANTED
        if (!granted) _notificationPermissionRequests.tryEmit(Unit)
    }

    fun requestDownload(
        mediaId: String,
        title: String,
        posterPath: String,
        stillPath: String = "",
        mediaType: String,
        season: Int = 0,
        episode: Int = 0,
        quality: String = "1080p",
        customUrl: String? = null,
        customHeaders: Map<String, String>? = null,
        source: String = "",
        expectedSizeBytes: Long = 0L
    ) {
        requestNotificationPermissionIfNeeded()
        downloadController.requestDownload(mediaId, title, posterPath, stillPath, mediaType, season, episode, quality, customUrl, customHeaders, source, expectedSizeBytes)
    }

    fun pauseDownload(downloadId: String, reason: String = "unknown") =
        downloadController.pauseDownload(downloadId, reason)

    fun resumeDownload(downloadId: String) = downloadController.resumeDownload(downloadId)

    fun deleteDownload(downloadId: String) = downloadController.deleteDownload(downloadId)

    // Resume any pending downloads on startup
    fun resumePendingDownloads() = downloadController.resumePendingDownloads()

    /** Re-checks completed downloads against the disk when the screen opens. */
    fun verifyCompletedFiles() = downloadController.verifyCompletedFiles()
}

/** What the first shelf sync of a session may push, if anything. */
internal enum class InitialSyncAction { PUSH_LOCAL, PUSH_MERGED, HOLD }

/**
 * Only a confirmed-absent account document may be replaced by this
 * device's shelf, and only a merged shelf may replace a present
 * one. A failed fetch or an unparsable document holds every push:
 * the account copy it could not read may hold another device's
 * entries and deletion tombstones.
 */
internal fun initialSyncAction(
    pullFailed: Boolean,
    remoteJson: String?,
    mergedJson: String?
): InitialSyncAction = when {
    pullFailed -> InitialSyncAction.HOLD
    remoteJson == null -> InitialSyncAction.PUSH_LOCAL
    mergedJson == null -> InitialSyncAction.HOLD
    else -> InitialSyncAction.PUSH_MERGED
}

class ViewModelFactory(private val application: Application) : ViewModelProvider.Factory {
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        if (modelClass.isAssignableFrom(MovieViewModel::class.java)) {
            @Suppress("UNCHECKED_CAST")
            return MovieViewModel(application) as T
        }
        throw IllegalArgumentException("Unknown ViewModel class")
    }
}
