package com.aria.stream.ui.screens

import com.aria.stream.ui.components.AriaMenu
import com.aria.stream.ui.components.PressTier
import com.aria.stream.ui.components.pressClickable
import com.aria.stream.ui.components.AriaMenuRow

import com.aria.stream.ui.components.touchTargetAtLeast

import com.aria.stream.ui.components.rememberAriaHaptics

import com.aria.stream.ui.components.AriaHaptic

import androidx.compose.ui.graphics.Brush

import android.provider.Settings

import androidx.lifecycle.compose.collectAsStateWithLifecycle

import com.aria.stream.utils.CrashReporter
import com.aria.stream.utils.userMessageFor
import com.aria.stream.ui.components.AriaIcons
import android.content.Context
import android.widget.Toast
import android.content.pm.ActivityInfo
import android.media.AudioManager
import android.net.Uri
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import com.aria.stream.ui.components.downloads.DownloadItemRow
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.MimeTypes
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.dash.DashMediaSource
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.ui.PlayerView
import com.aria.stream.MainActivity
import com.aria.stream.data.local.DownloadEntity
import com.aria.stream.data.model.VideoFile
import com.aria.stream.ui.components.player.DoubleTapSeekOverlay
import com.aria.stream.ui.components.player.PlayerEpisodeItem
import com.aria.stream.ui.components.player.PortraitPlayerBottomContent
import com.aria.stream.ui.components.player.PortraitPlayerVideoOverlay
import com.aria.stream.ui.components.player.PLAYER_PROGRESS_SAVE_INTERVAL_MS
import com.aria.stream.ui.components.player.PlayerPlayPauseButton
import com.aria.stream.ui.components.player.PlayerSeekBar
import com.aria.stream.ui.components.player.PlayerTimeRow
import com.aria.stream.ui.components.player.playerTickerDelayMs
import com.aria.stream.ui.components.player.SeekDirection
import com.aria.stream.ui.viewmodel.MovieViewModel
import com.aria.stream.ui.viewmodel.completedDownloadFileExists
import com.aria.stream.utils.MediaIds
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.flow.first
import androidx.compose.ui.zIndex
import kotlin.math.abs
import kotlin.math.sqrt
import kotlin.math.roundToInt

import java.io.File
import com.aria.stream.utils.itemsByKey
import com.aria.stream.ui.components.player.SkipSegmentOverlay
import com.aria.stream.ui.components.episode.fillerKindAt
import com.aria.stream.ui.components.episode.EpisodeIndicators
import com.aria.stream.ui.components.episode.EpisodeBadges
import com.aria.stream.ui.components.episode.EpisodeLoadingRow
import com.aria.stream.ui.components.episode.rememberEpisodeWindowScroll
import com.aria.stream.ui.components.episode.EpisodeWindow
import com.aria.stream.ui.components.episode.EpisodeEarlierRow
import com.aria.stream.ui.components.episode.EPISODE_EARLIER_KEY
import com.aria.stream.ui.components.AriaFilterChip
import com.aria.stream.ui.components.AriaIconButton
import com.aria.stream.ui.components.AriaOutlinedButton
import com.aria.stream.ui.components.AriaTextButton

/** Which value the unified center overlay is currently displaying. */
private enum class AdjustMode { VOLUME, BRIGHTNESS }

/** The host of a media url, or "" when it cannot be read. */
private fun mediaHost(url: String): String =
    runCatching { java.net.URI(url).host }.getOrNull().orEmpty()

/**
 * The screen stays awake only while something is actually playing or
 * buffering. The flag used to be set once when the player opened and cleared
 * only on exit, so pausing and forgetting the phone left the screen lit
 * until the battery died.
 */
internal fun keepScreenOn(isPlaying: Boolean, isBuffering: Boolean): Boolean =
    isPlaying || isBuffering

/**
 * Files behind the quality rows. Extension links stay one row per
 * link, the way CloudStream lists them, because their heights may all
 * be the Unknown sentinel and collapsing hid every link but one.
 */
internal fun qualityRowFiles(
    files: List<com.aria.stream.data.model.VideoFile>,
    perLink: Boolean,
): List<com.aria.stream.data.model.VideoFile> =
    if (perLink) files else files.distinctBy { it.resolution }

@OptIn(ExperimentalMaterial3Api::class)
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
fun OfflinePlayerScreen(
    mediaId: String,
    title: String,
    localFilePath: String,
    viewModel: MovieViewModel,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val activity = context as? MainActivity
    val scope = rememberCoroutineScope()

    // Always portrait, streaming or offline: an offline episode used to open
    // straight into landscape, which was not what he expected from a player.
    var isPortrait by remember { mutableStateOf(true) }

    // Reset orientation on dispose. Keeping the screen on is tied to
    // playback below, not to the player merely being open.
    DisposableEffect(Unit) {
        onDispose {
            activity?.let { act ->
                act.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                // Hand brightness back to the system; the player's level
                // must not leak into the rest of the app.
                act.window.attributes = act.window.attributes.apply {
                    screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
                }
                act.window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                val insetsController = WindowInsetsControllerCompat(act.window, act.window.decorView)
                insetsController.show(WindowInsetsCompat.Type.systemBars())
            }
        }
    }

    // Dynamic orientation based on isPortrait (system bars are handled below)
    LaunchedEffect(isPortrait) {
        activity?.let { act ->
            act.requestedOrientation = if (isPortrait) {
                ActivityInfo.SCREEN_ORIENTATION_USER_PORTRAIT
            } else {
                ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            }
        }
    }

    // --- Pause video when app goes to background ---
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                // Will be handled by exoPlayer reference below
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val haptics = rememberAriaHaptics()
    val latestHaptics by rememberUpdatedState(haptics)

    var showControls by remember { mutableStateOf(true) }
    // Landscape quality menu lives here so the system-bar effect can watch it.
    var landscapeQualityMenuExpanded by remember { mutableStateOf(false) }
    var isPlaying by remember { mutableStateOf(true) }
    var isBuffering by remember { mutableStateOf(false) }
    // The playing video's real aspect (width / height), reported by
    // the player; the portrait container follows it so a vertical
    // video plays tall instead of small inside a 16:9 box.
    var videoAspect by remember { mutableStateOf<Float?>(null) }
    // Awake while playing or buffering, allowed to sleep while paused: a
    // paused player forgotten on the table must not burn the battery down.
    // The dispose effect above still clears the flag on exit.
    LaunchedEffect(isPlaying, isBuffering) {
        val window = activity?.window ?: return@LaunchedEffect
        if (keepScreenOn(isPlaying, isBuffering)) {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }
    // Position and duration live in state holders the screen itself never
    // reads while composing: only the seek bar, the time labels and the
    // skip pill read them, so the playback ticker recomposes those small
    // leaves instead of this whole screen.
    val currentPositionState = remember { mutableLongStateOf(0L) }
    val totalDurationState = remember { mutableLongStateOf(0L) }
    val bufferedPositionState = remember { mutableLongStateOf(0L) }
    // Starts at the speed chosen in Settings (1.4.3); the speed button
    // still cycles it for this playback only.
    var playbackSpeed by remember {
        mutableFloatStateOf(com.aria.stream.utils.PlaybackSettings.defaultSpeed(context))
    }
    val latestPlaybackSpeed by rememberUpdatedState(playbackSpeed)
    var isSpeedUp by remember { mutableStateOf(false) }
    var wasLongPress by remember { mutableStateOf(false) }

    // Volume & Brightness Controls
    val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    val maxVolume = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
    var currentVolume by remember { mutableStateOf(audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)) }
    var volumeFraction by remember { mutableFloatStateOf(audioManager.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat() / maxVolume.toFloat()) }
    // Start from the brightness the phone is actually at: the window
    // override if one is set, otherwise the system setting itself.
    val initialBrightness = activity?.window?.attributes?.screenBrightness
        ?.takeIf { it >= 0f }
        ?: try {
            Settings.System.getInt(
                context.contentResolver,
                Settings.System.SCREEN_BRIGHTNESS
            ) / 255f
        } catch (caught: Exception) {
            if (caught is kotlinx.coroutines.CancellationException &&
                caught !is kotlinx.coroutines.TimeoutCancellationException) throw caught
            0.5f
        }
    var currentBrightness by remember { mutableFloatStateOf(initialBrightness) }
    // Unified volume/brightness overlay state
    // mode == null means "overlay not shown"; AdjustMode.VOLUME/BRIGHTNESS picks icon + bar fill source
    var showAdjustOverlay by remember { mutableStateOf(false) }
    var adjustMode by remember { mutableStateOf<AdjustMode?>(null) }
    // overlayHideTrigger increments on every pointer-up of a DRAG_VOLUME/DRAG_BRIGHTNESS gesture.
    // The LaunchedEffect keyed on it auto-cancels the prior coroutine and starts a fresh 2s countdown.
    var overlayHideTrigger by remember { mutableIntStateOf(0) }
    LaunchedEffect(overlayHideTrigger) {
        if (overlayHideTrigger > 0) {
            delay(2000)
            showAdjustOverlay = false
        }
    }

    // Double-tap seek visual feedback (YouTube style)
    var seekOverlayDirection by remember { mutableStateOf<SeekDirection?>(null) }
    var seekOverlaySeconds by remember { mutableIntStateOf(0) }
    var seekOverlayTrigger by remember { mutableIntStateOf(0) }
    LaunchedEffect(seekOverlayTrigger) {
        if (seekOverlayTrigger > 0 && seekOverlayDirection != null) {
            delay(750)
            seekOverlayDirection = null
            seekOverlaySeconds = 0
        }
    }

    // Overlays
    var showEpisodesDrawer by remember { mutableStateOf(false) }
    var playbackError by remember { mutableStateOf<String?>(null) }
    // Streams that already failed this session, so a dead host is not retried.
    var failedStreamUrls by remember { mutableStateOf<Set<String>>(emptySet()) }
    // Short trail of what the player did for this stream, attached to a failure
    // report so the issue carries the steps without a reproduction.
    val playbackSteps = remember { mutableStateListOf<String>() }

    // Back closes an open drawer first; only then does it leave
    // landscape or the player, so one press never throws away both.
    BackHandler {
        when {
            showEpisodesDrawer -> showEpisodesDrawer = false
            !isPortrait -> isPortrait = true
            else -> onBack()
        }
    }

    // Only whether the landscape seek bar is being dragged lives here, so the
    // controls do not auto-hide under the finger; the drag itself is local to
    // the shared PlayerSeekBar.
    var isDraggingSlider by remember { mutableStateOf(false) }

    // Active media tracking (allows switching episodes without leaving screen)
    // The player identity is source-less: a download row id may carry
    // "-ext", but position, continue watching and the session all key
    // on the canonical episode id.
    // Saveable, not plain remember: switching episode inside the
    // player changes these, and process death must restore the
    // episode actually playing, not the navigation arguments of
    // the episode the player was first opened with.
    var activeId by rememberSaveable {
        mutableStateOf(MediaIds.canonicalMediaId(mediaId))
    }
    var activeTitle by rememberSaveable { mutableStateOf(title) }
    var activeLocalFilePath by rememberSaveable { mutableStateOf(localFilePath) }
    var loadedMediaId by remember { mutableStateOf<String?>(null) }
    val latestActiveId by rememberUpdatedState(activeId)
    val latestActiveTitle by rememberUpdatedState(activeTitle)
    val latestLoadedMediaId by rememberUpdatedState(loadedMediaId)

    val downloadsList by viewModel.downloads.collectAsStateWithLifecycle(initialValue = emptyList())
    val activeTvInfo = remember(activeId) { MediaIds.parseTvMediaId(activeId) }
    val parentId = activeTvInfo?.parentId ?: MediaIds.canonicalMediaId(activeId)
    val seriesEpisodes = remember(downloadsList, parentId) {
        downloadsList.filter { it.mediaId == parentId && it.status == "completed" }
    }

    val isTv = activeTvInfo != null
    val currentSeason = activeTvInfo?.season ?: 1
    val currentEpisode = activeTvInfo?.episode ?: 1

    // A download started from the player must carry the same poster a
    // download from the detail page carries, or it lands in Downloads
    // poster-less. The session poster wins at the call site; this is
    // the fallback from an earlier download of the same work.
    fun playerPosterPath(
        downloads: List<com.aria.stream.data.local.DownloadEntity>, parentId: String
    ): String =
        downloads.firstOrNull {
            it.mediaId == parentId && it.posterPath.isNotBlank()
        }?.posterPath ?: ""

    var selectedSeason by remember(activeId) {
        mutableIntStateOf(currentSeason)
    }

    // Every work here is an extension work (a direct extension title
    // or a MAL work played through one): its episodes come from the
    // extension session, never from a catalog lookup.
    val isExtensionPlayback = activeId.startsWith("ext_")
    val extensionSession = if (isExtensionPlayback) {
        com.aria.stream.extensions.ExtensionHost.playbackSession
            ?.takeIf { it.parentId == parentId }
    } else {
        null
    }
    // A MAL work's source slot offers the installed anime
    // extensions (the same list its detail page offers) for an
    // explicit manual switch. A direct extension work keeps a static
    // tag instead.
    val extensionProviders by com.aria.stream.extensions.ExtensionHost.providers
        .collectAsStateWithLifecycle()
    val installedExtensions by com.aria.stream.extensions.ExtensionHost.installed
        .collectAsStateWithLifecycle()
    // A declared MAL id on a direct extension work is for AniSkip
    // only; the MAL source-switch slot belongs to ext_mal works.
    val isMalPlayback = parentId.startsWith("ext_mal")
    val malProviders = remember(extensionProviders, isMalPlayback) {
        if (isMalPlayback) {
            com.aria.stream.mal.MalMatching.animeProviders(extensionProviders)
        } else {
            emptyList()
        }
    }
    val playerAvailableSeasons = remember(extensionSession) {
        extensionSession?.episodes
            ?.map { it.season ?: 1 }?.distinct()?.sorted().orEmpty()
    }

    // Filler flags are numbered across the whole series, so the
    // player needs the earlier seasons' episode counts to place them
    // on this season's rows. The MAL id (the session's own, or the
    // ext_mal parent's) keys the lookup, negated the way the MAL
    // detail page keys it.
    var fillerByAbsolute by remember(parentId) {
        mutableStateOf<Map<Int, String>>(emptyMap())
    }
    val fillerMalId = extensionSession?.malId?.takeIf { it > 0 }
        ?: parentId.removePrefix("ext_mal").toIntOrNull()?.takeIf { it > 0 }
        ?: 0
    LaunchedEffect(parentId, isTv, activeTitle, fillerMalId) {
        if (isTv && fillerMalId > 0) {
            // A blank or placeholder title would be remembered as
            // "this show has no filler" for the id, so it is only
            // asked once there is a real title.
            val title = activeTitle.substringBefore(" - ").trim()
            if (title.length >= 3) {
                fillerByAbsolute = viewModel.fillerFor(-fillerMalId, title)
            }
        }
    }
    // Specials (season 0) are not part of the filler list's
    // numbering, and counting them shifted every tag by four
    // episodes on Bleach. Earlier seasons are counted from the
    // session's own episode list.
    val episodesBeforeSeason = remember(selectedSeason, extensionSession) {
        extensionSession?.episodes.orEmpty()
            .filter { (it.season ?: 1) in 1 until selectedSeason }
            .distinctBy { (it.season ?: 1) to it.episode }
            .size
    }

    val episodesList: List<PlayerEpisodeItem> = remember(
        isTv, parentId, selectedSeason, seriesEpisodes, extensionSession
    ) {
        if (!isTv) emptyList()
        else if (extensionSession != null && extensionSession.episodes.isNotEmpty()) {
            // The extension's own episodes, in the order the viewer
            // chose on its detail page, stills and titles included.
            val ordered = extensionSession.episodes
                .filter { (it.season ?: 1) == selectedSeason }
                .sortedBy { it.episode ?: Int.MAX_VALUE }
            val shown = if (
                com.aria.stream.extensions.ExtensionHost
                    .episodesReversed(context, extensionSession.providerName)
            ) {
                ordered.reversed()
            } else {
                ordered
            }
            // Unnumbered episodes take their position in the
            // ordered list as a temporary number, so rows, ids and
            // the next-episode switch tell them apart; the
            // episode's own data still fetches its links.
            val displayNumbers = com.aria.stream.extensions.ExtensionHost
                .displayNumbers(ordered)
            val numberByData = ordered.mapIndexed { index, ep ->
                ep.data to displayNumbers[index]
            }.toMap()
            shown.map { ep ->
                val epSeason = ep.season ?: 1
                val epNum = ep.episode ?: numberByData[ep.data] ?: 1
                val epId = com.aria.stream.extensions.ExtensionHost
                    .mediaIdFor(parentId, epSeason, epNum, true)
                val dl = seriesEpisodes.find {
                    it.season == epSeason && it.episode == epNum
                }
                PlayerEpisodeItem(
                    id = epId,
                    season = epSeason,
                    episode = epNum,
                    title = ep.name?.takeIf { it.isNotBlank() }
                        ?: "الحلقة $epNum",
                    overview = ep.description.orEmpty(),
                    stillPath = ep.posterUrl,
                    localFilePath = dl?.localFilePath ?: "",
                    streamUrl = "",
                    isDownloaded = dl != null,
                    extensionData = ep.data
                )
            }
        } else if (seriesEpisodes.isNotEmpty()) {
            seriesEpisodes
                .filter { it.season == selectedSeason || selectedSeason == 0 }
                .sortedBy { it.episode }
                .map { dl ->
                    PlayerEpisodeItem(
                        id = dl.id,
                        season = dl.season,
                        episode = dl.episode,
                        title = dl.title,
                        localFilePath = dl.localFilePath,
                        streamUrl = "",
                        isDownloaded = true
                    )
                }
        } else {
            emptyList()
        }
    }

    // The episode he opened decides where the list starts: the window opens on the
    // batch that holds it, so episode 300 of a long season costs one batch instead
    // of every episode before it. Older batches load upwards, newer ones downwards.
    // The portrait tab and the landscape drawer share this one window.
    val currentEpisodeIdxInList = remember(episodesList, activeId, currentSeason, currentEpisode) {
        episodesList.indexOfFirst {
            it.id == activeId || (it.season == currentSeason && it.episode == currentEpisode)
        }
    }
    val episodeWindow = remember(selectedSeason, currentEpisodeIdxInList, episodesList.isNotEmpty()) {
        EpisodeWindow(seedIndex = currentEpisodeIdxInList, total = episodesList.size)
    }
    val windowStart = episodeWindow.start.coerceAtMost(episodesList.size)
    val windowEnd = episodeWindow.end.coerceAtMost(episodesList.size)
    val visibleEpisodes = remember(episodesList, windowStart, windowEnd) {
        if (windowEnd > windowStart) episodesList.subList(windowStart, windowEnd) else emptyList()
    }
    val currentEpisodeIdxInSlice =
        if (currentEpisodeIdxInList in windowStart until windowEnd) {
            currentEpisodeIdxInList - windowStart
        } else {
            -1
        }

    // Log WATCHED activity once when the player screen is entered
    LaunchedEffect(Unit) {
        if (title.isNotBlank()) {
            viewModel.logActivity("WATCHED", title)
        }
    }

    // Auto-hide controls
    LaunchedEffect(showControls, isPlaying, showEpisodesDrawer, isDraggingSlider, landscapeQualityMenuExpanded) {
        if (showControls && isPlaying && !showEpisodesDrawer && !isDraggingSlider && !landscapeQualityMenuExpanded) {
            delay(4000)
            showControls = false
        }
    }

    // The system status bar follows the controls overlay. Re-applied on every popup
    // (quality menu, drawers) so a menu can never leave the bar stuck on screen.
    LaunchedEffect(isPortrait, showControls, showEpisodesDrawer, landscapeQualityMenuExpanded, isSpeedUp) {
        val act = activity ?: return@LaunchedEffect
        val controller = WindowInsetsControllerCompat(act.window, act.window.decorView)
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        val chromeWanted = isPortrait || showControls || showEpisodesDrawer || landscapeQualityMenuExpanded
        val navWanted = chromeWanted || isSpeedUp
        if (navWanted) {
            controller.show(WindowInsetsCompat.Type.navigationBars())
        } else {
            controller.hide(WindowInsetsCompat.Type.navigationBars())
        }
        // The long-press speed gesture must not pull the status bar back down.
        if (chromeWanted) {
            controller.show(WindowInsetsCompat.Type.statusBars())
        } else {
            controller.hide(WindowInsetsCompat.Type.statusBars())
        }
    }

    // Immersive sticky status bar: a transient reveal, a dialog or a toast can
    // bring it back; while the chrome is not wanted it is put away again.
    LaunchedEffect(isPortrait, showControls, showEpisodesDrawer, landscapeQualityMenuExpanded) {
        val act = activity ?: return@LaunchedEffect
        val chromeWanted = isPortrait || showControls || showEpisodesDrawer || landscapeQualityMenuExpanded
        if (chromeWanted) return@LaunchedEffect
        val controller = WindowInsetsControllerCompat(act.window, act.window.decorView)
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        while (true) {
            delay(3000)
            controller.hide(WindowInsetsCompat.Type.statusBars())
        }
    }

    var isStreamLoading by remember { mutableStateOf(false) }
    // Rebuilding an extension session after process death can fail;
    // the failure lives inside the player with retry/back, never as a
    // toast over an empty screen.
    var sessionRestoreError by remember(activeId) { mutableStateOf<String?>(null) }
    var playerRetryTick by remember { mutableIntStateOf(0) }
    var streamResolutionText by remember { mutableStateOf("") }
    var availableVideoFiles by remember { mutableStateOf<List<VideoFile>>(emptyList()) }
    var selectedVideoFile by remember { mutableStateOf<VideoFile?>(null) }
    // Which source the streams on screen came from: the download
    // button depends on it.
    var streamOrigin by remember { mutableStateOf("") }
    // Extension download choices, when more than one file can be
    // downloaded: the shared quality sheet picks, never a silent
    // grab of whatever happens to be playing.
    var extensionDownloadChoices by remember {
        mutableStateOf<List<VideoFile>?>(null)
    }

    // Setup ExoPlayer
    val exoPlayer = remember {
        val extractorsFactory = androidx.media3.extractor.DefaultExtractorsFactory()
        val mediaSourceFactory = androidx.media3.exoplayer.source.DefaultMediaSourceFactory(context, extractorsFactory)
        ExoPlayer.Builder(context)
            .setMediaSourceFactory(mediaSourceFactory)
            // Own the audio focus like every other video app: a call or
            // another app pauses/ducks us instead of mixing sounds, and
            // unplugging headphones pauses instead of blasting the speaker.
            .setAudioAttributes(
                androidx.media3.common.AudioAttributes.Builder()
                    .setUsage(androidx.media3.common.C.USAGE_MEDIA)
                    .setContentType(androidx.media3.common.C.AUDIO_CONTENT_TYPE_MOVIE)
                    .build(),
                true,
            )
            .setHandleAudioBecomingNoisy(true)
            // Time-to-first-frame matters more than a deep buffer here: start on the
            // first segment that arrives and fill the rest in behind playback.
            .setLoadControl(
                androidx.media3.exoplayer.DefaultLoadControl.Builder()
                    .setBufferDurationsMs(
                        15_000, // min buffer
                        60_000, // max buffer
                        500,    // buffer needed to start
                        1_000   // buffer needed after a rebuffer
                    )
                    // Keep the last stretch behind the playhead in
                    // memory: the default back buffer is zero, so a
                    // ten-second rewind discarded what had just
                    // played and loaded it all over again.
                    .setBackBuffer(
                        com.aria.stream.ui.components.player
                            .PLAYER_BACK_BUFFER_MS,
                        true // retain from the keyframe before it
                    )
                    .build()
            )
            .build()
            .apply {
                playWhenReady = true
            }
    }


    // Wall clock of the tap that started this stream, for the watch log's
    // time-to-first-frame number. Nothing is shown on screen.
    var playRequestedAt by remember { mutableStateOf(0L) }

    fun playStreamFile(
        videoFile: VideoFile,
        seekPos: Long = -1L,
        preservePause: Boolean = false
    ) {
        // A quality switch keeps the viewer's pause; a fresh play
        // (opening, retry, next candidate) starts playing.
        val resumePlaying = !preservePause || exoPlayer.playWhenReady
        playbackError = null
        playbackSteps.clear()
        playbackSteps.add("tap ${videoFile.resolution}p ${videoFile.streamType}")
        playRequestedAt = System.currentTimeMillis()
        selectedVideoFile = videoFile
        streamResolutionText = com.aria.stream.utils.QualityLabels
            .streamResolutionText(videoFile.sizeString, videoFile.resolution)
        val resolvedUrl = videoFile.url
        val resolvedHeaders = videoFile.headers

        // A source that asks for its own User-Agent keeps it: the CDN answers 403
        // to anything else, and that includes the AES key request.
        val sourceUa = resolvedHeaders?.entries
            ?.firstOrNull { it.key.equals("User-Agent", ignoreCase = true) }
            ?.value
        val httpDataSourceFactory = androidx.media3.datasource.DefaultHttpDataSource.Factory()
            .setUserAgent(sourceUa ?: "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36")
            .setAllowCrossProtocolRedirects(true)
            // Arabic hosts answer slowly but still answer: give the
            // connection room, and fail with a visible error instead of hanging.
            .setConnectTimeoutMs(15_000)
            .setReadTimeoutMs(20_000)
        resolvedHeaders?.let { headers ->
            httpDataSourceFactory.setDefaultRequestProperties(headers)
        }
        val dataSourceFactory: androidx.media3.datasource.DataSource.Factory =
            androidx.media3.datasource.DefaultDataSource.Factory(
                context, httpDataSourceFactory
            )

        val mediaItemBuilder = MediaItem.Builder().setUri(Uri.parse(resolvedUrl))
        val isMpd = resolvedUrl.contains(".mpd") || resolvedUrl.contains("/dash/")
        if (isMpd) {
            mediaItemBuilder.setMimeType(androidx.media3.common.MimeTypes.APPLICATION_MPD)
        }

        val mediaSource = if (resolvedUrl.contains(".m3u8")) {
            androidx.media3.exoplayer.hls.HlsMediaSource.Factory(dataSourceFactory)
                .createMediaSource(mediaItemBuilder.build())
        } else if (isMpd) {
            androidx.media3.exoplayer.dash.DashMediaSource.Factory(dataSourceFactory)
                .createMediaSource(mediaItemBuilder.build())
        } else {
            androidx.media3.exoplayer.source.ProgressiveMediaSource.Factory(dataSourceFactory)
                .createMediaSource(mediaItemBuilder.build())
        }

        exoPlayer.setMediaSource(mediaSource)
        playbackSteps.add("prepare")
        exoPlayer.seekTo(if (seekPos >= 0L) seekPos else 0L)
        exoPlayer.playWhenReady = resumePlaying
        exoPlayer.prepare()
        loadedMediaId = activeId
        if (resumePlaying) exoPlayer.play() else exoPlayer.pause()
    }

    fun persistCurrentProgress() {
        val position = exoPlayer.currentPosition.coerceAtLeast(0L)
        // The duration is stored beside the position: a DASH download is an
        // .mpd plus chunks, and nothing can read its length off the file, which
        // is why the progress bar on the downloaded rows stopped appearing.
        val duration = exoPlayer.duration
        com.aria.stream.data.local.PlaybackPositionStore.put(activeId, position, duration)
        viewModel.updatePlaybackProgress(
            rawMediaId = activeId,
            playbackTitle = activeTitle,
            positionMs = position,
            durationMs = exoPlayer.duration
        )
    }

    fun switchEpisode(rawNewId: String, newTitle: String, newLocalPath: String) {
        val newId = MediaIds.canonicalMediaId(rawNewId)
        if (newId == activeId && newLocalPath == activeLocalFilePath) return

        if (loadedMediaId == activeId) {
            persistCurrentProgress()
        }

        // The target episode's own resume position is never deleted
        // for merely sitting near the outgoing one: two episodes
        // paused at a similar minute are both real progress.
        activeId = newId
        activeTitle = newTitle
        activeLocalFilePath = newLocalPath
        availableVideoFiles = emptyList()
        selectedVideoFile = null
    }

    // Switching episode inside an extension title resolves the new
    // episode's links through the same extension and swaps the
    // session, so the player never falls through to another source.
    var extensionSwitching by remember { mutableStateOf(false) }
    // A failed episode switch stays in the player with a retry,
    // instead of a toast over the episode that is still playing.
    var extensionSwitchError by remember {
        mutableStateOf<Pair<PlayerEpisodeItem, String>?>(null)
    }
    fun switchExtensionEpisode(item: PlayerEpisodeItem) {
        val session = com.aria.stream.extensions.ExtensionHost.playbackSession
            ?.takeIf { it.parentId == parentId } ?: return
        // The episode's own data names it exactly, unnumbered
        // episodes included; season/number is the fallback.
        val episode = session.episodes.firstOrNull {
            item.extensionData.isNotBlank() && it.data == item.extensionData
        } ?: session.episodes.firstOrNull {
            (it.season ?: 1) == item.season && it.episode == item.episode
        } ?: run {
            val ordered = session.episodes
                .filter { (it.season ?: 1) == item.season }
                .sortedBy { it.episode ?: Int.MAX_VALUE }
            val numbers = com.aria.stream.extensions.ExtensionHost
                .displayNumbers(ordered)
            ordered.getOrNull(numbers.indexOf(item.episode))
        } ?: return
        if (extensionSwitching || item.id == activeId) return
        extensionSwitching = true
        scope.launch {
            com.aria.stream.extensions.ExtensionHost.manager(context)
                .loadLinks(session.providerName, episode.data)
                .onSuccess { links ->
                    val files = links.streams
                        .map {
                            com.aria.stream.extensions.ExtensionHost
                                .streamToVideoFile(it, item.season, item.episode)
                        }
                        .sortedByDescending { it.resolution }
                    if (files.isEmpty()) {
                        extensionSwitchError = item to
                            "لم يُرجع ${session.extensionLabel} روابط تشغيل لهذه الحلقة"
                    } else {
                        extensionSwitchError = null
                        val nextSession = session.copy(
                            mediaId = MediaIds.canonicalMediaId(item.id),
                            season = item.season,
                            episode = item.episode,
                            files = files,
                        )
                        com.aria.stream.extensions.ExtensionHost.playbackSession = nextSession
                        com.aria.stream.extensions.ExtensionHost
                            .rememberSession(context, nextSession)
                        val baseSeriesTitle = activeTitle.substringBefore(" - ")
                        val newTitle = if (item.title.contains("الحلقة")) {
                            "$baseSeriesTitle - ${item.title}"
                        } else {
                            "$baseSeriesTitle - الموسم ${item.season} الحلقة ${item.episode}"
                        }
                        switchEpisode(item.id, newTitle, item.localFilePath)
                    }
                }
                .onFailure {
                    extensionSwitchError = item to
                        com.aria.stream.extensions.ExtensionHost
                            .errorMessage(it)
                }
            extensionSwitching = false
        }
    }

    // Manual source switch for a MAL work, from the player's
    // source slot: the same episode is re-resolved through the
    // chosen extension's saved match (MalMatchStore -> loadDetail
    // -> pickEpisode -> loadLinks). Failure says so and stays on
    // the current source; nothing ever switches on its own.
    var malSourceSwitching by remember { mutableStateOf(false) }
    fun switchMalSource(
        provider: com.aria.stream.extensions.ExtensionProviderInfo,
    ) {
        val host = com.aria.stream.extensions.ExtensionHost
        val session = host.playbackSession
            ?.takeIf { it.parentId == parentId }
        val label = host.labelFor(
            provider, extensionProviders, installedExtensions
        )
        val malId = session?.malId?.takeIf { it > 0 }
            ?: parentId.removePrefix("ext_mal").toIntOrNull() ?: 0
        if (malSourceSwitching || session == null || malId == 0) {
            if (session == null) {
                Toast.makeText(
                    context,
                    "المصدر الحالي غير جاهز للتبديل، ارجع إلى صفحة التفاصيل وشغّل من جديد",
                    Toast.LENGTH_LONG
                ).show()
            }
            return
        }
        if (provider.providerName == session.providerName) return
        malSourceSwitching = true
        scope.launch {
            try {
                val match = com.aria.stream.mal.MalMatchStore
                    .saved(context, malId, provider.providerName)
                    ?: throw com.aria.stream.utils.UserMessageException(
                        "لا توجد مطابقة محفوظة لهذا العمل لدى $label، " +
                            "اختر العمل لديها من صفحة التفاصيل أولًا"
                    )
                val manager = host.manager(context)
                val detail = manager
                    .loadDetail(provider.providerName, match.detailUrl)
                    .getOrElse {
                        throw com.aria.stream.utils.UserMessageException(
                            host.errorMessage(it)
                        )
                    }
                val picked = if (isTv) {
                    com.aria.stream.mal.MalMatching
                        .pickEpisode(detail.episodes, currentEpisode)
                } else {
                    null
                }
                if (isTv && picked == null) {
                    throw com.aria.stream.utils.UserMessageException(
                        "هذه الحلقة غير موجودة لدى $label"
                    )
                }
                val data = picked?.data ?: detail.dataUrl ?: detail.url
                val links = manager
                    .loadLinks(provider.providerName, data)
                    .getOrElse {
                        throw com.aria.stream.utils.UserMessageException(
                            host.errorMessage(it)
                        )
                    }
                val files = links.streams
                    .map {
                        host.streamToVideoFile(
                            it,
                            if (isTv) currentSeason else 0,
                            if (isTv) currentEpisode else 0
                        )
                    }
                    .sortedByDescending { it.resolution }
                if (files.isEmpty()) {
                    throw com.aria.stream.utils.UserMessageException(
                        "لم يُرجع $label روابط تشغيل لهذه الحلقة"
                    )
                }
                val nextSession = session.copy(
                    providerName = provider.providerName,
                    extensionLabel = label,
                    files = files,
                    detailUrl = match.detailUrl,
                    episodes = com.aria.stream.mal.MalMatching
                        .orderedEpisodes(detail.episodes)
                        .map { it.copy(season = 1) },
                    group = picked?.group,
                )
                host.playbackSession = nextSession
                // rememberSession writes lastProvider for the work;
                // the explicit put keeps the same fact even if the
                // session shape changes later.
                host.rememberSession(context, nextSession)
                com.aria.stream.data.local.WorkRefStore.putAsync(
                    context,
                    com.aria.stream.data.local.WorkRefEntity(
                        parentId = parentId,
                        kind = "mal",
                        providerName = provider.providerName,
                        detailUrl = match.detailUrl,
                        malId = malId,
                        title = session.title,
                        posterUrl = session.posterUrl,
                        mediaType = if (isTv) "tv" else "movie",
                        lastProvider = provider.providerName,
                        group = picked?.group.orEmpty(),
                        extensionLabel = label,
                        lastSeason = if (isTv) currentSeason else 0,
                        lastEpisode = if (isTv) currentEpisode else 0
                    )
                )
                // Resume where he is, through the new source's links.
                persistCurrentProgress()
                playerRetryTick++
                Toast.makeText(
                    context, "تم التبديل إلى $label", Toast.LENGTH_SHORT
                ).show()
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException &&
                    e !is kotlinx.coroutines.TimeoutCancellationException
                ) throw e
                Toast.makeText(
                    context,
                    userMessageFor(e, "تعذر التبديل إلى $label") +
                        " — بقيت على المصدر الحالي",
                    Toast.LENGTH_LONG
                ).show()
            } finally {
                malSourceSwitching = false
            }
        }
    }

    // One extension file into the download queue, tagged with the
    // extension's name. The quality sheet and the single-file path
    // both land here.
    fun startExtensionDownload(file: VideoFile) {
        val session = com.aria.stream.extensions.ExtensionHost
            .playbackSession?.takeIf { it.mediaId == activeId }
        val dlSeason = if (file.season > 0) file.season else currentSeason
        val dlEpisode = if (file.episode > 0) file.episode else currentEpisode
        viewModel.requestDownload(
            mediaId = session?.parentId ?: parentId,
            title = session?.title
                ?: activeTitle.split(" - ").firstOrNull()?.trim()
                ?: activeTitle,
            posterPath = session?.posterUrl?.takeIf { it.isNotBlank() }
                ?: playerPosterPath(downloadsList, parentId),
            stillPath = "",
            mediaType = if (activeTvInfo != null) "tv" else "movie",
            season = if (activeTvInfo != null) dlSeason else 0,
            episode = if (activeTvInfo != null) dlEpisode else 0,
            quality = com.aria.stream.utils.QualityLabels
                .qualityText(file.sizeString, file.resolution)
                ?: "جودة غير محددة",
            customUrl = file.url,
            customHeaders = file.headers,
            source = streamOrigin,
            expectedSizeBytes = file.size
        )
        Toast.makeText(context, "بدأ التنزيل", Toast.LENGTH_SHORT).show()
    }

    // Auto-play the next episode (1.4.3 setting): the same switch the
    // next-episode button makes, fired by STATE_ENDED when the setting is
    // on. Kept in rememberUpdatedState because the player listener below
    // is registered once and would otherwise capture a stale episode list.
    var autoNextFiredFor by remember { mutableStateOf<String?>(null) }
    // Returning to an episode that once auto-advanced must be able
    // to auto-advance again when it ends a second time.
    LaunchedEffect(activeId) {
        if (autoNextFiredFor != null && autoNextFiredFor != activeId) {
            autoNextFiredFor = null
        }
    }
    val latestAutoPlayNext by rememberUpdatedState {
        if (isTv &&
            com.aria.stream.utils.PlaybackSettings.autoPlayNextEpisode(context) &&
            autoNextFiredFor != activeId
        ) {
            val fromList = episodesList
                .filter { it.episode > currentEpisode && it.season == currentSeason }
                .minByOrNull { it.episode }
            val nextEp = fromList ?: seriesEpisodes
                .filter { it.episode > currentEpisode && it.season == currentSeason }
                .minByOrNull { it.episode }
                ?.let { dl ->
                    PlayerEpisodeItem(
                        id = dl.id,
                        season = dl.season,
                        episode = dl.episode,
                        title = dl.title,
                        localFilePath = dl.localFilePath,
                        isDownloaded = true
                    )
                }
            if (nextEp != null) {
                autoNextFiredFor = activeId
                if (isExtensionPlayback) {
                    switchExtensionEpisode(nextEp)
                } else {
                    val baseSeriesTitle = activeTitle.substringBefore(" - ")
                    val newTitle = "$baseSeriesTitle - الموسم ${nextEp.season} الحلقة ${nextEp.episode}"
                    switchEpisode(nextEp.id, newTitle, nextEp.localFilePath)
                }
            }
        }
    }

    // --- Pause on app background via lifecycle ---
    DisposableEffect(lifecycleOwner, exoPlayer) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                if (exoPlayer.isPlaying) exoPlayer.pause()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // Attach ExoPlayer listener to track buffering / loading state
    DisposableEffect(exoPlayer) {
        val listener = object : androidx.media3.common.Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == androidx.media3.common.Player.STATE_ENDED) {
                    latestAutoPlayNext()
                }
                isBuffering = (playbackState == androidx.media3.common.Player.STATE_BUFFERING)
                if (playbackState == androidx.media3.common.Player.STATE_READY &&
                    playRequestedAt > 0L
                ) {
                    val ttff = System.currentTimeMillis() - playRequestedAt
                    playRequestedAt = 0L
                    val file = selectedVideoFile ?: return
                    val sourceName = streamOrigin.ifBlank { "غير معروف" }
                    val quality = if (file.resolution > 0) "${file.resolution}p" else "غير معروفة"
                    viewModel.notePlayback(sourceName, quality, ttff)
                }
            }
            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
            }

            // A dead host has to say so, with the source that owns the line, instead
            // of leaving the viewer on a spinner.
            override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                val failedFile = selectedVideoFile
                // The site is taken from the stream's host.
                val failedHost = failedFile?.url?.let { mediaHost(it) }.orEmpty()
                val source = failedHost.ifBlank {
                    streamOrigin.ifBlank { "المصدر" }
                }
                val cause = error.cause
                val status = (cause as? androidx.media3.datasource.HttpDataSource
                    .InvalidResponseCodeException)?.responseCode
                // One line, the site and the reason. No theory, no comforting.
                val reason = when {
                    status == 403 -> "الموقع رفض الطلب (403)"
                    status != null -> "ردّ الموقع بخطأ HTTP $status"
                    error.errorCode == androidx.media3.common.PlaybackException.ERROR_CODE_TIMEOUT ->
                        "لا يوجد رد في الوقت المحدد"
                    cause is java.net.UnknownHostException -> "تعذّر الوصول إلى المضيف"
                    error.errorCode == androidx.media3.common.PlaybackException
                        .ERROR_CODE_IO_NETWORK_CONNECTION_FAILED -> "تعذّر الاتصال بالمضيف"
                    else -> error.errorCodeName
                }
                // One bad line is not the end: try the next candidate of the same
                // source before saying anything on screen. Another host first: the
                // hosts behave differently, and one that refuses this phone says
                // nothing about the one next to it in the same list.
                val unused = availableVideoFiles.filter {
                    it.url != failedFile?.url && it.url !in failedStreamUrls
                }
                val otherHost = failedFile?.let { failed ->
                    val failedHostName = mediaHost(failed.url)
                    unused.firstOrNull { mediaHost(it.url) != failedHostName }
                }
                val next = unused.firstOrNull()
                if (failedFile != null) {
                    failedStreamUrls = failedStreamUrls + failedFile.url
                    // The host is in the trail on every failure, so a report says
                    // which one refused instead of just "the source failed".
                    playbackSteps.add("fail $source http=${status ?: "-"}")
                    viewModel.notePlaybackFailure(failedFile.url, source, reason)
                }
                // The detail goes to the issue route the downloads already use;
                // the screen only says which site failed and why.
                com.aria.stream.utils.CrashReporter.nonFatal(
                    IllegalStateException(
                        "playback failed: $reason (host=$source code=${error.errorCode})"
                    ),
                    "playback failure | url=${failedFile?.url.orEmpty()} | host=$source | " +
                        "source=${streamOrigin.ifBlank { "-" }} | http=${status ?: "-"} | " +
                        "quality=${failedFile?.resolution ?: 0}p | " +
                        "steps=${playbackSteps.joinToString(" > ")}"
                )
                // A different host from the list already in hand costs no
                // request, so it is tried before the next candidate.
                if (otherHost != null) {
                    playbackSteps.add("host switch ${mediaHost(otherHost.url)}")
                    playStreamFile(otherHost, seekPos = exoPlayer.currentPosition)
                    return
                }
                if (next != null) {
                    playStreamFile(next, seekPos = exoPlayer.currentPosition)
                    return
                }
                // Shown inside the player with retry/back below;
                // no toast over a black screen on top of it.
                playbackError = "تعذر التشغيل من $source: $reason"
            }
        }
        exoPlayer.addListener(listener)
        onDispose {
            exoPlayer.removeListener(listener)
        }
    }

    /**
     * Rebuilds the extension session from the saved work description
     * after process death (or when the in-memory session belongs to
     * another work): wait for extensions to finish loading, reload
     * the detail page through the same provider, pick the same
     * episode, and resolve fresh links. No stream link is ever read
     * from storage, and no other source is tried instead.
     */
    suspend fun restoreExtensionSession(
    ): com.aria.stream.extensions.ExtensionHost.PlaybackSession {
        val host = com.aria.stream.extensions.ExtensionHost
        val loaded = withTimeoutOrNull(30_000L) {
            host.loadFinished.first { it }
        }
        if (loaded == null) {
            throw com.aria.stream.utils.UserMessageException(
                "ما تزال الإضافات تُحمَّل، حاول مرة أخرى بعد لحظات"
            )
        }
        val ref = com.aria.stream.data.local.WorkRefStore.get(context, parentId)
            ?: throw com.aria.stream.utils.UserMessageException(
                "لم يتم العثور على وصف هذا العمل، ارجع إلى صفحة التفاصيل وشغّل من جديد"
            )
        val malId = ref.malId.takeIf { it > 0 }
            ?: parentId.removePrefix("ext_mal").toIntOrNull() ?: 0
        // Only an ext_mal parent restores through MAL matching. A
        // direct extension work keeps its own season/group episode
        // selection; its declared MAL id serves AniSkip alone.
        val isMalWork = parentId.startsWith("ext_mal")
        val provider = ref.lastProvider.ifBlank { ref.providerName }
        if (provider.isBlank()) {
            throw com.aria.stream.utils.UserMessageException(
                "آخر مصدر لهذا العمل غير معروف، ارجع إلى صفحة التفاصيل واختر مصدرًا"
            )
        }
        val detailUrl = if (isMalWork && malId > 0) {
            com.aria.stream.mal.MalMatchStore.saved(context, malId, provider)
                ?.detailUrl?.takeIf { it.isNotBlank() } ?: ref.detailUrl
        } else {
            ref.detailUrl
        }
        if (detailUrl.isBlank()) {
            throw com.aria.stream.utils.UserMessageException(
                "لم يتم العثور على صفحة العمل لدى المصدر، ارجع إلى صفحة التفاصيل وشغّل من جديد"
            )
        }
        val manager = host.manager(context)
        val detail = manager.loadDetail(provider, detailUrl).getOrElse {
            throw com.aria.stream.utils.UserMessageException(host.errorMessage(it))
        }
        val season = if (isTv) currentSeason else 0
        val episode = if (isTv) currentEpisode else 0
        val picked = when {
            !isTv -> null
            isMalWork -> com.aria.stream.mal.MalMatching
                .pickEpisode(detail.episodes, episode)
            else -> {
                val inGroup = if (ref.group.isNotBlank()) {
                    detail.episodes.filter { it.group == ref.group }
                        .ifEmpty { detail.episodes }
                } else {
                    detail.episodes
                }
                inGroup.firstOrNull {
                    (it.season ?: 1) == season && it.episode == episode
                } ?: run {
                    // Unnumbered episodes resume by the temporary
                    // number their position gave them.
                    val ordered = inGroup
                        .filter { (it.season ?: 1) == season }
                        .sortedBy { it.episode ?: Int.MAX_VALUE }
                    val numbers = host.displayNumbers(ordered)
                    ordered.getOrNull(numbers.indexOf(episode))
                }
            }
        }
        if (isTv && picked == null) {
            throw com.aria.stream.utils.UserMessageException(
                "هذه الحلقة غير موجودة لدى هذا المصدر"
            )
        }
        val data = picked?.data ?: detail.dataUrl ?: detail.url
        val links = manager.loadLinks(provider, data).getOrElse {
            throw com.aria.stream.utils.UserMessageException(host.errorMessage(it))
        }
        val files = links.streams
            .map { host.streamToVideoFile(it, season, episode) }
            .sortedByDescending { it.resolution }
        if (files.isEmpty()) {
            throw com.aria.stream.utils.UserMessageException(
                "لم يُرجع المصدر روابط تشغيل لهذا العنصر"
            )
        }
        val label = ref.extensionLabel.ifBlank {
            val providers = host.providers.value
            val internalName = providers
                .firstOrNull { it.providerName == provider }?.extensionInternalName
            host.installed.value.firstOrNull { it.internalName == internalName }?.name
                ?: provider
        }
        val session = com.aria.stream.extensions.ExtensionHost.PlaybackSession(
            mediaId = activeId,
            parentId = parentId,
            title = ref.title.ifBlank { activeTitle.substringBefore(" - ").trim() },
            providerName = provider,
            extensionLabel = label,
            posterUrl = ref.posterUrl,
            season = season,
            episode = episode,
            isTv = isTv,
            files = files,
            detailUrl = detailUrl,
            episodes = if (isMalWork) {
                com.aria.stream.mal.MalMatching.orderedEpisodes(detail.episodes)
                    .map { it.copy(season = 1) }
            } else if (ref.group.isNotBlank()) {
                detail.episodes.filter { it.group == ref.group }
                    .ifEmpty { detail.episodes }
            } else {
                detail.episodes
            },
            group = picked?.group ?: ref.group.takeIf { it.isNotBlank() },
            // A direct extension work may only declare its MAL id on
            // the detail page itself; keep it on the restored session
            // so AniSkip still answers after process death.
            malId = malId.takeIf { it > 0 } ?: detail.malId ?: 0
        )
        host.playbackSession = session
        host.rememberSession(context, session)
        return session
    }

    // Load Media (Offline file or Online stream)
    LaunchedEffect(activeId, activeLocalFilePath, playerRetryTick) {
        // The origin belongs to this resolve, not the previous one, so
        // the download button never acts on a stale source.
        // Every branch below writes its own origin unconditionally.
        streamOrigin = ""
        sessionRestoreError = null
        playbackError = null
        var pathToPlay = activeLocalFilePath
        // A remembered local path whose file has vanished is
        // ignored: a completed download of this episode is searched
        // below, and failing that the episode streams.
        if (pathToPlay.isNotBlank() &&
            !pathToPlay.startsWith("content://") &&
            !File(pathToPlay).exists()
        ) {
            pathToPlay = ""
        }

        // Drop the outgoing media immediately. Without this, its position can be
        // reported as the new episode's progress while the stream link resolves.
        loadedMediaId = null
        currentPositionState.longValue = 0L
        totalDurationState.longValue = 0L
        exoPlayer.stop()
        exoPlayer.clearMediaItems()

        // Auto-detect completed local download if activeLocalFilePath was empty
        if (pathToPlay.isEmpty()) {
            // The download row may carry its source suffix; the
            // canonical episode id still finds its local file.
            val localDl = downloadsList.find {
                it.status == "completed" &&
                    (it.id == activeId || it.id == "$activeId-ext" || it.id == "$activeId-afy") &&
                    completedDownloadFileExists(it)
            }
            if (localDl != null) {
                pathToPlay = localDl.localFilePath
            }
        }

        if (pathToPlay.isNotEmpty()) {
            // Local file playback
            val isContentUri = pathToPlay.startsWith("content://")
            val file = if (isContentUri) null else File(pathToPlay)
            if (isContentUri || (file != null && file.exists())) {
                val mediaItemBuilder = if (isContentUri) {
                    MediaItem.Builder().setUri(Uri.parse(pathToPlay))
                } else {
                    MediaItem.Builder().setUri(Uri.fromFile(file!!))
                }
                if (pathToPlay.endsWith(".mpd") || pathToPlay.contains("/dash/")) {
                    mediaItemBuilder.setMimeType(androidx.media3.common.MimeTypes.APPLICATION_MPD)
                }

                exoPlayer.setMediaItem(mediaItemBuilder.build())
                // A legacy row saved at the very end restarts instead
                // of trapping the viewer in the tail.
                val lastPos = com.aria.stream.data.local.PlaybackPositionStore
                    .resumePositionMs(
                        com.aria.stream.data.local.PlaybackPositionStore
                            .position(activeId),
                        com.aria.stream.data.local.PlaybackPositionStore
                            .duration(activeId)
                    )
                exoPlayer.seekTo(if (lastPos > 0L) lastPos else 0L)
                exoPlayer.prepare()
                loadedMediaId = activeId
                exoPlayer.play()
            }
        } else {
            // Online Stream playback
            isStreamLoading = true
            try {
                // An extension title arrives with its streams already
                // resolved by its detail page (a session in memory,
                // since extension links expire). No other source is
                // ever tried instead: no silent switching, and a dead
                // session (process death) is rebuilt from the saved
                // work description, same provider, fresh links,
                // resuming from the saved position below.
                val extensionSession = if (activeId.startsWith("ext_")) {
                    com.aria.stream.extensions.ExtensionHost.playbackSession
                        ?.takeIf { it.mediaId == activeId }
                        ?: restoreExtensionSession()
                } else {
                    null
                }
                if (extensionSession == null) {
                    throw com.aria.stream.utils.UserMessageException(
                        "لم يتم العثور على مصدر تشغيل لهذا العمل، ارجع إلى صفحة التفاصيل وشغّل من جديد"
                    )
                }
                streamOrigin = com.aria.stream.extensions.ExtensionHost
                    .downloadSourceFor(extensionSession.extensionLabel)
                val videoList = extensionSession.files
                if (videoList.isEmpty()) {
                    throw com.aria.stream.utils.UserMessageException(
                        "لم يُرجع المصدر روابط تشغيل لهذا العنصر"
                    )
                }

                // Highest first, and a stream with no usable label goes last
                // instead of pretending to be 0p.
                availableVideoFiles = videoList.sortedByDescending { it.resolution }

                // Start at this source's default quality from Settings
                // (1.4.3; 480p until one is chosen), or the nearest quality
                // the source actually offers. A 4K entry is never the
                // automatic pick on a phone: it is a multi-gigabyte file.
                // Extension origins ("ext:<label>") read the one
                // extensions default from Settings, not a per-label
                // key that was never written.
                val preferredQuality =
                    com.aria.stream.utils.PlaybackSettings.playbackQuality(
                        context,
                        com.aria.stream.utils.PlaybackSettings
                            .qualitySourceKey(streamOrigin)
                    )
                val chosenResolution = com.aria.stream.utils.PlaybackSettings.chooseResolution(
                    videoList.map { it.resolution },
                    preferredQuality
                )
                val chosenQuality = videoList.firstOrNull { it.resolution == chosenResolution }
                    ?: videoList.firstOrNull()

                if (chosenQuality != null) {
                    val lastPos = com.aria.stream.data.local.PlaybackPositionStore
                        .resumePositionMs(
                            com.aria.stream.data.local.PlaybackPositionStore
                                .position(activeId),
                            com.aria.stream.data.local.PlaybackPositionStore
                                .duration(activeId)
                        )
                    playStreamFile(chosenQuality, seekPos = if (lastPos > 0) lastPos else -1L)
                } else {
                    playbackError = "لم يتم العثور على روابط تشغيل"
                }
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException &&
                    e !is kotlinx.coroutines.TimeoutCancellationException) throw e
                CrashReporter.nonFatal(context, e, "offline player")
                // Inside the player, with retry and back, whatever
                // the source: never a toast over a black screen.
                if (activeId.startsWith("ext_")) {
                    sessionRestoreError = userMessageFor(e, "تعذر تشغيل البث")
                } else {
                    playbackError = userMessageFor(e, "تعذر تشغيل البث")
                }
            } finally {
                isStreamLoading = false
            }
        }
    }

    // The player reports play/pause, buffering and seeks itself. The ticker
    // below only moves the position state holder, at a pace set by what needs
    // it, and saves progress every ten seconds of playback (pause, leaving
    // and episode switches save the exact position immediately).
    DisposableEffect(exoPlayer, activeId) {
        // A new episode starts from the neutral shape until its own
        // size is reported; it must not inherit the last one's.
        val currentSize = exoPlayer.videoSize
        videoAspect = if (currentSize.width > 0 && currentSize.height > 0 &&
            loadedMediaId == activeId
        ) {
            currentSize.width * currentSize.pixelWidthHeightRatio /
                currentSize.height
        } else {
            null
        }
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
                if (!playing &&
                    exoPlayer.playbackState != Player.STATE_BUFFERING &&
                    latestLoadedMediaId == latestActiveId
                ) {
                    // Pausing saves the exact position at once, so the slower
                    // periodic save below never costs resume accuracy.
                    val position = exoPlayer.currentPosition.coerceAtLeast(0L)
                    val duration = exoPlayer.duration
                    currentPositionState.longValue = position
                    if (position > 0L && duration > 0L) {
                        com.aria.stream.data.local.PlaybackPositionStore.put(
                            latestActiveId, position, duration
                        )
                        viewModel.updatePlaybackProgress(
                            rawMediaId = latestActiveId,
                            playbackTitle = latestActiveTitle,
                            positionMs = position,
                            durationMs = duration
                        )
                    }
                }
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                isBuffering = playbackState == Player.STATE_BUFFERING
                val dur = exoPlayer.duration
                if (dur > 0) totalDurationState.longValue = dur
            }

            override fun onVideoSizeChanged(
                videoSize: androidx.media3.common.VideoSize
            ) {
                videoAspect = if (videoSize.width > 0 && videoSize.height > 0) {
                    videoSize.width * videoSize.pixelWidthHeightRatio /
                        videoSize.height
                } else {
                    null
                }
            }

            override fun onPositionDiscontinuity(
                oldPosition: Player.PositionInfo,
                newPosition: Player.PositionInfo,
                reason: Int
            ) {
                currentPositionState.longValue = newPosition.positionMs
            }
        }
        exoPlayer.addListener(listener)
        onDispose { exoPlayer.removeListener(listener) }
    }

    // What the ticker's pace depends on, read without restarting it.
    val latestShowControls by rememberUpdatedState(showControls)
    LaunchedEffect(activeId) {
        // Opening an episode records it on the shelf at once, at
        // its saved resume position, before any stream loads:
        // waiting for five seconds of playback with a known
        // duration is why opened episodes used to go missing.
        viewModel.updatePlaybackProgress(
            rawMediaId = activeId,
            playbackTitle = activeTitle,
            positionMs = com.aria.stream.data.local
                .PlaybackPositionStore.position(activeId),
            durationMs = 0L
        )
        var lastReportedPosition = 0L
        while (true) {
            if (exoPlayer.isPlaying) {
                val position = exoPlayer.currentPosition
                currentPositionState.longValue = position
                bufferedPositionState.longValue = exoPlayer.bufferedPosition
                val dur = exoPlayer.duration
                if (dur > 0) totalDurationState.longValue = dur
                if (position > 0 &&
                    loadedMediaId == activeId &&
                    kotlin.math.abs(position - lastReportedPosition) >= PLAYER_PROGRESS_SAVE_INTERVAL_MS
                ) {
                    lastReportedPosition = position
                    com.aria.stream.data.local.PlaybackPositionStore.put(
                        activeId, position, totalDurationState.longValue
                    )
                    viewModel.updatePlaybackProgress(
                        rawMediaId = activeId,
                        playbackTitle = activeTitle,
                        positionMs = position,
                        durationMs = totalDurationState.longValue
                    )
                }
            }
            // Half a second while the controls need the position; a
            // full second otherwise, which is still prompt for the
            // skip pill and the periodic save.
            delay(playerTickerDelayMs(latestShowControls))
        }
    }

    // Sync playback speed
    LaunchedEffect(playbackSpeed) {
        exoPlayer.setPlaybackSpeed(playbackSpeed)
    }

    DisposableEffect(Unit) {
        onDispose {
            if (latestLoadedMediaId == latestActiveId) {
                val finalPosition = exoPlayer.currentPosition
                val finalDuration = exoPlayer.duration
                com.aria.stream.data.local.PlaybackPositionStore.put(
                    latestActiveId, finalPosition, finalDuration
                )
                if (finalPosition > 0L && finalDuration > 0L) {
                    viewModel.updatePlaybackProgress(
                        rawMediaId = latestActiveId,
                        playbackTitle = latestActiveTitle,
                        positionMs = finalPosition,
                        durationMs = finalDuration
                    )
                }
            }
            exoPlayer.release()
        }
    }

    val currentSeekOverlayDir by rememberUpdatedState(seekOverlayDirection)

    val handleDoubleTapSeek: (Boolean) -> Unit = { isForward ->
        val dir = if (isForward) SeekDirection.FORWARD else SeekDirection.REWIND
        val beforePos = exoPlayer.currentPosition
        // An unknown duration (live or still loading) must not clamp
        // a forward seek back to 0; only a real duration bounds it.
        val targetPos = if (isForward) {
            val wanted = beforePos + 10000L
            val duration = exoPlayer.duration
            if (duration > 0L) wanted.coerceAtMost(duration) else wanted
        } else {
            (beforePos - 10000L).coerceAtLeast(0L)
        }
        exoPlayer.seekTo(targetPos)
        currentPositionState.longValue = targetPos

        // The overlay counts what actually moved: near the start or
        // the end a double tap moves less than ten seconds.
        val appliedSeconds =
            (kotlin.math.abs(targetPos - beforePos) / 1000L).toInt()
        if (seekOverlayDirection == dir) {
            seekOverlaySeconds += appliedSeconds
        } else {
            seekOverlayDirection = dir
            seekOverlaySeconds = appliedSeconds
        }
        seekOverlayTrigger++
        showControls = false
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(if (isPortrait) MaterialTheme.colorScheme.background else Color.Black)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .then(if (isPortrait) Modifier.statusBarsPadding() else Modifier)
        ) {
            // Video surface container: in portrait it follows the
            // video's real aspect (16:9 until the size is known, tall
            // for a vertical video), in landscape it fills the screen
            // and the player fits the video inside undistorted.
            val playerConfig = androidx.compose.ui.platform
                .LocalConfiguration.current
            Box(
                modifier = if (isPortrait) {
                    Modifier
                        .fillMaxWidth()
                        .aspectRatio(
                            com.aria.stream.ui.components.player
                                .portraitVideoContainerAspect(
                                    videoAspect,
                                    playerConfig.screenWidthDp.toFloat(),
                                    playerConfig.screenHeightDp.toFloat()
                                )
                        )
                        .background(Color.Black)
                } else {
                    Modifier
                        .fillMaxSize()
                        .background(Color.Black)
                }
            ) {
                // Video Surface
                AndroidView(
                    factory = { ctx ->
                        PlayerView(ctx).apply {
                            player = exoPlayer
                            resizeMode = androidx.media3.ui.AspectRatioFrameLayout
                                .RESIZE_MODE_FIT
                            useController = false
                            isClickable = false
                            isFocusable = false
                            subtitleView?.visibility = android.view.View.GONE
                            setOnTouchListener { _, _ -> false }
                            layoutParams = FrameLayout.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.MATCH_PARENT
                            )
                        }
                    },
                    modifier = Modifier.fillMaxSize()
                )

                // Floating download, above the video and its
                // controls: downloads the quality playing right now,
                // no sheet. Hidden once this episode is on disk.
                val playingFile = selectedVideoFile
                if (playingFile != null &&
                    streamOrigin.startsWith("ext:") &&
                    downloadsList.none {
                        it.status == "completed" &&
                            (it.id == "$activeId-ext" || it.id == activeId) &&
                            completedDownloadFileExists(it)
                    }
                ) {
                    com.aria.stream.ui.components.AriaFloatingActionButton(
                        onClick = {
                            if (playingFile.streamType == "hls") {
                                Toast.makeText(
                                    context,
                                    "الروابط المتاحة بصيغة HLS فقط، والتنزيل لا يدعمها بعد",
                                    Toast.LENGTH_LONG
                                ).show()
                            } else {
                                startExtensionDownload(playingFile)
                            }
                        },
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .zIndex(4f)
                            .padding(end = 16.dp, bottom = 76.dp)
                    ) {
                        Icon(
                            imageVector = AriaIcons.Download,
                            contentDescription = "تنزيل الحلقة بالجودة الحالية"
                        )
                    }
                }

                extensionDownloadChoices?.let { choices ->
                    com.aria.stream.ui.components.detail.DownloadQualitySheet(
                        files = choices,
                        sourceLabel = streamOrigin.removePrefix("ext:"),
                        onDismiss = { extensionDownloadChoices = null },
                        onPick = { file ->
                            extensionDownloadChoices = null
                            startExtensionDownload(file)
                        }
                    )
                }

                // Skip intro / recap / credits: AniSkip when the work
                // carries a MAL id (a MAL session, an ext_mal work, or a
                // direct extension that declared one in syncData).
                // Draws nothing unless a segment covers the playhead,
                // and the lookup runs beside playback.
                SkipSegmentOverlay(
                    isTv = isTv,
                    season = if (isTv) currentSeason else 0,
                    episode = if (isTv) currentEpisode else 0,
                    malId = extensionSession?.malId?.takeIf { it > 0 }
                        ?: parentId.removePrefix("ext_mal")
                            .toIntOrNull()?.takeIf { it > 0 } ?: 0,
                    positionState = currentPositionState,
                    durationState = totalDurationState,
                    viewModel = viewModel,
                    onSeekTo = { target ->
                        exoPlayer.seekTo(target)
                        currentPositionState.longValue = target
                    },
                    autoSkipIntro = com.aria.stream.utils.PlaybackSettings.autoSkipIntro(context),
                    bottomPadding = if (isPortrait) 84.dp else 96.dp,
                    endPadding = 14.dp
                )

                // YouTube-style Double Tap Seek Animation Overlay (shared for Portrait & Landscape)
                DoubleTapSeekOverlay(
                    direction = seekOverlayDirection,
                    seconds = seekOverlaySeconds,
                    triggerCount = seekOverlayTrigger,
                    isPortrait = isPortrait
                )

                // Playback failed (stream, local file or session
                // restore): say so inside the player, with a way to
                // retry or leave, instead of a toast over black.
                (playbackError ?: sessionRestoreError)?.let { message ->
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .zIndex(5f)
                            .background(Color.Black.copy(alpha = 0.72f))
                            .padding(horizontal = 28.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            Text(
                                text = message,
                                color = Color.White,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.SemiBold,
                                textAlign = TextAlign.Center
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                AriaOutlinedButton(
                                    onClick = {
                                        sessionRestoreError = null
                                        playbackError = null
                                        failedStreamUrls = emptySet()
                                        playerRetryTick++
                                    },
                                    shape = RoundedCornerShape(14.dp)
                                ) {
                                    Text(text = "إعادة المحاولة", fontWeight = FontWeight.SemiBold)
                                }
                                AriaTextButton(onClick = onBack) {
                                    Text(text = "رجوع", fontWeight = FontWeight.SemiBold)
                                }
                            }
                        }
                    }
                }

                // The next episode's links failed: say so inside
                // the player, with a retry for that same episode.
                extensionSwitchError?.let { (failedItem, message) ->
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .zIndex(5f)
                            .padding(horizontal = 16.dp, vertical = 12.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(Color.Black.copy(alpha = 0.78f))
                            .padding(horizontal = 16.dp, vertical = 12.dp)
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = message,
                                color = Color.White,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                textAlign = TextAlign.Center
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                AriaOutlinedButton(
                                    onClick = {
                                        extensionSwitchError = null
                                        switchExtensionEpisode(failedItem)
                                    },
                                    shape = RoundedCornerShape(14.dp)
                                ) {
                                    Text(
                                        text = "إعادة المحاولة",
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                                AriaTextButton(
                                    onClick = { extensionSwitchError = null }
                                ) {
                                    Text(
                                        text = "إغلاق",
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }
                        }
                    }
                }

                // Episode switch through an extension resolves links
                // first; without a sign the tap reads as dead.
                if (extensionSwitching) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .zIndex(5f)
                            .padding(horizontal = 16.dp, vertical = 12.dp)
                            .clip(RoundedCornerShape(50))
                            .background(Color.Black.copy(alpha = 0.78f))
                            .padding(horizontal = 16.dp, vertical = 10.dp)
                    ) {
                        Text(
                            text = "جارٍ تحميل الحلقة…",
                            color = Color.White,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }

                if (isPortrait) {
                    // Portrait Gestures: tap toggles controls, double-tap seeks +/- 10s, continuous long-press speeds up 2x
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .pointerInput(playbackSpeed) {
                                awaitEachGesture {
                                    val down = awaitFirstDown(requireUnconsumed = false)
                                    val pointerId = down.id
                                    val startX = down.position.x
                                    val startY = down.position.y
                                    val startNanos = System.nanoTime()
                                    var isLong = false

                                    val speedJob = scope.launch {
                                        delay(350)
                                        isLong = true
                                        latestHaptics(AriaHaptic.LongPress)
                                        exoPlayer.setPlaybackSpeed(2f)
                                        isSpeedUp = true
                                        showControls = false
                                    }

                                    while (true) {
                                        val event = awaitPointerEvent(PointerEventPass.Initial)
                                        val change = event.changes.firstOrNull { it.id == pointerId }
                                        if (change == null || !change.pressed) {
                                            break
                                        }
                                        if (isLong) {
                                            change.consume()
                                        }
                                    }

                                    speedJob.cancel()

                                    if (isLong) {
                                        exoPlayer.setPlaybackSpeed(latestPlaybackSpeed)
                                        isSpeedUp = false
                                        showControls = false
                                    } else {
                                        val elapsedMs = (System.nanoTime() - startNanos) / 1_000_000L
                                        val dist = kotlin.math.hypot(
                                            down.position.x - startX,
                                            down.position.y - startY
                                        )
                                        if (elapsedMs < 350L && dist < viewConfiguration.touchSlop) {
                                            val isRight = startX > size.width / 2f
                                            if (currentSeekOverlayDir != null) {
                                                val isMatchingSide = (isRight && currentSeekOverlayDir == SeekDirection.FORWARD) ||
                                                        (!isRight && currentSeekOverlayDir == SeekDirection.REWIND)
                                                if (isMatchingSide) {
                                                    handleDoubleTapSeek(isRight)
                                                    return@awaitEachGesture
                                                }
                                            }

                                            val secondDown = withTimeoutOrNull(250L) {
                                                awaitFirstDown(requireUnconsumed = false)
                                            }
                                            if (secondDown != null) {
                                                secondDown.consume()
                                                val secondRight = secondDown.position.x > size.width / 2f
                                                handleDoubleTapSeek(secondRight)
                                            } else {
                                                if (currentSeekOverlayDir == null) {
                                                    showControls = !showControls
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                    )

                    // Portrait In-Video Overlay (Back, Play/Pause/Spinner, Seekbar, Duration, Fullscreen expand)
                    PortraitPlayerVideoOverlay(
                        showControls = showControls,
                        isPlaying = isPlaying,
                        isLoading = isStreamLoading || isBuffering,
                        positionState = currentPositionState,
                        durationState = totalDurationState,
                        bufferedState = bufferedPositionState,
                        onPlayPause = {
                            if (exoPlayer.isPlaying) exoPlayer.pause() else exoPlayer.play()
                            isPlaying = exoPlayer.isPlaying
                        },
                        onSeek = { targetMs ->
                            exoPlayer.seekTo(targetMs)
                            currentPositionState.longValue = targetMs
                        },
                        onBack = {
                            com.aria.stream.data.local.PlaybackPositionStore.put(
                                activeId, exoPlayer.currentPosition, exoPlayer.duration
                            )
                            onBack()
                        },
                        onExpandToLandscape = {
                            isPortrait = false
                        },
                    )

                    // 2x Speed Badge (Portrait)
                    if (isSpeedUp) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 16.dp),
                            contentAlignment = Alignment.TopCenter
                        ) {
                            Text(
                                text = "سرعة مضاعفة",
                                color = Color.White,
                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                modifier = Modifier
                                    .background(Color.Black.copy(alpha = 0.6f), RoundedCornerShape(16.dp))
                                    .padding(horizontal = 16.dp, vertical = 6.dp)
                            )
                        }
                    }
                } else {

        // Unified centered Volume/Brightness Overlay Pill
        // - Centered horizontally, positioned near the top of the video (top padding 32dp)
        // - Dark semi-transparent capsule with leading icon + horizontal level bar + percentage
        // - Visibility tied to showAdjustOverlay; auto-hide is driven by overlayHideTrigger (FIX 1)
        androidx.compose.animation.AnimatedVisibility(
            visible = showAdjustOverlay && adjustMode != null,
            enter = fadeIn(animationSpec = tween(150)),
            exit = fadeOut(animationSpec = tween(250)),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 32.dp)
        ) {
            val mode = adjustMode
            if (mode != null) {
                val fraction = when (mode) {
                    AdjustMode.VOLUME -> volumeFraction
                    AdjustMode.BRIGHTNESS -> currentBrightness
                }.coerceIn(0f, 1f)
                val icon = when (mode) {
                    AdjustMode.VOLUME -> when {
                        fraction <= 0f -> Icons.Default.VolumeOff
                        fraction < 0.5f -> Icons.Default.VolumeDown
                        else -> Icons.Default.VolumeUp
                    }
                    AdjustMode.BRIGHTNESS -> Icons.Default.WbSunny
                }
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(24.dp))
                        .background(Color.Black.copy(alpha = 0.6f))
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(24.dp)
                    )
                    Spacer(Modifier.width(12.dp))
                    // Horizontal rounded level bar — Box-based track + filled portion
                    Box(
                        modifier = Modifier
                            .width(140.dp)
                            .height(6.dp)
                            .clip(RoundedCornerShape(50))
                            .background(Color.White.copy(alpha = 0.25f))
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxHeight()
                                .fillMaxWidth(fraction)
                                .clip(RoundedCornerShape(50))
                                .background(
                                    when (mode) {
                                        AdjustMode.VOLUME -> MaterialTheme.colorScheme.primary
                                        AdjustMode.BRIGHTNESS -> Color.White.copy(alpha = 0.9f)
                                    }
                                )
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Text(
                        text = "${(fraction * 100).roundToInt()}%",
                        color = Color.White,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }

        // Unified gesture handler: awaitEachGesture for tap, double-tap, long-press, volume/brightness drag
        Box(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(Unit) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = true)

                        // TASK 5 — Drawer guard: if either drawer is open, ignore this gesture entirely
                        if (showEpisodesDrawer) {
                            down.consume()
                            return@awaitEachGesture
                        }

                        val startX = down.position.x
                        val startY = down.position.y
                        val startNanos = System.nanoTime()
                        val isRightSide = startX > size.width / 2f
                        val pointerId = down.id
                        val doubleTapTimeoutMs = 300L
                        val longPressMs = 400L

                        var gestureKind = "DOWN" // DOWN | LONG_PRESS | DRAG_VOLUME | DRAG_BRIGHTNESS
                        var lastY = startY
                        var volumeCommitNanos = 0L

                        // ─── Primary pointer tracking loop ──────────────────────────
                        while (true) {
                            // FIX 1: In DOWN state, race a 50ms timeout against awaitPointerEvent
                            // so long-press fires even with a completely motionless finger
                            val event = if (gestureKind == "DOWN") {
                                withTimeoutOrNull(50L) { awaitPointerEvent(PointerEventPass.Main) }
                            } else {
                                awaitPointerEvent(PointerEventPass.Main)
                            }

                            if (event == null) {
                                // Timeout occurred (only possible in DOWN state — motionless finger)
                                val elapsedMs = (System.nanoTime() - startNanos) / 1_000_000L
                                if (elapsedMs > longPressMs) {
                                    gestureKind = "LONG_PRESS"
                                    latestHaptics(AriaHaptic.LongPress)
                                    exoPlayer.setPlaybackSpeed(2f)
                                    isSpeedUp = true
                                    showControls = false
                                    wasLongPress = true
                                }
                                continue
                            }

                            val change = event.changes.firstOrNull { it.id == pointerId }
                            if (change == null || change.isConsumed) continue

                            val isUp = !change.pressed
                            val elapsedMs = (System.nanoTime() - startNanos) / 1_000_000L
                            val dy = change.position.y - startY
                            val dx = change.position.x - startX
                            val totalDist = sqrt(dy * dy + dx * dx)
                            val touchSlop = viewConfiguration.touchSlop

                            when (gestureKind) {
                                "DOWN" -> {
                                    if (isUp) {
                                        gestureKind = "TAP1"
                                        break
                                    }

                                    // Long-press: finger stayed still for ~400ms
                                    if (elapsedMs > longPressMs && totalDist < touchSlop) {
                                        gestureKind = "LONG_PRESS"
                                        latestHaptics(AriaHaptic.LongPress)
                                        exoPlayer.setPlaybackSpeed(2f)
                                        isSpeedUp = true
                                        showControls = false
                                        wasLongPress = true
                                    }
                                    // Vertical drag: moved beyond slop, vertical dominates
                                    else if (abs(dy) > touchSlop && abs(dy) > abs(dx)) {
                                        gestureKind = if (isRightSide) "DRAG_VOLUME" else "DRAG_BRIGHTNESS"
                                        if (isRightSide) {
                                            adjustMode = AdjustMode.VOLUME
                                            showAdjustOverlay = true
                                            // FIX 2: resync volumeFraction from live AudioManager on drag entry
                                            volumeFraction = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat() / maxVolume.toFloat()
                                        } else {
                                            adjustMode = AdjustMode.BRIGHTNESS
                                            showAdjustOverlay = true
                                        }
                                        lastY = change.position.y
                                        change.consume()
                                    }
                                }

                                "LONG_PRESS" -> {
                                    if (isUp) {
                                        exoPlayer.setPlaybackSpeed(latestPlaybackSpeed)
                                        isSpeedUp = false
                                        wasLongPress = false
                                        break
                                    }
                                    // All movement ignored while locked in long-press
                                }

                                "DRAG_VOLUME" -> {
                                    if (isUp) {
                                        audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, (volumeFraction * maxVolume).roundToInt().coerceIn(0, maxVolume), 0)
                                        overlayHideTrigger++
                                        break
                                    }
                                    val dragDy = change.position.y - lastY
                                    if (abs(dragDy) > 0f) {
                                        lastY = change.position.y
                                        // FIX 2: continuous Float accumulator, no per-frame truncation
                                        val rawVolume = volumeFraction - dragDy / size.height
                                        if ((rawVolume > 1f && volumeFraction < 1f) ||
                                            (rawVolume < 0f && volumeFraction > 0f)
                                        ) {
                                            latestHaptics(AriaHaptic.LimitHit)
                                        }
                                        volumeFraction = rawVolume.coerceIn(0f, 1f)
                                        val newVol = (volumeFraction * maxVolume).roundToInt().coerceIn(0, maxVolume)
                                        currentVolume = newVol

                                        // Throttle actual audioManager calls to ~80ms
                                        val now = System.nanoTime()
                                        if (now - volumeCommitNanos > 80_000_000) {
                                            audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, newVol, 0)
                                            volumeCommitNanos = now
                                        }
                                        change.consume()
                                    }
                                }

                                "DRAG_BRIGHTNESS" -> {
                                    if (isUp) {
                                        overlayHideTrigger++
                                        break
                                    }
                                    val dragDy = change.position.y - lastY
                                    if (abs(dragDy) > 0f) {
                                        lastY = change.position.y
                                        val delta = -dragDy / size.height
                                        val rawBrightness = currentBrightness + delta
                                        if ((rawBrightness > 1f && currentBrightness < 1f) ||
                                            (rawBrightness < 0f && currentBrightness > 0f)
                                        ) {
                                            latestHaptics(AriaHaptic.LimitHit)
                                        }
                                        val newB = rawBrightness.coerceIn(0f, 1f)
                                        currentBrightness = newB
                                        activity?.window?.let { w ->
                                            w.attributes = w.attributes.apply { screenBrightness = newB }
                                        }
                                        change.consume()
                                    }
                                }
                            }
                        }

                        // ─── After first pointer up: first-tap candidate ───────────
                        if (gestureKind != "TAP1") return@awaitEachGesture

                        if (currentSeekOverlayDir != null) {
                            val isFirstTapRight = startX > size.width / 2f
                            val isMatchingSide = (isFirstTapRight && currentSeekOverlayDir == SeekDirection.FORWARD) ||
                                    (!isFirstTapRight && currentSeekOverlayDir == SeekDirection.REWIND)
                            if (isMatchingSide) {
                                handleDoubleTapSeek(isFirstTapRight)
                                return@awaitEachGesture
                            }
                        }

                        // Wait for a possible second tap within the double-tap window
                        val secondDown = withTimeoutOrNull(doubleTapTimeoutMs) {
                            awaitFirstDown(requireUnconsumed = true)
                        }

                        if (secondDown != null) {
                            // ── Second tap arrived — track it like the first ──
                            if (showEpisodesDrawer) {
                                secondDown.consume()
                                return@awaitEachGesture
                            }

                            val secondId = secondDown.id
                            val secondStartX = secondDown.position.x
                            val secondStartY = secondDown.position.y
                            val secondStartNanos = System.nanoTime()
                            var secondKind = "DOWN"
                            var secondLastY = secondStartY
                            var secondVolumeCommitNanos = 0L

                            while (true) {
                                // FIX 1: same polling pattern for second-tap DOWN state
                                val secondEvent = if (secondKind == "DOWN") {
                                    withTimeoutOrNull(50L) { awaitPointerEvent(PointerEventPass.Main) }
                                } else {
                                    awaitPointerEvent(PointerEventPass.Main)
                                }

                                if (secondEvent == null) {
                                    val elapsed2 = (System.nanoTime() - secondStartNanos) / 1_000_000L
                                    if (elapsed2 > longPressMs) {
                                        secondKind = "LONG_PRESS"
                                        exoPlayer.setPlaybackSpeed(2f)
                                        isSpeedUp = true
                                        showControls = false
                                        wasLongPress = true
                                    }
                                    continue
                                }

                                val change = secondEvent.changes.firstOrNull { it.id == secondId }
                                if (change == null || change.isConsumed) continue

                                val isUp2 = !change.pressed
                                val elapsed2 = (System.nanoTime() - secondStartNanos) / 1_000_000L
                                val dy2 = change.position.y - secondStartY
                                val dx2 = change.position.x - secondStartX
                                val dist2 = sqrt(dy2 * dy2 + dx2 * dx2)
                                val ts = viewConfiguration.touchSlop

                                when (secondKind) {
                                    "DOWN" -> {
                                        if (isUp2) {
                                            // Clean second tap → fire double-tap seek
                                            val tapX = change.position.x
                                            val isSecondRight = tapX > size.width / 2f
                                            handleDoubleTapSeek(isSecondRight)
                                            break
                                        }

                                        if (elapsed2 > longPressMs && dist2 < ts) {
                                            secondKind = "LONG_PRESS"
                                            latestHaptics(AriaHaptic.LongPress)
                                            exoPlayer.setPlaybackSpeed(2f)
                                            isSpeedUp = true
                                            showControls = false
                                            wasLongPress = true
                                        } else if (abs(dy2) > ts && abs(dy2) > abs(dx2)) {
                                            val isSecondRight = secondStartX > size.width / 2f
                                            secondKind = if (isSecondRight) "DRAG_VOLUME" else "DRAG_BRIGHTNESS"
                                            if (isSecondRight) {
                                                adjustMode = AdjustMode.VOLUME
                                                showAdjustOverlay = true
                                                // FIX 2: resync volumeFraction on second-tap drag entry
                                                volumeFraction = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat() / maxVolume.toFloat()
                                            } else {
                                                adjustMode = AdjustMode.BRIGHTNESS
                                                showAdjustOverlay = true
                                            }
                                            secondLastY = change.position.y
                                            change.consume()
                                        }
                                    }

                                    "LONG_PRESS" -> {
                                        if (isUp2) {
                                            exoPlayer.setPlaybackSpeed(latestPlaybackSpeed)
                                            isSpeedUp = false
                                            wasLongPress = false
                                            break
                                        }
                                    }

                                    "DRAG_VOLUME" -> {
                                        if (isUp2) {
                                            audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, (volumeFraction * maxVolume).roundToInt().coerceIn(0, maxVolume), 0)
                                            overlayHideTrigger++
                                            break
                                        }
                                        val dragDy2 = change.position.y - secondLastY
                                        if (abs(dragDy2) > 0f) {
                                            secondLastY = change.position.y
                                            // FIX 2: continuous Float accumulator
                                            val rawVolume2 = volumeFraction - dragDy2 / size.height
                                            if ((rawVolume2 > 1f && volumeFraction < 1f) ||
                                                (rawVolume2 < 0f && volumeFraction > 0f)
                                            ) {
                                                latestHaptics(AriaHaptic.LimitHit)
                                            }
                                            volumeFraction = rawVolume2.coerceIn(0f, 1f)
                                            val newVol2 = (volumeFraction * maxVolume).roundToInt().coerceIn(0, maxVolume)
                                            currentVolume = newVol2
                                            val now = System.nanoTime()
                                            if (now - secondVolumeCommitNanos > 80_000_000) {
                                                audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, newVol2, 0)
                                                secondVolumeCommitNanos = now
                                            }
                                            change.consume()
                                        }
                                    }

                                    "DRAG_BRIGHTNESS" -> {
                                        if (isUp2) {
                                            overlayHideTrigger++
                                            break
                                        }
                                        val dragDy2 = change.position.y - secondLastY
                                        if (abs(dragDy2) > 0f) {
                                            secondLastY = change.position.y
                                            val delta = -dragDy2 / size.height
                                            val rawBrightness2 = currentBrightness + delta
                                            if ((rawBrightness2 > 1f && currentBrightness < 1f) ||
                                                (rawBrightness2 < 0f && currentBrightness > 0f)
                                            ) {
                                                latestHaptics(AriaHaptic.LimitHit)
                                            }
                                            val newB2 = rawBrightness2.coerceIn(0f, 1f)
                                            currentBrightness = newB2
                                            activity?.window?.let { w ->
                                                w.attributes = w.attributes.apply { screenBrightness = newB2 }
                                            }
                                            change.consume()
                                        }
                                    }
                                }
                            }
                        } else {
                            // ── Second tap timeout → single tap ──
                            if (currentSeekOverlayDir == null) {
                                showControls = !showControls
                            }
                        }
                    }
                }
        )

        // 2x Speed Badge
        if (isSpeedUp) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 32.dp),
                contentAlignment = Alignment.TopCenter
            ) {
                Text(
                    text = "سرعة مضاعفة",
                    color = Color.White,
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                    modifier = Modifier
                        .background(Color.Black.copy(alpha = 0.6f), RoundedCornerShape(16.dp))
                        .padding(horizontal = 16.dp, vertical = 6.dp)
                )
            }
        }



        // Custom UI Controls Overlay
        androidx.compose.animation.AnimatedVisibility(
            visible = showControls || showEpisodesDrawer,
            enter = fadeIn(animationSpec = tween(300)),
            exit = fadeOut(animationSpec = tween(300))
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(if (showEpisodesDrawer) Color.Black.copy(alpha = 0.5f) else Color.Transparent)
            ) {
                // Soft dark gradients behind the top and bottom controls,
                // so white icons and times stay readable over bright scenes.
                Box(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth()
                        .height(110.dp)
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(
                                    Color.Black.copy(alpha = 0.55f),
                                    Color.Transparent
                                )
                            )
                        )
                )
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .height(150.dp)
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(
                                    Color.Transparent,
                                    Color.Black.copy(alpha = 0.6f)
                                )
                            )
                        )
                )
                // Top Bar
                if (!isSpeedUp) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 24.dp, vertical = 20.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            modifier = Modifier.weight(1f),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            // In landscape this returns to portrait; it never leaves the episode.
                            AriaIconButton(
                                onClick = { isPortrait = true },
                                modifier = Modifier
                                    .size(40.dp)
                                    .touchTargetAtLeast(44.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.ScreenRotation,
                                    contentDescription = "الوضع الرأسي",
                                    tint = Color.White
                                )
                            }
                            Spacer(modifier = Modifier.width(8.dp))
                            if (isTv) {
                                val sNum = currentSeason
                                val eNum = currentEpisode
                                Text(
                                    text = activeTitle.substringBefore(" - "),
                                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                    color = Color.White,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = "S$sNum - E$eNum",
                                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                    color = MaterialTheme.colorScheme.primary,
                                    maxLines = 1,
                                    softWrap = false
                                )
                            } else {
                                Text(
                                    text = activeTitle,
                                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                    color = Color.White,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }

                        Spacer(modifier = Modifier.width(16.dp))

                        Row(verticalAlignment = Alignment.CenterVertically) {
                            // Home button (exit to home screen, keep app alive)
                            AriaIconButton(
                                onClick = {
                                    exoPlayer.pause()
                                    activity?.moveTaskToBack(true)
                                },
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(Color.White.copy(alpha = 0.2f))
                            ) {
                                Icon(Icons.Default.Home, contentDescription = "الخروج إلى الشاشة الرئيسية", tint = Color.White)
                            }

                            Spacer(modifier = Modifier.width(12.dp))

                            // Active Downloads button
                            val activeDlCount = downloadsList.count { it.status == "downloading" || it.status == "queued" }
                            if (activeDlCount > 0) {
                                var showActiveDlSheet by remember { mutableStateOf(false) }
                                AriaIconButton(
                                    onClick = { showActiveDlSheet = true },
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.tertiary.copy(alpha = 0.3f))
                                ) {
                                    Icon(AriaIcons.ArrowDownCircle, contentDescription = "التنزيلات النشطة", tint = MaterialTheme.colorScheme.tertiary)
                                }

                                if (showActiveDlSheet) {
                                    ModalBottomSheet(
                                        onDismissRequest = { showActiveDlSheet = false },
                                        containerColor = MaterialTheme.colorScheme.surface
                                    ) {
                                        Column(Modifier.padding(16.dp)) {
                                            Text("التنزيلات النشطة", fontWeight = FontWeight.Bold, fontSize = 18.sp, modifier = Modifier.padding(bottom = 16.dp))
                                            val activeDls = downloadsList.filter { it.status == "downloading" || it.status == "queued" || it.status == "paused" }
                                            LazyColumn(
                                                modifier = Modifier,
                                                verticalArrangement = Arrangement.spacedBy(8.dp)
                                            ) {
                                                itemsByKey(activeDls, id = { it.id }) { dl ->
                                                    DownloadItemRow(item = dl, viewModel = viewModel, onPlayClick = {})
                                                }
                                            }
                                        }
                                    }
                                }

                                Spacer(modifier = Modifier.width(12.dp))
                            }

                            // Quality Selector in Landscape (for online streams)
                            if (availableVideoFiles.isNotEmpty()) {
                                Spacer(modifier = Modifier.width(12.dp))
                                Box {
                                    AriaIconButton(
                                        onClick = {
                                            haptics(AriaHaptic.MenuOpen)
                                            landscapeQualityMenuExpanded = true
                                        },
                                        modifier = Modifier
                                            .clip(CircleShape)
                                            .background(Color.White.copy(alpha = 0.2f))
                                    ) {
                                        Text(
                                            text = com.aria.stream.utils.QualityLabels
                                                .compactLabel(
                                                    selectedVideoFile?.sizeString.orEmpty(),
                                                    selectedVideoFile?.resolution ?: 0
                                                ),
                                            color = Color.White,
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                    AriaMenu(
                                        expanded = landscapeQualityMenuExpanded,
                                        onDismiss = { landscapeQualityMenuExpanded = false }
                                        ) {
                                        qualityRowFiles(
                                            availableVideoFiles, isExtensionPlayback
                                        ).forEach { file ->
                                            val isSelected = if (isExtensionPlayback) {
                                                file.url == selectedVideoFile?.url
                                            } else {
                                                file.resolution ==
                                                    selectedVideoFile?.resolution
                                            }
                                            AriaMenuRow(
                                                label = com.aria.stream.utils.QualityLabels
                                                    .rowLabel(file.sizeString, file.resolution),
                                                selected = isSelected,
                                                trailing = {
                                                    if (isSelected) {
                                                        Icon(
                                                            imageVector = Icons.Default.Check,
                                                            contentDescription = null,
                                                            tint = MaterialTheme.colorScheme.primary,
                                                            modifier = Modifier.size(16.dp)
                                                        )
                                                    }
                                                },
                                                onClick = {
                                                    haptics(AriaHaptic.QualitySelect)
                                                    landscapeQualityMenuExpanded = false
                                                    if (file != selectedVideoFile) {
                                                        val currentPos = exoPlayer.currentPosition
                                                        playStreamFile(
                                                            file,
                                                            seekPos = currentPos,
                                                            preservePause = true
                                                        )
                                                    }
                                                }
                                            )
                                        }
                                    }
                                }

                                Spacer(modifier = Modifier.width(12.dp))
                            }

                            Spacer(modifier = Modifier.width(12.dp))

                            // Episodes Button
                            if (isTv) {
                                AriaIconButton(
                                    onClick = {
                                        showEpisodesDrawer = !showEpisodesDrawer
                                    },
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .background(if (showEpisodesDrawer) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.2f))
                                ) {
                                    Icon(Icons.Default.VideoLibrary, contentDescription = "الحلقات", tint = if (showEpisodesDrawer) MaterialTheme.colorScheme.onPrimary else Color.White)
                                }
                            }
                        }
                    }
                }

                // Center Play/Pause & +- 10s
                if (!showEpisodesDrawer && !isSpeedUp) {
                    Row(
                        modifier = Modifier.align(Alignment.Center),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(40.dp)
                    ) {
                        AriaIconButton(
                            onClick = { handleDoubleTapSeek(false) },
                            modifier = Modifier.size(56.dp)
                        ) {
                            Icon(Icons.Default.Replay10, "تأخير ١٠ ثوان", tint = Color.White, modifier = Modifier.size(40.dp))
                        }

                        PlayerPlayPauseButton(
                            isPlaying = isPlaying,
                            isLoading = isStreamLoading || isBuffering,
                            onClick = {
                                if (exoPlayer.isPlaying) exoPlayer.pause() else exoPlayer.play()
                                isPlaying = exoPlayer.isPlaying
                            },
                            modifier = Modifier.size(72.dp),
                            iconSize = 40.dp,
                            containerColor = MaterialTheme.colorScheme.primary,
                            iconTint = MaterialTheme.colorScheme.onPrimary,
                            loadingSize = 36.dp
                        )

                        AriaIconButton(
                            onClick = { handleDoubleTapSeek(true) },
                            modifier = Modifier.size(56.dp)
                        ) {
                            Icon(Icons.Default.Forward10, "تقديم ١٠ ثوان", tint = Color.White, modifier = Modifier.size(40.dp))
                        }
                    }
                }

                // Bottom Progress Bar + Controls Row + Battery/Clock
                if (!showEpisodesDrawer && !isSpeedUp) {
                    Column(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .padding(horizontal = 40.dp, vertical = 24.dp)
                            .padding(bottom = 8.dp)
                    ) {
                        // Time indicators and the shared seek bar: both read
                        // the position state themselves, so the ticker never
                        // recomposes this landscape chrome around them.
                        PlayerTimeRow(
                            positionState = currentPositionState,
                            durationState = totalDurationState
                        )
                        PlayerSeekBar(
                            positionState = currentPositionState,
                            durationState = totalDurationState,
                            bufferedState = bufferedPositionState,
                            onSeek = { targetMs ->
                                exoPlayer.seekTo(targetMs)
                                currentPositionState.longValue = targetMs
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp),
                            thumbRadius = 6.dp,
                            inactiveAlpha = 0.3f,
                            previewOffsetY = (-30).dp,
                            onDraggingChanged = { isDraggingSlider = it }
                        )

                        Spacer(modifier = Modifier.height(12.dp))

                        // Bottom row: controls (left) + battery & clock (right)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            // Left side: play/pause + next episode
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(20.dp)
                            ) {
                                // Play/Pause or buffering indicator (shared button)
                                PlayerPlayPauseButton(
                                    isPlaying = isPlaying,
                                    isLoading = isStreamLoading || isBuffering,
                                    onClick = {
                                        if (exoPlayer.isPlaying) exoPlayer.pause() else exoPlayer.play()
                                        isPlaying = exoPlayer.isPlaying
                                    },
                                    modifier = Modifier.size(32.dp),
                                    iconSize = 28.dp,
                                    containerColor = Color.Transparent,
                                    loadingSize = 22.dp
                                )

                                // Next episode (only for TV series). The session
                                // episode list covers streaming too; downloads
                                // are the fallback.
                                if (isTv) {
                                    val episodePool: List<PlayerEpisodeItem> =
                                        if (episodesList.isNotEmpty()) {
                                            episodesList
                                        } else {
                                            seriesEpisodes.map { dl ->
                                                PlayerEpisodeItem(
                                                    id = dl.id,
                                                    season = dl.season,
                                                    episode = dl.episode,
                                                    title = dl.title,
                                                    localFilePath = dl.localFilePath,
                                                    isDownloaded = true
                                                )
                                            }
                                        }
                                    val nextEp = episodePool
                                        .filter { it.episode > currentEpisode && it.season == currentSeason }
                                        .minByOrNull { it.episode }
                                    if (nextEp != null) {
                                        AriaIconButton(
                                            onClick = {
                                                if (isExtensionPlayback) {
                                                    switchExtensionEpisode(nextEp)
                                                } else {
                                                    val baseSeriesTitle = activeTitle.substringBefore(" - ")
                                                    val newTitle = "$baseSeriesTitle - الموسم ${nextEp.season} الحلقة ${nextEp.episode}"
                                                    switchEpisode(nextEp.id, newTitle, nextEp.localFilePath)
                                                }
                                            },
                                            modifier = Modifier
                                                .size(32.dp)
                                                .touchTargetAtLeast(44.dp)
                                        ) {
                                            Icon(
                                                Icons.Default.SkipNext,
                                                contentDescription = "الحلقة التالية",
                                                tint = Color.White,
                                                modifier = Modifier.size(28.dp)
                                            )
                                        }
                                    }
                                }
                            }

                            // Right side: Switch to portrait mode icon button
                            AriaIconButton(
                                onClick = {
                                    isPortrait = true
                                },
                                modifier = Modifier
                                    .size(36.dp)
                                    .touchTargetAtLeast(44.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.StayCurrentPortrait,
                                    contentDescription = "الوضع الرأسي",
                                    tint = Color.White,
                                    modifier = Modifier.size(26.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    } // closes else branch of if (isPortrait)
} // closes video container Box

        // Below-video content for Portrait Mode
        if (isPortrait) {
            PortraitPlayerBottomContent(
                activeId = activeId,
                activeTitle = activeTitle,
                isTv = isTv,
                currentSeason = currentSeason,
                currentEpisode = currentEpisode,
                isStream = activeLocalFilePath.isEmpty(),
                streamResolution = streamResolutionText,
                episodes = visibleEpisodes,
                currentEpisodeIndex = currentEpisodeIdxInSlice,
                hasEarlierEpisodes = episodeWindow.hasEarlier(),
                hasLaterEpisodes = episodeWindow.hasLater(episodesList.size),
                remainingLaterEpisodes = episodeWindow.laterCount(episodesList.size),
                onLoadEarlierEpisodes = { episodeWindow.loadEarlier() },
                onLoadLaterEpisodes = { episodeWindow.loadLater(episodesList.size) },
                fillerByAbsolute = fillerByAbsolute,
                episodesBeforeSeason = episodesBeforeSeason,
                selectedSeason = selectedSeason,
                availableSeasons = playerAvailableSeasons,
                episodesLoading = isTv && extensionSession == null &&
                    seriesEpisodes.isEmpty(),
                episodesError = null,
                onRetryEpisodes = { playerRetryTick++ },
                onSelectSeason = { s -> selectedSeason = s },
                onSelectEpisode = { epItem ->
                    if (isExtensionPlayback) {
                        switchExtensionEpisode(epItem)
                    } else {
                        val baseSeriesTitle = activeTitle.substringBefore(" - ")
                        val newTitle = if (epItem.title.contains("الحلقة")) {
                            "$baseSeriesTitle - ${epItem.title}"
                        } else {
                            "$baseSeriesTitle - الموسم ${epItem.season} الحلقة ${epItem.episode}"
                        }
                        switchEpisode(epItem.id, newTitle, epItem.localFilePath)
                    }
                },
                // Extension links are
                // listed one per link by name, as CloudStream does:
                // their heights may all be the Unknown sentinel, and
                // collapsing by height hid every link but one.
                qualityLabels = qualityRowFiles(availableVideoFiles, isExtensionPlayback)
                    .map { file ->
                        com.aria.stream.utils.QualityLabels
                            .rowLabel(file.sizeString, file.resolution)
                    },
                selectedQualityIndex = qualityRowFiles(availableVideoFiles, isExtensionPlayback)
                    .indexOfFirst { file ->
                        if (isExtensionPlayback) {
                            file.url == selectedVideoFile?.url
                        } else {
                            file.resolution == selectedVideoFile?.resolution
                        }
                    }
                    .takeIf { it >= 0 },
                onSelectQualityIndex = { index ->
                    val target = qualityRowFiles(availableVideoFiles, isExtensionPlayback)
                        .getOrNull(index)
                    if (target != null && target != selectedVideoFile) {
                        playStreamFile(
                            target,
                            seekPos = exoPlayer.currentPosition,
                            preservePause = true
                        )
                    }
                },
                availableQualities = availableVideoFiles.map { it.resolution }
                    .filter { it > 0 }.distinct().sorted(),
                selectedQuality = selectedVideoFile?.resolution?.takeIf { it > 0 }
                    ?: streamResolutionText.removeSuffix("p").toIntOrNull()
                        ?.takeIf { it > 0 },
                onSelectQuality = { res ->
                    val targetFile = availableVideoFiles.find { it.resolution == res }
                    if (targetFile != null && targetFile != selectedVideoFile) {
                        val currentPos = exoPlayer.currentPosition
                        playStreamFile(
                            targetFile,
                            seekPos = currentPos,
                            preservePause = true
                        )
                    }
                },
                playbackSpeed = playbackSpeed,
                onCycleSpeed = {
                    playbackSpeed = when (playbackSpeed) {
                        1f -> 1.25f
                        1.25f -> 1.5f
                        1.5f -> 2f
                        2f -> 0.75f
                        else -> 1f
                    }
                    exoPlayer.setPlaybackSpeed(playbackSpeed)
                },
                // Same action as the download button on the episode row: take the
                // episode that is playing now. It is hidden once it is on the device,
                // and the download then shows up in the downloads list like any other.
                // Opens the very same sheet as the download button on an episode
                // row, quality choices included; hidden once the episode is here.
                sourceLabel = when {
                    streamOrigin.startsWith("ext:") ->
                        streamOrigin.removePrefix("ext:")
                    isExtensionPlayback ->
                        extensionSession?.extensionLabel
                            ?.takeIf { it.isNotBlank() } ?: "إضافة"
                    else -> ""
                },
                sourceOptions = if (isMalPlayback) {
                    malProviders.map { provider ->
                        com.aria.stream.extensions.ExtensionHost.labelFor(
                            provider, extensionProviders, installedExtensions
                        )
                    }
                } else {
                    emptyList()
                },
                selectedSourceIndex = malProviders.indexOfFirst { provider ->
                    provider.providerName == extensionSession?.providerName
                }.takeIf { it >= 0 },
                onSelectSourceIndex = if (isMalPlayback) {
                    { index ->
                        malProviders.getOrNull(index)
                            ?.let { switchMalSource(it) }
                    }
                } else {
                    null
                },
                sourceSwitching = malSourceSwitching,
                // An extension downloads the file playing now through
                // the existing queue, quality sheet included.
                onDownloadClick = if (
                    downloadsList.any {
                        it.status == "completed" &&
                            (it.id == "$activeId-ext" || it.id == activeId) &&
                            completedDownloadFileExists(it)
                    }
                ) {
                    null
                } else if (streamOrigin.startsWith("ext:") &&
                    availableVideoFiles.isNotEmpty()
                ) {
                    {
                        // HLS never downloads here and never shows in
                        // the sheet; with nothing else, the button
                        // says why instead of vanishing silently.
                        val downloadable = availableVideoFiles
                            .distinctBy { it.url }
                            .filter { it.streamType != "hls" }
                        when {
                            downloadable.isEmpty() -> Toast.makeText(
                                context,
                                "الروابط المتاحة بصيغة HLS فقط، والتنزيل لا يدعمها بعد",
                                Toast.LENGTH_LONG
                            ).show()
                            downloadable.size == 1 ->
                                startExtensionDownload(downloadable.first())
                            else ->
                                extensionDownloadChoices = downloadable
                        }
                    }
                } else {
                    null
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
            )
        }
    } // closes Column

                // ===== EPISODES DRAWER =====
                AnimatedVisibility(
                    visible = showEpisodesDrawer && !isPortrait,
                    enter = slideInHorizontally(initialOffsetX = { it }) + fadeIn(),
                    exit = slideOutHorizontally(targetOffsetX = { it }) + fadeOut(),
                    modifier = Modifier.align(Alignment.TopEnd)
                ) {
                    Box(Modifier.fillMaxSize()) {
                        // Scrim: tapping outside the Card closes the drawer
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null
                                ) {
                                    showEpisodesDrawer = false
                                }
                        )
                        Card(
                        modifier = Modifier
                            .fillMaxHeight()
                            .width(340.dp)
                            .align(Alignment.TopEnd),
                        shape = RoundedCornerShape(topStart = 16.dp, bottomStart = 16.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.95f))
                    ) {
                        // Same list and same source as the portrait episodes tab, so
                        // the drawer and that tab can never disagree. The season
                        // selection is the screen-level one the tab uses.
                        val availableSeasons = playerAvailableSeasons.ifEmpty {
                            episodesList.map { it.season }.distinct().sorted()
                        }
                        val seasonEps = remember(visibleEpisodes, selectedSeason) {
                            visibleEpisodes.filter { it.season == selectedSeason }.sortedBy { it.episode }
                        }
                        val drawerEarlierRows = if (episodeWindow.hasEarlier()) 1 else 0
                        val drawerEpisodeIds = remember(seasonEps) { seasonEps.map { it.id } }
                        val episodesListState = rememberLazyListState()
                        val currentEpIndex = remember(seasonEps, activeId) {
                            seasonEps.indexOfFirst { it.id == activeId }.coerceAtLeast(0)
                        }

                        // Only when the drawer opens or the episode changes: a batch
                        // being added must not pull him back to the watched episode.
                        LaunchedEffect(showEpisodesDrawer, selectedSeason, currentEpIndex) {
                            if (showEpisodesDrawer && seasonEps.isNotEmpty()) {
                                delay(150)
                                episodesListState.animateScrollToItem(currentEpIndex + drawerEarlierRows)
                            }
                        }

                        val requestEarlierDrawer = rememberEpisodeWindowScroll(
                            state = episodesListState,
                            ids = drawerEpisodeIds,
                            hasEarlier = episodeWindow.hasEarlier(),
                            hasLater = episodeWindow.hasLater(episodesList.size),
                            topRows = drawerEarlierRows,
                            onLoadEarlier = { episodeWindow.loadEarlier() },
                            onLoadLater = { episodeWindow.loadLater(episodesList.size) }
                        )

                        Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("الحلقات", style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold))
                                AriaIconButton(onClick = { showEpisodesDrawer = false }) {
                                    Icon(AriaIcons.Close, "إغلاق")
                                }
                            }
                            Spacer(modifier = Modifier.height(12.dp))

                            if (episodesList.isEmpty()) {
                                Text(
                                    if (extensionSession == null &&
                                        seriesEpisodes.isEmpty()
                                    ) {
                                        "جارٍ تحميل الحلقات..."
                                    } else {
                                        "لا توجد حلقات متاحة لهذا الموسم."
                                    },
                                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f)
                                )
                            } else {
                                // Season selector — navigate between seasons that have downloads
                                LazyRow(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    itemsByKey(availableSeasons, id = { it }) { sNo ->
                                        val selected = sNo == selectedSeason
                                        AriaFilterChip(
                                            selected = selected,
                                            onClick = { selectedSeason = sNo },
                                            label = { Text("الموسم $sNo", fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal) },
                                            colors = FilterChipDefaults.filterChipColors(
                                                selectedContainerColor = MaterialTheme.colorScheme.primary,
                                                selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
                                                containerColor = MaterialTheme.colorScheme.surfaceVariant,
                                                labelColor = MaterialTheme.colorScheme.onSurface
                                            )
                                        )
                                    }
                                }
                                Spacer(modifier = Modifier.height(12.dp))

                                LazyColumn(
                                    state = episodesListState,
                                    modifier = Modifier,
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    if (episodeWindow.hasEarlier()) {
                                        item(key = EPISODE_EARLIER_KEY) {
                                            EpisodeEarlierRow(onClick = requestEarlierDrawer)
                                        }
                                    }
                                    itemsByKey(seasonEps, id = { it.id }) { ep ->
                                        val isPlayingThis = ep.id == activeId ||
                                            (ep.season == currentSeason && ep.episode == currentEpisode)
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clip(RoundedCornerShape(8.dp))
                                                .background(if (isPlayingThis) MaterialTheme.colorScheme.primary.copy(alpha = 0.2f) else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f))
                                                .pressClickable(tier = PressTier.Large) {
                                                    if (isExtensionPlayback) {
                                                        switchExtensionEpisode(ep)
                                                    } else {
                                                        val baseSeriesTitle = activeTitle.substringBefore(" - ")
                                                        val newTitle = if (ep.title.contains("الحلقة")) {
                                                            "$baseSeriesTitle - ${ep.title}"
                                                        } else {
                                                            "$baseSeriesTitle - الموسم ${ep.season} الحلقة ${ep.episode}"
                                                        }
                                                        switchEpisode(ep.id, newTitle, ep.localFilePath)
                                                    }
                                                    showEpisodesDrawer = false
                                                }
                                                .padding(12.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .size(36.dp)
                                                    .clip(CircleShape)
                                                    .background(if (isPlayingThis) MaterialTheme.colorScheme.primary else Color.Gray.copy(alpha = 0.2f)),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                if (isPlayingThis) {
                                                    Icon(AriaIcons.Play, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(20.dp))
                                                } else {
                                                    Text("${ep.episode}", color = MaterialTheme.colorScheme.onSurface, fontWeight = FontWeight.Bold)
                                                }
                                            }
                                            Spacer(modifier = Modifier.width(12.dp))
                                            Text(
                                                text = "الحلقة ${ep.episode}",
                                                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = if (isPlayingThis) FontWeight.Bold else FontWeight.Normal),
                                                color = if (isPlayingThis) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Spacer(modifier = Modifier.width(6.dp))
                                            EpisodeBadges(
                                                indicators = EpisodeIndicators(
                                                    downloaded = ep.isDownloaded,
                                                    fillerKind = fillerKindAt(
                                                        fillerByAbsolute,
                                                        episodesBeforeSeason,
                                                        ep.episode
                                                    )
                                                ),
                                                iconSize = 16.dp
                                            )
                                        }
                                    }
                                    if (episodeWindow.hasLater(episodesList.size)) {
                                        item {
                                            EpisodeLoadingRow(
                                                remaining = episodeWindow.laterCount(episodesList.size)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

    }
