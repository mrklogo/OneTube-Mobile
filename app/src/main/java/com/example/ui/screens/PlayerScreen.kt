package com.example.ui.screens

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.view.View
import android.view.ViewGroup
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Comment
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.automirrored.filled.PlaylistPlay
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ClosedCaption
import androidx.compose.material.icons.filled.ClosedCaptionDisabled
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.DownloadDone
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Forward10
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.HighQuality
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.NotInterested
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PictureInPictureAlt
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay10
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.ThumbDown
import androidx.compose.material.icons.filled.ThumbUp
import androidx.compose.material.icons.filled.WatchLater
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.PlayerView
import coil.ImageLoader
import com.example.R
import com.example.core.ContractConstants
import com.example.data.model.SponsorBlockSegment
import com.example.data.model.VideoVariantRecord
import com.example.data.model.VideoWithChannel
import com.example.data.preferences.LocalAppSettings
import com.example.data.preferences.UpscalerStrength
import com.example.download.DownloadProgress
import com.example.player.OneTubePlayerController
import com.example.player.PlayerUiState
import com.example.ui.components.ChannelAvatar
import com.example.ui.components.FormatUtils
import com.example.ui.components.OneUiCardShape
import com.example.ui.components.VideoThumbnailCard
import com.example.ui.theme.SponsorBlockInteraction
import com.example.ui.theme.SponsorBlockIntro
import com.example.ui.theme.SponsorBlockOutro
import com.example.ui.theme.SponsorBlockSelfPromo
import com.example.ui.theme.SponsorBlockSponsor
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Full player screen overlay supporting:
 * - Compact HUD: 40.dp Play/Pause in landscape fullscreen, 48.dp in portrait. Hidden in PiP.
 * - Gestures: landscape swipe-down full-width exits fullscreen; portrait swipe-up enters fullscreen,
 *   portrait swipe-down minimizes to floating 16:9 mini-player; double-tap left/right = -10s/+10s.
 * - NO edge brightness/volume sliders; NO duplicate fullscreen button below video.
 * - Custom non-overlapping Compose SubtitleOverlay (text tracks); Media3 SubtitleView ONLY for bitmap tracks.
 * - Slim collapsed-by-default queue card ONLY for series/playlist queues (never loose uploads) above Similar videos.
 * - Live CAS GPU upscaler toggle + Android System PiP trigger.
 */
@OptIn(UnstableApi::class)
@kotlin.OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlayerScreen(
    playerState: PlayerUiState,
    localSettings: LocalAppSettings,
    isInPiPMode: Boolean,
    controller: OneTubePlayerController,
    downloadProgress: DownloadProgress?,
    imageLoader: ImageLoader,
    buildThumbnailUrl: (String) -> String?,
    buildAvatarUrl: (String) -> String?,
    onMinimize: () -> Unit,
    onRequestPiP: () -> Unit,
    onOpenVideo: (VideoWithChannel) -> Unit,
    onChannelClick: (String) -> Unit,
    onToggleSubscribe: (String, Boolean) -> Unit,
    onSetReaction: (String, Int?, Boolean) -> Unit,
    onWatchLater: (String) -> Unit,
    onAddToPlaylistRequest: (String) -> Unit,
    onStartDownload: (String, VideoVariantRecord) -> Unit,
    onDownloadVideoById: (String) -> Unit,
    onDeleteDownload: (String) -> Unit,
    onUpdateUpscaler: (Boolean, UpscalerStrength, Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val hostView = LocalView.current
    val activity = remember(context) { context.findActivity() }
    val config = LocalConfiguration.current
    val isLandscapeConfig = config.orientation == Configuration.ORIENTATION_LANDSCAPE
    val isFullscreen = playerState.isFullscreen || isInPiPMode

    var showControls by remember { mutableStateOf(true) }
    var showSubtitleDialog by remember { mutableStateOf(false) }
    var showQualityDialog by remember { mutableStateOf(false) }
    var showSpeedDialog by remember { mutableStateOf(false) }
    var showUpscalerDialog by remember { mutableStateOf(false) }
    var showCommentsSheet by remember { mutableStateOf(false) }
    var expandDescription by remember { mutableStateOf(false) }
    var queueExpanded by remember { mutableStateOf(false) }

    // Keep screen on strictly while video is actively playing; turn off on pause/end/dispose.
    DisposableEffect(hostView, playerState.isPlaying) {
        hostView.keepScreenOn = playerState.isPlaying
        onDispose {
            hostView.keepScreenOn = false
        }
    }

    // Synchronize system bars & screen orientation with fullscreen flag (never force orientation in DeX / multi-window)
    LaunchedEffect(playerState.isFullscreen, isInPiPMode) {
        val act = activity ?: return@LaunchedEffect
        val insetsController = WindowCompat.getInsetsController(act.window, act.window.decorView)
        insetsController.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        if (playerState.isFullscreen && !isInPiPMode) {
            insetsController.hide(WindowInsetsCompat.Type.systemBars())
            if (!act.isInMultiWindowMode) {
                act.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            }
        } else if (!isInPiPMode) {
            insetsController.show(WindowInsetsCompat.Type.systemBars())
            if (!act.isInMultiWindowMode) {
                act.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            val act = activity ?: return@onDispose
            val insetsController = WindowCompat.getInsetsController(act.window, act.window.decorView)
            insetsController.show(WindowInsetsCompat.Type.systemBars())
            if (!act.isInMultiWindowMode) {
                act.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            }
        }
    }

    // Chromebook / tablet hardware keyboard shortcuts
    val keyModifier = Modifier
        .focusable()
        .onPreviewKeyEvent { event ->
            if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
            when (event.key) {
                Key.Spacebar, Key.K -> {
                    controller.togglePlayPause()
                    true
                }
                Key.J -> {
                    controller.seekBy(-10_000L)
                    true
                }
                Key.L -> {
                    controller.seekBy(10_000L)
                    true
                }
                Key.DirectionLeft -> {
                    controller.seekBy(-5_000L)
                    true
                }
                Key.DirectionRight -> {
                    controller.seekBy(5_000L)
                    true
                }
                Key.F -> {
                    controller.setFullscreen(!playerState.isFullscreen)
                    true
                }
                Key.M -> {
                    controller.toggleMute()
                    true
                }
                Key.C -> {
                    controller.toggleSubtitles()
                    true
                }
                Key.Comma -> {
                    controller.stepSpeed(-0.25f)
                    true
                }
                Key.Period -> {
                    controller.stepSpeed(0.25f)
                    true
                }
                Key.N -> {
                    if (event.isShiftPressed) {
                        controller.playNextInQueue()
                        true
                    } else false
                }
                Key.Escape -> {
                    if (playerState.isFullscreen) {
                        controller.setFullscreen(false)
                    } else {
                        onMinimize()
                    }
                    true
                }
                else -> false
            }
        }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .then(keyModifier)
    ) {
        val isWide = maxWidth >= 840.dp && maxHeight >= 460.dp && !isFullscreen
        val maxInlineVideoHeight = (maxHeight * 0.58f).coerceAtLeast(180.dp)

        if (isFullscreen) {
            VideoSurfaceWithControls(
                playerState = playerState,
                controller = controller,
                isFullscreen = true,
                isLandscapeHud = isLandscapeConfig || playerState.isFullscreen || maxWidth > maxHeight,
                isInPiPMode = isInPiPMode,
                showControls = showControls && !isInPiPMode,
                onToggleControls = { showControls = !showControls },
                onBackOrMinimize = { controller.setFullscreen(false) },
                onEnterFullscreen = { controller.setFullscreen(true) },
                onExitFullscreen = { controller.setFullscreen(false) },
                onRequestPiP = onRequestPiP,
                onOpenSubtitles = { showSubtitleDialog = true },
                onOpenQuality = { showQualityDialog = true },
                onOpenSpeed = { showSpeedDialog = true },
                onOpenUpscaler = { showUpscalerDialog = true },
                modifier = Modifier.fillMaxSize()
            )
        } else if (isWide) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal))
            ) {
                Column(
                    modifier = Modifier
                        .weight(1.7f)
                        .fillMaxHeight()
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(Color.Black)
                            .statusBarsPadding(),
                        contentAlignment = Alignment.Center
                    ) {
                        VideoSurfaceWithControls(
                            playerState = playerState,
                            controller = controller,
                            isFullscreen = false,
                            isLandscapeHud = false,
                            isInPiPMode = false,
                            showControls = showControls,
                            onToggleControls = { showControls = !showControls },
                            onBackOrMinimize = onMinimize,
                            onEnterFullscreen = { controller.setFullscreen(true) },
                            onExitFullscreen = { controller.setFullscreen(false) },
                            onRequestPiP = onRequestPiP,
                            onOpenSubtitles = { showSubtitleDialog = true },
                            onOpenQuality = { showQualityDialog = true },
                            onOpenSpeed = { showSpeedDialog = true },
                            onOpenUpscaler = { showUpscalerDialog = true },
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = maxInlineVideoHeight)
                                .aspectRatio(16f / 9f)
                        )
                    }
                    PlayerMetadataColumn(
                        playerState = playerState,
                        downloadProgress = downloadProgress,
                        imageLoader = imageLoader,
                        buildThumbnailUrl = buildThumbnailUrl,
                        buildAvatarUrl = buildAvatarUrl,
                        expandDescription = expandDescription,
                        onToggleDescription = { expandDescription = !expandDescription },
                        queueExpanded = queueExpanded,
                        onToggleQueueExpanded = { queueExpanded = !queueExpanded },
                        onChannelClick = onChannelClick,
                        onToggleSubscribe = onToggleSubscribe,
                        onSetReaction = onSetReaction,
                        onWatchLater = onWatchLater,
                        onAddToPlaylistRequest = onAddToPlaylistRequest,
                        onStartDownload = onStartDownload,
                        onDownloadVideoById = onDownloadVideoById,
                        onDeleteDownload = onDeleteDownload,
                        onOpenQuality = { showQualityDialog = true },
                        onOpenSubtitles = { showSubtitleDialog = true },
                        onOpenSpeed = { showSpeedDialog = true },
                        onOpenCommentsSheet = { showCommentsSheet = true },
                        onSeekChapter = { controller.seekTo(it) },
                        onJumpQueue = { controller.jumpToQueueIndex(it) },
                        onOpenSimilarVideo = onOpenVideo,
                        includeQueueAndComments = false,
                        modifier = Modifier.weight(1f)
                    )
                }
                PlayerSidePane(
                    playerState = playerState,
                    onJumpQueue = { controller.jumpToQueueIndex(it) },
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .background(MaterialTheme.colorScheme.surface)
                )
            }
        } else {
            Column(modifier = Modifier.fillMaxSize()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Color.Black)
                        .statusBarsPadding()
                        .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal)),
                    contentAlignment = Alignment.Center
                ) {
                    VideoSurfaceWithControls(
                        playerState = playerState,
                        controller = controller,
                        isFullscreen = false,
                        isLandscapeHud = false,
                        isInPiPMode = false,
                        showControls = showControls,
                        onToggleControls = { showControls = !showControls },
                        onBackOrMinimize = onMinimize,
                        onEnterFullscreen = { controller.setFullscreen(true) },
                        onExitFullscreen = { controller.setFullscreen(false) },
                        onRequestPiP = onRequestPiP,
                        onOpenSubtitles = { showSubtitleDialog = true },
                        onOpenQuality = { showQualityDialog = true },
                        onOpenSpeed = { showSpeedDialog = true },
                        onOpenUpscaler = { showUpscalerDialog = true },
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = maxInlineVideoHeight)
                            .aspectRatio(16f / 9f)
                    )
                }
                PlayerMetadataColumn(
                    playerState = playerState,
                    downloadProgress = downloadProgress,
                    imageLoader = imageLoader,
                    buildThumbnailUrl = buildThumbnailUrl,
                    buildAvatarUrl = buildAvatarUrl,
                    expandDescription = expandDescription,
                    onToggleDescription = { expandDescription = !expandDescription },
                    queueExpanded = queueExpanded,
                    onToggleQueueExpanded = { queueExpanded = !queueExpanded },
                    onChannelClick = onChannelClick,
                    onToggleSubscribe = onToggleSubscribe,
                    onSetReaction = onSetReaction,
                    onWatchLater = onWatchLater,
                    onAddToPlaylistRequest = onAddToPlaylistRequest,
                    onStartDownload = onStartDownload,
                    onDownloadVideoById = onDownloadVideoById,
                    onDeleteDownload = onDeleteDownload,
                    onOpenQuality = { showQualityDialog = true },
                    onOpenSubtitles = { showSubtitleDialog = true },
                    onOpenSpeed = { showSpeedDialog = true },
                    onOpenCommentsSheet = { showCommentsSheet = true },
                    onSeekChapter = { controller.seekTo(it) },
                    onJumpQueue = { controller.jumpToQueueIndex(it) },
                    onOpenSimilarVideo = onOpenVideo,
                    includeQueueAndComments = true,
                    modifier = Modifier
                        .weight(1f)
                        .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal))
                )
            }
        }
    }

    // Subtitle picker dialog
    if (showSubtitleDialog) {
        AlertDialog(
            onDismissRequest = { showSubtitleDialog = false },
            shape = OneUiCardShape,
            title = { Text(stringResource(R.string.player_subtitles)) },
            text = {
                Column {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                controller.selectSubtitleOption(null)
                                showSubtitleDialog = false
                            }
                            .padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(selected = !playerState.subtitlesEnabled, onClick = null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(stringResource(R.string.player_subtitles_off))
                    }
                    playerState.subtitleOptions.forEach { option ->
                        val sourceLabel = when {
                            option.kind == "bitmap" -> stringResource(R.string.player_subtitle_bitmap)
                            option.source == "sidecar" -> stringResource(R.string.player_subtitle_sidecar)
                            else -> stringResource(R.string.player_subtitle_embedded)
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    controller.selectSubtitleOption(option)
                                    showSubtitleDialog = false
                                }
                                .padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = playerState.subtitlesEnabled && playerState.activeSubtitleId == option.id,
                                onClick = null
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Column {
                                Text(option.label, style = MaterialTheme.typography.bodyLarge)
                                Text(
                                    text = listOfNotNull(option.language, sourceLabel).joinToString(" · "),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showSubtitleDialog = false }) {
                    Text(stringResource(R.string.action_close))
                }
            }
        )
    }

    // Quality picker dialog (live 240p-4K variant switcher with codec display, preserving currentPosition)
    if (showQualityDialog) {
        val variants = playerState.detail?.variants.orEmpty()
            .filter { it.isAvailable }
            .sortedByDescending { it.height }
        val standardHeights = listOf(2160, 1440, 1080, 720, 480, 360, 240)
            .filter { h -> variants.none { it.height == h } }
        AlertDialog(
            onDismissRequest = { showQualityDialog = false },
            shape = OneUiCardShape,
            title = { Text(stringResource(R.string.player_quality)) },
            text = {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    item {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    controller.selectQuality(null, null)
                                    showQualityDialog = false
                                }
                                .padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = playerState.selectedVariantId == null && playerState.selectedMaxHeight == null,
                                onClick = null
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(stringResource(R.string.player_quality_auto))
                        }
                    }
                    items(variants, key = { it.variantId }) { v ->
                        val resLabel = if (v.height >= 2160) "4K (2160p)" else if (v.height > 0) "${v.height}p" else v.container.uppercase()
                        val codec = v.videoCodec?.uppercase()?.takeIf { it.isNotBlank() }
                        val originLabel = when (v.origin) {
                            "download" -> stringResource(R.string.status_downloaded_badge)
                            "local" -> stringResource(R.string.status_local_badge)
                            else -> stringResource(R.string.status_server_badge)
                        }
                        val label = listOfNotNull(resLabel, codec, originLabel).joinToString(" · ")
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    controller.selectQuality(v.variantId, v.height.takeIf { it > 0 })
                                    showQualityDialog = false
                                }
                                .padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(selected = playerState.selectedVariantId == v.variantId, onClick = null)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(label)
                        }
                    }
                    if (playerState.detail?.video?.inServerCatalog == true) {
                        items(standardHeights, key = { "h_$it" }) { h ->
                            val label = if (h == 2160) "4K (2160p)" else "${h}p"
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        controller.selectQuality(null, h)
                                        showQualityDialog = false
                                    }
                                    .padding(vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                RadioButton(
                                    selected = playerState.selectedVariantId == null && playerState.selectedMaxHeight == h,
                                    onClick = null
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(label)
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showQualityDialog = false }) {
                    Text(stringResource(R.string.action_close))
                }
            }
        )
    }

    // Playback speed dialog (0.25x - 3.0x)
    if (showSpeedDialog) {
        val speeds = listOf(0.25f, 0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 1.75f, 2.0f, 2.5f, 3.0f)
        AlertDialog(
            onDismissRequest = { showSpeedDialog = false },
            shape = OneUiCardShape,
            title = { Text(stringResource(R.string.player_speed)) },
            text = {
                LazyColumn {
                    items(speeds, key = { it.toString() }) { sp ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    controller.setPlaybackSpeed(sp)
                                    showSpeedDialog = false
                                }
                                .padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(selected = playerState.playbackSpeed == sp, onClick = null)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("${sp}x")
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showSpeedDialog = false }) {
                    Text(stringResource(R.string.action_close))
                }
            }
        )
    }

    // Top-100 cached comments bottom sheet
    if (showCommentsSheet) {
        val comments = playerState.detail?.comments.orEmpty()
        ModalBottomSheet(
            onDismissRequest = { showCommentsSheet = false },
            shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .padding(bottom = 24.dp)
            ) {
                Text(
                    text = stringResource(R.string.player_comments_sheet_title, comments.size),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(bottom = 12.dp)
                )
                if (comments.isEmpty()) {
                    Text(
                        text = stringResource(R.string.player_no_comments),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 24.dp)
                    )
                } else {
                    LazyColumn(
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(420.dp)
                    ) {
                        items(comments, key = { "sheet_c_${it.rank}" }) { comment ->
                            Surface(
                                shape = RoundedCornerShape(18.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(modifier = Modifier.padding(12.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = comment.author,
                                            style = MaterialTheme.typography.labelLarge,
                                            color = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.weight(1f),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        if (comment.likeCount > 0L) {
                                            Text(
                                                text = FormatUtils.formatCompactCount(comment.likeCount),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                    Spacer(modifier = Modifier.height(4.dp))
                                    Text(text = comment.text, style = MaterialTheme.typography.bodyMedium)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // Live GPU Upscaler (CAS) dialog
    if (showUpscalerDialog) {
        AlertDialog(
            onDismissRequest = { showUpscalerDialog = false },
            shape = OneUiCardShape,
            title = { Text(stringResource(R.string.player_upscaler)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = stringResource(R.string.settings_gpu_upscaler),
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.weight(1f)
                        )
                        Switch(
                            checked = localSettings.gpuUpscalerEnabled,
                            onCheckedChange = { enabled ->
                                onUpdateUpscaler(
                                    enabled,
                                    localSettings.gpuUpscalerStrength,
                                    localSettings.gpuUpscalerLowResOnly
                                )
                            }
                        )
                    }
                    Text(
                        text = stringResource(R.string.settings_gpu_upscaler_strength),
                        style = MaterialTheme.typography.labelLarge
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        UpscalerStrength.entries.forEach { st ->
                            FilterChip(
                                selected = localSettings.gpuUpscalerStrength == st,
                                onClick = {
                                    onUpdateUpscaler(
                                        localSettings.gpuUpscalerEnabled,
                                        st,
                                        localSettings.gpuUpscalerLowResOnly
                                    )
                                },
                                label = {
                                    Text(
                                        stringResource(
                                            when (st) {
                                                UpscalerStrength.LOW -> R.string.settings_strength_low
                                                UpscalerStrength.NORMAL -> R.string.settings_strength_normal
                                                UpscalerStrength.HIGH -> R.string.settings_strength_high
                                            }
                                        )
                                    )
                                }
                            )
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = stringResource(R.string.settings_gpu_upscaler_low_res_only),
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.weight(1f)
                        )
                        Switch(
                            checked = localSettings.gpuUpscalerLowResOnly,
                            onCheckedChange = { lowOnly ->
                                onUpdateUpscaler(
                                    localSettings.gpuUpscalerEnabled,
                                    localSettings.gpuUpscalerStrength,
                                    lowOnly
                                )
                            }
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showUpscalerDialog = false }) {
                    Text(stringResource(R.string.action_close))
                }
            }
        )
    }
}

/**
 * Floating 16:9 mini-player anchored bottom-right (~168.dp wide, 24.dp rounded corners) with live video,
 * Play/Pause & Close buttons, tap/swipe-up to expand with spring feel, and swipe-down to close.
 */
@OptIn(UnstableApi::class)
@Composable
fun FloatingMiniPlayer(
    playerState: PlayerUiState,
    controller: OneTubePlayerController,
    onExpand: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    width: Dp = 172.dp
) {
    val hostView = LocalView.current
    var cumulativeDrag by remember { mutableFloatStateOf(0f) }
    val hoverSource = remember { MutableInteractionSource() }
    val isHovered by hoverSource.collectIsHoveredAsState()

    // Keep screen awake strictly while mini-player video is actively playing.
    DisposableEffect(hostView, playerState.isPlaying) {
        hostView.keepScreenOn = playerState.isPlaying
        onDispose {
            hostView.keepScreenOn = false
        }
    }

    Surface(
        shape = OneUiCardShape,
        color = Color.Black,
        tonalElevation = 8.dp,
        border = BorderStroke(
            width = if (isHovered) 2.dp else 1.dp,
            color = if (isHovered) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.14f)
        ),
        modifier = modifier
            .width(width)
            .aspectRatio(16f / 9f)
            .shadow(14.dp, OneUiCardShape)
            .clip(OneUiCardShape)
            .hoverable(hoverSource)
            .pointerInput(Unit) {
                detectTapGestures(onTap = { onExpand() })
            }
            .pointerInput(Unit) {
                detectVerticalDragGestures(
                    onDragStart = { cumulativeDrag = 0f },
                    onVerticalDrag = { _, dragAmount -> cumulativeDrag += dragAmount },
                    onDragEnd = {
                        when {
                            cumulativeDrag < -36f -> onExpand()
                            cumulativeDrag > 48f -> onClose()
                        }
                        cumulativeDrag = 0f
                    }
                )
            }
            .testTag("floating_mini_player")
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            AndroidView(
                factory = { ctx ->
                    PlayerView(ctx).apply {
                        player = controller.exoPlayer
                        useController = false
                        keepScreenOn = playerState.isPlaying
                        subtitleView?.visibility = View.GONE
                        layoutParams = ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT
                        )
                    }
                },
                update = { view ->
                    if (view.player != controller.exoPlayer) view.player = controller.exoPlayer
                    view.keepScreenOn = playerState.isPlaying
                    view.subtitleView?.visibility = View.GONE
                },
                modifier = Modifier.fillMaxSize()
            )

            // Subtle dark bottom gradient for crisp control visibility
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            listOf(Color.Black.copy(alpha = 0.28f), Color.Transparent, Color.Black.copy(alpha = 0.55f))
                        )
                    )
            )

            // Close button top-right (48.dp touch target, compact visual badge)
            IconButton(
                onClick = onClose,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .size(48.dp)
                    .testTag("mini_player_close")
            ) {
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.55f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = stringResource(R.string.action_close),
                        tint = Color.White,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }

            // Play/Pause button centered (48.dp touch target, crisp 38.dp visual circle)
            IconButton(
                onClick = { controller.togglePlayPause() },
                modifier = Modifier
                    .align(Alignment.Center)
                    .size(48.dp)
                    .testTag("mini_player_play_pause")
            ) {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.6f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (playerState.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                        contentDescription = stringResource(
                            if (playerState.isPlaying) R.string.player_pause else R.string.player_play
                        ),
                        tint = Color.White,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }
        }
    }
}

@OptIn(UnstableApi::class)
@Composable
private fun VideoSurfaceWithControls(
    playerState: PlayerUiState,
    controller: OneTubePlayerController,
    isFullscreen: Boolean,
    isLandscapeHud: Boolean,
    isInPiPMode: Boolean,
    showControls: Boolean,
    onToggleControls: () -> Unit,
    onBackOrMinimize: () -> Unit,
    onEnterFullscreen: () -> Unit,
    onExitFullscreen: () -> Unit,
    onRequestPiP: () -> Unit,
    onOpenSubtitles: () -> Unit,
    onOpenQuality: () -> Unit,
    onOpenSpeed: () -> Unit,
    onOpenUpscaler: () -> Unit,
    modifier: Modifier = Modifier
) {
    val scope = rememberCoroutineScope()
    var seekFeedbackText by remember { mutableStateOf<String?>(null) }
    var dragAccumulatedY by remember { mutableFloatStateOf(0f) }

    // Compact HUD visual sizing inside 48.dp touch targets: 40.dp Play/Pause badge in landscape fullscreen, 48.dp in portrait
    val playPauseVisualSize = if (isLandscapeHud) 40.dp else 48.dp
    val playPauseIconSize = if (isLandscapeHud) 24.dp else 30.dp
    val fullscreenSafeModifier = if (isFullscreen && !isInPiPMode) {
        Modifier
            .displayCutoutPadding()
            .navigationBarsPadding()
    } else {
        Modifier
    }

    Box(
        modifier = modifier
            .background(Color.Black)
            .pointerInput(isFullscreen, isInPiPMode) {
                if (isInPiPMode) return@pointerInput
                detectTapGestures(
                    onTap = { onToggleControls() },
                    onDoubleTap = { offset ->
                        val isLeftHalf = offset.x < size.width / 2f
                        if (isLeftHalf) {
                            controller.seekBy(-10_000L)
                            seekFeedbackText = "-10s"
                        } else {
                            controller.seekBy(10_000L)
                            seekFeedbackText = "+10s"
                        }
                        scope.launch {
                            delay(650L)
                            seekFeedbackText = null
                        }
                    }
                )
            }
            .pointerInput(isFullscreen, isInPiPMode) {
                if (isInPiPMode) return@pointerInput
                // STRICT: NO edge brightness/volume sliders! Only clean vertical swipe across full width:
                // Fullscreen swipe down -> exit fullscreen; Portrait swipe up -> fullscreen, swipe down -> mini-player.
                detectVerticalDragGestures(
                    onDragStart = { dragAccumulatedY = 0f },
                    onVerticalDrag = { _, dragAmount -> dragAccumulatedY += dragAmount },
                    onDragEnd = {
                        val threshold = 70f
                        if (isFullscreen) {
                            if (dragAccumulatedY > threshold) {
                                onExitFullscreen()
                            }
                        } else {
                            when {
                                dragAccumulatedY < -threshold -> onEnterFullscreen()
                                dragAccumulatedY > threshold -> onBackOrMinimize()
                            }
                        }
                        dragAccumulatedY = 0f
                    }
                )
            }
    ) {
        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    player = controller.exoPlayer
                    useController = false
                    keepScreenOn = playerState.isPlaying
                    subtitleView?.visibility = View.GONE
                    layoutParams = ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT
                    )
                }
            },
            update = { view ->
                if (view.player != controller.exoPlayer) view.player = controller.exoPlayer
                view.keepScreenOn = playerState.isPlaying
                // Native Media3 SubtitleView is shown ONLY for bitmap subtitle tracks (PGS/VobSub/DVB)
                view.subtitleView?.visibility =
                    if (playerState.subtitlesEnabled && playerState.activeSubtitleIsBitmap) View.VISIBLE else View.GONE
            },
            modifier = Modifier.fillMaxSize()
        )

        // Custom non-overlapping Compose SubtitleOverlay for text tracks
        if (playerState.subtitlesEnabled && !playerState.activeSubtitleIsBitmap && playerState.displayedSubtitleLines.isNotEmpty()) {
            SubtitleOverlay(
                lines = playerState.displayedSubtitleLines,
                bottomPadding = if (showControls) 68.dp else 16.dp,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .then(fullscreenSafeModifier)
                    .testTag("player_subtitle_overlay")
            )
        }

        if (playerState.isBuffering && !isInPiPMode) {
            CircularProgressIndicator(
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.align(Alignment.Center)
            )
        }

        // Double-tap seek feedback pill (-10s / +10s)
        AnimatedVisibility(
            visible = seekFeedbackText != null && !isInPiPMode,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.Center)
        ) {
            Surface(
                color = Color.Black.copy(alpha = 0.72f),
                shape = RoundedCornerShape(20.dp)
            ) {
                Text(
                    text = seekFeedbackText.orEmpty(),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                    modifier = Modifier.padding(horizontal = 18.dp, vertical = 8.dp)
                )
            }
        }

        // Floating "Sponsor overslaan" pill bottom-right during an active SponsorBlock segment
        playerState.activeSponsorSegment?.let { seg ->
            if (!isInPiPMode) {
                Surface(
                    color = MaterialTheme.colorScheme.primary,
                    shape = RoundedCornerShape(20.dp),
                    onClick = { controller.skipActiveSponsorSegment() },
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .then(fullscreenSafeModifier)
                        .padding(end = 16.dp, bottom = if (showControls) 84.dp else 18.dp)
                        .testTag("player_skip_sponsor_pill")
                ) {
                    Text(
                        text = stringResource(R.string.player_skip_sponsor, seg.category),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                    )
                }
            }
        }

        // SponsorBlock skipped pill
        playerState.lastSkippedSponsorCategory?.let { cat ->
            if (!isInPiPMode && playerState.activeSponsorSegment == null) {
                Surface(
                    color = Color.Black.copy(alpha = 0.75f),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .then(fullscreenSafeModifier)
                        .padding(top = 12.dp)
                ) {
                    Text(
                        text = stringResource(R.string.player_sponsorblock_skipped, cat),
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
            }
        }

        // Compact HUD overlay (completely hidden in PiP)
        AnimatedVisibility(
            visible = showControls && !isInPiPMode,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.fillMaxSize()
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.36f))
                    .then(fullscreenSafeModifier)
            ) {
                // Top HUD bar
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.TopCenter)
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = onBackOrMinimize,
                        modifier = Modifier.testTag("player_minimize_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.KeyboardArrowDown,
                            contentDescription = stringResource(R.string.player_minimize),
                            tint = Color.White
                        )
                    }
                    Text(
                        text = playerState.detail?.video?.title.orEmpty(),
                        style = MaterialTheme.typography.titleSmall,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(
                        onClick = onRequestPiP,
                        modifier = Modifier.testTag("player_pip_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.PictureInPictureAlt,
                            contentDescription = stringResource(R.string.player_pip),
                            tint = Color.White
                        )
                    }
                    IconButton(
                        onClick = onOpenUpscaler,
                        modifier = Modifier.testTag("player_upscaler_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.AutoAwesome,
                            contentDescription = stringResource(R.string.player_upscaler),
                            tint = if (playerState.upscalerActive) MaterialTheme.colorScheme.primary else Color.White
                        )
                    }
                    IconButton(
                        onClick = onOpenSubtitles,
                        modifier = Modifier.testTag("player_subtitle_button")
                    ) {
                        Icon(
                            imageVector = if (playerState.subtitlesEnabled) Icons.Default.ClosedCaption else Icons.Default.ClosedCaptionDisabled,
                            contentDescription = stringResource(R.string.player_subtitles),
                            tint = if (playerState.subtitlesEnabled) MaterialTheme.colorScheme.primary else Color.White
                        )
                    }
                    IconButton(
                        onClick = onOpenSpeed,
                        modifier = Modifier.testTag("player_speed_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Speed,
                            contentDescription = stringResource(R.string.player_speed),
                            tint = Color.White
                        )
                    }
                    IconButton(
                        onClick = onOpenQuality,
                        modifier = Modifier.testTag("player_quality_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.HighQuality,
                            contentDescription = stringResource(R.string.player_quality),
                            tint = Color.White
                        )
                    }
                }

                // Center playback controls (48.dp ergonomic touch targets, compact 40.dp Play/Pause badge in landscape)
                Row(
                    modifier = Modifier.align(Alignment.Center),
                    horizontalArrangement = Arrangement.spacedBy(if (isLandscapeHud) 16.dp else 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (playerState.queue.size > 1) {
                        IconButton(
                            onClick = { controller.playPreviousInQueue() },
                            enabled = playerState.queueIndex > 0,
                            modifier = Modifier.size(48.dp)
                        ) {
                            Icon(
                                Icons.Default.SkipPrevious,
                                contentDescription = stringResource(R.string.player_previous),
                                tint = Color.White
                            )
                        }
                    }
                    IconButton(
                        onClick = { controller.seekBy(-10_000L) },
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("player_rewind_10")
                    ) {
                        Icon(
                            Icons.Default.Replay10,
                            contentDescription = stringResource(R.string.player_rewind_10),
                            tint = Color.White
                        )
                    }
                    IconButton(
                        onClick = { controller.togglePlayPause() },
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("player_play_pause")
                    ) {
                        Box(
                            modifier = Modifier
                                .size(playPauseVisualSize)
                                .clip(CircleShape)
                                .background(Color.Black.copy(alpha = 0.55f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = if (playerState.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                contentDescription = stringResource(
                                    if (playerState.isPlaying) R.string.player_pause else R.string.player_play
                                ),
                                tint = Color.White,
                                modifier = Modifier.size(playPauseIconSize)
                            )
                        }
                    }
                    IconButton(
                        onClick = { controller.seekBy(10_000L) },
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("player_forward_10")
                    ) {
                        Icon(
                            Icons.Default.Forward10,
                            contentDescription = stringResource(R.string.player_forward_10),
                            tint = Color.White
                        )
                    }
                    if (playerState.queue.size > 1) {
                        IconButton(
                            onClick = { controller.playNextInQueue() },
                            enabled = playerState.queueIndex + 1 < playerState.queue.size,
                            modifier = Modifier.size(48.dp)
                        ) {
                            Icon(
                                Icons.Default.SkipNext,
                                contentDescription = stringResource(R.string.player_next),
                                tint = Color.White
                            )
                        }
                    }
                }

                // Bottom scrubber + SponsorBlock + chapter notches + active chapter + mute + single fullscreen button
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.BottomCenter)
                        .padding(horizontal = 16.dp, vertical = 6.dp)
                ) {
                    val dur = playerState.durationMs.coerceAtLeast(1L)
                    Box(modifier = Modifier.fillMaxWidth()) {
                        SponsorBlockAndChaptersBar(
                            segments = playerState.detail?.sponsorBlockSegments.orEmpty(),
                            chapterStartsMs = playerState.detail?.chapters.orEmpty().map { it.startMs },
                            durationMs = dur,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .align(Alignment.Center)
                                .padding(horizontal = 8.dp)
                        )
                        Slider(
                            value = (playerState.positionMs.toFloat() / dur.toFloat()).coerceIn(0f, 1f),
                            onValueChange = { frac -> controller.seekTo((frac * dur).toLong()) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("player_seek_slider")
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "${FormatUtils.formatDuration(playerState.positionMs)} / ${FormatUtils.formatDuration(playerState.durationMs)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White
                        )
                        playerState.activeChapterTitle?.takeIf { it.isNotBlank() }?.let { chTitle ->
                            Text(
                                text = " · $chTitle",
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.White.copy(alpha = 0.85f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                        }
                        if (playerState.upscalerActive) {
                            Spacer(modifier = Modifier.width(8.dp))
                            Surface(
                                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.85f),
                                shape = RoundedCornerShape(8.dp)
                            ) {
                                Text(
                                    text = stringResource(R.string.player_upscaler_active),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onPrimary,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }
                        }
                        Spacer(modifier = Modifier.weight(1f))
                        IconButton(
                            onClick = { controller.toggleMute() },
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("player_mute_toggle")
                        ) {
                            Icon(
                                imageVector = if (playerState.isMuted) Icons.AutoMirrored.Filled.VolumeOff else Icons.AutoMirrored.Filled.VolumeUp,
                                contentDescription = stringResource(if (playerState.isMuted) R.string.player_unmute else R.string.player_mute),
                                tint = Color.White,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        IconButton(
                            onClick = { if (isFullscreen) onExitFullscreen() else onEnterFullscreen() },
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("player_fullscreen_toggle")
                        ) {
                            Icon(
                                imageVector = if (isFullscreen) Icons.Default.FullscreenExit else Icons.Default.Fullscreen,
                                contentDescription = stringResource(R.string.player_fullscreen),
                                tint = Color.White
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SubtitleOverlay(
    lines: List<String>,
    bottomPadding: androidx.compose.ui.unit.Dp,
    modifier: Modifier = Modifier
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp),
        modifier = modifier
            .padding(horizontal = 18.dp)
            .padding(bottom = bottomPadding)
    ) {
        Surface(
            color = Color.Black.copy(alpha = 0.72f),
            shape = RoundedCornerShape(8.dp)
        ) {
            Text(
                text = lines.joinToString("\n"),
                style = MaterialTheme.typography.bodyMedium.copy(
                    fontSize = 15.sp,
                    lineHeight = 20.sp,
                    fontWeight = FontWeight.Medium
                ),
                color = Color.White,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
            )
        }
    }
}

@Composable
private fun SponsorBlockAndChaptersBar(
    segments: List<SponsorBlockSegment>,
    chapterStartsMs: List<Long>,
    durationMs: Long,
    modifier: Modifier = Modifier
) {
    if ((segments.isEmpty() && chapterStartsMs.isEmpty()) || durationMs <= 0L) return
    Canvas(modifier = modifier) {
        segments.forEach { seg ->
            val startFrac = (seg.startMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
            val endFrac = (seg.endMs.toFloat() / durationMs.toFloat()).coerceIn(startFrac, 1f)
            val color = when (seg.category) {
                "sponsor" -> SponsorBlockSponsor
                "intro" -> SponsorBlockIntro
                "outro" -> SponsorBlockOutro
                "selfpromo" -> SponsorBlockSelfPromo
                "interaction" -> SponsorBlockInteraction
                else -> SponsorBlockSponsor
            }
            drawRect(
                color = color,
                topLeft = Offset(size.width * startFrac, 0f),
                size = Size(size.width * (endFrac - startFrac).coerceAtLeast(0.005f), size.height)
            )
        }
        chapterStartsMs.forEach { startMs ->
            if (startMs > 0L && startMs < durationMs) {
                val frac = (startMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
                drawRect(
                    color = Color.Black.copy(alpha = 0.85f),
                    topLeft = Offset(size.width * frac - 1.5f, 0f),
                    size = Size(3f, size.height)
                )
            }
        }
    }
}

@Composable
private fun PlayerMetadataColumn(
    playerState: PlayerUiState,
    downloadProgress: DownloadProgress?,
    imageLoader: ImageLoader,
    buildThumbnailUrl: (String) -> String?,
    buildAvatarUrl: (String) -> String?,
    expandDescription: Boolean,
    onToggleDescription: () -> Unit,
    queueExpanded: Boolean,
    onToggleQueueExpanded: () -> Unit,
    onChannelClick: (String) -> Unit,
    onToggleSubscribe: (String, Boolean) -> Unit,
    onSetReaction: (String, Int?, Boolean) -> Unit,
    onWatchLater: (String) -> Unit,
    onAddToPlaylistRequest: (String) -> Unit,
    onStartDownload: (String, VideoVariantRecord) -> Unit,
    onDownloadVideoById: (String) -> Unit,
    onDeleteDownload: (String) -> Unit,
    onOpenQuality: () -> Unit,
    onOpenSubtitles: () -> Unit,
    onOpenSpeed: () -> Unit,
    onOpenCommentsSheet: () -> Unit,
    onSeekChapter: (Long) -> Unit,
    onJumpQueue: (Int) -> Unit,
    onOpenSimilarVideo: (VideoWithChannel) -> Unit,
    includeQueueAndComments: Boolean,
    modifier: Modifier = Modifier
) {
    val detail = playerState.detail
    if (detail == null) {
        Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            if (playerState.isLoadingDetail) {
                CircularProgressIndicator()
            } else if (playerState.errorCode != null) {
                Text(
                    text = stringResource(R.string.player_error_offline),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error
                )
            }
        }
        return
    }

    val isDownloaded = detail.variants.any { it.origin == "download" && it.isAvailable }
    val serverVariant = detail.variants.firstOrNull { it.origin == "server" && it.isAvailable }
    val liked = detail.reaction?.reaction == 1
    val disliked = detail.reaction?.reaction == -1
    val isNotInterested = detail.reaction?.notInterested == true

    LazyColumn(
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 36.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = modifier
            .fillMaxSize()
            .navigationBarsPadding()
    ) {
        // Title & metadata (views, likes, upload date)
        item(key = "title_meta") {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = detail.video.title,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
                val metaParts = buildList {
                    detail.video.viewCount?.let {
                        add(stringResource(R.string.video_views_format, FormatUtils.formatCompactCount(it)))
                    }
                    detail.video.likeCount?.let {
                        add(stringResource(R.string.player_likes_format, FormatUtils.formatCompactCount(it)))
                    }
                    FormatUtils.formatUploadDate(detail.video.uploadDate)?.let { add(it) }
                }
                if (metaParts.isNotEmpty()) {
                    Text(
                        text = metaParts.joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        // Channel row (tappable -> ChannelDetailScreen) + Subscribe button
        item(key = "channel_row") {
            Surface(
                shape = OneUiCardShape,
                color = MaterialTheme.colorScheme.surface,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .weight(1f)
                            .clickable { onChannelClick(detail.channel.channelId) }
                            .testTag("player_channel_link")
                    ) {
                        ChannelAvatar(
                            channelId = detail.channel.channelId,
                            channelName = detail.channel.name,
                            avatarUrl = buildAvatarUrl(detail.channel.channelId),
                            hasAvatar = detail.channel.avatarExt != null,
                            imageLoader = imageLoader,
                            size = 42.dp
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column {
                            Text(
                                text = detail.channel.name,
                                style = MaterialTheme.typography.titleMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = stringResource(R.string.channel_videos_count, detail.channel.videoCount),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    if (detail.isSubscribed) {
                        OutlinedButton(
                            onClick = { onToggleSubscribe(detail.channel.channelId, true) },
                            shape = RoundedCornerShape(20.dp),
                            modifier = Modifier.testTag("player_subscribe_button")
                        ) {
                            Text(stringResource(R.string.action_subscribed))
                        }
                    } else {
                        Button(
                            onClick = { onToggleSubscribe(detail.channel.channelId, false) },
                            shape = RoundedCornerShape(20.dp),
                            modifier = Modifier.testTag("player_subscribe_button")
                        ) {
                            Text(stringResource(R.string.action_subscribe))
                        }
                    }
                }
            }
        }

        // Action row (NO duplicate fullscreen button here!)
        item(key = "actions_row") {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                item {
                    FilterChip(
                        selected = liked,
                        onClick = { onSetReaction(detail.video.videoId, if (liked) null else 1, false) },
                        label = { Text(stringResource(R.string.action_like)) },
                        leadingIcon = { Icon(Icons.Default.ThumbUp, contentDescription = null, modifier = Modifier.size(18.dp)) },
                        shape = RoundedCornerShape(18.dp),
                        modifier = Modifier.testTag("player_like_button")
                    )
                }
                item {
                    FilterChip(
                        selected = disliked,
                        onClick = { onSetReaction(detail.video.videoId, if (disliked) null else -1, false) },
                        label = { Text(stringResource(R.string.action_dislike)) },
                        leadingIcon = { Icon(Icons.Default.ThumbDown, contentDescription = null, modifier = Modifier.size(18.dp)) },
                        shape = RoundedCornerShape(18.dp),
                        modifier = Modifier.testTag("player_dislike_button")
                    )
                }
                item {
                    FilterChip(
                        selected = false,
                        onClick = { onWatchLater(detail.video.videoId) },
                        label = { Text(stringResource(R.string.action_watch_later)) },
                        leadingIcon = { Icon(Icons.Default.WatchLater, contentDescription = null, modifier = Modifier.size(18.dp)) },
                        shape = RoundedCornerShape(18.dp),
                        modifier = Modifier.testTag("player_watch_later_button")
                    )
                }
                item {
                    FilterChip(
                        selected = false,
                        onClick = { onAddToPlaylistRequest(detail.video.videoId) },
                        label = { Text(stringResource(R.string.action_add_to_playlist)) },
                        leadingIcon = { Icon(Icons.AutoMirrored.Filled.PlaylistAdd, contentDescription = null, modifier = Modifier.size(18.dp)) },
                        shape = RoundedCornerShape(18.dp),
                        modifier = Modifier.testTag("player_add_playlist_button")
                    )
                }
                item {
                    FilterChip(
                        selected = playerState.selectedMaxHeight != null || playerState.selectedVariantId != null,
                        onClick = onOpenQuality,
                        label = { Text(stringResource(R.string.player_quality)) },
                        leadingIcon = { Icon(Icons.Default.HighQuality, contentDescription = null, modifier = Modifier.size(18.dp)) },
                        shape = RoundedCornerShape(18.dp),
                        modifier = Modifier.testTag("player_chip_quality")
                    )
                }
                item {
                    FilterChip(
                        selected = playerState.subtitlesEnabled,
                        onClick = onOpenSubtitles,
                        label = { Text(stringResource(R.string.player_subtitles)) },
                        leadingIcon = { Icon(Icons.Default.ClosedCaption, contentDescription = null, modifier = Modifier.size(18.dp)) },
                        shape = RoundedCornerShape(18.dp),
                        modifier = Modifier.testTag("player_chip_subtitles")
                    )
                }
                item {
                    FilterChip(
                        selected = playerState.playbackSpeed != 1.0f,
                        onClick = onOpenSpeed,
                        label = { Text("${playerState.playbackSpeed}x") },
                        leadingIcon = { Icon(Icons.Default.Speed, contentDescription = null, modifier = Modifier.size(18.dp)) },
                        shape = RoundedCornerShape(18.dp),
                        modifier = Modifier.testTag("player_chip_speed")
                    )
                }
                if (isDownloaded || serverVariant != null) {
                    item {
                        val activeFraction = downloadProgress?.takeIf { it.isRunning }?.fraction
                        val dlActive = activeFraction != null
                        FilterChip(
                            selected = isDownloaded,
                            onClick = {
                                if (isDownloaded) {
                                    onDeleteDownload(detail.video.videoId)
                                } else if (serverVariant != null && !dlActive) {
                                    onStartDownload(detail.video.videoId, serverVariant)
                                }
                            },
                            label = {
                                Text(
                                    when {
                                        isDownloaded -> stringResource(R.string.action_downloaded)
                                        activeFraction != null -> "${(activeFraction * 100).toInt()}%"
                                        else -> stringResource(R.string.action_download)
                                    }
                                )
                            },
                            leadingIcon = {
                                Icon(
                                    imageVector = if (isDownloaded) Icons.Default.DownloadDone else Icons.Default.Download,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                            },
                            shape = RoundedCornerShape(18.dp),
                            modifier = Modifier.testTag("player_download_button")
                        )
                    }
                }
                item {
                    FilterChip(
                        selected = isNotInterested,
                        onClick = { onSetReaction(detail.video.videoId, detail.reaction?.reaction, !isNotInterested) },
                        label = {
                            Text(
                                stringResource(
                                    if (isNotInterested) R.string.action_undo_not_interested else R.string.action_not_interested
                                )
                            )
                        },
                        leadingIcon = { Icon(Icons.Default.NotInterested, contentDescription = null, modifier = Modifier.size(18.dp)) },
                        shape = RoundedCornerShape(18.dp),
                        modifier = Modifier.testTag("player_not_interested_button")
                    )
                }
            }
        }

        // Description card
        if (detail.video.description.isNotBlank()) {
            item(key = "description_card") {
                Surface(
                    shape = OneUiCardShape,
                    color = MaterialTheme.colorScheme.surface,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(OneUiCardShape)
                        .clickable(onClick = onToggleDescription)
                ) {
                    Column(
                        modifier = Modifier
                            .padding(14.dp)
                            .animateContentSize(animationSpec = spring(dampingRatio = Spring.DampingRatioLowBouncy))
                    ) {
                        Text(
                            text = stringResource(R.string.player_description),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = detail.video.description,
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = if (expandDescription) Int.MAX_VALUE else 3,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }

        // Chapters
        if (detail.chapters.isNotEmpty()) {
            item(key = "chapters_section") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = stringResource(R.string.player_chapters),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(detail.chapters, key = { it.idx }) { ch ->
                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                color = MaterialTheme.colorScheme.surface,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(16.dp))
                                    .clickable { onSeekChapter(ch.startMs) }
                            ) {
                                Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                                    Text(
                                        text = ch.title,
                                        style = MaterialTheme.typography.labelMedium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = FormatUtils.formatDuration(ch.startMs),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Slim collapsed-by-default Queue card ONLY when queue is non-empty (series or playlist; NEVER for loose videos)
        if (includeQueueAndComments && playerState.queue.isNotEmpty()) {
            item(key = "queue_collapsed_card") {
                val queueTitle = if (playerState.isPlaylistQueue) {
                    stringResource(R.string.player_queue_playlist)
                } else {
                    detail.video.seriesTitle ?: stringResource(R.string.player_queue)
                }
                Surface(
                    shape = OneUiCardShape,
                    color = MaterialTheme.colorScheme.surface,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(OneUiCardShape)
                        .animateContentSize(animationSpec = spring(dampingRatio = Spring.DampingRatioLowBouncy))
                        .testTag("player_queue_card")
                ) {
                    Column {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(onClick = onToggleQueueExpanded)
                                .padding(horizontal = 16.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.PlaylistPlay,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = queueTitle,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = stringResource(
                                        R.string.player_queue_collapsed_subtitle,
                                        playerState.queueIndex + 1,
                                        playerState.queue.size
                                    ),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Icon(
                                imageVector = if (queueExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        if (queueExpanded) {
                            HorizontalDivider()
                            playerState.queue.forEachIndexed { idx, qItem ->
                                val isCurrent = idx == playerState.queueIndex
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .background(
                                            if (isCurrent) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
                                            else Color.Transparent
                                        )
                                        .clickable { onJumpQueue(idx) }
                                        .padding(horizontal = 16.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "${idx + 1}.",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.width(28.dp)
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = qItem.video.title,
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Normal,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = FormatUtils.formatDuration(qItem.video.durationMs),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Clickable Top-100 Comments preview card opening ModalBottomSheet
        if (includeQueueAndComments) {
            item(key = "comments_preview_card") {
                Surface(
                    shape = OneUiCardShape,
                    color = MaterialTheme.colorScheme.surface,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(OneUiCardShape)
                        .clickable(onClick = onOpenCommentsSheet)
                        .testTag("player_comments_card")
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.Comment,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = stringResource(R.string.player_comments, detail.comments.size),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.weight(1f)
                            )
                        }
                        val firstComment = detail.comments.firstOrNull()
                        if (firstComment != null) {
                            Text(
                                text = "${firstComment.author}: ${firstComment.text}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        } else {
                            Text(
                                text = stringResource(R.string.player_comments_tap_to_open),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }

        // Similar Videos directly below queue/comments
        if (playerState.similarVideos.isNotEmpty()) {
            item(key = "similar_videos_header") {
                Text(
                    text = stringResource(R.string.player_similar_videos),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(top = 4.dp)
                )
            }
            items(playerState.similarVideos, key = { "sim_${it.video.videoId}" }) { item ->
                VideoThumbnailCard(
                    item = item,
                    thumbnailUrl = buildThumbnailUrl(item.video.videoId),
                    avatarUrl = buildAvatarUrl(item.video.channelId),
                    imageLoader = imageLoader,
                    onClick = { onOpenSimilarVideo(item) },
                    onChannelClick = { onChannelClick(item.video.channelId) },
                    onLike = { onSetReaction(item.video.videoId, 1, false) },
                    onWatchLater = { onWatchLater(item.video.videoId) },
                    onAddToPlaylist = { onAddToPlaylistRequest(item.video.videoId) },
                    onDownloadVideo = { onDownloadVideoById(item.video.videoId) },
                    onNotInterested = { onSetReaction(item.video.videoId, null, true) }
                )
            }
        }
    }
}

@Composable
private fun PlayerSidePane(
    playerState: PlayerUiState,
    onJumpQueue: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val detail = playerState.detail ?: return
    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = modifier
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        if (playerState.queue.isNotEmpty()) {
            item {
                Text(
                    text = if (playerState.isPlaylistQueue) {
                        stringResource(R.string.player_queue_playlist)
                    } else {
                        detail.video.seriesTitle ?: stringResource(R.string.player_queue)
                    },
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
            }
            items(playerState.queue.size) { idx ->
                val item = playerState.queue[idx]
                val isCurrent = idx == playerState.queueIndex
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = if (isCurrent) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f)
                    else MaterialTheme.colorScheme.background,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .clickable { onJumpQueue(idx) }
                ) {
                    Row(
                        modifier = Modifier.padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "${idx + 1}.",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.width(26.dp)
                        )
                        Text(
                            text = item.video.title,
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
            item { HorizontalDivider(modifier = Modifier.padding(vertical = 6.dp)) }
        }

        item {
            Text(
                text = stringResource(R.string.player_comments, detail.comments.size),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
        }
        if (detail.comments.isEmpty()) {
            item {
                Text(
                    text = stringResource(R.string.player_no_comments),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            items(detail.comments, key = { "side_c_${it.rank}" }) { comment ->
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.background,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(10.dp)) {
                        Text(
                            text = comment.author,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(text = comment.text, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
