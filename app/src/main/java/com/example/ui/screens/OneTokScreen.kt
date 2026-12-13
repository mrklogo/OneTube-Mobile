package com.example.ui.screens

import android.net.Uri
import android.view.ViewGroup
import android.widget.Toast
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Comment
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.ClosedCaption
import androidx.compose.material.icons.filled.ClosedCaptionDisabled
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.DownloadDone
import androidx.compose.material.icons.filled.FastForward
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.NotInterested
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.ThumbUp
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import coil.ImageLoader
import com.example.AppContainer
import com.example.R
import com.example.data.model.VideoDetail
import com.example.data.model.VideoWithChannel
import com.example.data.preferences.LocalAppSettings
import com.example.download.OneTokCacheState
import com.example.ui.components.ChannelAvatar
import com.example.ui.components.FormatUtils
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File

/**
 * §11.2 OneTok feed supporting touch, mouse scroll wheel (1 tick = 1 clip on tablet/Chromebook),
 * side navigation buttons, keyboard shortcuts (Up/Down, W/S, Space, M, L, C),
 * strict max 2 ExoPlayer pool, loop vs auto-advance setting, full HUD + info/comments sheet,
 * and dedicated offline clip caching (10/25/50).
 */
@OptIn(UnstableApi::class)
@kotlin.OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OneTokScreen(
    clips: List<VideoWithChannel>,
    container: AppContainer,
    localSettings: LocalAppSettings,
    cacheState: OneTokCacheState,
    subscribedChannelIds: Set<String>,
    isMainPlayerPlaying: Boolean,
    imageLoader: ImageLoader,
    buildAvatarUrl: (String) -> String?,
    onPauseMainPlayer: () -> Unit,
    onLike: (String) -> Unit,
    onNotInterested: (String) -> Unit,
    onToggleSubscribe: (String, Boolean) -> Unit,
    onChannelClick: (String) -> Unit,
    onCacheClips: (Int) -> Unit,
    onClearOneTokCache: () -> Unit,
    onSyncServer: () -> Unit,
    onOpenLocalRoots: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val hostView = LocalView.current
    val scope = rememberCoroutineScope()

    // Pause main player when entering OneTok
    LaunchedEffect(Unit) {
        onPauseMainPlayer()
    }

    var showCacheDialog by remember { mutableStateOf(false) }

    if (clips.isEmpty()) {
        Box(
            modifier = modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 24.dp),
            contentAlignment = Alignment.Center
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.VideoLibrary,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(56.dp)
                )
                Text(
                    text = stringResource(R.string.empty_onetok_title),
                    style = MaterialTheme.typography.headlineSmall,
                    textAlign = TextAlign.Center
                )
                Text(
                    text = stringResource(R.string.empty_onetok_subtitle),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(
                        onClick = onSyncServer,
                        modifier = Modifier.testTag("empty_onetok_sync_button")
                    ) {
                        Icon(Icons.Default.Sync, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(stringResource(R.string.onetok_sync_server))
                    }
                    OutlinedButton(
                        onClick = onOpenLocalRoots,
                        modifier = Modifier.testTag("empty_onetok_add_folder")
                    ) {
                        Text(stringResource(R.string.local_roots_add_onetok))
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(10, 25, 50).forEach { count ->
                        FilledTonalButton(
                            onClick = { onCacheClips(count) },
                            enabled = !cacheState.isCaching,
                            shape = RoundedCornerShape(16.dp)
                        ) {
                            Text(stringResource(R.string.onetok_cache_count_option, count))
                        }
                    }
                }
            }
        }
        return
    }

    val pagerState = rememberPagerState(pageCount = { clips.size })
    var isMuted by remember { mutableStateOf(false) }
    var isPaused by remember { mutableStateOf(false) }
    var isActiveClipPlaying by remember { mutableStateOf(false) }
    var isSpeed2x by remember { mutableStateOf(false) }
    var subtitlesEnabled by remember { mutableStateOf(false) }
    var showLikeHeart by remember { mutableStateOf(false) }
    var activeProgressFraction by remember { mutableFloatStateOf(0f) }
    var lastScrollHandledAtMs by remember { mutableLongStateOf(0L) }
    var infoSheetClip by remember { mutableStateOf<VideoWithChannel?>(null) }
    var infoSheetDetail by remember { mutableStateOf<VideoDetail?>(null) }

    LaunchedEffect(infoSheetClip?.video?.videoId) {
        val vid = infoSheetClip?.video?.videoId
        infoSheetDetail = if (vid != null) container.catalogDao.getVideoDetail(vid) else null
    }

    // Pool of strictly MAX 2 ExoPlayer instances: slot 0 (even pages) & slot 1 (odd pages)
    val playerPool = remember {
        val okFactory = OkHttpDataSource.Factory(container.apiClient.mediaHttpClient)
        val dsFactory = DefaultDataSource.Factory(context, okFactory)
        List(2) {
            ExoPlayer.Builder(context)
                .setMediaSourceFactory(DefaultMediaSourceFactory(dsFactory))
                .build().apply {
                    repeatMode = if (localSettings.oneTokAutoNext) Player.REPEAT_MODE_OFF else Player.REPEAT_MODE_ONE
                    // §12.5 Subtitles ALWAYS start OFF
                    trackSelectionParameters = trackSelectionParameters.buildUpon()
                        .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                        .build()
                }
        }
    }
    val loadedVideoIdPerSlot = remember { arrayOf<String?>(null, null) }

    // If the main player starts playing (e.g. mini-player play button or expanded player), pause OneTok immediately.
    LaunchedEffect(isMainPlayerPlaying) {
        if (isMainPlayerPlaying) {
            playerPool.forEach {
                it.playWhenReady = false
                it.pause()
            }
            isPaused = true
            isActiveClipPlaying = false
        }
    }

    // Strict keepScreenOn: active ONLY while the current OneTok clip is actively playing.
    DisposableEffect(hostView, isActiveClipPlaying) {
        hostView.keepScreenOn = isActiveClipPlaying
        onDispose {
            hostView.keepScreenOn = false
        }
    }

    // Keep repeat mode synced with oneTokAutoNext preference, track isPlaying for keepScreenOn, & advance page on STATE_ENDED
    DisposableEffect(localSettings.oneTokAutoNext, clips.size) {
        val autoNext = localSettings.oneTokAutoNext
        playerPool.forEach { player ->
            player.repeatMode = if (autoNext) Player.REPEAT_MODE_OFF else Player.REPEAT_MODE_ONE
        }
        val listeners = playerPool.mapIndexed { slotIdx, player ->
            val listener = object : Player.Listener {
                override fun onIsPlayingChanged(isPlaying: Boolean) {
                    if (pagerState.currentPage % 2 == slotIdx) {
                        isActiveClipPlaying = isPlaying
                    }
                }

                override fun onPlaybackStateChanged(playbackState: Int) {
                    if (playbackState == Player.STATE_ENDED) {
                        if (pagerState.currentPage % 2 == slotIdx) {
                            isActiveClipPlaying = false
                        }
                        if (autoNext) {
                            val curr = pagerState.currentPage
                            if (curr % 2 == slotIdx && curr + 1 < clips.size) {
                                scope.launch { pagerState.animateScrollToPage(curr + 1) }
                            }
                        }
                    }
                }
            }
            player.addListener(listener)
            player to listener
        }
        onDispose {
            listeners.forEach { (p, l) -> p.removeListener(l) }
        }
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_STOP -> {
                    playerPool.forEach { it.playWhenReady = false }
                    isActiveClipPlaying = false
                }
                Lifecycle.Event.ON_START -> {
                    if (!isPaused && !isMainPlayerPlaying) {
                        val activeSlot = pagerState.currentPage % 2
                        playerPool[activeSlot].playWhenReady = true
                    }
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            isActiveClipPlaying = false
            hostView.keepScreenOn = false
            playerPool.forEach { it.release() }
        }
    }

    // Subtle bottom timeline progress ticker
    LaunchedEffect(pagerState.currentPage) {
        while (isActive) {
            val activePlayer = playerPool[pagerState.currentPage % 2]
            val dur = activePlayer.duration
            val pos = activePlayer.currentPosition
            activeProgressFraction = if (dur > 0L) (pos.toFloat() / dur.toFloat()).coerceIn(0f, 1f) else 0f
            delay(250L)
        }
    }

    suspend fun resolveClipUri(clip: VideoWithChannel): Uri? {
        container.oneTokCacheManager.getCachedFile(clip.video.videoId)?.let { cachedFile ->
            return Uri.fromFile(cachedFile)
        }
        val detail = container.catalogDao.getVideoDetail(clip.video.videoId)
        val localOrDl = detail?.variants?.firstOrNull {
            it.origin != "server" && it.isAvailable && !it.location.isNullOrBlank()
        }
        if (localOrDl != null) {
            val loc = localOrDl.location!!
            return if (loc.startsWith("content://") || loc.startsWith("file://")) Uri.parse(loc) else Uri.fromFile(File(loc))
        }
        val syncState = container.syncDao.getSyncState()
        if (syncState.serverHost != null && clip.video.inServerCatalog) {
            val prefs = container.syncDao.getUserPreferences()
            return Uri.parse(
                container.apiClient.buildStreamUrl(
                    host = syncState.serverHost,
                    port = syncState.httpPort,
                    videoId = clip.video.videoId,
                    maxHeight = prefs.preferredMaxHeight
                )
            )
        }
        return null
    }

    fun toggleSubtitlesForActivePlayer() {
        subtitlesEnabled = !subtitlesEnabled
        val activePlayer = playerPool[pagerState.currentPage % 2]
        activePlayer.trackSelectionParameters = activePlayer.trackSelectionParameters
            .buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, !subtitlesEnabled)
            .build()
    }

    val currentPage = pagerState.currentPage
    LaunchedEffect(currentPage, clips.size) {
        val activeClip = clips.getOrNull(currentPage) ?: return@LaunchedEffect
        val activeSlot = currentPage % 2
        val preloadSlot = (currentPage + 1) % 2
        val activePlayer = playerPool[activeSlot]
        val preloadPlayer = playerPool[preloadSlot]

        isPaused = false
        isSpeed2x = false
        subtitlesEnabled = false
        preloadPlayer.pause()

        if (loadedVideoIdPerSlot[activeSlot] != activeClip.video.videoId) {
            val uri = resolveClipUri(activeClip)
            if (uri != null) {
                activePlayer.setMediaItem(MediaItem.fromUri(uri))
                activePlayer.prepare()
                loadedVideoIdPerSlot[activeSlot] = activeClip.video.videoId
            }
        }
        activePlayer.trackSelectionParameters = activePlayer.trackSelectionParameters
            .buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
            .build()
        activePlayer.volume = if (isMuted) 0f else 1f
        activePlayer.playbackParameters = PlaybackParameters(1.0f)
        activePlayer.playWhenReady = true
        container.syncDao.saveWatchProgress(activeClip.video.videoId, 0L, activeClip.video.durationMs, incrementWatchCount = true)

        val nextClip = clips.getOrNull(currentPage + 1)
        if (nextClip != null && loadedVideoIdPerSlot[preloadSlot] != nextClip.video.videoId) {
            val nextUri = resolveClipUri(nextClip)
            if (nextUri != null) {
                preloadPlayer.setMediaItem(MediaItem.fromUri(nextUri))
                preloadPlayer.volume = if (isMuted) 0f else 1f
                preloadPlayer.playWhenReady = false
                preloadPlayer.prepare()
                loadedVideoIdPerSlot[preloadSlot] = nextClip.video.videoId
            }
        }
    }

    // Keyboard shortcuts: Up/Down, W/S, Space, M, L, C
    val keyModifier = Modifier
        .focusable()
        .onPreviewKeyEvent { event ->
            if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
            val curr = pagerState.currentPage
            val activePlayer = playerPool[curr % 2]
            val activeClip = clips.getOrNull(curr)
            when (event.key) {
                Key.DirectionUp, Key.W -> {
                    if (curr > 0) scope.launch { pagerState.animateScrollToPage(curr - 1) }
                    true
                }
                Key.DirectionDown, Key.S -> {
                    if (curr + 1 < clips.size) scope.launch { pagerState.animateScrollToPage(curr + 1) }
                    true
                }
                Key.Spacebar -> {
                    if (activePlayer.isPlaying) {
                        activePlayer.pause()
                        isPaused = true
                    } else {
                        activePlayer.play()
                        isPaused = false
                    }
                    true
                }
                Key.M -> {
                    isMuted = !isMuted
                    playerPool.forEach { it.volume = if (isMuted) 0f else 1f }
                    true
                }
                Key.L -> {
                    if (activeClip != null) {
                        onLike(activeClip.video.videoId)
                        scope.launch {
                            showLikeHeart = true
                            delay(650L)
                            showLikeHeart = false
                        }
                    }
                    true
                }
                Key.C -> {
                    toggleSubtitlesForActivePlayer()
                    true
                }
                else -> false
            }
        }

    // Debounced mouse scroll wheel (1 tick = 1 clip)
    val mouseWheelModifier = Modifier.pointerInput(clips.size) {
        awaitPointerEventScope {
            while (true) {
                val event = awaitPointerEvent()
                if (event.type == PointerEventType.Scroll) {
                    val deltaY = event.changes.firstOrNull()?.scrollDelta?.y ?: 0f
                    val now = System.currentTimeMillis()
                    if (deltaY != 0f && now - lastScrollHandledAtMs > 280L) {
                        lastScrollHandledAtMs = now
                        val curr = pagerState.currentPage
                        val target = if (deltaY > 0f) {
                            (curr + 1).coerceAtMost(clips.lastIndex)
                        } else {
                            (curr - 1).coerceAtLeast(0)
                        }
                        if (target != curr) {
                            scope.launch { pagerState.animateScrollToPage(target) }
                        }
                    }
                }
            }
        }
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Black)
            .then(keyModifier)
            .then(mouseWheelModifier)
    ) {
        val isWideScreen = maxWidth >= 600.dp
        val isCompactHeight = maxHeight < 520.dp

        val pagerModifier = if (isWideScreen) {
            Modifier
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(vertical = 12.dp)
                .fillMaxHeight()
                .aspectRatio(9f / 16f, matchHeightConstraintsFirst = true)
                .align(Alignment.Center)
                .clip(RoundedCornerShape(24.dp))
                .testTag("onetok_pager")
        } else {
            Modifier
                .fillMaxSize()
                .testTag("onetok_pager")
        }

        VerticalPager(
            state = pagerState,
            beyondViewportPageCount = 1,
            modifier = pagerModifier
        ) { page ->
            val clip = clips[page]
            val isCurrentPage = page == pagerState.currentPage
            val slotPlayer = playerPool[page % 2]
            val shouldAttachSurface = page == pagerState.currentPage || page == pagerState.currentPage + 1
            val isSubscribed = clip.video.channelId in subscribedChannelIds
            val isCachedOffline = remember(clip.video.videoId, cacheState.cachedCount) {
                clip.hasDownloadVariant || clip.hasLocalVariant ||
                    container.oneTokCacheManager.getCachedFile(clip.video.videoId) != null
            }

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(clip.video.videoId, isCurrentPage) {
                        var holdJob: Job? = null
                        detectTapGestures(
                            onTap = {
                                if (!isCurrentPage) return@detectTapGestures
                                if (slotPlayer.isPlaying) {
                                    slotPlayer.pause()
                                    isPaused = true
                                } else {
                                    slotPlayer.play()
                                    isPaused = false
                                }
                            },
                            onDoubleTap = {
                                if (!isCurrentPage) return@detectTapGestures
                                onLike(clip.video.videoId)
                                scope.launch {
                                    showLikeHeart = true
                                    delay(650L)
                                    showLikeHeart = false
                                }
                            },
                            onPress = {
                                if (!isCurrentPage) return@detectTapGestures
                                holdJob?.cancel()
                                val launchedJob = scope.launch {
                                    delay(300L)
                                    isSpeed2x = true
                                    slotPlayer.playbackParameters = PlaybackParameters(2.0f)
                                }
                                holdJob = launchedJob
                                tryAwaitRelease()
                                launchedJob.cancel()
                                if (isSpeed2x) {
                                    isSpeed2x = false
                                    slotPlayer.playbackParameters = PlaybackParameters(1.0f)
                                }
                            }
                        )
                    }
            ) {
                if (shouldAttachSurface) {
                    AndroidView(
                        factory = { ctx ->
                            PlayerView(ctx).apply {
                                player = slotPlayer
                                useController = false
                                keepScreenOn = isCurrentPage && isActiveClipPlaying
                                resizeMode = AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                                layoutParams = ViewGroup.LayoutParams(
                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                    ViewGroup.LayoutParams.MATCH_PARENT
                                )
                            }
                        },
                        update = { view ->
                            if (view.player != slotPlayer) view.player = slotPlayer
                            view.keepScreenOn = isCurrentPage && isActiveClipPlaying
                        },
                        modifier = Modifier.fillMaxSize()
                    )
                }

                // Bottom readability scrim
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(250.dp)
                        .align(Alignment.BottomCenter)
                        .background(
                            Brush.verticalGradient(
                                listOf(Color.Transparent, Color.Black.copy(alpha = 0.88f))
                            )
                        )
                )

                // Center pause indicator
                AnimatedVisibility(
                    visible = isCurrentPage && isPaused,
                    enter = fadeIn() + scaleIn(animationSpec = spring(dampingRatio = Spring.DampingRatioLowBouncy)),
                    exit = fadeOut() + scaleOut(),
                    modifier = Modifier.align(Alignment.Center)
                ) {
                    Box(
                        modifier = Modifier
                            .size(72.dp)
                            .clip(CircleShape)
                            .background(Color.Black.copy(alpha = 0.55f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.PlayArrow,
                            contentDescription = stringResource(R.string.player_play),
                            tint = Color.White,
                            modifier = Modifier.size(40.dp)
                        )
                    }
                }

                // Double-tap like heart indicator
                AnimatedVisibility(
                    visible = isCurrentPage && showLikeHeart,
                    enter = scaleIn(animationSpec = spring(dampingRatio = Spring.DampingRatioLowBouncy)) + fadeIn(),
                    exit = scaleOut() + fadeOut(),
                    modifier = Modifier.align(Alignment.Center)
                ) {
                    Icon(
                        imageVector = Icons.Default.Favorite,
                        contentDescription = stringResource(R.string.action_like),
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(92.dp)
                    )
                }

                // 2x long-press badge
                AnimatedVisibility(
                    visible = isCurrentPage && isSpeed2x,
                    enter = fadeIn(),
                    exit = fadeOut(),
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .statusBarsPadding()
                        .displayCutoutPadding()
                        .padding(top = 16.dp)
                ) {
                    Surface(
                        color = Color.Black.copy(alpha = 0.72f),
                        shape = RoundedCornerShape(20.dp)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.FastForward,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = stringResource(R.string.onetok_speed_2x),
                                style = MaterialTheme.typography.labelLarge,
                                color = Color.White,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }

                // Right-side action column: Like w/ count, Subtitles, Offline save w/ status, Info/Comments, Not interested, Mute
                Column(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .navigationBarsPadding()
                        .padding(end = 16.dp, top = 72.dp, bottom = 24.dp)
                        .verticalScroll(rememberScrollState()),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(if (isCompactHeight) 6.dp else 10.dp)
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        OneTokActionButton(
                            icon = Icons.Default.ThumbUp,
                            contentDescription = stringResource(R.string.action_like),
                            testTag = "onetok_like_${clip.video.videoId}",
                            onClick = { onLike(clip.video.videoId) }
                        )
                        clip.video.likeCount?.let { likes ->
                            Text(
                                text = FormatUtils.formatCompactCount(likes),
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.White
                            )
                        }
                    }
                    OneTokActionButton(
                        icon = if (subtitlesEnabled) Icons.Default.ClosedCaption else Icons.Default.ClosedCaptionDisabled,
                        contentDescription = stringResource(R.string.player_subtitles),
                        tint = if (subtitlesEnabled) MaterialTheme.colorScheme.primary else Color.White,
                        testTag = "onetok_subtitles_${clip.video.videoId}",
                        onClick = { toggleSubtitlesForActivePlayer() }
                    )
                    OneTokActionButton(
                        icon = if (isCachedOffline) Icons.Default.DownloadDone else Icons.Default.Download,
                        contentDescription = stringResource(
                            if (isCachedOffline) R.string.onetok_saved_offline else R.string.onetok_save_offline
                        ),
                        tint = if (isCachedOffline) Color(0xFF34D399) else Color.White,
                        testTag = "onetok_offline_${clip.video.videoId}",
                        onClick = {
                            if (!isCachedOffline) {
                                container.oneTokCacheManager.cacheClips(listOf(clip), 1)
                                Toast.makeText(
                                    context,
                                    context.getString(R.string.onetok_save_offline),
                                    Toast.LENGTH_SHORT
                                ).show()
                            } else {
                                showCacheDialog = true
                            }
                        }
                    )
                    OneTokActionButton(
                        icon = Icons.AutoMirrored.Filled.Comment,
                        contentDescription = stringResource(R.string.onetok_info_comments),
                        testTag = "onetok_info_${clip.video.videoId}",
                        onClick = { infoSheetClip = clip }
                    )
                    OneTokActionButton(
                        icon = Icons.Default.NotInterested,
                        contentDescription = stringResource(R.string.action_not_interested),
                        testTag = "onetok_not_interested_${clip.video.videoId}",
                        onClick = { onNotInterested(clip.video.videoId) }
                    )
                    OneTokActionButton(
                        icon = if (isMuted) Icons.AutoMirrored.Filled.VolumeOff else Icons.AutoMirrored.Filled.VolumeUp,
                        contentDescription = stringResource(if (isMuted) R.string.onetok_muted else R.string.onetok_unmuted),
                        testTag = "onetok_mute_toggle",
                        onClick = {
                            isMuted = !isMuted
                            playerPool.forEach { it.volume = if (isMuted) 0f else 1f }
                        }
                    )
                }

                // Bottom-left clip info: channel avatar + name + Subscribe button, title & description
                Column(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .navigationBarsPadding()
                        .padding(start = 16.dp, end = 80.dp, bottom = 24.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .clip(RoundedCornerShape(16.dp))
                                .pointerInput(clip.video.channelId) {
                                    detectTapGestures(onTap = { onChannelClick(clip.video.channelId) })
                                }
                                .padding(end = 4.dp, top = 4.dp, bottom = 4.dp)
                        ) {
                            ChannelAvatar(
                                channelId = clip.video.channelId,
                                channelName = clip.channelName,
                                avatarUrl = buildAvatarUrl(clip.video.channelId),
                                hasAvatar = clip.channelAvatarExt != null,
                                imageLoader = imageLoader,
                                size = 34.dp
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = clip.channelName,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = Color.White,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Surface(
                            color = if (isSubscribed) Color.White.copy(alpha = 0.22f) else MaterialTheme.colorScheme.primary,
                            shape = RoundedCornerShape(16.dp),
                            onClick = { onToggleSubscribe(clip.video.channelId, isSubscribed) },
                            modifier = Modifier.testTag("onetok_subscribe_${clip.video.channelId}")
                        ) {
                            Text(
                                text = stringResource(if (isSubscribed) R.string.action_subscribed else R.string.action_subscribe),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = Color.White,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = clip.video.title,
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.Medium,
                        color = Color.White,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (clip.video.description.isNotBlank()) {
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = clip.video.description,
                            style = MaterialTheme.typography.bodySmall,
                            color = Color.White.copy(alpha = 0.8f),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                // Subtle bottom timeline progress bar
                if (isCurrentPage) {
                    LinearProgressIndicator(
                        progress = { activeProgressFraction },
                        color = Color.White,
                        trackColor = Color.White.copy(alpha = 0.22f),
                        modifier = Modifier
                            .fillMaxWidth()
                            .navigationBarsPadding()
                            .height(2.5.dp)
                            .align(Alignment.BottomCenter)
                    )
                }
            }
        }

        // Up/Down side navigation buttons on tablet/Chromebook wide screens
        if (isWideScreen) {
            Column(
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .padding(end = 24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                IconButton(
                    onClick = {
                        if (pagerState.currentPage > 0) {
                            scope.launch { pagerState.animateScrollToPage(pagerState.currentPage - 1) }
                        }
                    },
                    enabled = pagerState.currentPage > 0,
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.14f))
                        .testTag("onetok_prev_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.KeyboardArrowUp,
                        contentDescription = stringResource(R.string.onetok_previous_clip),
                        tint = Color.White
                    )
                }
                IconButton(
                    onClick = {
                        if (pagerState.currentPage + 1 < clips.size) {
                            scope.launch { pagerState.animateScrollToPage(pagerState.currentPage + 1) }
                        }
                    },
                    enabled = pagerState.currentPage + 1 < clips.size,
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.14f))
                        .testTag("onetok_next_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.KeyboardArrowDown,
                        contentDescription = stringResource(R.string.onetok_next_clip),
                        tint = Color.White
                    )
                }
            }
        }

        // Top-right dedicated OneTok offline clip cache button
        Surface(
            color = Color.Black.copy(alpha = 0.6f),
            shape = RoundedCornerShape(20.dp),
            onClick = { showCacheDialog = true },
            modifier = Modifier
                .align(Alignment.TopEnd)
                .statusBarsPadding()
                .displayCutoutPadding()
                .padding(top = 12.dp, end = 16.dp)
                .testTag("onetok_cache_button")
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.CloudDownload,
                    contentDescription = stringResource(R.string.onetok_cache_button),
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = if (cacheState.isCaching) {
                        stringResource(R.string.onetok_caching_progress, cacheState.completedCount, cacheState.targetCount)
                    } else {
                        stringResource(R.string.onetok_cache_button)
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = Color.White
                )
            }
        }
    }

    // Info & Comments bottom sheet
    infoSheetClip?.let { clip ->
        ModalBottomSheet(
            onDismissRequest = { infoSheetClip = null },
            shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .padding(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = clip.video.title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                if (clip.video.description.isNotBlank()) {
                    Text(
                        text = clip.video.description,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                val comments = infoSheetDetail?.comments.orEmpty()
                Text(
                    text = stringResource(R.string.player_comments, comments.size),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
                if (comments.isEmpty()) {
                    Text(
                        text = stringResource(R.string.player_no_comments),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    LazyColumn(
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(280.dp)
                    ) {
                        items(comments, key = { "ot_c_${it.rank}" }) { cm ->
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(modifier = Modifier.padding(10.dp)) {
                                    Text(
                                        text = cm.author,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                    Text(text = cm.text, style = MaterialTheme.typography.bodySmall)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showCacheDialog) {
        AlertDialog(
            onDismissRequest = { showCacheDialog = false },
            shape = RoundedCornerShape(24.dp),
            title = { Text(stringResource(R.string.onetok_cache_dialog_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = stringResource(
                            R.string.onetok_cache_summary,
                            cacheState.cachedCount,
                            FormatUtils.formatBytes(cacheState.totalBytes)
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (cacheState.isCaching && cacheState.targetCount > 0) {
                        LinearProgressIndicator(
                            progress = {
                                (cacheState.completedCount.toFloat() / cacheState.targetCount.toFloat()).coerceIn(0f, 1f)
                            },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    listOf(10, 25, 50).forEach { count ->
                        FilledTonalButton(
                            onClick = {
                                onCacheClips(count)
                                Toast.makeText(
                                    context,
                                    context.getString(R.string.onetok_cache_done, count),
                                    Toast.LENGTH_SHORT
                                ).show()
                            },
                            enabled = !cacheState.isCaching,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("onetok_cache_$count")
                        ) {
                            Text(stringResource(R.string.onetok_cache_count_option, count))
                        }
                    }
                    if (cacheState.cachedCount > 0) {
                        OutlinedButton(
                            onClick = {
                                onClearOneTokCache()
                                Toast.makeText(
                                    context,
                                    context.getString(R.string.onetok_cache_cleared),
                                    Toast.LENGTH_SHORT
                                ).show()
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("onetok_clear_cache_button")
                        ) {
                            Icon(Icons.Default.DeleteSweep, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(stringResource(R.string.onetok_cache_clear))
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showCacheDialog = false }) {
                    Text(stringResource(R.string.action_close))
                }
            }
        )
    }
}

@Composable
private fun OneTokActionButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    contentDescription: String,
    testTag: String,
    tint: Color = Color.White,
    onClick: () -> Unit
) {
    val hoverSource = remember { MutableInteractionSource() }
    val isHovered by hoverSource.collectIsHoveredAsState()
    IconButton(
        onClick = onClick,
        modifier = Modifier
            .size(48.dp)
            .clip(CircleShape)
            .background(Color.Black.copy(alpha = if (isHovered) 0.72f else 0.48f))
            .then(
                if (isHovered) Modifier.border(1.5.dp, MaterialTheme.colorScheme.primary, CircleShape)
                else Modifier
            )
            .hoverable(hoverSource)
            .testTag(testTag)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = tint
        )
    }
}
