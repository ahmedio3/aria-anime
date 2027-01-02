package com.aria.stream.ui.viewmodel

import com.aria.stream.extensions.ExtensionHost
import com.aria.stream.extensions.ExtensionSearchItem
import com.aria.stream.mal.MalAnime
import com.aria.stream.mal.MalClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

/**
 * Search state and logic: the MAL anime catalog and one installed
 * extension at a time. Owned by [MovieViewModel].
 */
class SearchController(
    private val scope: CoroutineScope,
    private val onRecentSearch: (String, String) -> Unit,
    /** What was in the box when the app last closed, so a killed process does
     *  not put the empty search screen back. */
    initialQuery: String = "",
    /** "mal" or "ext:<provider>": the entry that was chosen. Legacy
     *  saved modes resolve to "mal". */
    initialMode: String = "mal",
    /** One extension's own search, by provider name. Each extension is
     *  searched alone; there is no combined search and no fallback. */
    private val extensionSearch: suspend (
        providerName: String, query: String, page: Int
    ) -> Result<List<ExtensionSearchItem>> = { _, _, _ ->
        Result.failure(IllegalStateException("extension search not wired"))
    }
) {

    // Search query and results State
    private val _searchQuery = MutableStateFlow(initialQuery)
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    /** "mal" | "ext:<provider>": the search picker entries. */
    private val _searchMode = MutableStateFlow(safeMode(initialMode))
    val searchMode: StateFlow<String> = _searchMode.asStateFlow()

    private val _extensionSearchResults =
        MutableStateFlow<RequestState<List<ExtensionSearchItem>>>(RequestState.Idle)
    val extensionSearchResults: StateFlow<RequestState<List<ExtensionSearchItem>>> =
        _extensionSearchResults.asStateFlow()

    /** MAL is the anime catalog: one entry, episodes from its own
     *  detail page, sources from the installed anime extensions. */
    private val _malSearchResults =
        MutableStateFlow<RequestState<List<MalAnime>>>(RequestState.Idle)
    val malSearchResults: StateFlow<RequestState<List<MalAnime>>> =
        _malSearchResults.asStateFlow()

    val isMalSearchMode: Boolean get() = _searchMode.value == "mal"

    // Pagination: MAL pages by offset (a full page of 20 means there
    // may be more); an extension page that came back non-empty may
    // have a next one, and a page adding nothing new ends it.
    private val _searchHasNext = MutableStateFlow(false)
    val searchHasNext: StateFlow<Boolean> = _searchHasNext.asStateFlow()
    /** True while existing results refresh in place or a next page loads;
     *  the overlay draws its light refresh bar from this. */
    private val _searchLoadingMore = MutableStateFlow(false)
    val searchLoadingMore: StateFlow<Boolean> = _searchLoadingMore.asStateFlow()
    /** Why the next page failed, shown above the «more» button. A
     *  failed page is never a silent return to the same button. */
    private val _searchLoadMoreError = MutableStateFlow<String?>(null)
    val searchLoadMoreError: StateFlow<String?> = _searchLoadMoreError.asStateFlow()
    private var extensionSearchPage = 1
    /** Which extension entry the shown extension results belong to:
     *  another provider's results must not stay on screen under a
     *  new provider's name while its search loads. */
    private var extensionResultsMode: String? = null
    private var malSearchOffset = 0

    // Floating search active state
    private val _isSearchActive = MutableStateFlow(false)
    val isSearchActive: StateFlow<Boolean> = _isSearchActive.asStateFlow()

    fun openSearch() {
        _isSearchActive.value = true
    }

    fun closeSearch() {
        _isSearchActive.value = false
        setSearchQueryOnly("")
    }

    private var activeSearchJob: Job? = null
    private var loadMoreJob: Job? = null
    /** Bumped by every new search and every clear, so a slow answer for an
     *  older query/mode can never publish over the current one. */
    private var searchGeneration = 0
    /** Query+mode of the last executed search, so the typing debounce does
     *  not re-run a search a mode switch or a submit already ran. */
    private var lastExecutedSearch: Pair<String, String>? = null

    /** Switches the search entry: "mal" or one extension. */
    fun updateSearchMode(mode: String) {
        // A recent search (or any caller) can name an extension that
        // was deleted after it was saved; resolveSearchMode falls back
        // to MAL instead of searching a provider that is gone.
        val safe = resolveSearchMode(
            mode,
            ExtensionHost.loadFinished.value,
            ExtensionHost.providers.value.map { it.providerName },
        )
        _searchMode.value = safe
        val q = _searchQuery.value.trim()
        // A mode change behind a closed search box (the saved
        // extension was deleted, say) only records the entry; the
        // restored query searches when search actually opens.
        if (_isSearchActive.value && q.length >= 2) {
            performSearch(q, saveToHistory = false)
        } else {
            // Nothing to search in the new entry yet; an answer still in
            // flight for the old entry must not land in it.
            cancelActiveSearch()
        }
    }

    fun setSearchQueryOnly(query: String) {
        _searchQuery.value = query
        if (query.trim().length < 2) {
            cancelActiveSearch()
            _extensionSearchResults.value = RequestState.Idle
            _malSearchResults.value = RequestState.Idle
            _searchHasNext.value = false
        } else if (query.trim() to _searchMode.value != lastExecutedSearch) {
            // The text moved past the executed search, but the debounced
            // run has not fired yet: the screen must not keep claiming
            // the old query's empty/error answer for the new text, nor
            // offer load-more into the old list. Previous results stay
            // under the refresh bar; anything else becomes Loading.
            loadMoreJob?.cancel()
            loadMoreJob = null
            _searchHasNext.value = false
            _searchLoadMoreError.value = null
            // Typing back to the executed text must re-run it, not sit
            // on the Loading this branch just published.
            lastExecutedSearch = null
            if (keepingPrevious(_searchMode.value)) {
                _searchLoadingMore.value = true
            } else {
                _searchLoadingMore.value = false
                publishLoading(_searchMode.value)
            }
        }
    }

    fun onSearchQueryChange(query: String) = setSearchQueryOnly(query)

    /** Cancels the in-flight search/page and invalidates its answer. */
    private fun cancelActiveSearch() {
        searchGeneration++
        activeSearchJob?.cancel()
        activeSearchJob = null
        loadMoreJob?.cancel()
        loadMoreJob = null
        _searchLoadingMore.value = false
        _searchLoadMoreError.value = null
        lastExecutedSearch = null
    }

    private fun keepingPrevious(mode: String): Boolean =
        keepingPreviousResults(
            mode = mode,
            resultsMode = extensionResultsMode,
            hasResults = when (mode) {
                "mal" -> (_malSearchResults.value
                    as? RequestState.Success)?.data?.isNotEmpty() == true
                else -> (_extensionSearchResults.value
                    as? RequestState.Success)?.data?.isNotEmpty() == true
            },
        )

    private fun publishLoading(mode: String) {
        when (mode) {
            "mal" -> _malSearchResults.value = RequestState.Loading
            else -> _extensionSearchResults.value = RequestState.Loading
        }
    }

    fun triggerSearch() {
        val query = _searchQuery.value.trim()
        if (query.isEmpty()) return
        performSearch(query, saveToHistory = true)
    }

    fun performSearch(
        query: String,
        saveToHistory: Boolean = false
    ) {
        val q = query.trim()
        if (q.length < 2) {
            cancelActiveSearch()
            _extensionSearchResults.value = RequestState.Idle
            _malSearchResults.value = RequestState.Idle
            _searchHasNext.value = false
            return
        }
        if (saveToHistory) {
            // The mode rides with the query, so a recent search
            // reopens in the entry it was made in.
            onRecentSearch(q, _searchMode.value)
        }
        // Captured once: every publish below re-checks these against the
        // live query/mode (and the generation), so an answer that
        // arrives after the user typed on or switched entry is dropped
        // even when its request could not be cancelled.
        val mode = _searchMode.value
        _searchLoadMoreError.value = null
        val generation = ++searchGeneration
        lastExecutedSearch = q to mode
        activeSearchJob?.cancel()
        loadMoreJob?.cancel()
        loadMoreJob = null
        _searchHasNext.value = false
        extensionSearchPage = 1
        malSearchOffset = 0
        // Results already on screen stay while the new answer loads (the
        // overlay shows a light refresh bar); only a first search with
        // nothing to keep falls back to the skeleton.
        val keepingPrevious = keepingPrevious(mode)
        _searchLoadingMore.value = keepingPrevious
        activeSearchJob = scope.launch {
            fun isCurrent() = isCurrentSearch(
                capturedQuery = q,
                capturedMode = mode,
                currentQuery = _searchQuery.value.trim(),
                currentMode = _searchMode.value,
                capturedGeneration = generation,
                currentGeneration = searchGeneration
            )
            try {
                if (!keepingPrevious) publishLoading(mode)
                val extensionProvider = ExtensionHost.providerFromMode(mode)
                if (mode == "mal") {
                    val result = MalClient.search(q)
                    result.onFailure { error ->
                        if (error is kotlinx.coroutines.CancellationException) {
                            throw error
                        }
                    }
                    if (!isCurrent()) return@launch
                    result
                        .onSuccess { items ->
                            _malSearchResults.value = RequestState.Success(items)
                            _searchHasNext.value = items.size >= 20
                        }
                        .onFailure { error ->
                            _malSearchResults.value =
                                RequestState.Error(MalClient.errorMessage(error))
                        }
                } else if (extensionProvider != null) {
                    // This extension alone answers; a failure is shown as
                    // its failure, never covered by another source.
                    val result = extensionSearch(extensionProvider, q, 1)
                    result.onFailure { error ->
                        if (error is kotlinx.coroutines.CancellationException) {
                            throw error
                        }
                    }
                    if (!isCurrent()) return@launch
                    result
                        .onSuccess { items ->
                            _extensionSearchResults.value =
                                RequestState.Success(items)
                            extensionResultsMode = mode
                            _searchHasNext.value = items.isNotEmpty()
                        }
                        .onFailure { error ->
                            _extensionSearchResults.value = RequestState.Error(
                                ExtensionHost.errorMessage(error)
                            )
                        }
                }
            } finally {
                if (generation == searchGeneration &&
                    loadMoreJob?.isActive != true
                ) {
                    _searchLoadingMore.value = false
                }
            }
        }
    }

    /** Next page of MAL/extension results, appended to what is shown. */
    fun loadMoreSearchResults() {
        if (_searchLoadingMore.value || !_searchHasNext.value) return
        val q = _searchQuery.value.trim()
        if (q.length < 2) return
        val mode = _searchMode.value
        val generation = searchGeneration
        val extensionProvider = ExtensionHost.providerFromMode(mode)
        if (mode != "mal" && extensionProvider == null) return
        _searchLoadMoreError.value = null
        _searchLoadingMore.value = true
        loadMoreJob = scope.launch {
            fun isCurrent() = isCurrentSearch(
                capturedQuery = q,
                capturedMode = mode,
                currentQuery = _searchQuery.value.trim(),
                currentMode = _searchMode.value,
                capturedGeneration = generation,
                currentGeneration = searchGeneration
            )
            try {
                if (mode == "mal") {
                    val current = (_malSearchResults.value
                        as? RequestState.Success)?.data.orEmpty()
                    // Committed only when the page lands for the still-
                    // current search, so a stale page cannot move the
                    // offset of the search that replaced it.
                    val nextOffset = malSearchOffset + 20
                    val result = MalClient.search(q, nextOffset)
                    result.onFailure { error ->
                        if (error is kotlinx.coroutines.CancellationException) {
                            throw error
                        }
                    }
                    if (!isCurrent()) return@launch
                    result.onSuccess { items ->
                        malSearchOffset = nextOffset
                        val merged = (current + items)
                            .distinctBy { it.malId }
                        _malSearchResults.value = RequestState.Success(merged)
                        _searchHasNext.value = items.size >= 20
                        _searchLoadMoreError.value = null
                    }.onFailure { error ->
                        // The results already shown stay, the button
                        // stays, and the failure is said out loud
                        // above it instead of vanishing.
                        _searchLoadMoreError.value =
                            "تعذّر تحميل المزيد من النتائج. " +
                                MalClient.errorMessage(error)
                    }
                } else if (extensionProvider != null) {
                    val current = (_extensionSearchResults.value
                        as? RequestState.Success)?.data.orEmpty()
                    val nextPage = extensionSearchPage + 1
                    val result = extensionSearch(extensionProvider, q, nextPage)
                    result.onFailure { error ->
                        if (error is kotlinx.coroutines.CancellationException) {
                            throw error
                        }
                    }
                    if (!isCurrent()) return@launch
                    result.onSuccess { items ->
                        extensionSearchPage = nextPage
                        val merged = (current + items)
                            .distinctBy { it.url }
                        _extensionSearchResults.value =
                            RequestState.Success(merged)
                        extensionResultsMode = mode
                        // A page that added nothing new is the last
                        // one, however it answered.
                        _searchHasNext.value =
                            items.isNotEmpty() && merged.size > current.size
                        _searchLoadMoreError.value = null
                    }.onFailure { error ->
                        _searchLoadMoreError.value =
                            "تعذّر تحميل المزيد من النتائج. " +
                                ExtensionHost.errorMessage(error)
                    }
                }
            } finally {
                if (generation == searchGeneration &&
                    activeSearchJob?.isActive != true
                ) {
                    _searchLoadingMore.value = false
                }
            }
        }
    }

    /** Starts the debounced instant search. */
    fun startDebouncedSearch() {
        // The chosen extension was deleted or disabled: the picker falls
        // back to MAL instead of searching a provider that is gone.
        // Before the startup load settles nothing is judged, so a saved
        // choice survives the process being killed.
        scope.launch {
            combine(
                ExtensionHost.providers,
                ExtensionHost.loadFinished
            ) { providers, loadFinished -> providers to loadFinished }
                .collect { (providers, loadFinished) ->
                    val provider = ExtensionHost.providerFromMode(_searchMode.value)
                    if (loadFinished && provider != null &&
                        providers.none { it.providerName == provider }
                    ) {
                        updateSearchMode("mal")
                    }
                }
        }
        // Instant search while typing, in every entry: a short pause
        // after the last keystroke (longer for extensions, whose sites
        // answer slower), cancelling the pending run on each new one.
        // A mode switch or submit runs at once and records itself in
        // lastExecutedSearch, so this collector never repeats it.
        scope.launch {
            var pendingSearch: Job? = null
            // The saved query is restored into the box, but it only
            // searches once search is actually open: at startup the
            // box is closed and nothing runs behind the home page.
            // Opening search re-emits and the restored query runs then.
            combine(_searchQuery, _searchMode, _isSearchActive) { query, mode, active ->
                Triple(query.trim(), mode, active)
            }
                .distinctUntilChanged()
                .collect { (query, mode, active) ->
                    pendingSearch?.cancel()
                    if (!active || query.length < 2) return@collect
                    pendingSearch = scope.launch {
                        delay(searchDebounceMillis(mode))
                        if (lastExecutedSearch != query to mode &&
                            _isSearchActive.value &&
                            _searchQuery.value.trim() == query &&
                            _searchMode.value == mode
                        ) {
                            performSearch(query, saveToHistory = false)
                        }
                    }
                }
        }
    }
}

/** Previous results stay on screen while a refresh loads only
 *  when they belong to the same entry: MAL has one entry, but an
 *  extension's results under another extension's name would lie. */
internal fun keepingPreviousResults(
    mode: String,
    resultsMode: String?,
    hasResults: Boolean,
): Boolean = hasResults && (mode == "mal" || mode == resultsMode)

/** Typing pause before the instant search fires, per entry. */
internal fun searchDebounceMillis(mode: String): Long =
    if (ExtensionHost.isExtensionMode(mode)) 500L else 300L

/**
 * Whether an answer may still publish: same query and same entry as
 * when it was asked, and no newer search or clear since.
 * Cancellation alone is not trusted, because some providers wrap
 * it in a Result instead of throwing.
 */
internal fun isCurrentSearch(
    capturedQuery: String,
    capturedMode: String,
    currentQuery: String,
    currentMode: String,
    capturedGeneration: Int,
    currentGeneration: Int
): Boolean =
    capturedGeneration == currentGeneration &&
        capturedQuery == currentQuery &&
        capturedMode == currentMode

/**
 * A picked mode resolved against the loaded providers: an extension
 * mode whose provider is gone (deleted/disabled after it was saved)
 * falls back to MAL, but only once the startup load has settled —
 * before that nothing is judged, so a saved choice survives. Legacy
 * saved modes resolve to MAL in [safeMode].
 */
internal fun resolveSearchMode(
    mode: String,
    loadFinished: Boolean,
    providerNames: List<String>,
): String {
    val safe = safeMode(mode)
    val picked = ExtensionHost.providerFromMode(safe) ?: return safe
    return if (loadFinished && picked !in providerNames) "mal" else safe
}

/** A stored or picked mode, kept only when it names a real entry. */
private fun safeMode(mode: String): String = when {
    mode == "mal" -> mode
    ExtensionHost.isExtensionMode(mode) -> mode
    else -> "mal"
}
