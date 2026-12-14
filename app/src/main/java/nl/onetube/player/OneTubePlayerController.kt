package nl.onetube.player

import android.content.Context
import android.content.Intent
import android.media.audiofx.LoudnessEnhancer
import android.net.Uri
import android.os.Build
import androidx.annotation.OptIn
import androidx.compose.runtime.Immutable
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.common.text.CueGroup
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import nl.onetube.core.ContractConstants
import nl.onetube.data.db.CatalogDao
import nl.onetube.data.db.SyncDao
import nl.onetube.data.model.SponsorBlockSegment
import nl.onetube.data.model.UserPreferences
import nl.onetube.data.model.VideoDetail
import nl.onetube.data.model.VideoVariantRecord
import nl.onetube.data.model.VideoWithChannel
import nl.onetube.data.preferences.LocalAppSettingsStore
import nl.onetube.data.preferences.UpscalerStrength
import nl.onetube.domain.RecommendationEngine
import nl.onetube.network.ApiResult
import nl.onetube.network.OneTubeApiClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File
import java.util.Locale

@Immutable
data class SubtitleOption(
    val id: String,
    val label: String,
    val language: String?,
    val source: String, // "embedded" | "sidecar"
    val kind: String, // "text" | "bitmap"
    val groupIndex: Int? = null,
    val trackIndex: Int? = null
)

@Immutable
data class PlayerUiState(
    val currentVideoId: String? = null,
    val detail: VideoDetail? = null,
    val queue: List<VideoWithChannel> = emptyList(),
    val queueIndex: Int = 0,
    val isPlaylistQueue: Boolean = false,
    val isSeriesQueue: Boolean = false,
    val similarVideos: List<VideoWithChannel> = emptyList(),
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val isMuted: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val bufferedPositionMs: Long = 0L,
    val videoHeight: Int = 0,
    val playbackSpeed: Float = 1.0f,
    val selectedVariantId: String? = null,
    val selectedMaxHeight: Int? = null,
    val subtitlesEnabled: Boolean = false, // §12.5 ALWAYS starts OFF
    val activeSubtitleId: String? = null,
    val activeSubtitleIsBitmap: Boolean = false,
    val displayedSubtitleLines: List<String> = emptyList(),
    val subtitleOptions: List<SubtitleOption> = emptyList(),
    val upscalerActive: Boolean = false,
    val activeChapterTitle: String? = null,
    val activeSponsorSegment: SponsorBlockSegment? = null,
    val lastSkippedSponsorCategory: String? = null,
    val errorCode: String? = null,
    val isLoadingDetail: Boolean = false,
    val isMinimized: Boolean = false,
    val isFullscreen: Boolean = false
)

/**
 * Shared Media3 ExoPlayer controller implementing CONTRACT.md §7.10, §12, §13.2–13.4 plus:
 * - Persistent overlay + floating 16:9 mini-player support.
 * - Series-only N..end queue slicing & loose-upload empty queue.
 * - Custom non-overlapping Compose SubtitleOverlay cue deduplication (bitmap tracks stay on Media3).
 * - Media3 CAS GPU Upscaler with zero-overhead emptyList() bypass & silent GL error fallback.
 * - MediaSessionService integration for background playback & lockscreen controls.
 */
@OptIn(UnstableApi::class)
class OneTubePlayerController(
    private val context: Context,
    private val catalogDao: CatalogDao,
    private val syncDao: SyncDao,
    private val apiClient: OneTubeApiClient,
    private val localSettingsStore: LocalAppSettingsStore,
    private val scope: CoroutineScope
) {
    private val _state = MutableStateFlow(PlayerUiState())
    val state: StateFlow<PlayerUiState> = _state.asStateFlow()

    val exoPlayer: ExoPlayer

    private val subtitleProcessor = SubtitleCueProcessor()
    private var tickerJob: Job? = null
    private var lastSavedHistoryAtMs: Long = 0L
    private var currentPrefs: UserPreferences = UserPreferences()
    private val skippedSegmentKeys = mutableSetOf<String>()
    private var loudnessEnhancer: LoudnessEnhancer? = null
    private var lastAppliedUpscalerKey: String = ""
    private var currentSourceIsServer: Boolean = false
    private var savedVolumeBeforeMute: Float = 1.0f

    init {
        val okHttpFactory = OkHttpDataSource.Factory(apiClient.mediaHttpClient)
        val dataSourceFactory = DefaultDataSource.Factory(context, okHttpFactory)
        val audioAttributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
            .build()
        exoPlayer = ExoPlayer.Builder(context)
            .setMediaSourceFactory(DefaultMediaSourceFactory(dataSourceFactory))
            .setAudioAttributes(audioAttributes, true)
            .setHandleAudioBecomingNoisy(true)
            .build()

        disableTextTracksInPlayer()

        exoPlayer.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                _state.update { it.copy(isPlaying = isPlaying) }
                if (!isPlaying) {
                    persistCurrentWatchProgress(incrementCount = false)
                }
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                _state.update { it.copy(isBuffering = playbackState == Player.STATE_BUFFERING) }
                if (playbackState == Player.STATE_READY) {
                    val dur = exoPlayer.duration.takeIf { it > 0L } ?: _state.value.durationMs
                    _state.update { it.copy(durationMs = dur, errorCode = null) }
                    applyVolumeNormalization(currentPrefs.volumeNormalization)
                } else if (playbackState == Player.STATE_ENDED) {
                    persistCurrentWatchProgress(incrementCount = false, forceEnd = true)
                    handlePlaybackEnded()
                }
            }

            override fun onVideoSizeChanged(videoSize: VideoSize) {
                if (videoSize.height > 0 && videoSize.height != _state.value.videoHeight) {
                    _state.update { it.copy(videoHeight = videoSize.height) }
                    applyUpscalerSafely(preservePosition = true)
                }
            }

            override fun onCues(cueGroup: CueGroup) {
                val st = _state.value
                if (!st.subtitlesEnabled || st.activeSubtitleIsBitmap) {
                    if (st.displayedSubtitleLines.isNotEmpty()) {
                        _state.update { it.copy(displayedSubtitleLines = emptyList()) }
                    }
                    return
                }
                val texts = cueGroup.cues.mapNotNull { it.text?.toString() }
                val lines = subtitleProcessor.processCueTexts(texts, currentPrefs.subtitleDisplayMode)
                _state.update { it.copy(displayedSubtitleLines = lines) }
            }

            override fun onTracksChanged(tracks: Tracks) {
                refreshSubtitleOptionsFromTracks(tracks)
            }

            override fun onPlayerError(error: PlaybackException) {
                // If an OpenGL/VideoFrameProcessing error occurred while upscaler was active, silently fall back to emptyList()
                if (_state.value.upscalerActive && isVideoEffectError(error)) {
                    fallbackDisableUpscalerEffects()
                    return
                }
                // Automatic failover: if server stream fails (e.g. Wi-Fi drops), switch to local/download copy at exact position
                val detail = _state.value.detail
                if (currentSourceIsServer && detail != null) {
                    val localFallback = selectLocalOrDownloadVariant(detail.variants, requestedVariantId = null)
                    if (localFallback != null) {
                        val resumePos = exoPlayer.currentPosition.coerceAtLeast(_state.value.positionMs)
                        scope.launch {
                            prepareMediaForDetail(
                                detail = detail,
                                startPositionMs = resumePos,
                                variantId = localFallback.variantId,
                                maxHeight = _state.value.selectedMaxHeight
                            )
                        }
                        return
                    }
                }
                _state.update { it.copy(errorCode = error.errorCodeName, isPlaying = false, isBuffering = false) }
            }
        })

        startPositionTicker()
    }

    fun openVideo(
        videoId: String,
        playlistId: String? = null,
        customPlaylistVideos: List<VideoWithChannel>? = null
    ) {
        scope.launch {
            persistCurrentWatchProgress(incrementCount = false)
            subtitleProcessor.reset()
            _state.update {
                it.copy(
                    currentVideoId = videoId,
                    isLoadingDetail = true,
                    errorCode = null,
                    subtitlesEnabled = false,
                    activeSubtitleId = null,
                    activeSubtitleIsBitmap = false,
                    displayedSubtitleLines = emptyList(),
                    lastSkippedSponsorCategory = null,
                    isMinimized = false
                )
            }
            skippedSegmentKeys.clear()
            currentPrefs = syncDao.getUserPreferences()

            val syncState = syncDao.getSyncState()
            val localDetail = catalogDao.getVideoDetail(videoId)
            val hasLocalPlayable = localDetail != null &&
                selectLocalOrDownloadVariant(localDetail.variants, null) != null

            if (localDetail != null) {
                _state.update {
                    it.copy(
                        detail = localDetail,
                        durationMs = localDetail.video.durationMs,
                        videoHeight = localDetail.video.height
                    )
                }
            }

            val detail = if (syncState.serverHost != null && (localDetail == null || localDetail.video.inServerCatalog)) {
                if (hasLocalPlayable) {
                    // Instant local/offline playback; refresh server metadata/comments/chapters in background
                    scope.launch {
                        val refreshed = refreshServerDetailAndSave(videoId)
                        if (refreshed != null && _state.value.currentVideoId == videoId) {
                            _state.update { it.copy(detail = refreshed) }
                        }
                    }
                    localDetail
                } else {
                    refreshServerDetailAndSave(videoId) ?: localDetail
                }
            } else {
                localDetail
            }

            if (detail == null) {
                _state.update { it.copy(isLoadingDetail = false, errorCode = "video_not_found") }
                return@launch
            }

            // Build queue strictly via QueueRules: loose -> empty, series -> N..end, playlist -> playable items
            val playlistItems = when {
                customPlaylistVideos != null -> customPlaylistVideos
                playlistId != null -> catalogDao.getPlaylistVideos(playlistId)
                else -> null
            }
            val seriesItems = if (playlistItems == null && detail.video.seriesId != null && !detail.video.isOneTok) {
                catalogDao.getSeriesVideos(detail.video.seriesId)
            } else null

            val queueResult = QueueRules.buildQueue(
                currentVideoId = videoId,
                seriesId = detail.video.seriesId,
                isOneTok = detail.video.isOneTok,
                playlistVideos = playlistItems,
                seriesVideos = seriesItems
            )

            // Build similar videos below player
            val allVideos = catalogDao.getHomeFeed()
            val allReactions = syncDao.getAllVideoReactions()
            val currentAsVwc = VideoWithChannel(
                video = detail.video,
                channelName = detail.channel.name,
                channelAvatarExt = detail.channel.avatarExt
            )
            val similar = RecommendationEngine.recommendSimilarVideos(
                current = currentAsVwc,
                allVideos = allVideos,
                reactions = allReactions,
                customCategoryKeywords = currentPrefs.customCategoryKeywords,
                limit = 12
            )

            _state.update {
                it.copy(
                    detail = detail,
                    queue = queueResult.queue,
                    queueIndex = queueResult.startIndex,
                    isPlaylistQueue = queueResult.isPlaylistQueue,
                    isSeriesQueue = queueResult.isSeriesQueue,
                    similarVideos = similar,
                    durationMs = detail.video.durationMs,
                    videoHeight = detail.video.height,
                    playbackSpeed = currentPrefs.playbackSpeed,
                    selectedMaxHeight = currentPrefs.preferredMaxHeight,
                    selectedVariantId = null,
                    isLoadingDetail = false
                )
            }

            // §13.2.3 Resume if completed == false && positionMs >= 5000 ms (and not expired by 10-day rule)
            val resetAfter10Days = localSettingsStore.settings.value.resetProgressAfter10Days
            val now = System.currentTimeMillis()
            val resumeMs = detail.watchHistory?.let { wh ->
                val expired = resetAfter10Days && !wh.completed &&
                    (now - wh.lastWatchedAt) > RecommendationEngine.RESET_PROGRESS_INACTIVE_MS
                if (!wh.completed && !expired && wh.positionMs >= ContractConstants.WATCH_RESUME_THRESHOLD_MS) {
                    wh.positionMs
                } else 0L
            } ?: 0L

            ensurePlaybackServiceStarted()
            applyUpscalerSafely(preservePosition = false)
            prepareMediaForDetail(
                detail = detail,
                startPositionMs = resumeMs,
                variantId = null,
                maxHeight = currentPrefs.preferredMaxHeight
            )

            syncDao.saveWatchProgress(
                videoId = videoId,
                positionMs = resumeMs,
                durationMs = detail.video.durationMs,
                incrementWatchCount = true
            )
            lastSavedHistoryAtMs = System.currentTimeMillis()
        }
    }

    private fun ensurePlaybackServiceStarted() {
        if (!localSettingsStore.settings.value.backgroundPlaybackEnabled) return
        runCatching {
            val intent = Intent(context, OneTubePlaybackService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startService(intent)
            } else {
                context.startService(intent)
            }
        }
    }

    fun onAppBackgrounded() {
        if (!localSettingsStore.settings.value.backgroundPlaybackEnabled) {
            if (exoPlayer.isPlaying) {
                exoPlayer.pause()
            }
        }
    }

    fun pauseForOneTok() {
        if (exoPlayer.isPlaying) {
            exoPlayer.pause()
        }
    }

    fun minimizeToMiniPlayer() {
        _state.update { it.copy(isMinimized = true, isFullscreen = false) }
    }

    fun expandFromMiniPlayer() {
        _state.update { it.copy(isMinimized = false) }
    }

    fun setFullscreen(fullscreen: Boolean) {
        _state.update { it.copy(isFullscreen = fullscreen, isMinimized = if (fullscreen) false else it.isMinimized) }
    }

    fun updateUpscalerLive(
        enabled: Boolean,
        strength: UpscalerStrength,
        lowResOnly: Boolean
    ) {
        localSettingsStore.setGpuUpscalerEnabled(enabled)
        localSettingsStore.setGpuUpscalerStrength(strength)
        localSettingsStore.setGpuUpscalerLowResOnly(lowResOnly)
        applyUpscalerSafely(preservePosition = true)
    }

    fun applyUpscalerSafely(preservePosition: Boolean) {
        val cfg = localSettingsStore.settings.value
        val height = _state.value.videoHeight
        val effects = UpscalerDecision.buildEffects(
            enabled = cfg.gpuUpscalerEnabled,
            lowResOnly = cfg.gpuUpscalerLowResOnly,
            videoHeight = height,
            strength = cfg.gpuUpscalerStrength
        )
        val key = "${effects.isNotEmpty()}:${cfg.gpuUpscalerStrength.key}"
        if (key == lastAppliedUpscalerKey && effects.isEmpty() == !_state.value.upscalerActive) {
            return
        }

        val savedPos = if (preservePosition && exoPlayer.mediaItemCount > 0) {
            exoPlayer.currentPosition.coerceAtLeast(0L)
        } else null
        val wasPlaying = exoPlayer.playWhenReady

        try {
            exoPlayer.setVideoEffects(effects)
            if (savedPos != null && exoPlayer.mediaItemCount > 0) {
                exoPlayer.seekTo(savedPos)
                exoPlayer.playWhenReady = wasPlaying
            }
            lastAppliedUpscalerKey = key
            _state.update { it.copy(upscalerActive = effects.isNotEmpty()) }
        } catch (_: Throwable) {
            fallbackDisableUpscalerEffects()
        }
    }

    private fun fallbackDisableUpscalerEffects() {
        val savedPos = if (exoPlayer.mediaItemCount > 0) exoPlayer.currentPosition.coerceAtLeast(0L) else 0L
        val wasPlaying = exoPlayer.playWhenReady
        runCatching {
            exoPlayer.setVideoEffects(emptyList())
            if (exoPlayer.mediaItemCount > 0) {
                exoPlayer.prepare()
                exoPlayer.seekTo(savedPos)
                exoPlayer.playWhenReady = wasPlaying
            }
        }
        lastAppliedUpscalerKey = "false:fallback"
        _state.update { it.copy(upscalerActive = false) }
    }

    private fun isVideoEffectError(error: PlaybackException): Boolean {
        val msg = (error.message.orEmpty() + " " + error.cause?.message.orEmpty()).lowercase(Locale.ROOT)
        return msg.contains("gl") || msg.contains("shader") || msg.contains("effect") ||
            msg.contains("vulkan") || msg.contains("videoframeprocessing")
    }

    private suspend fun prepareMediaForDetail(
        detail: VideoDetail,
        startPositionMs: Long,
        variantId: String?,
        maxHeight: Int?,
        forceServerMaxHeight: Boolean = false
    ) {
        val syncState = syncDao.getSyncState()
        val requestedServerVariant = variantId?.let { id ->
            detail.variants.firstOrNull { it.variantId == id && it.origin == "server" && it.isAvailable }
        }
        val useServerForCap = forceServerMaxHeight && maxHeight != null &&
            syncState.serverHost != null && detail.video.inServerCatalog
        val chosenLocalOrDownload = if (requestedServerVariant != null || useServerForCap) {
            null
        } else {
            selectLocalOrDownloadVariant(detail.variants, variantId)
        }

        val batteryFriendly = localSettingsStore.settings.value.batteryFriendlyProfile
        val effectiveMaxHeight = when {
            requestedServerVariant != null -> null
            batteryFriendly && (maxHeight == null || maxHeight > 720) -> 720
            else -> maxHeight
        }

        val mediaUri: Uri? = when {
            chosenLocalOrDownload != null -> {
                currentSourceIsServer = false
                val loc = chosenLocalOrDownload.location!!
                if (loc.startsWith("content://") || loc.startsWith("file://")) {
                    Uri.parse(loc)
                } else {
                    Uri.fromFile(File(loc))
                }
            }
            syncState.serverHost != null && detail.video.inServerCatalog -> {
                currentSourceIsServer = true
                val url = apiClient.buildStreamUrl(
                    host = syncState.serverHost,
                    port = syncState.httpPort,
                    videoId = detail.video.videoId,
                    variantId = requestedServerVariant?.variantId ?: variantId,
                    maxHeight = effectiveMaxHeight
                )
                Uri.parse(url)
            }
            else -> {
                currentSourceIsServer = false
                null
            }
        }

        if (mediaUri == null) {
            _state.update { it.copy(errorCode = "media_offline") }
            return
        }

        val subtitleConfigs = buildSidecarSubtitleConfigs(detail, chosenLocalOrDownload, syncState.serverHost, syncState.httpPort)
        val cachedThumbFile = File(File(context.cacheDir, "thumbnails"), "${detail.video.videoId}.webp")
        val thumbUri = when {
            cachedThumbFile.exists() && cachedThumbFile.length() > 0L -> Uri.fromFile(cachedThumbFile)
            syncState.serverHost != null -> Uri.parse(apiClient.buildThumbnailUrl(syncState.serverHost, syncState.httpPort, detail.video.videoId))
            else -> null
        }
        val metadata = MediaMetadata.Builder()
            .setTitle(detail.video.title)
            .setArtist(detail.channel.name)
            .apply { if (thumbUri != null) setArtworkUri(thumbUri) }
            .build()

        val mediaItem = MediaItem.Builder()
            .setUri(mediaUri)
            .setMediaId(detail.video.videoId)
            .setMediaMetadata(metadata)
            .setSubtitleConfigurations(subtitleConfigs)
            .build()

        // §12.5 CRITICAL: Subtitles ALWAYS start OFF on every playback start
        disableTextTracksInPlayer()
        subtitleProcessor.reset()
        _state.update {
            it.copy(
                subtitlesEnabled = false,
                activeSubtitleId = null,
                activeSubtitleIsBitmap = false,
                displayedSubtitleLines = emptyList()
            )
        }

        exoPlayer.setMediaItem(mediaItem, startPositionMs)
        exoPlayer.playbackParameters = PlaybackParameters(currentPrefs.playbackSpeed)
        exoPlayer.prepare()
        exoPlayer.playWhenReady = true
    }

    private fun selectLocalOrDownloadVariant(
        variants: List<VideoVariantRecord>,
        requestedVariantId: String?
    ): VideoVariantRecord? {
        if (requestedVariantId != null) {
            return variants.firstOrNull {
                it.variantId == requestedVariantId && it.origin != "server" && it.isAvailable && !it.location.isNullOrBlank()
            }
        }
        return variants.firstOrNull { it.origin == "download" && it.isAvailable && !it.location.isNullOrBlank() }
            ?: variants.firstOrNull { it.origin == "local" && it.isAvailable && !it.location.isNullOrBlank() }
    }

    private suspend fun buildSidecarSubtitleConfigs(
        detail: VideoDetail,
        localVariant: VideoVariantRecord?,
        serverHost: String?,
        serverPort: Int
    ): List<MediaItem.SubtitleConfiguration> {
        val allowLocalExternalSrt = localSettingsStore.settings.value.loadLocalExternalSrt
        val sidecars = detail.subtitleTracks.filter { it.source == "sidecar" && it.kind == "text" }
        return sidecars.mapNotNull { track ->
            val isSrt = track.codec.equals("srt", ignoreCase = true) || track.codec.equals("subrip", ignoreCase = true)
            if (localVariant?.origin == "local" && isSrt && !allowLocalExternalSrt) {
                return@mapNotNull null
            }
            val uri: Uri = if (localVariant != null && track.variantId == localVariant.variantId && !track.sidecarName.isNullOrBlank()) {
                val loc = track.sidecarName
                if (loc.startsWith("content://") || loc.startsWith("file://")) Uri.parse(loc) else Uri.fromFile(File(loc))
            } else if (localVariant == null && !serverHost.isNullOrBlank()) {
                // §7.11 ETag / If-None-Match (304) cached VTT subtitle with offline fallback
                val cachedFile = apiClient.fetchSubtitleCachedFile(
                    host = serverHost,
                    port = serverPort,
                    videoId = detail.video.videoId,
                    trackId = track.trackId,
                    format = "vtt"
                )
                if (cachedFile != null) {
                    Uri.fromFile(cachedFile)
                } else {
                    Uri.parse(apiClient.buildSubtitleUrl(serverHost, serverPort, detail.video.videoId, track.trackId, "vtt"))
                }
            } else {
                return@mapNotNull null
            }

            val mimeType = when (track.codec.lowercase(Locale.ROOT)) {
                "srt", "subrip" -> MimeTypes.APPLICATION_SUBRIP
                "ass", "ssa" -> MimeTypes.TEXT_SSA
                else -> MimeTypes.TEXT_VTT
            }

            MediaItem.SubtitleConfiguration.Builder(uri)
                .setId(track.trackId)
                .setMimeType(mimeType)
                .setLanguage(track.language)
                .setLabel(track.label)
                .setSelectionFlags(0)
                .build()
        }
    }

    /**
     * §7.9 Fetches GET /api/v1/library/video/{video_id} and stores description, variants,
     * subtitle_tracks, chapters, sponsorblock_segments, and comments in local SQLite.
     */
    private suspend fun refreshServerDetailAndSave(videoId: String): VideoDetail? {
        val remote = apiClient.fetchVideoDetail(videoId)
        if (remote is ApiResult.Success) {
            val d = remote.data
            catalogDao.saveVideoDetailFromServer(
                video = d.video,
                channel = d.channel,
                variants = d.variants,
                subtitles = d.subtitleTracks,
                chapters = d.chapters,
                comments = d.comments
            )
            return catalogDao.getVideoDetail(videoId)
        }
        return null
    }

    private fun disableTextTracksInPlayer() {
        exoPlayer.trackSelectionParameters = exoPlayer.trackSelectionParameters
            .buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
            .clearOverridesOfType(C.TRACK_TYPE_TEXT)
            .build()
    }

    private fun refreshSubtitleOptionsFromTracks(tracks: Tracks) {
        val dbTracks = _state.value.detail?.subtitleTracks.orEmpty()
        val options = mutableListOf<SubtitleOption>()
        tracks.groups.forEachIndexed { groupIdx, group ->
            if (group.type == C.TRACK_TYPE_TEXT) {
                for (tIdx in 0 until group.length) {
                    val fmt = group.getTrackFormat(tIdx)
                    val matchedDb = dbTracks.firstOrNull { it.trackId == fmt.id }
                    val mime = fmt.sampleMimeType.orEmpty().lowercase(Locale.ROOT)
                    val isBitmap = mime.contains("pgs") || mime.contains("vobsub") || mime.contains("dvb") ||
                        matchedDb?.kind == "bitmap"
                    val label = fmt.label?.takeIf { it.isNotBlank() }
                        ?: matchedDb?.label
                        ?: fmt.language?.uppercase(Locale.ROOT)
                        ?: "Track ${options.size + 1}"
                    options.add(
                        SubtitleOption(
                            id = fmt.id ?: "exo_${groupIdx}_$tIdx",
                            label = label,
                            language = fmt.language ?: matchedDb?.language,
                            source = matchedDb?.source ?: "embedded",
                            kind = if (isBitmap) "bitmap" else "text",
                            groupIndex = groupIdx,
                            trackIndex = tIdx
                        )
                    )
                }
            }
        }
        _state.update { it.copy(subtitleOptions = options) }
    }

    fun toggleSubtitles() {
        val current = _state.value
        if (current.subtitlesEnabled) {
            disableTextTracksInPlayer()
            subtitleProcessor.reset()
            _state.update {
                it.copy(
                    subtitlesEnabled = false,
                    activeSubtitleId = null,
                    activeSubtitleIsBitmap = false,
                    displayedSubtitleLines = emptyList()
                )
            }
            return
        }
        val options = current.subtitleOptions
        if (options.isEmpty()) return

        val prefLang = currentPrefs.preferredSubtitleLanguage?.lowercase(Locale.ROOT)
        val chosen = if (!prefLang.isNullOrBlank()) {
            options.firstOrNull { opt ->
                val lang = opt.language?.lowercase(Locale.ROOT)
                lang == prefLang || (lang != null && lang.startsWith("$prefLang-"))
            } ?: options.first()
        } else {
            options.first()
        }
        selectSubtitleOption(chosen)
    }

    fun selectSubtitleOption(option: SubtitleOption?) {
        subtitleProcessor.reset()
        if (option == null) {
            disableTextTracksInPlayer()
            _state.update {
                it.copy(
                    subtitlesEnabled = false,
                    activeSubtitleId = null,
                    activeSubtitleIsBitmap = false,
                    displayedSubtitleLines = emptyList()
                )
            }
            return
        }
        val gIdx = option.groupIndex ?: return
        val tIdx = option.trackIndex ?: return
        val groups = exoPlayer.currentTracks.groups
        if (gIdx !in groups.indices) return
        val trackGroup = groups[gIdx].mediaTrackGroup

        exoPlayer.trackSelectionParameters = exoPlayer.trackSelectionParameters
            .buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
            .clearOverridesOfType(C.TRACK_TYPE_TEXT)
            .addOverride(TrackSelectionOverride(trackGroup, listOf(tIdx)))
            .build()

        _state.update {
            it.copy(
                subtitlesEnabled = true,
                activeSubtitleId = option.id,
                activeSubtitleIsBitmap = option.kind == "bitmap",
                displayedSubtitleLines = emptyList()
            )
        }
    }

    fun setPlaybackSpeed(speed: Float) {
        val clamped = speed.coerceIn(0.25f, 3.0f)
        exoPlayer.playbackParameters = PlaybackParameters(clamped)
        _state.update { it.copy(playbackSpeed = clamped) }
    }

    fun stepSpeed(delta: Float) {
        val speeds = listOf(0.25f, 0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 1.75f, 2.0f, 2.5f, 3.0f)
        val current = _state.value.playbackSpeed
        val idx = speeds.indices.minByOrNull { kotlin.math.abs(speeds[it] - current) } ?: 3
        val target = (idx + if (delta >= 0f) 1 else -1).coerceIn(0, speeds.lastIndex)
        setPlaybackSpeed(speeds[target])
    }

    fun toggleMute() {
        val currentlyMuted = _state.value.isMuted || exoPlayer.volume <= 0.001f
        if (currentlyMuted) {
            val restore = savedVolumeBeforeMute.coerceIn(0.1f, 1.0f)
            exoPlayer.volume = restore
            _state.update { it.copy(isMuted = false) }
        } else {
            savedVolumeBeforeMute = exoPlayer.volume.coerceIn(0.1f, 1.0f)
            exoPlayer.volume = 0f
            _state.update { it.copy(isMuted = true) }
        }
    }

    fun skipActiveSponsorSegment() {
        val seg = _state.value.activeSponsorSegment ?: return
        val key = "${seg.startMs}_${seg.endMs}"
        skippedSegmentKeys.add(key)
        seekTo(seg.endMs)
        _state.update { it.copy(activeSponsorSegment = null, lastSkippedSponsorCategory = seg.category) }
    }

    fun selectQuality(variantId: String?, maxHeight: Int?) {
        val detail = _state.value.detail ?: return
        val currentPos = exoPlayer.currentPosition.coerceAtLeast(0L)
        _state.update { it.copy(selectedVariantId = variantId, selectedMaxHeight = maxHeight) }
        scope.launch {
            prepareMediaForDetail(
                detail = detail,
                startPositionMs = currentPos,
                variantId = variantId,
                maxHeight = maxHeight,
                forceServerMaxHeight = (variantId == null && maxHeight != null)
            )
        }
    }

    fun togglePlayPause() {
        if (exoPlayer.isPlaying) {
            exoPlayer.pause()
        } else {
            exoPlayer.play()
        }
    }

    fun seekTo(positionMs: Long) {
        val dur = exoPlayer.duration.takeIf { it > 0L } ?: _state.value.durationMs
        val clamped = positionMs.coerceIn(0L, dur.coerceAtLeast(0L))
        exoPlayer.seekTo(clamped)
        _state.update { it.copy(positionMs = clamped) }
    }

    fun seekBy(deltaMs: Long) {
        seekTo(exoPlayer.currentPosition + deltaMs)
    }

    fun playNextInQueue(): Boolean {
        val st = _state.value
        if (st.queue.isEmpty() || st.queueIndex + 1 >= st.queue.size) return false
        val next = st.queue[st.queueIndex + 1]
        advanceQueueToIndex(st.queueIndex + 1, next.video.videoId)
        return true
    }

    fun playPreviousInQueue(): Boolean {
        val st = _state.value
        if (st.queue.isEmpty() || st.queueIndex - 1 < 0) return false
        val prev = st.queue[st.queueIndex - 1]
        advanceQueueToIndex(st.queueIndex - 1, prev.video.videoId)
        return true
    }

    fun jumpToQueueIndex(index: Int) {
        val st = _state.value
        if (index !in st.queue.indices) return
        advanceQueueToIndex(index, st.queue[index].video.videoId)
    }

    private fun advanceQueueToIndex(newIndex: Int, videoId: String) {
        val currentQueue = _state.value.queue
        val wasPlaylist = _state.value.isPlaylistQueue
        val wasSeries = _state.value.isSeriesQueue
        scope.launch {
            persistCurrentWatchProgress(incrementCount = false)
            skippedSegmentKeys.clear()
            subtitleProcessor.reset()
            currentPrefs = syncDao.getUserPreferences()
            val syncState = syncDao.getSyncState()
            val localDetail = catalogDao.getVideoDetail(videoId)
            val hasLocalPlayable = localDetail != null &&
                selectLocalOrDownloadVariant(localDetail.variants, null) != null
            val detail = if (syncState.serverHost != null && (localDetail == null || localDetail.video.inServerCatalog)) {
                if (hasLocalPlayable) {
                    scope.launch {
                        val refreshed = refreshServerDetailAndSave(videoId)
                        if (refreshed != null && _state.value.currentVideoId == videoId) {
                            _state.update { it.copy(detail = refreshed) }
                        }
                    }
                    localDetail
                } else {
                    refreshServerDetailAndSave(videoId) ?: localDetail
                }
            } else {
                localDetail
            } ?: return@launch

            _state.update {
                it.copy(
                    currentVideoId = videoId,
                    detail = detail,
                    queue = currentQueue,
                    queueIndex = newIndex,
                    isPlaylistQueue = wasPlaylist,
                    isSeriesQueue = wasSeries,
                    durationMs = detail.video.durationMs,
                    videoHeight = detail.video.height,
                    subtitlesEnabled = false,
                    activeSubtitleId = null,
                    activeSubtitleIsBitmap = false,
                    displayedSubtitleLines = emptyList(),
                    errorCode = null
                )
            }
            val resetAfter10Days = localSettingsStore.settings.value.resetProgressAfter10Days
            val now = System.currentTimeMillis()
            val resumeMs = detail.watchHistory?.let { wh ->
                val expired = resetAfter10Days && !wh.completed &&
                    (now - wh.lastWatchedAt) > RecommendationEngine.RESET_PROGRESS_INACTIVE_MS
                if (!wh.completed && !expired && wh.positionMs >= ContractConstants.WATCH_RESUME_THRESHOLD_MS) wh.positionMs else 0L
            } ?: 0L
            applyUpscalerSafely(preservePosition = false)
            prepareMediaForDetail(detail, startPositionMs = resumeMs, variantId = null, maxHeight = currentPrefs.preferredMaxHeight)
            syncDao.saveWatchProgress(videoId, resumeMs, detail.video.durationMs, incrementWatchCount = true)
            lastSavedHistoryAtMs = System.currentTimeMillis()
        }
    }

    private fun handlePlaybackEnded() {
        val st = _state.value
        if (st.queue.isEmpty()) return
        val shouldAutoAdvance = if (st.isSeriesQueue) currentPrefs.autoplaySeries else true
        if (shouldAutoAdvance) {
            playNextInQueue()
        }
    }

    private fun startPositionTicker() {
        tickerJob?.cancel()
        tickerJob = scope.launch {
            while (isActive) {
                delay(500L)
                val videoId = _state.value.currentVideoId ?: continue
                val pos = exoPlayer.currentPosition.coerceAtLeast(0L)
                val dur = exoPlayer.duration.takeIf { it > 0L } ?: _state.value.durationMs
                val buf = exoPlayer.bufferedPosition.coerceAtLeast(0L)
                val detail = _state.value.detail
                val activeChapter = detail?.chapters
                    ?.firstOrNull { pos in it.startMs until it.endMs }
                    ?.title
                val activeSponsor = detail?.sponsorBlockSegments
                    ?.firstOrNull { seg ->
                        seg.action == "skip" && pos in seg.startMs until (seg.endMs - 300L)
                    }
                _state.update {
                    it.copy(
                        positionMs = pos,
                        durationMs = dur,
                        bufferedPositionMs = buf,
                        activeChapterTitle = activeChapter,
                        activeSponsorSegment = activeSponsor
                    )
                }

                if (exoPlayer.isPlaying) {
                    val segments = detail?.sponsorBlockSegments.orEmpty()
                    checkSponsorBlockAutoSkip(segments, pos)
                }

                val now = System.currentTimeMillis()
                if (exoPlayer.isPlaying && now - lastSavedHistoryAtMs >= ContractConstants.WATCH_HISTORY_SAVE_INTERVAL_MS) {
                    lastSavedHistoryAtMs = now
                    syncDao.saveWatchProgress(videoId, pos, dur, incrementWatchCount = false)
                }
            }
        }
    }

    private fun checkSponsorBlockAutoSkip(segments: List<SponsorBlockSegment>, positionMs: Long) {
        val autoSkipCategories = currentPrefs.sponsorblockAutoskip
        for (seg in segments) {
            if (seg.action == "skip" && seg.category in autoSkipCategories) {
                if (positionMs in seg.startMs until (seg.endMs - 300L)) {
                    val key = "${seg.startMs}_${seg.endMs}"
                    if (skippedSegmentKeys.add(key)) {
                        exoPlayer.seekTo(seg.endMs)
                        _state.update { it.copy(lastSkippedSponsorCategory = seg.category) }
                    }
                    break
                }
            }
        }
    }

    private fun applyVolumeNormalization(enabled: Boolean) {
        runCatching {
            val sessionId = exoPlayer.audioSessionId
            if (sessionId == C.AUDIO_SESSION_ID_UNSET) return
            if (enabled) {
                if (loudnessEnhancer == null) {
                    loudnessEnhancer = LoudnessEnhancer(sessionId)
                }
                loudnessEnhancer?.setTargetGain(600)
                loudnessEnhancer?.enabled = true
            } else {
                loudnessEnhancer?.enabled = false
            }
        }
    }

    fun refreshDetailState() {
        val vid = _state.value.currentVideoId ?: return
        scope.launch {
            val refreshed = catalogDao.getVideoDetail(vid) ?: return@launch
            _state.update { it.copy(detail = refreshed) }
        }
    }

    fun persistCurrentWatchProgress(incrementCount: Boolean = false, forceEnd: Boolean = false) {
        val videoId = _state.value.currentVideoId ?: return
        val dur = exoPlayer.duration.takeIf { it > 0L } ?: _state.value.durationMs
        val pos = if (forceEnd && dur > 0L) dur else exoPlayer.currentPosition.coerceAtLeast(0L)
        lastSavedHistoryAtMs = System.currentTimeMillis()
        scope.launch {
            syncDao.saveWatchProgress(videoId, pos, dur, incrementWatchCount = incrementCount)
        }
    }

    fun stopAndClose() {
        persistCurrentWatchProgress(incrementCount = false)
        subtitleProcessor.reset()
        exoPlayer.stop()
        exoPlayer.clearMediaItems()
        _state.update { PlayerUiState() }
    }

    fun release() {
        tickerJob?.cancel()
        persistCurrentWatchProgress(incrementCount = false)
        runCatching { loudnessEnhancer?.release() }
        loudnessEnhancer = null
        exoPlayer.release()
    }
}
