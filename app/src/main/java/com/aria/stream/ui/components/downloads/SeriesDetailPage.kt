package com.aria.stream.ui.components.downloads

import com.aria.stream.ui.components.AriaMenu
import com.aria.stream.ui.components.AriaMenuRow

import com.aria.stream.ui.components.rememberAriaHaptics

import com.aria.stream.ui.components.AriaHaptic

import com.aria.stream.ui.components.AriaChip

import com.aria.stream.utils.PrefsKeys

import androidx.lifecycle.compose.collectAsStateWithLifecycle

import com.aria.stream.utils.formatBytes

import android.content.Context
import android.net.Uri
import android.widget.Toast
import androidx.compose.animation.*
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aria.stream.data.local.DownloadEntity
import com.aria.stream.ui.theme.PaletteMutedRed
import com.aria.stream.ui.viewmodel.MovieViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.aria.stream.utils.itemsByKey
import com.aria.stream.ui.components.AriaButton
import com.aria.stream.ui.components.AriaIcons
import com.aria.stream.ui.components.AriaTextButton
import com.aria.stream.ui.components.pressClickable
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import com.aria.stream.ui.components.detail.ResumeDirection
import com.aria.stream.ui.components.detail.ResumeEpisodeButton
import com.aria.stream.ui.components.detail.resumePlacement

// FULL PAGE: per-series downloaded-episodes viewer + season switcher (replaces ModalBottomSheet)
@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun SeriesDetailPage(
    seriesId: String,
    viewModel: MovieViewModel,
    onNavigateToPlayer: (String, String, String) -> Unit,
    onBack: () -> Unit,
    onPillClick: (title: String, poster: String) -> Unit = { _, _ -> }
) {
    val context = LocalContext.current
    val downloads by viewModel.downloads.collectAsStateWithLifecycle(initialValue = emptyList())
    val downloadedEpisodes = remember(downloads, seriesId) {
        downloads.filter { it.mediaType == "tv" && it.mediaId == seriesId }
    }
    val seriesTitle = downloadedEpisodes.firstOrNull()?.title?.substringBefore(" - ") ?: "مسلسل"
    // The episode this series was last left on, so the list can point at it.
    val continueWatching by viewModel.continueWatching.collectAsStateWithLifecycle()
    val lastWatchedEpisodeId = remember(continueWatching, seriesId) {
        continueWatching.firstOrNull { it.parentId == seriesId }?.id
    }
    // One scroll state per season, so the resume button moves the list the
    // season is actually showing. Saveable as (season, index, offset)
    // triples, so returning from the player lands on the same row of the
    // same season instead of the top of the list.
    val seasonListStates = rememberSaveable(
        saver = Saver<MutableMap<Int, LazyListState>, IntArray>(
            save = { states ->
                states.entries.flatMap { (season, state) ->
                    listOf(season, state.firstVisibleItemIndex, state.firstVisibleItemScrollOffset)
                }.toIntArray()
            },
            restore = { saved ->
                saved.toList().chunked(3).associate { (season, index, offset) ->
                    season to LazyListState(index, offset)
                }.toMutableMap()
            }
        )
    ) { mutableMapOf() }
    var resumeLoading by remember { mutableStateOf(false) }
    var resumeWasOnScreen by remember { mutableStateOf(false) }
    val resumeHighlight = remember {
        androidx.compose.animation.core.Animatable(0f)
    }
    val resumeScope = rememberCoroutineScope()
    val posterPath = downloadedEpisodes.firstOrNull { it.posterPath.isNotBlank() }?.posterPath ?: ""
    // Total combined file size of all the series' downloaded episodes (for the header detail)
    val totalDownloadedBytes = downloadedEpisodes.sumOf { it.totalBytes }
    val totalSizeText = formatBytes(totalDownloadedBytes)

    // Per-session caches so switching seasons back and forth doesn't re-read file metadata from disk
    val durationCache = remember { mutableMapOf<String, Long>() }
    val sizeCache = remember { mutableMapOf<String, String>() }

    val seasonPrefs = context.getSharedPreferences(PrefsKeys.FILE_SERIES_SEASON, Context.MODE_PRIVATE)
    var selectedSeasonNumber by remember { mutableIntStateOf(seasonPrefs.getInt(PrefsKeys.season(seriesId), 1)) }

    var selectedForContextMenu by remember { mutableStateOf<String?>(null) }
    // The row that was most recently the context-menu target. On close it is held at full opacity
    // (snap, no dip) so the shared dimAlpha can safely tween back to 1 on BOTH open and close
    // without flashing the just-deselected row.
    var lastContextMenuTarget by remember { mutableStateOf<String?>(null) }
    // Saveable: a selection made before opening an episode is still there
    // when he comes back from the player.
    var selectionMode by rememberSaveable { mutableStateOf(false) }
    var selectedIds by rememberSaveable(
        stateSaver = Saver<Set<String>, ArrayList<String>>(
            save = { ArrayList(it) },
            restore = { it.toSet() }
        )
    ) { mutableStateOf(setOf<String>()) }
    var showBatchDeleteConfirm by remember { mutableStateOf(false) }
    var seasonMenuSeason by remember { mutableStateOf<Int?>(null) }
    var showSeasonDeleteConfirm by remember { mutableStateOf<Int?>(null) }

    // One-time hint that an episode row has a long-press menu. It lives on this
    // page, above the first episode, and is dismissed for good by the first long
    // press anywhere in the app.
    val episodeHintPrefs = remember {
        com.aria.stream.utils.AriaPrefs.get(context)
    }
    var showEpisodeHint by remember {
        mutableStateOf(
            !episodeHintPrefs.getBoolean(
                com.aria.stream.utils.PrefsKeys.FIRST_RUN_HINT_DOWNLOADED_SERIES_LONG_PRESS,
                false
            )
        )
    }
    LaunchedEffect(Unit) {
        com.aria.stream.ui.components.FirstRunHintSignals.longPress.collect {
            episodeHintPrefs.edit()
                .putBoolean(
                    com.aria.stream.utils.PrefsKeys.FIRST_RUN_HINT_DOWNLOADED_SERIES_LONG_PRESS,
                    true
                )
                .apply()
            showEpisodeHint = false
        }
    }

    // Shared dimming alpha: header title, season chips and download button fade together during context-menu mode.
    // Tween on BOTH open and close for a smooth feel; the just-deselected (last-target) row is held at full
    // opacity via its own independent branch (see CompactEpisodeRow), eliminating the dip/flash on close.
    val dimAlpha by animateFloatAsState(
        targetValue = if (selectedForContextMenu != null) 0.35f else 1f,
        animationSpec = if (selectedForContextMenu != null) tween(250) else tween(180)
    )

    // Filler flags for the offline page: same source and same numbering as the
    // series screen and the player.
    var fillerByAbsolute by remember(seriesId) { mutableStateOf<Map<Int, String>>(emptyMap()) }
    LaunchedEffect(seriesId, seriesTitle) {
        // A MAL work's parent id is "ext_mal<malId>"; its filler key is the
        // negative MAL id. A direct extension work has no numeric id, so the
        // title alone carries the lookup.
        val id = seriesId.removePrefix("ext_mal").toIntOrNull()?.let { -it } ?: 0
        // This page opens before the download list has loaded, and the title is a
        // placeholder then. Asking with it used to record "no filler" for the show
        // and hide the tags on every screen afterwards, so it waits for the real one.
        val title = seriesTitle.trim()
        if (title.length >= 3 && title != "مسلسل") {
            fillerByAbsolute = viewModel.fillerFor(id, title)
        }
    }

    // A MAL entry is one part of a story, not "season 1": its name
    // comes from the watch path, where a part may itself be split
    // in two and is not necessarily a season number at all.
    val malId = seriesId.removePrefix("ext_mal").toIntOrNull() ?: 0
    var watchPathName by remember(seriesId) { mutableStateOf<String?>(null) }
    LaunchedEffect(malId) {
        if (malId > 0) {
            val order = com.aria.stream.mal.MalClient
                .watchOrder(context, malId).getOrNull()
            watchPathName = order?.let {
                (it.mainLine + it.side + it.summary + it.alternative)
                    .firstOrNull { node -> node.malId == malId }?.title
            }
        }
    }
    fun seasonLabel(season: Int): String =
        watchPathName?.takeIf { malId > 0 } ?: "الموسم $season"

    // «تنزيل باقي الحلقات» sheet state.
    var showRestSheet by remember { mutableStateOf(false) }
    var nextMalEpisode by remember { mutableStateOf<Int?>(null) }
    var resolvingNext by remember { mutableStateOf(false) }
    var nextChoices by remember {
        mutableStateOf<Triple<List<com.aria.stream.data.model.VideoFile>, String, String>?>(null)
    }
    val lastDownloaded = downloadedEpisodes.maxWithOrNull(
        compareBy({ it.season }, { it.episode })
    )
    val nextSeason = lastDownloaded?.season ?: 1
    val nextEpisode = (lastDownloaded?.episode ?: 0) + 1
    val nextScope = rememberCoroutineScope()

    fun downloadNextEpisode() {
        if (malId > 0) {
            nextMalEpisode = nextEpisode
            return
        }
        if (resolvingNext) return
        resolvingNext = true
        nextScope.launch {
            try {
                val ref = com.aria.stream.data.local.WorkRefStore
                    .get(context, seriesId)
                val provider = ref?.providerName
                    ?.ifBlank { ref.lastProvider }.orEmpty()
                val detailUrl = ref?.detailUrl.orEmpty()
                if (provider.isBlank() || detailUrl.isBlank()) {
                    Toast.makeText(
                        context,
                        "تعذر معرفة مصدر هذا العمل، افتح صفحة العمل وحمّل منها",
                        Toast.LENGTH_LONG
                    ).show()
                    return@launch
                }
                val manager = com.aria.stream.extensions.ExtensionHost
                    .manager(context)
                val detail = manager.loadDetail(provider, detailUrl)
                    .getOrElse {
                        Toast.makeText(
                            context,
                            com.aria.stream.extensions.ExtensionHost
                                .errorMessage(it),
                            Toast.LENGTH_LONG
                        ).show()
                        return@launch
                    }
                val group = ref?.group.orEmpty()
                val pool = if (group.isNotBlank()) {
                    detail.episodes.filter { it.group == group }
                        .ifEmpty { detail.episodes }
                } else {
                    detail.episodes
                }
                val target = pool.firstOrNull {
                    (it.season ?: 1) == nextSeason &&
                        it.episode == nextEpisode
                } ?: com.aria.stream.mal.MalMatching
                    .pickEpisode(pool, nextEpisode)
                    ?.takeIf { (it.season ?: nextSeason) == nextSeason }
                if (target == null) {
                    Toast.makeText(
                        context,
                        "الحلقة التالية غير متاحة بعد لدى المصدر",
                        Toast.LENGTH_LONG
                    ).show()
                    return@launch
                }
                val label = ref?.extensionLabel
                    ?.takeIf { it.isNotBlank() } ?: provider
                manager.loadLinks(provider, target.data)
                    .onSuccess { links ->
                        val files = links.streams.map {
                            com.aria.stream.extensions.ExtensionHost
                                .streamToVideoFile(it, nextSeason, nextEpisode)
                        }.filter { it.streamType != "hls" }
                            .sortedByDescending { it.resolution }
                        if (files.isEmpty()) {
                            Toast.makeText(
                                context,
                                "الروابط المتاحة بصيغة HLS فقط، والتنزيل لا يدعمها بعد",
                                Toast.LENGTH_LONG
                            ).show()
                        } else {
                            nextChoices = Triple(files, label, detail.name)
                        }
                    }
                    .onFailure {
                        Toast.makeText(
                            context,
                            com.aria.stream.extensions.ExtensionHost
                                .errorMessage(it),
                            Toast.LENGTH_LONG
                        ).show()
                    }
            } finally {
                resolvingNext = false
            }
        }
    }

    // Seasons come from the downloaded rows themselves: there is no
    // catalogue metadata behind this page any more.
    val seasons = remember(downloadedEpisodes) {
        downloadedEpisodes.map { it.season }.distinct().sorted()
    }

    // Keep selected season number constrained
    LaunchedEffect(seasons) {
        if (seasons.isNotEmpty() && selectedSeasonNumber !in seasons) {
            selectedSeasonNumber = seasons.first()
        }
    }

    // Auto-exit selection mode when the last selected item is deselected
    LaunchedEffect(selectedIds) {
        if (selectionMode && selectedIds.isEmpty()) {
            selectionMode = false
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            .background(MaterialTheme.colorScheme.background)
    ) {
        PillHeader(
            title = seriesTitle,
            detail = totalSizeText,
            onBack = onBack,
            onPillClick = { onPillClick(seriesTitle, posterPath) },
            modifier = Modifier.alpha(dimAlpha)
        )

        // Active Tab bar seasons list with statistics: e.g. "الموسم 1 (1/7)"
        LazyRow(
            modifier = Modifier
                .fillMaxWidth()
                .alpha(dimAlpha)
                .padding(horizontal = 20.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(seasons, key = { it }) { s ->
                val isSelected = selectedSeasonNumber == s
                val downloadedCount = downloadedEpisodes.count { it.season == s }

                Box {
                    val haptics = rememberAriaHaptics()
                    AriaChip(
                        shape = RoundedCornerShape(20.dp),
                        color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                        onClick = {
                            if (!isSelected) haptics(AriaHaptic.SeasonSwitch)
                            selectedSeasonNumber = s
                            seasonPrefs.edit().putInt(PrefsKeys.season(seriesId), s).apply()
                        },
                        onLongClick = { seasonMenuSeason = s }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = seasonLabel(s),
                                color = if (isSelected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onBackground,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                fontSize = 12.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.widthIn(max = 220.dp)
                            )
                            Text(
                                text = "($downloadedCount)",
                                color = if (isSelected) MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.8f) else MaterialTheme.colorScheme.primary.copy(alpha = 0.7f),
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 10.sp
                            )
                        }
                    }

                    AriaMenu(
                        expanded = seasonMenuSeason == s,
                        onDismiss = { seasonMenuSeason = null }
                        ) {
                        AriaMenuRow(
                            label = "تحديد متعدد",
                            icon = Icons.Default.CheckCircle,
                            selected = true,
                            onClick = {
                                seasonMenuSeason = null
                                selectionMode = true
                                selectedIds = downloadedEpisodes.filter { it.season == s }.map { it.id }.toSet()
                            }
                        )
                        AriaMenuRow(
                            label = "حذف جميع حلقات الموسم",
                            icon = Icons.Default.Delete,
                            destructive = true,
                            onClick = {
                                seasonMenuSeason = null
                                showSeasonDeleteConfirm = s
                            }
                        )
                    }
                }
            }
        }

        // Listing current downloaded or downloading episodes in season — slide+fade between seasons
        val isRtl = LocalLayoutDirection.current == LayoutDirection.Rtl
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) {
        AnimatedContent(
            targetState = selectedSeasonNumber,
            modifier = Modifier
                .fillMaxSize(),
            transitionSpec = {
                val forward = targetState > initialState
                val enterOffset: (Int) -> Int = { full ->
                    if (forward) { if (isRtl) -full else full } else { if (isRtl) full else -full }
                }
                val exitOffset: (Int) -> Int = { full ->
                    if (forward) { if (isRtl) full else -full } else { if (isRtl) -full else full }
                }
                slideInHorizontally(animationSpec = tween(250), initialOffsetX = enterOffset) + fadeIn(animationSpec = tween(250)) togetherWith
                    slideOutHorizontally(animationSpec = tween(250), targetOffsetX = exitOffset) + fadeOut(animationSpec = tween(250))
            },
            label = "seasonList"
        ) { season ->
            val listForSeason = remember(downloadedEpisodes, season) {
                downloadedEpisodes
                    .filter { it.season == season }
                    .sortedBy { it.episode }
            }
            val settledEmpty = com.aria.stream.ui.components
                .rememberSettledEmpty(listForSeason.isEmpty())
            if (listForSeason.isEmpty() && settledEmpty) {
                Box(
                    modifier = Modifier
                        .fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(imageVector = Icons.Default.CloudQueue, contentDescription = null, tint = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.65f), modifier = Modifier.size(48.dp))
                        Spacer(modifier = Modifier.height(10.dp))
                        Text(text = "لا توجد حلقات منزّلة في هذا الموسم حاليًا", color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.65f), fontSize = 13.sp)
                    }
                }
            } else {
                LazyColumn(
                    state = seasonListStates.getOrPut(season) { LazyListState() },
                    modifier = Modifier
                        .fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    // Filler numbering is absolute across the series; with
                    // only local rows, earlier seasons contribute their
                    // highest downloaded episode number.
                    val episodesBeforeSeason = seasons.filter { it in 1 until season }
                        .sumOf { earlier ->
                            downloadedEpisodes.filter { it.season == earlier }
                                .maxOfOrNull { it.episode } ?: 0
                        }
                    if (showEpisodeHint) {
                        item(key = "episode-hint") {
                            Text(
                                text = "اضغط مطولاً على أي حلقة لعرض خياراتها",
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.65f),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 4.dp, bottom = 6.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.10f))
                                    .padding(horizontal = 12.dp, vertical = 8.dp)
                            )
                        }
                    }
                    itemsByKey(listForSeason, id = { it.id }) { rawItem ->
                        Box(
                            modifier = if (rawItem.id == lastWatchedEpisodeId) {
                                Modifier
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(
                                        MaterialTheme.colorScheme.primary.copy(
                                            alpha = resumeHighlight.value * 0.22f
                                        )
                                    )
                            } else {
                                Modifier
                            }
                        ) {
                        val item = rawItem.copy(
                            posterPath = rawItem.posterPath.ifBlank { posterPath }
                        )
                        CompactEpisodeRow(
                            fillerKind = fillerByAbsolute[episodesBeforeSeason + item.episode],
                            isLastWatched = item.id == lastWatchedEpisodeId,
                            item = item,
                            viewModel = viewModel,
                            onPlayClick = { path ->
                                if (path != null) {
                                    onNavigateToPlayer(item.id, item.title, path)
                                }
                            },
                            isSelected = item.id in selectedIds,
                            isSelectionMode = selectionMode,
                            dimAlpha = dimAlpha,
                            isContextMenuTarget = selectedForContextMenu == item.id,
                            menuOpen = selectedForContextMenu != null,
                            lastTargetId = lastContextMenuTarget,
                            durationCache = durationCache,
                            sizeCache = sizeCache,
                            onLongClick = {
                                selectedForContextMenu = item.id
                                lastContextMenuTarget = item.id
                            },
                            onCheckedChange = { checked ->
                                selectedIds = if (checked) selectedIds + item.id else selectedIds - item.id
                            },
                            onDismissContextMenu = { selectedForContextMenu = null },
                            onEnterMultiSelect = {
                                selectedForContextMenu = null
                                selectionMode = true
                                selectedIds = setOf(item.id)
                            }
                        )
                        }
                    }
                }
            }
        }

            // Out of sight is exactly when it is useful: one tap moves the list
            // to the episode he stopped on, switching season first if needed.
            // It hides while that episode is on screen, and its arrow faces
            // the episode — up or down in this season, sideways (right for
            // an earlier season, left for a later one) in another.
            val lastWatched = downloadedEpisodes
                .firstOrNull { it.id == lastWatchedEpisodeId }
            if (lastWatched != null) {
                val placement = if (lastWatched.season != selectedSeasonNumber) {
                    resumePlacement(
                        resumeSeason = lastWatched.season,
                        selectedSeason = selectedSeasonNumber,
                        rowTop = null,
                        rowHeight = 0f,
                        viewportTop = 0f,
                        viewportBottom = 0f
                    )
                } else {
                    val info = seasonListStates[selectedSeasonNumber]?.layoutInfo
                    val seasonEpisodes = downloadedEpisodes
                        .filter { it.season == selectedSeasonNumber }
                        .sortedBy { it.episode }
                    val targetIndex = seasonEpisodes
                        .indexOfFirst { it.id == lastWatched.id }
                    val visibleRow = info?.visibleItemsInfo
                        ?.firstOrNull { it.key == lastWatched.id }
                    when {
                        info == null || info.visibleItemsInfo.isEmpty() -> null
                        visibleRow != null -> resumePlacement(
                            resumeSeason = lastWatched.season,
                            selectedSeason = selectedSeasonNumber,
                            rowTop = visibleRow.offset.toFloat(),
                            rowHeight = visibleRow.size.toFloat(),
                            viewportTop = info.viewportStartOffset.toFloat(),
                            viewportBottom = info.viewportEndOffset.toFloat(),
                            wasOnScreen = resumeWasOnScreen
                        )
                        else -> resumePlacement(
                            resumeSeason = lastWatched.season,
                            selectedSeason = selectedSeasonNumber,
                            rowTop = null,
                            rowHeight = 0f,
                            viewportTop = 0f,
                            viewportBottom = 0f,
                            beyondWindow = if (
                                targetIndex < info.visibleItemsInfo.first().index
                            ) {
                                ResumeDirection.Up
                            } else {
                                ResumeDirection.Down
                            }
                        )
                    }
                }
                SideEffect {
                    resumeWasOnScreen = placement?.rowOnScreen ?: false
                }
                ResumeEpisodeButton(
                    visible = placement?.rowOnScreen != true || resumeLoading,
                    direction = placement?.direction ?: ResumeDirection.Down,
                    loading = resumeLoading,
                    onClick = {
                        resumeLoading = true
                        resumeScope.launch {
                            try {
                                if (selectedSeasonNumber != lastWatched.season) {
                                    selectedSeasonNumber = lastWatched.season
                                    seasonPrefs.edit()
                                        .putInt(PrefsKeys.season(seriesId), lastWatched.season)
                                        .apply()
                                    kotlinx.coroutines.delay(360)
                                }
                                val seasonEpisodes = downloadedEpisodes
                                    .filter { it.season == lastWatched.season }
                                    .sortedBy { it.episode }
                                val index = seasonEpisodes
                                    .indexOfFirst { it.id == lastWatched.id }
                                if (index >= 0) {
                                    seasonListStates
                                        .getOrPut(lastWatched.season) { LazyListState() }
                                        .animateScrollToItem(index)
                                }
                            } finally {
                                resumeLoading = false
                            }
                            // Mark the row he landed on, then let it settle.
                            resumeHighlight.snapTo(1f)
                            resumeHighlight.animateTo(
                                0f,
                                animationSpec = tween(durationMillis = 1400)
                            )
                        }
                    },
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 18.dp)
                )
            }
        }

        // Batch action bar for multi-select mode
        AnimatedVisibility(
            visible = selectionMode,
            enter = fadeIn(animationSpec = tween(200)) + slideInVertically(initialOffsetY = { it / 2 }),
            exit = fadeOut(animationSpec = tween(200)) + slideOutVertically(targetOffsetY = { it / 2 })
        ) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceVariant,
                tonalElevation = 2.dp
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "${selectedIds.size} مختارة",
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        AriaTextButton(onClick = {
                            selectionMode = false
                            selectedIds = emptySet()
                        }) {
                            Text("إلغاء التحديد", fontSize = 12.sp)
                        }
                        AriaButton(
                            onClick = { showBatchDeleteConfirm = true },
                            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                            enabled = selectedIds.isNotEmpty(),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                        ) {
                            Icon(Icons.Default.Delete, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("حذف", fontSize = 12.sp)
                        }
                    }
                }
            }
        }

        // Button to trigger download new episodes sheet at the bottom block
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .alpha(dimAlpha)
                .padding(20.dp)
        ) {
            AriaButton(
                onClick = { showRestSheet = true },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp),
                shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary
                )
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(imageVector = Icons.Default.Add, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimary)
                    Text(
                        text = "تنزيل باقي الحلقات",
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp,
                        color = MaterialTheme.colorScheme.onPrimary
                    )
                }
            }
        }

        if (showRestSheet) {
            com.aria.stream.ui.components.AriaSheet(
                onDismissRequest = { showRestSheet = false },
                containerColor = MaterialTheme.colorScheme.surface
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = 20.dp)
                        .padding(bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "تنزيل باقي الحلقات",
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant)
                            .pressClickable {
                                showRestSheet = false
                                downloadNextEpisode()
                            }
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = AriaIcons.Download,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp)
                        )
                        Text(
                            text = "تنزيل الحلقة التالية (الحلقة $nextEpisode)",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant)
                            .pressClickable {
                                showRestSheet = false
                                onPillClick(seriesTitle, posterPath)
                            }
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = AriaIcons.Library,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp)
                        )
                        Text(
                            text = "تحميل حلقات أخرى",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                    }
                }
            }
        }

        // Next episode of a MAL work: the same source + quality
        // flow as its detail page.
        nextMalEpisode?.let { episodeNumber ->
            val providers by com.aria.stream.extensions.ExtensionHost
                .providers.collectAsStateWithLifecycle()
            val installed by com.aria.stream.extensions.ExtensionHost
                .installed.collectAsStateWithLifecycle()
            com.aria.stream.ui.screens.MalSourceSheet(
                anime = com.aria.stream.mal.MalAnime(
                    malId = malId,
                    title = seriesTitle,
                    titleEnglish = null,
                    titleJapanese = null,
                    posterUrl = posterPath.ifBlank { null },
                    score = null,
                    type = "TV",
                    episodes = null,
                    year = null,
                    season = null,
                    status = null,
                    synopsis = null
                ),
                episode = com.aria.stream.mal.MalEpisode(
                    number = episodeNumber,
                    title = null,
                    aired = null,
                    score = null
                ),
                providers = remember(providers) {
                    com.aria.stream.mal.MalMatching.animeProviders(providers)
                },
                labelFor = { provider ->
                    com.aria.stream.extensions.ExtensionHost
                        .labelFor(provider, providers, installed)
                },
                onDismiss = { nextMalEpisode = null },
                onOpenExtensions = { nextMalEpisode = null },
                onPlay = { _, _ -> nextMalEpisode = null },
                viewModel = viewModel,
                directDownload = true
            )
        }

        // Next episode of a direct extension work: quality sheet
        // over the links its source returned.
        nextChoices?.let { (files, label, workTitle) ->
            com.aria.stream.ui.components.detail.DownloadQualitySheet(
                files = files,
                sourceLabel = label,
                onDismiss = { nextChoices = null },
                onPick = { file ->
                    nextChoices = null
                    viewModel.requestDownload(
                        mediaId = seriesId,
                        title = workTitle.ifBlank { seriesTitle },
                        posterPath = posterPath,
                        stillPath = downloadedEpisodes.firstOrNull {
                            it.episode == nextEpisode && it.stillPath.isNotBlank()
                        }?.stillPath ?: posterPath,
                        mediaType = "tv",
                        season = nextSeason,
                        episode = nextEpisode,
                        quality = com.aria.stream.utils.QualityLabels
                            .qualityText(file.sizeString, file.resolution)
                            ?: "جودة غير محددة",
                        customUrl = file.url,
                        customHeaders = file.headers,
                        source = com.aria.stream.extensions.ExtensionHost
                            .downloadSourceFor(label),
                        expectedSizeBytes = file.size
                    )
                    Toast.makeText(context, "بدأ التنزيل", Toast.LENGTH_SHORT)
                        .show()
                }
            )
        }

        val deleteHaptics = rememberAriaHaptics()
        // Batch delete confirmation dialog
        if (showBatchDeleteConfirm) {
            AlertDialog(
                onDismissRequest = { showBatchDeleteConfirm = false },
                title = { Text("حذف ${selectedIds.size} عنصر؟") },
                text = { Text("سيتم حذف الحلقات المختارة بشكل دائم من التخزين.") },
                confirmButton = {
                    AriaTextButton(
                        onClick = {
                            deleteHaptics(AriaHaptic.Delete)
                            selectedIds.forEach { id -> viewModel.deleteDownload(id) }
                            showBatchDeleteConfirm = false
                            selectionMode = false
                            selectedIds = emptySet()
                        },
                        colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
                    ) { Text("حذف الكل") }
                },
                dismissButton = {
                    AriaTextButton(onClick = { showBatchDeleteConfirm = false }) { Text("إلغاء") }
                }
            )
        }

        // Season delete confirmation dialog (long-press season pill → "حذف جميع حلقات الموسم")
        if (showSeasonDeleteConfirm != null) {
            val seasonNo = showSeasonDeleteConfirm!!
            val count = downloadedEpisodes.count { it.season == seasonNo }
            AlertDialog(
                onDismissRequest = { showSeasonDeleteConfirm = null },
                title = { Text("حذف جميع حلقات ${seasonLabel(seasonNo)}؟") },
                text = { Text("سيتم حذف ${com.aria.stream.utils.ArabicPlural.episodes(count)} بشكل دائم من التخزين.") },
                confirmButton = {
                    AriaTextButton(
                        onClick = {
                            deleteHaptics(AriaHaptic.Delete)
                            downloadedEpisodes.filter { it.season == seasonNo }.forEach { viewModel.deleteDownload(it.id) }
                            showSeasonDeleteConfirm = null
                        },
                        colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
                    ) { Text("حذف الكل") }
                },
                dismissButton = {
                    AriaTextButton(onClick = { showSeasonDeleteConfirm = null }) { Text("إلغاء") }
                }
            )
        }
    }
}
