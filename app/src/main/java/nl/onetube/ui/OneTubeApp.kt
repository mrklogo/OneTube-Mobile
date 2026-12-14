package nl.onetube.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PlaylistPlay
import androidx.compose.material.icons.automirrored.outlined.PlaylistPlay
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.PlayCircle
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import nl.onetube.R
import nl.onetube.core.ContractConstants
import nl.onetube.data.model.LocalRootRecord
import nl.onetube.data.model.VideoWithChannel
import nl.onetube.sync.ServerConnectionStatus
import nl.onetube.ui.components.ConnectionStatusPill
import nl.onetube.ui.components.OneUiCardShape
import nl.onetube.ui.screens.ChannelDetailScreen
import nl.onetube.ui.screens.FloatingMiniPlayer
import nl.onetube.ui.screens.HistoryScreen
import nl.onetube.ui.screens.HomeScreen
import nl.onetube.ui.screens.OneTokScreen
import nl.onetube.ui.screens.PairingScreen
import nl.onetube.ui.screens.PlayerScreen
import nl.onetube.ui.screens.PlaylistDetailScreen
import nl.onetube.ui.screens.PlaylistsTabScreen
import nl.onetube.ui.screens.SettingsScreen
import nl.onetube.ui.theme.OneTubeTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

object OneTubeRoutes {
    const val HOME = "home"
    const val ONETOK = "onetok"
    const val PLAYLISTS = "playlists"
    const val HISTORY = "history"
    const val SETTINGS = "settings"
    const val PAIRING = "pairing"
    const val CHANNEL = "channel/{channelId}"
    const val PLAYLIST_DETAIL = "playlist/{playlistId}"

    fun channel(channelId: String): String = "channel/${Uri.encode(channelId)}"
    fun playlist(playlistId: String): String = "playlist/${Uri.encode(playlistId)}"
}

private data class PrimaryTab(
    val route: String,
    val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String
)

// Exact 5 primary tabs: Home, OneTok, Playlists, History, Settings
private val PrimaryTabs = listOf(
    PrimaryTab(OneTubeRoutes.HOME, R.string.nav_home, Icons.Filled.Home, Icons.Outlined.Home, "nav_home"),
    PrimaryTab(OneTubeRoutes.ONETOK, R.string.nav_onetok, Icons.Filled.PlayCircle, Icons.Outlined.PlayCircle, "nav_onetok"),
    PrimaryTab(OneTubeRoutes.PLAYLISTS, R.string.nav_playlists, Icons.AutoMirrored.Filled.PlaylistPlay, Icons.AutoMirrored.Outlined.PlaylistPlay, "nav_playlists"),
    PrimaryTab(OneTubeRoutes.HISTORY, R.string.nav_history, Icons.Filled.History, Icons.Outlined.History, "nav_history"),
    PrimaryTab(OneTubeRoutes.SETTINGS, R.string.nav_settings, Icons.Filled.Settings, Icons.Outlined.Settings, "nav_settings")
)

@Composable
fun OneTubeApp(
    viewModel: OneTubeViewModel,
    isInPiPModeFlow: StateFlow<Boolean> = remember { MutableStateFlow(false) },
    onRequestPiP: () -> Unit = {}
) {
    val context = LocalContext.current
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val pairingState by viewModel.pairingState.collectAsStateWithLifecycle()
    val connectionStatus by viewModel.connectionStatus.collectAsStateWithLifecycle()
    val isSyncing by viewModel.isSyncing.collectAsStateWithLifecycle()
    val isScanning by viewModel.isScanning.collectAsStateWithLifecycle()
    val isRefreshing by viewModel.isRefreshing.collectAsStateWithLifecycle()
    val downloads by viewModel.downloads.collectAsStateWithLifecycle()
    val oneTokCacheState by viewModel.oneTokCacheState.collectAsStateWithLifecycle()
    val localSettings by viewModel.localSettings.collectAsStateWithLifecycle()
    val playerState by viewModel.playerController.state.collectAsStateWithLifecycle()
    val isInPiPMode by isInPiPModeFlow.collectAsStateWithLifecycle()

    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route
    val scope = rememberCoroutineScope()
    val searchFocusRequester = remember { FocusRequester() }

    val initialMoviesYoutubeUri = remember {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Uri.parse("content://com.android.externalstorage.documents/document/primary%3AMovies%2FYoutube")
        } else null
    }

    val isPlayerExpanded = playerState.currentVideoId != null && !playerState.isMinimized
    val isMiniPlayerVisible = playerState.currentVideoId != null && playerState.isMinimized && !isInPiPMode

    val showPrimaryNav = !isPlayerExpanded && !isInPiPMode && currentRoute != OneTubeRoutes.PAIRING

    var pendingPlaylistVideoId by remember { mutableStateOf<String?>(null) }
    var pendingRegrantRoot by remember { mutableStateOf<LocalRootRecord?>(null) }
    var showVersionUnsupportedDialog by remember { mutableStateOf(false) }

    // Android 13+ (API 33+) one-time runtime POST_NOTIFICATIONS request with safe fallback on denial
    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { _ ->
        // Playback and downloads continue safely even if notifications are denied
    }
    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            val settingsStore = viewModel.container.localSettings
            if (!granted && !settingsStore.hasRequestedNotificationPermission()) {
                settingsStore.markNotificationPermissionRequested()
                runCatching {
                    notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
            }
        }
    }

    // §5.2 & §7.8 Global 401 auth_invalid/device_revoked -> open PairingScreen; 426 -> update dialog
    LaunchedEffect(connectionStatus) {
        when (connectionStatus) {
            ServerConnectionStatus.AuthRevoked -> {
                if (playerState.currentVideoId != null && !playerState.isMinimized) {
                    viewModel.playerController.minimizeToMiniPlayer()
                }
                Toast.makeText(
                    context,
                    context.getString(R.string.status_auth_revoked),
                    Toast.LENGTH_LONG
                ).show()
                if (navController.currentDestination?.route != OneTubeRoutes.PAIRING) {
                    navController.navigate(OneTubeRoutes.PAIRING) {
                        launchSingleTop = true
                    }
                }
            }
            ServerConnectionStatus.VersionUnsupported -> {
                showVersionUnsupportedDialog = true
            }
            else -> Unit
        }
    }

    // §8.1 SAF Document Tree pickers with persistable read URI permissions
    val mediaTreePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            viewModel.addLocalRoot(uri, "media")
        }
    }

    val oneTokTreePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            viewModel.addLocalRoot(uri, "onetok")
        }
    }

    val regrantTreePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        val target = pendingRegrantRoot
        pendingRegrantRoot = null
        if (uri != null && target != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            viewModel.regrantLocalRoot(target, uri)
        }
    }

    // SAF Backup / Restore / Open JSON launchers
    val backupSqliteLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { uri ->
        if (uri != null) {
            viewModel.exportSqliteBackup(uri) { ok ->
                Toast.makeText(
                    context,
                    context.getString(if (ok) R.string.data_backup_success else R.string.data_restore_failed),
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    val restoreSqliteLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            viewModel.restoreSqliteBackup(uri) { ok ->
                Toast.makeText(
                    context,
                    context.getString(if (ok) R.string.data_restore_success else R.string.data_restore_failed),
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    val exportJsonLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) {
            viewModel.exportOpenJson(uri) { ok ->
                Toast.makeText(
                    context,
                    context.getString(if (ok) R.string.data_export_json_success else R.string.data_import_json_failed),
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    val importJsonLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            viewModel.importOpenJson(uri) { count ->
                val msg = if (count >= 0) {
                    context.getString(R.string.data_import_json_success, count)
                } else {
                    context.getString(R.string.data_import_json_failed)
                }
                Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
            }
        }
    }

    val openVideo: (VideoWithChannel, String?, List<VideoWithChannel>?) -> Unit = { item, playlistId, customQueue ->
        if (!item.isPlayable) {
            Toast.makeText(context, context.getString(R.string.video_unavailable_toast), Toast.LENGTH_SHORT).show()
        } else {
            viewModel.playerController.openVideo(
                videoId = item.video.videoId,
                playlistId = playlistId,
                customPlaylistVideos = customQueue
            )
        }
    }

    // Direct tab navigation fix: clears deep channel/playlist backstack immediately without needing back button
    val navigateTab: (String) -> Unit = { route ->
        if (playerState.currentVideoId != null && !playerState.isMinimized) {
            viewModel.playerController.minimizeToMiniPlayer()
        }
        navController.navigate(route) {
            popUpTo(navController.graph.findStartDestination().id) {
                saveState = false
                inclusive = (route == OneTubeRoutes.HOME)
            }
            launchSingleTop = true
            restoreState = false
        }
    }

    // Handle hardware/gesture back when player overlay is expanded
    BackHandler(enabled = isPlayerExpanded) {
        if (playerState.isFullscreen) {
            viewModel.playerController.setFullscreen(false)
        } else {
            viewModel.playerController.minimizeToMiniPlayer()
        }
    }

    OneTubeTheme(
        themeMode = uiState.preferences.theme,
        accentHex = uiState.preferences.accentColor
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .onPreviewKeyEvent { event ->
                    if (event.type == KeyEventType.KeyDown && event.isCtrlPressed && event.key == Key.K && !isPlayerExpanded && !isInPiPMode) {
                        if (currentRoute != OneTubeRoutes.HOME) {
                            navigateTab(OneTubeRoutes.HOME)
                        }
                        scope.launch {
                            delay(80L)
                            runCatching { searchFocusRequester.requestFocus() }
                        }
                        true
                    } else {
                        false
                    }
                }
                .onKeyEvent { event ->
                    if (event.type == KeyEventType.KeyDown && !event.isCtrlPressed && !event.isAltPressed && showPrimaryNav) {
                        when (event.key) {
                            Key.One -> { navigateTab(OneTubeRoutes.HOME); true }
                            Key.Two -> { navigateTab(OneTubeRoutes.ONETOK); true }
                            Key.Three -> { navigateTab(OneTubeRoutes.PLAYLISTS); true }
                            Key.Four -> { navigateTab(OneTubeRoutes.HISTORY); true }
                            Key.Five -> { navigateTab(OneTubeRoutes.SETTINGS); true }
                            else -> false
                        }
                    } else {
                        false
                    }
                }
        ) {
            val useNavigationRail = maxWidth >= 600.dp
            val miniPlayerWidth = if (maxWidth >= 700.dp) 216.dp else 172.dp

            Box(modifier = Modifier.fillMaxSize()) {
                Scaffold(
                    contentWindowInsets = WindowInsets(0),
                    bottomBar = {
                        if (showPrimaryNav && !useNavigationRail) {
                            val navBarItemColors = NavigationBarItemDefaults.colors(
                                selectedIconColor = MaterialTheme.colorScheme.primary,
                                selectedTextColor = MaterialTheme.colorScheme.primary,
                                indicatorColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.18f),
                                unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            NavigationBar {
                                PrimaryTabs.forEach { tab ->
                                    val selected = currentRoute == tab.route
                                    NavigationBarItem(
                                        selected = selected,
                                        onClick = { navigateTab(tab.route) },
                                        icon = {
                                            Icon(
                                                imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                                contentDescription = stringResource(tab.labelRes)
                                            )
                                        },
                                        label = {
                                            Text(
                                                text = stringResource(tab.labelRes),
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        },
                                        colors = navBarItemColors,
                                        modifier = Modifier.testTag(tab.testTag)
                                    )
                                }
                            }
                        }
                    }
                ) { innerPadding ->
                    val bottomBarPadding = PaddingValues(bottom = innerPadding.calculateBottomPadding())
                    Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(bottomBarPadding)
                            .consumeWindowInsets(bottomBarPadding)
                    ) {
                        if (showPrimaryNav && useNavigationRail) {
                            val navRailItemColors = NavigationRailItemDefaults.colors(
                                selectedIconColor = MaterialTheme.colorScheme.primary,
                                selectedTextColor = MaterialTheme.colorScheme.primary,
                                indicatorColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.18f),
                                unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            NavigationRail(
                                windowInsets = WindowInsets.safeDrawing.only(
                                    WindowInsetsSides.Vertical + WindowInsetsSides.Start
                                ),
                                header = {
                                    ConnectionStatusPill(
                                        status = connectionStatus,
                                        isSyncing = isSyncing,
                                        onClick = { navController.navigate(OneTubeRoutes.PAIRING) },
                                        modifier = Modifier.padding(top = 8.dp, bottom = 4.dp)
                                    )
                                }
                            ) {
                                PrimaryTabs.forEach { tab ->
                                    val selected = currentRoute == tab.route
                                    NavigationRailItem(
                                        selected = selected,
                                        onClick = { navigateTab(tab.route) },
                                        icon = {
                                            Icon(
                                                imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                                contentDescription = stringResource(tab.labelRes)
                                            )
                                        },
                                        label = { Text(stringResource(tab.labelRes), maxLines = 1) },
                                        colors = navRailItemColors,
                                        modifier = Modifier.testTag(tab.testTag)
                                    )
                                }
                            }
                        }

                        val cutoutSides = if (showPrimaryNav && useNavigationRail) {
                            WindowInsetsSides.End
                        } else {
                            WindowInsetsSides.Horizontal
                        }
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .windowInsetsPadding(WindowInsets.displayCutout.only(cutoutSides))
                        ) {
                            NavHost(
                                navController = navController,
                                startDestination = OneTubeRoutes.HOME
                            ) {
                                composable(OneTubeRoutes.HOME) {
                                    HomeScreen(
                                        uiState = uiState,
                                        connectionStatus = connectionStatus,
                                        isSyncing = isSyncing,
                                        isRefreshing = isRefreshing,
                                        imageLoader = viewModel.container.imageLoader,
                                        searchFocusRequester = searchFocusRequester,
                                        buildThumbnailUrl = viewModel::buildThumbnailUrl,
                                        buildAvatarUrl = viewModel::buildAvatarUrl,
                                        onSearchQueryChange = viewModel::updateSearchQuery,
                                        onSelectCategory = viewModel::selectCategory,
                                        onVideoClick = { openVideo(it, null, null) },
                                        onChannelClick = { chId ->
                                            viewModel.loadChannel(chId)
                                            navController.navigate(OneTubeRoutes.channel(chId))
                                        },
                                        onToggleSubscribe = viewModel::toggleSubscription,
                                        onPlaylistClick = { plId ->
                                            viewModel.loadPlaylist(plId)
                                            navController.navigate(OneTubeRoutes.playlist(plId))
                                        },
                                        onLikeVideo = { vid -> viewModel.setReaction(vid, 1, false) },
                                        onWatchLater = viewModel::addToWatchLater,
                                        onAddToPlaylistRequest = { pendingPlaylistVideoId = it },
                                        onDownloadVideo = { vid -> viewModel.downloadVideoById(vid) },
                                        onNotInterested = { vid -> viewModel.setReaction(vid, null, true) },
                                        onOpenPairing = { navController.navigate(OneTubeRoutes.PAIRING) },
                                        onPickLocalFolder = { mediaTreePicker.launch(initialMoviesYoutubeUri) },
                                        onSyncNow = viewModel::triggerSyncNow,
                                        onPullToRefresh = viewModel::refreshHomeAndLocal
                                    )
                                }

                                composable(OneTubeRoutes.ONETOK) {
                                    OneTokScreen(
                                        clips = uiState.oneTokFeed,
                                        container = viewModel.container,
                                        localSettings = localSettings,
                                        cacheState = oneTokCacheState,
                                        subscribedChannelIds = uiState.subscribedChannelIds,
                                        isMainPlayerPlaying = playerState.isPlaying,
                                        imageLoader = viewModel.container.imageLoader,
                                        buildAvatarUrl = viewModel::buildAvatarUrl,
                                        onPauseMainPlayer = { viewModel.playerController.pauseForOneTok() },
                                        onLike = { vid -> viewModel.setReaction(vid, 1, false) },
                                        onNotInterested = { vid -> viewModel.setReaction(vid, null, true) },
                                        onToggleSubscribe = viewModel::toggleSubscription,
                                        onChannelClick = { chId ->
                                            viewModel.loadChannel(chId)
                                            navController.navigate(OneTubeRoutes.channel(chId))
                                        },
                                        onCacheClips = viewModel::cacheOneTokClips,
                                        onClearOneTokCache = { viewModel.clearOneTokCache() },
                                        onSyncServer = viewModel::triggerSyncNow,
                                        onOpenLocalRoots = { oneTokTreePicker.launch(initialMoviesYoutubeUri) }
                                    )
                                }

                                composable(OneTubeRoutes.PLAYLISTS) {
                                    PlaylistsTabScreen(
                                        uiState = uiState,
                                        localSettings = localSettings,
                                        activeDownloads = downloads,
                                        oneTokCacheState = oneTokCacheState,
                                        onOpenPlaylist = { plId ->
                                            viewModel.loadPlaylist(plId)
                                            navController.navigate(OneTubeRoutes.playlist(plId))
                                        },
                                        onCreatePlaylist = viewModel::createPlaylist,
                                        onRenamePlaylist = viewModel::renamePlaylist,
                                        onDeletePlaylist = viewModel::deletePlaylist,
                                        onPlaySeries = { series ->
                                            if (series.nextVideoId.isNotBlank()) {
                                                viewModel.playerController.openVideo(series.nextVideoId)
                                            }
                                        },
                                        onVideoClick = { openVideo(it, null, null) },
                                        onPauseDownload = viewModel::pauseDownload,
                                        onResumeDownload = viewModel::resumeDownload,
                                        onCancelDownload = viewModel::cancelDownload,
                                        onTogglePinDownload = viewModel::togglePinDownload,
                                        onDeleteDownload = viewModel::deleteDownload,
                                        onCleanupWatchedDownloads = viewModel::cleanupWatchedDownloads,
                                        onCacheOneTokBatch = viewModel::cacheOneTokClips,
                                        onClearOneTokCache = { viewModel.clearOneTokCache() }
                                    )
                                }

                                composable(OneTubeRoutes.HISTORY) {
                                    HistoryScreen(
                                        groupedHistory = uiState.groupedHistory,
                                        imageLoader = viewModel.container.imageLoader,
                                        buildThumbnailUrl = viewModel::buildThumbnailUrl,
                                        onVideoClick = { openVideo(it, null, null) },
                                        onRemoveHistoryItem = viewModel::removeHistoryItem,
                                        onClearAllHistory = { viewModel.clearAllWatchHistory() }
                                    )
                                }

                                composable(OneTubeRoutes.SETTINGS) {
                                    SettingsScreen(
                                        preferences = uiState.preferences,
                                        localSettings = localSettings,
                                        syncState = uiState.syncState,
                                        connectionStatus = connectionStatus,
                                        usedDownloadBytes = uiState.usedDownloadBytes,
                                        oneTokCacheState = oneTokCacheState,
                                        localRoots = uiState.localRoots,
                                        isScanning = isScanning,
                                        onSetTheme = viewModel::setTheme,
                                        onSetAccentColor = viewModel::setAccentColor,
                                        onSetAppLanguage = viewModel::setAppLanguage,
                                        onSetDownloadStorageLimitGb = viewModel::setDownloadStorageLimitGb,
                                        onSetDownloadPreferredHeight = viewModel::setDownloadPreferredHeight,
                                        onCleanupWatchedDownloads = viewModel::cleanupWatchedDownloads,
                                        onClearOneTokCache = viewModel::clearOneTokCache,
                                        onPickLocalMediaFolder = { mediaTreePicker.launch(initialMoviesYoutubeUri) },
                                        onPickLocalOneTokFolder = { oneTokTreePicker.launch(initialMoviesYoutubeUri) },
                                        onScanLocalRoots = viewModel::triggerLocalScan,
                                        onRegrantLocalRoot = { root ->
                                            pendingRegrantRoot = root
                                            val hintUri = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                                                runCatching { Uri.parse(root.location) }.getOrNull() ?: initialMoviesYoutubeUri
                                            } else null
                                            regrantTreePicker.launch(hintUri)
                                        },
                                        onRemoveLocalRoot = viewModel::removeLocalRoot,
                                        onSetResetProgressAfter10Days = viewModel::setResetProgressAfter10Days,
                                        onSetBackgroundPlaybackEnabled = viewModel::setBackgroundPlaybackEnabled,
                                        onSetBatteryFriendlyProfile = viewModel::setBatteryFriendlyProfile,
                                        onSetLoadLocalExternalSrt = viewModel::setLoadLocalExternalSrt,
                                        onSetOneTokAutoNext = viewModel::setOneTokAutoNext,
                                        onSetGpuUpscalerEnabled = viewModel::setGpuUpscalerEnabled,
                                        onSetGpuUpscalerStrength = viewModel::setGpuUpscalerStrength,
                                        onSetGpuUpscalerLowResOnly = viewModel::setGpuUpscalerLowResOnly,
                                        onSetAutoplaySeries = viewModel::setAutoplaySeries,
                                        onSetVolumeNormalization = viewModel::setVolumeNormalization,
                                        onSetPreferredMaxHeight = viewModel::setPreferredMaxHeight,
                                        onSetPlaybackSpeed = viewModel::setPlaybackSpeed,
                                        onSetPreferredSubtitleLanguage = viewModel::setPreferredSubtitleLanguage,
                                        onSetSubtitleDisplayMode = viewModel::setSubtitleDisplayMode,
                                        onToggleSponsorBlockCategory = viewModel::toggleSponsorBlockCategory,
                                        onAddCategoryKeyword = viewModel::addCategoryKeyword,
                                        onRemoveCategoryKeyword = viewModel::removeCategoryKeyword,
                                        onRequestBackupSqlite = { backupSqliteLauncher.launch("onetube_backup.db") },
                                        onRequestRestoreSqlite = { restoreSqliteLauncher.launch(arrayOf("*/*")) },
                                        onRequestExportJson = { exportJsonLauncher.launch("onetube_export.json") },
                                        onRequestImportJson = { importJsonLauncher.launch(arrayOf("application/json", "*/*")) },
                                        onResetAlgorithm = viewModel::resetRecommendationAlgorithm,
                                        onClearWatchHistory = viewModel::clearAllWatchHistory,
                                        onClearThumbnailCache = viewModel::clearThumbnailCache,
                                        onOpenPairing = { navController.navigate(OneTubeRoutes.PAIRING) },
                                        onUnpair = viewModel::unpairServer,
                                        onSyncNow = viewModel::triggerSyncNow
                                    )
                                }

                                composable(
                                    route = OneTubeRoutes.CHANNEL,
                                    arguments = listOf(navArgument("channelId") { type = NavType.StringType })
                                ) {
                                    ChannelDetailScreen(
                                        channel = uiState.selectedChannel,
                                        videos = uiState.selectedChannelVideos,
                                        isSubscribed = uiState.selectedChannelSubscribed,
                                        imageLoader = viewModel.container.imageLoader,
                                        buildThumbnailUrl = viewModel::buildThumbnailUrl,
                                        buildAvatarUrl = viewModel::buildAvatarUrl,
                                        onBack = { navController.popBackStack() },
                                        onToggleSubscribe = {
                                            uiState.selectedChannel?.let { ch ->
                                                viewModel.toggleSubscription(ch.channelId, uiState.selectedChannelSubscribed)
                                            }
                                        },
                                        onVideoClick = { openVideo(it, null, null) },
                                        onLikeVideo = { vid -> viewModel.setReaction(vid, 1, false) },
                                        onWatchLater = viewModel::addToWatchLater,
                                        onAddToPlaylistRequest = { pendingPlaylistVideoId = it },
                                        onDownloadVideo = { vid -> viewModel.downloadVideoById(vid) },
                                        onNotInterested = { vid -> viewModel.setReaction(vid, null, true) },
                                        onSaveSeriesAsPlaylist = viewModel::saveSeriesAsPlaylist
                                    )
                                }

                                composable(
                                    route = OneTubeRoutes.PLAYLIST_DETAIL,
                                    arguments = listOf(navArgument("playlistId") { type = NavType.StringType })
                                ) { entry ->
                                    val plId = entry.arguments?.getString("playlistId").orEmpty()
                                    val playlist = uiState.playlists.firstOrNull { it.playlistId == plId }
                                    val vids = uiState.selectedPlaylistVideos
                                    PlaylistDetailScreen(
                                        playlistId = plId,
                                        playlist = playlist,
                                        videos = vids,
                                        onBack = { navController.popBackStack() },
                                        onPlayVideo = { item ->
                                            if (plId == OneTubeViewModel.LIKED_VIRTUAL_PLAYLIST_ID) {
                                                openVideo(item, null, vids)
                                            } else {
                                                openVideo(item, plId, null)
                                            }
                                        },
                                        onPlayAll = {
                                            val first = vids.firstOrNull { it.isPlayable }
                                            if (first != null) {
                                                if (plId == OneTubeViewModel.LIKED_VIRTUAL_PLAYLIST_ID) {
                                                    openVideo(first, null, vids)
                                                } else {
                                                    openVideo(first, plId, null)
                                                }
                                            }
                                        },
                                        onDownloadAllOffline = {
                                            viewModel.downloadPlaylistOffline(vids) { started ->
                                                Toast.makeText(
                                                    context,
                                                    context.getString(R.string.playlist_download_started, started),
                                                    Toast.LENGTH_SHORT
                                                ).show()
                                            }
                                        },
                                        onRenamePlaylist = { newTitle, newDesc ->
                                            viewModel.renamePlaylist(plId, newTitle, newDesc)
                                        },
                                        onDeletePlaylist = { viewModel.deletePlaylist(plId) },
                                        onMoveUp = { vid -> viewModel.movePlaylistItem(plId, vid, moveUp = true) },
                                        onMoveDown = { vid -> viewModel.movePlaylistItem(plId, vid, moveUp = false) },
                                        onRemoveItem = { vid -> viewModel.removeFromPlaylist(plId, vid) }
                                    )
                                }

                                composable(OneTubeRoutes.PAIRING) {
                                    PairingScreen(
                                        pairingState = pairingState,
                                        syncState = uiState.syncState,
                                        onBack = {
                                            viewModel.cancelPairing()
                                            navController.popBackStack()
                                        },
                                        onDiscover = viewModel::startLanDiscovery,
                                        onSelectServer = viewModel::connectToDiscoveredServer,
                                        onManualHostChange = viewModel::updateManualHost,
                                        onDeviceNameChange = viewModel::updateDeviceName,
                                        onConnectManual = viewModel::connectToManualHost,
                                        onCancelPairing = viewModel::cancelPairing,
                                        onUnpair = viewModel::unpairServer
                                    )
                                }
                            }
                        }
                    }
                }

                // Persistent expanded Player overlay with One UI 9 spring motion
                AnimatedVisibility(
                    visible = isPlayerExpanded || (isInPiPMode && playerState.currentVideoId != null),
                    enter = slideInVertically(
                        initialOffsetY = { it / 3 },
                        animationSpec = spring(dampingRatio = Spring.DampingRatioLowBouncy)
                    ) + fadeIn(),
                    exit = slideOutVertically(
                        targetOffsetY = { it / 3 },
                        animationSpec = spring(dampingRatio = Spring.DampingRatioLowBouncy)
                    ) + fadeOut(),
                    modifier = Modifier.fillMaxSize()
                ) {
                    val currentVid = playerState.currentVideoId
                    PlayerScreen(
                        playerState = playerState,
                        localSettings = localSettings,
                        isInPiPMode = isInPiPMode,
                        controller = viewModel.playerController,
                        downloadProgress = currentVid?.let { downloads[it] },
                        imageLoader = viewModel.container.imageLoader,
                        buildThumbnailUrl = viewModel::buildThumbnailUrl,
                        buildAvatarUrl = viewModel::buildAvatarUrl,
                        onMinimize = { viewModel.playerController.minimizeToMiniPlayer() },
                        onRequestPiP = onRequestPiP,
                        onOpenVideo = { openVideo(it, null, null) },
                        onChannelClick = { chId ->
                            viewModel.playerController.minimizeToMiniPlayer()
                            viewModel.loadChannel(chId)
                            navController.navigate(OneTubeRoutes.channel(chId))
                        },
                        onToggleSubscribe = viewModel::toggleSubscription,
                        onSetReaction = viewModel::setReaction,
                        onWatchLater = viewModel::addToWatchLater,
                        onAddToPlaylistRequest = { pendingPlaylistVideoId = it },
                        onStartDownload = viewModel::startDownload,
                        onDownloadVideoById = { vid -> viewModel.downloadVideoById(vid) },
                        onDeleteDownload = viewModel::deleteDownload,
                        onUpdateUpscaler = { enabled, strength, lowOnly ->
                            viewModel.playerController.updateUpscalerLive(enabled, strength, lowOnly)
                        }
                    )
                }

                // Persistent Floating 16:9 Mini-Player anchored bottom-right cleanly above bottom nav with 16.dp safezone
                AnimatedVisibility(
                    visible = isMiniPlayerVisible,
                    enter = fadeIn() + slideInVertically(
                        initialOffsetY = { it / 2 },
                        animationSpec = spring(dampingRatio = Spring.DampingRatioLowBouncy)
                    ),
                    exit = fadeOut() + slideOutVertically(targetOffsetY = { it / 2 }),
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .windowInsetsPadding(WindowInsets.safeDrawing)
                        .padding(
                            start = 16.dp,
                            end = 16.dp,
                            bottom = if (showPrimaryNav && !useNavigationRail) 92.dp else 16.dp
                        )
                ) {
                    FloatingMiniPlayer(
                        playerState = playerState,
                        controller = viewModel.playerController,
                        width = miniPlayerWidth,
                        onExpand = { viewModel.playerController.expandFromMiniPlayer() },
                        onClose = { viewModel.playerController.stopAndClose() }
                    )
                }
            }
        }

        // Add to playlist picker dialog
        pendingPlaylistVideoId?.let { videoId ->
            AlertDialog(
                onDismissRequest = { pendingPlaylistVideoId = null },
                shape = OneUiCardShape,
                title = { Text(stringResource(R.string.action_add_to_playlist)) },
                text = {
                    Column {
                        uiState.playlists.forEach { pl ->
                            val title = if (pl.playlistId == ContractConstants.WATCH_LATER_PLAYLIST_ID) {
                                stringResource(R.string.playlist_watch_later_default)
                            } else pl.title
                            Text(
                                text = title,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        viewModel.addToPlaylist(pl.playlistId, videoId)
                                        pendingPlaylistVideoId = null
                                    }
                                    .padding(vertical = 12.dp)
                            )
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = { pendingPlaylistVideoId = null }) {
                        Text(stringResource(R.string.action_cancel))
                    }
                }
            )
        }

        if (showVersionUnsupportedDialog) {
            AlertDialog(
                onDismissRequest = { showVersionUnsupportedDialog = false },
                shape = OneUiCardShape,
                title = { Text(stringResource(R.string.status_version_unsupported_title)) },
                text = { Text(stringResource(R.string.status_version_unsupported)) },
                confirmButton = {
                    TextButton(onClick = { showVersionUnsupportedDialog = false }) {
                        Text(stringResource(R.string.action_close))
                    }
                }
            )
        }
    }
}
