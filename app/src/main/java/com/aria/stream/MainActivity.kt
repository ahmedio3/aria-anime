package com.aria.stream

import com.aria.stream.ui.components.AriaSheet

import com.aria.stream.utils.PrefsKeys

import androidx.lifecycle.compose.collectAsStateWithLifecycle

import android.os.Build
import android.os.Bundle
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch

import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition

import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.aria.stream.ui.navigation.isForwardNavigation
import com.aria.stream.ui.navigation.slideIn
import com.aria.stream.ui.navigation.slideOut
import androidx.activity.compose.BackHandler
import com.aria.stream.data.local.DownloadEntity
import com.aria.stream.ui.screens.*
import com.aria.stream.ui.components.AriaIcons
import com.aria.stream.ui.components.pressClickable
import com.aria.stream.ui.components.downloads.DownloadItemRow
import com.aria.stream.ui.components.downloads.SeriesDetailPage
import com.aria.stream.ui.components.navigation.FloatingBottomNavBar
import com.aria.stream.ui.components.navigation.FloatingSearchOverlay
import com.aria.stream.ui.components.navigation.NavigationTabItem
import com.aria.stream.ui.theme.MyApplicationTheme
import com.aria.stream.ui.viewmodel.MovieViewModel
import com.aria.stream.ui.viewmodel.ViewModelFactory
import com.aria.stream.utils.itemsByKey
import com.aria.stream.ui.components.AriaFloatingActionButton

class MainActivity : ComponentActivity() {

    private val deepLinkState = androidx.compose.runtime.mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        
        deepLinkState.value = extractDeepLink(intent)
        
        enableEdgeToEdge()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            window.isNavigationBarContrastEnforced = false
        }
        setContent {
            val context = applicationContext
            val prefs = com.aria.stream.utils.AriaPrefs.get(context)
            var isDarkMode by remember { mutableStateOf(prefs.getBoolean(PrefsKeys.DARK_MODE, false)) }
            var hapticsEnabled by remember {
                mutableStateOf(prefs.getBoolean(PrefsKeys.HAPTICS_ENABLED, true))
            }

            // Listen for preference changes reactively (no polling loop)
            DisposableEffect(Unit) {
                val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
                    when (key) {
                        PrefsKeys.DARK_MODE -> isDarkMode = prefs.getBoolean(PrefsKeys.DARK_MODE, false)
                        PrefsKeys.HAPTICS_ENABLED -> hapticsEnabled =
                            prefs.getBoolean(PrefsKeys.HAPTICS_ENABLED, true)
                    }
                }
                prefs.registerOnSharedPreferenceChangeListener(listener)
                onDispose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
            }

            SideEffect {
                WindowCompat.getInsetsController(window, window.decorView)
                    .isAppearanceLightStatusBars = !isDarkMode
            }

            MyApplicationTheme(darkTheme = isDarkMode) {
                CompositionLocalProvider(
                    com.aria.stream.ui.components.LocalHapticsEnabled provides hapticsEnabled
                ) {
                    com.aria.stream.ui.components.ShimmerAnimationHost {
                        MainAppContainer(deepLinkState = deepLinkState)
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val dl = extractDeepLink(intent)
        if (dl != null) deepLinkState.value = dl
    }

    private fun extractDeepLink(intent: Intent): String? {
        val uri = intent.data ?: return null
        return com.aria.stream.utils.ShareLinks.parseDeepLink(
            scheme = uri.scheme,
            host = uri.host,
            pathSegments = uri.pathSegments,
            query = uri.queryParameterNames.associateWith {
                uri.getQueryParameter(it).orEmpty()
            }
        )
    }


}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainAppContainer(deepLinkState: androidx.compose.runtime.MutableState<String?> = androidx.compose.runtime.mutableStateOf(null)) {
    val navController = rememberNavController()
    // Remember which screen is open, so a crash report can name it.
    DisposableEffect(navController) {
        val listener = androidx.navigation.NavController.OnDestinationChangedListener { _, destination, _ ->
            com.aria.stream.utils.AppRoute.current = destination.route
        }
        navController.addOnDestinationChangedListener(listener)
        onDispose { navController.removeOnDestinationChangedListener(listener) }
    }
    val context = LocalContext.current.applicationContext as android.app.Application
    
    val movieViewModel: MovieViewModel = viewModel(
        factory = ViewModelFactory(context)
    )

    LaunchedEffect(Unit) {
        movieViewModel.resumePendingDownloads()
    }

    // The one way every list opens a work: watchlist, home shelves,
    // history, statistics, recently viewed, series downloads and the
    // most-liked page all hand their parent id here, and the prefix
    // (or the saved work description) decides the detail page. An
    // extension work needs its saved provider + detail url, so that
    // one route reads Room first; the rest navigate at once.
    val openWorkScope = androidx.compose.runtime.rememberCoroutineScope()
    // mediaType is kept in the signature every list already calls with;
    // routing itself is by parent id (and the saved work description).
    fun openWork(parentId: String, mediaType: String, title: String, poster: String) {
        fun navigate(route: com.aria.stream.utils.WorkRouting.Route,
                     ref: com.aria.stream.data.local.WorkRefEntity?) {
            val workTitle = title.ifBlank { ref?.title.orEmpty() }
            val workPoster = poster.ifBlank { ref?.posterUrl.orEmpty() }
            when (route.kind) {
                com.aria.stream.utils.WorkRouting.Kind.MAL ->
                    navController.navigate(
                        "mal_details/${route.id}" +
                            "?title=${Uri.encode(workTitle)}" +
                            "&posterUrl=${Uri.encode(workPoster)}"
                    )
                com.aria.stream.utils.WorkRouting.Kind.EXTENSION -> {
                    val provider = ref?.providerName?.ifBlank { ref.lastProvider }.orEmpty()
                    val url = ref?.detailUrl.orEmpty()
                    if (provider.isNotBlank() && url.isNotBlank()) {
                        navController.navigate(
                            "ext_details?provider=${Uri.encode(provider)}" +
                                "&url=${Uri.encode(url)}" +
                                "&title=${Uri.encode(workTitle)}" +
                                "&posterUrl=${Uri.encode(workPoster)}"
                        )
                    } else {
                        android.widget.Toast.makeText(
                            context,
                            "تعذّر فتح هذا العمل، افتحه من البحث مرة واحدة",
                            android.widget.Toast.LENGTH_LONG
                        ).show()
                    }
                }
                // A legacy film/series row (or anything this app does
                // not recognise) opens nothing.
                com.aria.stream.utils.WorkRouting.Kind.UNKNOWN -> Unit
            }
        }
        val route = com.aria.stream.utils.WorkRouting.routeFor(parentId)
        if (route.kind == com.aria.stream.utils.WorkRouting.Kind.EXTENSION ||
            route.kind == com.aria.stream.utils.WorkRouting.Kind.UNKNOWN
        ) {
            openWorkScope.launch {
                val ref = com.aria.stream.data.local.WorkRefStore.get(context, parentId)
                val resolved = if (route.kind ==
                    com.aria.stream.utils.WorkRouting.Kind.UNKNOWN
                ) {
                    com.aria.stream.utils.WorkRouting.routeFor(parentId, ref?.kind)
                } else {
                    route
                }
                // A MAL work saved under an extension parent id still
                // opens its MAL page.
                if (ref != null && ref.kind == "mal" && ref.malId > 0) {
                    navigate(
                        com.aria.stream.utils.WorkRouting.Route(
                            com.aria.stream.utils.WorkRouting.Kind.MAL,
                            ref.malId.toString()
                        ),
                        ref
                    )
                } else {
                    navigate(resolved, ref)
                }
            }
        } else {
            navigate(route, null)
        }
    }

    // Enabled CloudStream extensions load once at start (each failure
    // stays its own); the search picker fills in as they arrive.
    val hostActivity = androidx.activity.compose.LocalActivity.current
    LaunchedEffect(Unit) {
        hostActivity?.let {
            com.aria.stream.extensions.ExtensionHost.loadAllEnabled(it)
        }
    }

    // The download service needs POST_NOTIFICATIONS to show its progress card;
    // ask when the first download starts, not on app launch.
    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { /* the download keeps running either way; the card appears once granted */ }

    LaunchedEffect(Unit) {
        movieViewModel.notificationPermissionRequests.collect {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                ContextCompat.checkSelfPermission(context, android.Manifest.permission.POST_NOTIFICATIONS) !=
                PackageManager.PERMISSION_GRANTED
            ) {
                notificationPermissionLauncher.launch(android.Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = navBackStackEntry?.destination?.route

    val isSearchActive by movieViewModel.isSearchActive.collectAsStateWithLifecycle()
    val searchQuery by movieViewModel.searchQuery.collectAsStateWithLifecycle()

    val isDetailRoute = currentRoute?.startsWith("ext_details") == true ||
                        currentRoute?.startsWith("mal_details") == true ||
                        currentRoute?.startsWith("mal_watch_order") == true ||
                        currentRoute?.startsWith("settings-playback-downloads") == true ||
                        currentRoute == "extensions" ||
                        currentRoute?.startsWith("ext_browse") == true ||
                        currentRoute?.startsWith("image_viewer") == true ||
                        currentRoute?.startsWith("player") == true ||
                        currentRoute?.startsWith("offline_player") == true

    BackHandler(enabled = isSearchActive && !isDetailRoute) {
        movieViewModel.closeSearch()
    }

    val tabItems = listOf(
        NavigationTabItem(
            route = "home",
            label = "الرئيسية",
            filledIcon = AriaIcons.HomeFilled,
            outlinedIcon = AriaIcons.HomeOutline
        ),
        NavigationTabItem(
            route = "downloads",
            label = "التنزيلات",
            filledIcon = AriaIcons.Library,
            outlinedIcon = AriaIcons.Library
        ),
        NavigationTabItem(
            route = "settings",
            label = "الإعدادات",
            filledIcon = AriaIcons.SettingsFilled,
            outlinedIcon = AriaIcons.SettingsOutline
        )
    )

    val shouldShowBottomBar = currentRoute in listOf(
        "home", "downloads", "settings"
    )

    LaunchedEffect(deepLinkState.value, currentRoute) {
        if (deepLinkState.value != null && currentRoute != null) {
            navController.navigate(deepLinkState.value!!) {
                launchSingleTop = true
            }
            deepLinkState.value = null
        }
    }

    var showActiveDownloadsSheet by remember { mutableStateOf(false) }

    // Position + visibility of the floating downloads button, kept across launches.
    val fabPrefs = remember { com.aria.stream.utils.AriaPrefs.get(context) }
    var showDownloadFab by remember { mutableStateOf(fabPrefs.getBoolean(PrefsKeys.SHOW_DOWNLOAD_FAB, true)) }
    DisposableEffect(Unit) {
        val listener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == PrefsKeys.SHOW_DOWNLOAD_FAB) showDownloadFab = fabPrefs.getBoolean(PrefsKeys.SHOW_DOWNLOAD_FAB, true)
        }
        fabPrefs.registerOnSharedPreferenceChangeListener(listener)
        onDispose { fabPrefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    var fabOffsetX by remember { mutableFloatStateOf(fabPrefs.getFloat(PrefsKeys.FAB_X, 0f)) }
    var fabOffsetY by remember { mutableFloatStateOf(fabPrefs.getFloat(PrefsKeys.FAB_Y, 0f)) }

    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        if (showActiveDownloadsSheet) {
            ActiveDownloadsSheet(
                viewModel = movieViewModel,
                onDismiss = { showActiveDownloadsSheet = false },
                onCustomize = {
                    showActiveDownloadsSheet = false
                    navController.navigate("settings-playback-downloads?highlight=fab")
                },
                onPlay = { item ->
                    val encodedId = Uri.encode(item.id)
                    val encodedTitle = Uri.encode(item.title)
                    val encodedPath = Uri.encode(item.localFilePath)
                    navController.navigate("offline_player/$encodedId/$encodedTitle?localFilePath=$encodedPath")
                    showActiveDownloadsSheet = false
                }
            )
        }

        Scaffold(
            modifier = Modifier.fillMaxSize(),
            bottomBar = {
                AnimatedVisibility(
                    visible = shouldShowBottomBar,
                    enter = slideInVertically { it },
                    exit = slideOutVertically { it }
                ) {
                    FloatingBottomNavBar(
                        navController = navController,
                        tabs = tabItems,
                        currentRoute = currentRoute ?: "home",
                        isSearchActive = isSearchActive,
                        searchQuery = searchQuery,
                        onOpenSearch = { movieViewModel.openSearch() },
                        onCloseSearch = { movieViewModel.closeSearch() },
                        onSearchQueryChange = { movieViewModel.onSearchQueryChange(it) },
                        onTriggerSearch = { movieViewModel.triggerSearch() }
                    )
                }
            },
            floatingActionButton = {
                val isPlayerRoute = currentRoute?.startsWith("offline_player") == true 
                                    || currentRoute?.startsWith("player") == true
                // Collected here, in the button's own scope, instead of at the
                // root of the app: a download pulse used to recompose the whole
                // screen behind it.
                val activeDownloads = movieViewModel.downloads.collectAsStateWithLifecycle().value
                    .filter {
                        it.status == "downloading" || it.status == "paused" || it.status == "queued"
                    }
                // The active-downloads icon appears only while a download is
                // downloading, queued or paused, everywhere in the app except
                // the landscape player.
                val isLandscapePlayer = isPlayerRoute &&
                    LocalConfiguration.current.orientation ==
                        android.content.res.Configuration.ORIENTATION_LANDSCAPE
                if (showDownloadFab && !isLandscapePlayer && activeDownloads.isNotEmpty()) {
                    val config = LocalConfiguration.current
                    val screenWidthDp = config.screenWidthDp.toFloat()
                    val screenHeightDp = config.screenHeightDp.toFloat()
                    val fabHalfSize = 28f
                    
                    val overallProgress = remember(activeDownloads) {
                        val progresses = activeDownloads.map { it.progress }
                        if (progresses.isEmpty()) 0f 
                        else progresses.average().toFloat() / 100f
                    }
                    
                    com.aria.stream.ui.components.ContextHint(
                        prefKey = com.aria.stream.utils.PrefsKeys.FIRST_RUN_HINT_DOWNLOADS_ICON,
                        text = "اسحب أيقونة التنزيلات النشطة لتغيير مكانها",
                        dismissOnDrag = true,
                        modifier = Modifier.align(Alignment.BottomCenter)
                    )

                    AriaFloatingActionButton(
                        onClick = { showActiveDownloadsSheet = true },
                        shape = CircleShape,
                        containerColor = MaterialTheme.colorScheme.surface,
                        contentColor = MaterialTheme.colorScheme.primary,
                        elevation = FloatingActionButtonDefaults.elevation(defaultElevation = 6.dp),
                        modifier = Modifier
                            .padding(bottom = if (shouldShowBottomBar) 0.dp else 16.dp)
                            .offset(x = fabOffsetX.dp, y = fabOffsetY.dp)
                            .pointerInput(screenWidthDp, screenHeightDp, shouldShowBottomBar) {
                                // Bounds measured from the anchor: the button sits 16dp from the
                                // edge above the nav bar, so it may only travel inward from there.
                                val margin = 16f
                                val bottomReserve = if (shouldShowBottomBar) 96f else 40f
                                val spanX = (screenWidthDp - margin * 2f - fabHalfSize * 2f).coerceAtLeast(0f)
                                val spanY = (screenHeightDp - margin * 2f - fabHalfSize * 2f - bottomReserve)
                                    .coerceAtLeast(0f)
                                detectDragGestures(
                                    onDragEnd = {
                                        fabPrefs.edit()
                                            .putFloat(PrefsKeys.FAB_X, fabOffsetX)
                                            .putFloat(PrefsKeys.FAB_Y, fabOffsetY)
                                            .apply()
                                        com.aria.stream.ui.components.FirstRunHintSignals.downloadsIconDragged()
                                    }
                                ) { change, dragAmount ->
                                    change.consume()
                                    fabOffsetX = (fabOffsetX - dragAmount.x).coerceIn(-spanX, 0f)
                                    fabOffsetY = (fabOffsetY + dragAmount.y).coerceIn(-spanY, 0f)
                                }
                            }
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier.size(56.dp)
                        ) {
                            CircularProgressIndicator(
                                progress = { overallProgress },
                                modifier = Modifier.size(50.dp),
                                color = MaterialTheme.colorScheme.primary,
                                trackColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
                                strokeWidth = 2.5.dp
                            )
                            Icon(
                                imageVector = AriaIcons.Download,
                                contentDescription = "التنزيلات النشطة",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            val layoutDirection = LocalLayoutDirection.current
            Box(modifier = Modifier.fillMaxSize()) {
                NavHost(
                    navController = navController,
                    startDestination = "home",
                    modifier = Modifier.fillMaxSize(),
                enterTransition = {
                    val forward = isForwardNavigation(
                        initialState.destination.route,
                        targetState.destination.route,
                        isPopTransition = false
                    )
                    slideIn(forward, layoutDirection)
                },
                exitTransition = {
                    val forward = isForwardNavigation(
                        initialState.destination.route,
                        targetState.destination.route,
                        isPopTransition = false
                    )
                    slideOut(forward, layoutDirection)
                },
                popEnterTransition = { EnterTransition.None },
                popExitTransition = { slideOut(false, layoutDirection) }
            ) {
            composable("home") {
                HomeScreen(
                    viewModel = movieViewModel,
                    onNavigateToSettings = {
                        navController.navigate("settings")
                    },
                    onNavigateToWatchlist = {
                        navController.navigate("watchlist")
                    },
                    onNavigateToProfile = { navController.navigate("edit-name") },
                    onResumePlayback = { id, title, localPath ->
                        val encodedId = Uri.encode(id)
                        val encodedTitle = Uri.encode(title)
                        val encodedPath = Uri.encode(localPath)
                        if (localPath.isNotEmpty()) {
                            navController.navigate("offline_player/$encodedId/$encodedTitle?localFilePath=$encodedPath")
                        } else {
                            navController.navigate("offline_player/$encodedId/$encodedTitle?localFilePath=")
                        }
                    },
                    onViewImage = { url, imgTitle, kind ->
                        navController.navigate(
                            "image_viewer?imageUrl=${Uri.encode(url)}&title=${Uri.encode(imgTitle)}&kind=$kind"
                        )
                    },
                    onSeeAllContinueWatching = { navController.navigate("history") },
                    onOpenWork = { parentId, type, workTitle, poster ->
                        openWork(parentId, type, workTitle, poster)
                    }
                )
            }

            composable("watchlist") {
                WatchlistScreen(
                    viewModel = movieViewModel,
                    onBackClick = { navController.popBackStack() },
                    onOpenWork = { parentId, type, workTitle, poster ->
                        openWork(parentId, type, workTitle, poster)
                    }
                )
            }

            composable(
                route = "downloads",
                enterTransition = {
                    val forward = isForwardNavigation(
                        initialState.destination.route,
                        targetState.destination.route,
                        isPopTransition = false
                    )
                    slideIn(forward, layoutDirection)
                },
                exitTransition = {
                    val forward = isForwardNavigation(
                        initialState.destination.route,
                        targetState.destination.route,
                        isPopTransition = false
                    )
                    slideOut(forward, layoutDirection)
                }
            ) {
                DownloadsScreen(
                    viewModel = movieViewModel,
                    onNavigateToPlayer = { id, title, localPath ->
                        val encodedId = Uri.encode(id)
                        val encodedTitle = Uri.encode(title)
                        val encodedPath = Uri.encode(localPath)
                        navController.navigate("offline_player/$encodedId/$encodedTitle?localFilePath=$encodedPath")
                    },
                    navController = navController
                )
            }

            composable("saved-images") {
                SavedImagesScreen(
                    onBackClick = { navController.popBackStack() },
                    onViewImage = { url, imgTitle, kind, localPath ->
                        navController.navigate(
                            "image_viewer?imageUrl=${Uri.encode(url)}&title=${Uri.encode(imgTitle)}&kind=$kind&localPath=${Uri.encode(localPath)}"
                        )
                    }
                )
            }

            composable(
                route = "image_viewer?imageUrl={imageUrl}&title={title}&kind={kind}&localPath={localPath}",
                arguments = listOf(
                    navArgument("imageUrl") { type = NavType.StringType; defaultValue = "" },
                    navArgument("title") { type = NavType.StringType; defaultValue = "" },
                    navArgument("kind") { type = NavType.StringType; defaultValue = "poster" },
                    navArgument("localPath") { type = NavType.StringType; defaultValue = "" }
                )
            ) { entry ->
                ImageViewerScreen(
                    imageUrl = entry.arguments?.getString("imageUrl") ?: "",
                    title = entry.arguments?.getString("title") ?: "",
                    kind = entry.arguments?.getString("kind") ?: "poster",
                    localPath = entry.arguments?.getString("localPath") ?: "",
                    onBackClick = { navController.popBackStack() }
                )
            }

            composable("settings") {
                SettingsScreen(
                    viewModel = movieViewModel,
                    onNavigateToEditName = { navController.navigate("edit-name") },
                    onNavigateToWatchlist = { navController.navigate("watchlist") },
                    onNavigateToSavedImages = { navController.navigate("saved-images") },
                    onNavigateToTopLiked = { navController.navigate("top-liked") },
                    onNavigateToHistory = { navController.navigate("history") },
                    onNavigateToStats = { navController.navigate("stats") },
                    onNavigateToExtensions = { navController.navigate("extensions") },
                    onNavigateToPlaybackDownloads = {
                        navController.navigate("settings-playback-downloads")
                    }
                )
            }

            composable(
                route = "settings-playback-downloads?highlight={highlight}",
                arguments = listOf(
                    navArgument("highlight") {
                        type = NavType.StringType; defaultValue = ""
                    }
                )
            ) { backStackEntry ->
                PlaybackDownloadSettingsScreen(
                    viewModel = movieViewModel,
                    onBackClick = { navController.popBackStack() },
                    highlight = backStackEntry.arguments
                        ?.getString("highlight") ?: ""
                )
            }

            composable("extensions") {
                ExtensionsScreen(
                    onBackClick = { navController.popBackStack() }
                )
            }

            composable(
                route = "ext_browse?provider={provider}&label={label}",
                arguments = listOf(
                    navArgument("provider") {
                        type = NavType.StringType; defaultValue = ""
                    },
                    navArgument("label") {
                        type = NavType.StringType; defaultValue = ""
                    }
                )
            ) { backStackEntry ->
                ExtensionBrowseScreen(
                    providerName = backStackEntry.arguments
                        ?.getString("provider") ?: "",
                    label = backStackEntry.arguments
                        ?.getString("label") ?: "",
                    viewModel = movieViewModel,
                    onBackClick = { navController.popBackStack() },
                    onOpenWork = { parentId, type, workTitle, poster ->
                        openWork(parentId, type, workTitle, poster)
                    }
                )
            }

            composable(
                route = "ext_details?provider={provider}&url={url}&title={title}&posterUrl={posterUrl}",
                arguments = listOf(
                    navArgument("provider") { type = NavType.StringType; defaultValue = "" },
                    navArgument("url") { type = NavType.StringType; defaultValue = "" },
                    navArgument("title") { type = NavType.StringType; defaultValue = "" },
                    navArgument("posterUrl") { type = NavType.StringType; defaultValue = "" }
                )
            ) { backStackEntry ->
                ExtensionDetailScreen(
                    providerName = backStackEntry.arguments?.getString("provider") ?: "",
                    detailUrl = backStackEntry.arguments?.getString("url") ?: "",
                    titleParams = backStackEntry.arguments?.getString("title") ?: "",
                    posterParams = backStackEntry.arguments?.getString("posterUrl") ?: "",
                    viewModel = movieViewModel,
                    onBackClick = { navController.popBackStack() },
                    onPlayClick = { mediaId, playTitle, localPath ->
                        navController.navigate(
                            "offline_player/$mediaId/${Uri.encode(playTitle)}" +
                                "?localFilePath=${Uri.encode(localPath)}"
                        )
                    },
                    onViewImage = { url, imgTitle, kind ->
                        navController.navigate(
                            "image_viewer?imageUrl=${Uri.encode(url)}&title=${Uri.encode(imgTitle)}&kind=$kind"
                        )
                    },
                    onOpenExtensionDetail = { provider, url, itemTitle, itemPoster ->
                        navController.navigate(
                            "ext_details?provider=${Uri.encode(provider)}" +
                                "&url=${Uri.encode(url)}" +
                                "&title=${Uri.encode(itemTitle)}" +
                                "&posterUrl=${Uri.encode(itemPoster)}"
                        )
                    }
                )
            }

            composable(
                route = "mal_details/{malId}?title={title}&posterUrl={posterUrl}",
                arguments = listOf(
                    navArgument("malId") { type = NavType.IntType },
                    navArgument("title") { type = NavType.StringType; defaultValue = "" },
                    navArgument("posterUrl") { type = NavType.StringType; defaultValue = "" }
                )
            ) { backStackEntry ->
                com.aria.stream.ui.screens.MalDetailScreen(
                    malId = backStackEntry.arguments?.getInt("malId") ?: 0,
                    titleParams = backStackEntry.arguments?.getString("title") ?: "",
                    posterParams = backStackEntry.arguments?.getString("posterUrl") ?: "",
                    viewModel = movieViewModel,
                    onBackClick = { navController.popBackStack() },
                    onPlayClick = { mediaId, playTitle, localPath ->
                        navController.navigate(
                            "offline_player/$mediaId/${Uri.encode(playTitle)}" +
                                "?localFilePath=${Uri.encode(localPath)}"
                        )
                    },
                    onOpenExtensions = { navController.navigate("extensions") },
                    onOpenWatchOrder = { id ->
                        navController.navigate("mal_watch_order/$id")
                    },
                    onViewImage = { url, imgTitle, kind ->
                        navController.navigate(
                            "image_viewer?imageUrl=${Uri.encode(url)}&title=${Uri.encode(imgTitle)}&kind=$kind"
                        )
                    }
                )
            }

            composable(
                route = "mal_watch_order/{malId}",
                arguments = listOf(
                    navArgument("malId") { type = NavType.IntType }
                )
            ) { backStackEntry ->
                com.aria.stream.ui.screens.MalWatchOrderScreen(
                    malId = backStackEntry.arguments?.getInt("malId") ?: 0,
                    onBackClick = { navController.popBackStack() },
                    onOpenMal = { id, title, poster ->
                        navController.navigate(
                            "mal_details/$id?title=${Uri.encode(title)}" +
                                "&posterUrl=${Uri.encode(poster)}"
                        )
                    }
                )
            }

            // Watch path merged with downloads: one entry per story,
            // downloaded parts only, each opening its own
            // downloaded-series page.
            composable(
                route = "mal_downloads_family/{malId}",
                arguments = listOf(
                    navArgument("malId") { type = NavType.IntType }
                )
            ) { backStackEntry ->
                val familyMalId = backStackEntry.arguments
                    ?.getInt("malId") ?: 0
                val allDownloads by movieViewModel.downloads
                    .collectAsStateWithLifecycle(initialValue = emptyList())
                val downloadedCounts = remember(allDownloads) {
                    allDownloads.filter { it.mediaType == "tv" }
                        .groupBy { it.mediaId }
                        .mapNotNull { (mediaId, rows) ->
                            mediaId.removePrefix("ext_mal")
                                .toIntOrNull()?.takeIf { it > 0 }
                                ?.let { it to rows.size }
                        }.toMap()
                }
                com.aria.stream.ui.screens.MalWatchOrderScreen(
                    malId = familyMalId,
                    onBackClick = { navController.popBackStack() },
                    onOpenMal = { id, title, poster ->
                        navController.navigate(
                            "mal_details/$id?title=${Uri.encode(title)}" +
                                "&posterUrl=${Uri.encode(poster)}"
                        )
                    },
                    downloadedCounts = downloadedCounts,
                    onOpenDownloaded = { id ->
                        navController.navigate("series_downloads/ext_mal$id")
                    },
                    onOpenFullOrder = {
                        navController.navigate("mal_watch_order/$familyMalId")
                    }
                )
            }

            composable("stats") {
                val stats by movieViewModel.watchStats.collectAsStateWithLifecycle()
                LaunchedEffect(Unit) {
                    movieViewModel.ensureWatchStatsRestored()
                    movieViewModel.refreshWatchStats()
                }
                StatsScreen(
                    stats = stats,
                    onBackClick = { navController.popBackStack() },
                    onOpenTitle = { mediaKey, mediaType, workTitle, poster ->
                        openWork(mediaKey, mediaType, workTitle, poster)
                    },
                    onOpenLog = { navController.navigate("watch-log") },
                    onOpenTopTitles = { navController.navigate("top-titles") }
                )
            }

            composable("top-titles") {
                val stats by movieViewModel.watchStats.collectAsStateWithLifecycle()
                com.aria.stream.ui.screens.TopTitlesScreen(
                    titles = stats.titles,
                    onBackClick = { navController.popBackStack() },
                    onOpenTitle = { mediaKey, mediaType, workTitle, poster ->
                        openWork(mediaKey, mediaType, workTitle, poster)
                    },
                    onDeleteTitles = { keys ->
                        movieViewModel.deleteWatchStatsTitles(keys)
                    }
                )
            }

            composable("watch-log") {
                val stats by movieViewModel.watchStats.collectAsStateWithLifecycle()
                WatchLogScreen(
                    sessions = stats.sessions,
                    onBackClick = { navController.popBackStack() }
                )
            }






            composable("history") {
                HistoryScreen(
                    viewModel = movieViewModel,
                    onBack = { navController.popBackStack() },
                    onResume = { item ->
                        val playbackTitle = if (item.mediaType == "tv") {
                            "${item.title} - الموسم ${item.season} الحلقة ${item.episode}"
                        } else item.title
                        val localPath = item.localFilePath.takeIf {
                            it.isNotBlank() && (it.startsWith("content://") || java.io.File(it).exists())
                        }.orEmpty()
                        val encodedId = Uri.encode(item.id)
                        val encodedTitle = Uri.encode(playbackTitle)
                        if (localPath.isNotEmpty()) {
                            navController.navigate("offline_player/$encodedId/$encodedTitle?localFilePath=${Uri.encode(localPath)}")
                        } else {
                            navController.navigate("offline_player/$encodedId/$encodedTitle?localFilePath=")
                        }
                    },
                    onOpenLiked = { show ->
                        openWork(show.workId, show.mediaType, show.title, show.posterPath)
                    },
                    onOpenDetails = { item ->
                        openWork(item.parentId, item.mediaType, item.title, item.posterPath)
                    },
                    onOpenWork = { parentId, type, workTitle, poster ->
                        openWork(parentId, type, workTitle, poster)
                    },
                    onViewPoster = { item ->
                        val raw = item.imagePath.ifBlank { item.posterPath }
                        // Anime posters are full urls; a bare relative
                        // path is a legacy row with nothing to show.
                        val url = if (raw.startsWith("http")) {
                            com.aria.stream.utils.fullQualityImageUrl(raw)
                        } else {
                            ""
                        }
                        if (url.isNotBlank()) {
                            navController.navigate(
                                "image_viewer?imageUrl=${Uri.encode(url)}&title=${Uri.encode(item.title)}&kind=${if (item.mediaType == "tv") "backdrop" else "poster"}"
                            )
                        }
                    }
                )
            }


            composable("edit-name") {
                EditNameScreen(
                    onBackClick = { navController.popBackStack() }
                )
            }

            composable("top-liked") {
                TopLikedScreen(
                    onBackClick = { navController.popBackStack() },
                    onOpenShow = { workId, mediaType, workTitle, poster ->
                        openWork(workId, mediaType, workTitle, poster)
                    }
                )
            }

        composable(
            route = "series_downloads/{seriesId}",
            arguments = listOf(
                navArgument("seriesId") { type = NavType.StringType }
            ),
            popExitTransition = { ExitTransition.None }
        ) { backStackEntry ->
            val seriesId = backStackEntry.arguments?.getString("seriesId") ?: ""
            SeriesDetailPage(
                seriesId = seriesId,
                viewModel = movieViewModel,
                onNavigateToPlayer = { id, title, localPath ->
                    val encodedId = Uri.encode(id)
                    val encodedTitle = Uri.encode(title)
                    val encodedPath = Uri.encode(localPath)
                    navController.navigate("offline_player/$encodedId/$encodedTitle?localFilePath=$encodedPath")
                },
                onBack = { navController.popBackStack() },
                onPillClick = { workTitle, poster ->
                    openWork(seriesId, "tv", workTitle, poster)
                }
            )
        }

            composable(
                route = "offline_player/{mediaId}/{title}?localFilePath={localFilePath}",
                enterTransition = { fadeIn() },
                exitTransition = { fadeOut() },
                arguments = listOf(
                    navArgument("mediaId") { type = NavType.StringType },
                    navArgument("title") { type = NavType.StringType },
                    navArgument("localFilePath") { type = NavType.StringType; defaultValue = "" }
                )
            ) { backStackEntry ->
                val rawMediaId = backStackEntry.arguments?.getString("mediaId") ?: ""
                val rawTitle = backStackEntry.arguments?.getString("title") ?: ""
                val rawPath = backStackEntry.arguments?.getString("localFilePath") ?: ""
                
                val mediaId = java.net.URLDecoder.decode(rawMediaId, "UTF-8")
                val decodedTitle = java.net.URLDecoder.decode(rawTitle, "UTF-8")
                val decodedPath = java.net.URLDecoder.decode(rawPath, "UTF-8")

                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    OfflinePlayerScreen(
                        mediaId = mediaId,
                        title = decodedTitle,
                        localFilePath = decodedPath,
                        viewModel = movieViewModel,
                        onBack = { navController.popBackStack() }
                    )
                }
            }


        }

        AnimatedVisibility(
            visible = isSearchActive && !isDetailRoute,
            enter = fadeIn() + slideInVertically { it / 8 },
            exit = fadeOut() + slideOutVertically { it / 8 }
        ) {
            FloatingSearchOverlay(
                viewModel = movieViewModel,
                onNavigateToExtensionDetail = { provider, url, title, posterUrl ->
                    navController.navigate(
                        "ext_details?provider=${Uri.encode(provider)}" +
                            "&url=${Uri.encode(url)}" +
                            "&title=${Uri.encode(title)}" +
                            "&posterUrl=${Uri.encode(posterUrl)}"
                    )
                },
                onNavigateToMalDetail = { malId, title, posterUrl ->
                    navController.navigate(
                        "mal_details/$malId" +
                            "?title=${Uri.encode(title)}" +
                            "&posterUrl=${Uri.encode(posterUrl)}"
                    )
                },
                onOpenWork = { parentId, type, workTitle, poster ->
                    openWork(parentId, type, workTitle, poster)
                }
            )
        }
    }
    }
    }
}

/** The bottom sheet listing everything that is downloading, paused or queued. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ActiveDownloadsSheet(
    viewModel: MovieViewModel,
    onDismiss: () -> Unit,
    onCustomize: () -> Unit,
    onPlay: (DownloadEntity) -> Unit
) {
    val activeDownloads = viewModel.downloads.collectAsStateWithLifecycle().value.filter {
        it.status == "downloading" || it.status == "paused" || it.status == "queued"
    }
    AriaSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        tonalElevation = 8.dp
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "التنزيلات النشطة",
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Start,
                    modifier = Modifier.weight(1f)
                )
                Box(
                    modifier = Modifier
                        .heightIn(min = 44.dp)
                        .clip(RoundedCornerShape(50))
                        .pressClickable(onClick = onCustomize)
                        .padding(horizontal = 8.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        "تخصيص",
                        color = MaterialTheme.colorScheme.primary,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
            if (activeDownloads.isEmpty()) {
                Text(
                    "لا توجد تنزيلات نشطة حاليًا",
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f),
                    modifier = Modifier.padding(bottom = 16.dp)
                )
            } else {
                val sortedDls = remember(activeDownloads) {
                    activeDownloads.sortedByDescending { it.addedAt }
                }
                LazyColumn(modifier = Modifier.fillMaxWidth()) {
                    itemsByKey(sortedDls, id = { it.id }) { item ->
                        DownloadItemRow(
                            item = item,
                            viewModel = viewModel,
                            onPlayClick = { onPlay(item) },
                            showSourceTag = false
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                    }
                }
            }
        }
    }
}
