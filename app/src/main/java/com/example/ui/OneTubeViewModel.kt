package com.example.ui

import android.net.Uri
import android.os.Build
import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.runtime.Immutable
import androidx.core.os.LocaleListCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.AppContainer
import com.example.core.ContractConstants
import com.example.data.db.HistoryEntryWithVideo
import com.example.data.db.SeriesSummary
import com.example.data.model.ChannelRecord
import com.example.data.model.LocalRootRecord
import com.example.data.model.PlaylistRecord
import com.example.data.model.SyncStateRecord
import com.example.data.model.UserPreferences
import com.example.data.model.VideoVariantRecord
import com.example.data.model.VideoWithChannel
import com.example.data.preferences.LocalAppSettings
import com.example.data.preferences.UpscalerStrength
import com.example.domain.CategoryClassifier
import com.example.domain.HomeCategory
import com.example.domain.RecommendationEngine
import com.example.domain.RecommendationInput
import com.example.download.DownloadProgress
import com.example.download.OneTokCacheState
import com.example.network.ApiResult
import com.example.network.DiscoveredServer
import com.example.player.OneTubePlayerController
import com.example.sync.ServerConnectionStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar

@Immutable
data class PairingUiState(
    val isDiscovering: Boolean = false,
    val discoveredServers: List<DiscoveredServer> = emptyList(),
    val manualHost: String = "",
    val deviceName: String = "${Build.MANUFACTURER} ${Build.MODEL}".trim().ifEmpty { "Android" },
    val isConnecting: Boolean = false,
    val activeRequestId: String? = null,
    val shortCode: String? = null,
    val targetHost: String? = null,
    val targetServerName: String? = null,
    val errorKey: String? = null,
    val errorArg: String? = null,
    val pairedSuccessName: String? = null
)

@Immutable
data class GroupedHistory(
    val today: List<HistoryEntryWithVideo> = emptyList(),
    val yesterday: List<HistoryEntryWithVideo> = emptyList(),
    val earlier: List<HistoryEntryWithVideo> = emptyList()
) {
    val isEmpty: Boolean get() = today.isEmpty() && yesterday.isEmpty() && earlier.isEmpty()
}

@Immutable
data class MainUiState(
    val homeVideos: List<VideoWithChannel> = emptyList(),
    val continueWatching: List<VideoWithChannel> = emptyList(),
    val searchQuery: String = "",
    val searchChannels: List<ChannelRecord> = emptyList(),
    val searchPlaylists: List<PlaylistRecord> = emptyList(),
    val selectedCategory: HomeCategory = HomeCategory.ALL,
    val oneTokFeed: List<VideoWithChannel> = emptyList(),
    val subscribedChannelIds: Set<String> = emptySet(),
    val groupedHistory: GroupedHistory = GroupedHistory(),
    val playlists: List<PlaylistRecord> = emptyList(),
    val likedVideos: List<VideoWithChannel> = emptyList(),
    val savedFolderSeries: List<SeriesSummary> = emptyList(),
    val downloadedVideos: List<VideoWithChannel> = emptyList(),
    val usedDownloadBytes: Long = 0L,
    val freeStorageBytes: Long = 0L,
    val localRoots: List<LocalRootRecord> = emptyList(),
    val preferences: UserPreferences = UserPreferences(),
    val syncState: SyncStateRecord? = null,
    val selectedChannel: ChannelRecord? = null,
    val selectedChannelVideos: List<VideoWithChannel> = emptyList(),
    val selectedChannelSubscribed: Boolean = false,
    val selectedPlaylistId: String? = null,
    val selectedPlaylistVideos: List<VideoWithChannel> = emptyList()
)

class OneTubeViewModel(
    val container: AppContainer
) : ViewModel() {

    private val _uiState = MutableStateFlow(MainUiState())
    val uiState: StateFlow<MainUiState> = _uiState.asStateFlow()

    private val _pairingState = MutableStateFlow(PairingUiState())
    val pairingState: StateFlow<PairingUiState> = _pairingState.asStateFlow()

    private val _isRefreshing = MutableStateFlow(false)
    val isRefreshing: StateFlow<Boolean> = _isRefreshing.asStateFlow()

    val connectionStatus: StateFlow<ServerConnectionStatus> = container.syncEngine.connectionStatus
    val isSyncing: StateFlow<Boolean> = container.syncEngine.isSyncing
    val isScanning: StateFlow<Boolean> = container.localScanner.isScanning
    val downloads: StateFlow<Map<String, DownloadProgress>> = container.downloadManager.downloads
    val oneTokCacheState: StateFlow<OneTokCacheState> = container.oneTokCacheManager.state
    val localSettings: StateFlow<LocalAppSettings> = container.localSettings.settings
    val playerController: OneTubePlayerController get() = container.playerController

    private var pairingPollJob: Job? = null

    init {
        viewModelScope.launch {
            container.database.dataVersion.collect {
                reloadAll()
            }
        }
        viewModelScope.launch {
            container.localSettings.settings.collect {
                reloadAll()
            }
        }
    }

    fun reloadAll() {
        viewModelScope.launch {
            val query = _uiState.value.searchQuery
            val category = _uiState.value.selectedCategory
            val prefs = container.syncDao.getUserPreferences()
            val localCfg = container.localSettings.settings.value
            val nowMs = System.currentTimeMillis()

            val subChannels = container.catalogDao.getSubscribedChannels()
            val subIds = subChannels.map { it.channelId }.toSet()
            val watchHistoryRecords = container.syncDao.getAllWatchHistory()
            val reactionRecords = container.syncDao.getAllVideoReactions()
            val watchLaterIds = container.syncDao.getWatchLaterVideoIds()
            val folderPaths = container.catalogDao.getFolderPathsByVideoId()

            val searchChannels: List<ChannelRecord>
            val searchPlaylists: List<PlaylistRecord>
            val finalHomeVideos: List<VideoWithChannel>
            val continueWatching: List<VideoWithChannel>

            if (query.isNotBlank()) {
                searchChannels = container.catalogDao.searchChannels(query)
                searchPlaylists = container.catalogDao.searchPlaylists(query)
                finalHomeVideos = container.catalogDao.searchVideos(query)
                continueWatching = emptyList()
            } else {
                searchChannels = emptyList()
                searchPlaylists = emptyList()
                val allHomeCandidates = container.catalogDao.getHomeFeed()
                val rec = RecommendationEngine.recommend(
                    RecommendationInput(
                        videos = allHomeCandidates,
                        watchHistory = watchHistoryRecords,
                        reactions = reactionRecords,
                        subscribedChannelIds = subIds,
                        watchLaterVideoIds = watchLaterIds,
                        folderPathsByVideoId = folderPaths,
                        customCategoryKeywords = prefs.customCategoryKeywords,
                        resetProgressAfter10Days = localCfg.resetProgressAfter10Days,
                        nowMs = nowMs
                    )
                )
                if (rec.expiredProgressVideoIds.isNotEmpty() && localCfg.resetProgressAfter10Days) {
                    container.syncDao.resetExpiredWatchProgress(rec.expiredProgressVideoIds)
                }

                continueWatching = if (category == HomeCategory.ALL) rec.continueWatching else emptyList()
                finalHomeVideos = when (category) {
                    HomeCategory.ALL -> rec.feed
                    HomeCategory.SUBSCRIBED -> rec.feed.filter { it.video.channelId in subIds }
                    HomeCategory.OFFLINE_ONLY -> rec.feed.filter { it.hasDownloadVariant || it.hasLocalVariant }
                    HomeCategory.GAMING, HomeCategory.HISTORY, HomeCategory.NEWS, HomeCategory.OTHER -> {
                        rec.feed.filter { item ->
                            CategoryClassifier.classify(
                                item = item,
                                folderPath = folderPaths[item.video.videoId],
                                customCategoryKeywords = prefs.customCategoryKeywords
                            ) == category
                        }
                    }
                }
            }

            val codecsByVideoId = container.catalogDao.getPrimaryCodecsByVideoId()
            fun List<VideoWithChannel>.withCodecs(): List<VideoWithChannel> = map { item ->
                val codec = codecsByVideoId[item.video.videoId]
                if (codec != null) item.copy(primaryCodec = codec) else item
            }

            val oneTok = container.catalogDao.getOneTokFeed(container.oneTokSessionSeed).withCodecs()
            val historyEntries = container.catalogDao.getWatchHistoryWithTimestamps().map { entry ->
                val codec = codecsByVideoId[entry.item.video.videoId]
                if (codec != null) entry.copy(item = entry.item.copy(primaryCodec = codec)) else entry
            }
            val groupedHistory = groupHistoryByDay(historyEntries, nowMs)
            val playlists = container.syncDao.getActivePlaylists()
            val liked = container.catalogDao.getLikedVideos().withCodecs()
            val folderSeries = container.catalogDao.getSavedFolderSeries()
            val downloaded = container.catalogDao.getDownloadedVideos().withCodecs()
            val (usedDlBytes, freeBytes) = withContext(Dispatchers.IO) {
                container.downloadManager.getUsedDownloadBytes() to container.downloadManager.getAvailableFreeBytes()
            }
            val localRoots = container.catalogDao.getLocalRoots()
            val syncState = container.syncDao.getSyncState()

            val currentChannelId = _uiState.value.selectedChannel?.channelId
            val channelDetail = currentChannelId?.let { container.catalogDao.getChannel(it) }
            val channelVideos = currentChannelId?.let { container.catalogDao.getChannelVideos(it) }.orEmpty().withCodecs()
            val channelSubscribed = currentChannelId != null && currentChannelId in subIds

            val currentPlaylistId = _uiState.value.selectedPlaylistId
            val playlistVideos = when (currentPlaylistId) {
                null -> emptyList()
                LIKED_VIRTUAL_PLAYLIST_ID -> liked
                else -> container.catalogDao.getPlaylistVideos(currentPlaylistId).withCodecs()
            }

            _uiState.update {
                it.copy(
                    homeVideos = finalHomeVideos.withCodecs(),
                    continueWatching = continueWatching.withCodecs(),
                    searchChannels = searchChannels,
                    searchPlaylists = searchPlaylists,
                    oneTokFeed = oneTok,
                    subscribedChannelIds = subIds,
                    groupedHistory = groupedHistory,
                    playlists = playlists,
                    likedVideos = liked,
                    savedFolderSeries = folderSeries,
                    downloadedVideos = downloaded,
                    usedDownloadBytes = usedDlBytes,
                    freeStorageBytes = freeBytes,
                    localRoots = localRoots,
                    preferences = prefs,
                    syncState = syncState,
                    selectedChannel = channelDetail,
                    selectedChannelVideos = channelVideos,
                    selectedChannelSubscribed = channelSubscribed,
                    selectedPlaylistVideos = playlistVideos
                )
            }
        }
    }

    private fun groupHistoryByDay(entries: List<HistoryEntryWithVideo>, nowMs: Long): GroupedHistory {
        val cal = Calendar.getInstance().apply {
            timeInMillis = nowMs
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val startOfToday = cal.timeInMillis
        val startOfYesterday = startOfToday - 86_400_000L

        val today = mutableListOf<HistoryEntryWithVideo>()
        val yesterday = mutableListOf<HistoryEntryWithVideo>()
        val earlier = mutableListOf<HistoryEntryWithVideo>()

        for (e in entries) {
            when {
                e.lastWatchedAt >= startOfToday -> today.add(e)
                e.lastWatchedAt >= startOfYesterday -> yesterday.add(e)
                else -> earlier.add(e)
            }
        }
        return GroupedHistory(today = today, yesterday = yesterday, earlier = earlier)
    }

    fun updateSearchQuery(query: String) {
        _uiState.update { it.copy(searchQuery = query) }
        reloadAll()
    }

    fun selectCategory(category: HomeCategory) {
        _uiState.update { it.copy(selectedCategory = category) }
        reloadAll()
    }

    fun loadChannel(channelId: String) {
        viewModelScope.launch {
            val ch = container.catalogDao.getChannel(channelId)
            val vids = container.catalogDao.getChannelVideos(channelId)
            val subChannels = container.catalogDao.getSubscribedChannels()
            _uiState.update {
                it.copy(
                    selectedChannel = ch,
                    selectedChannelVideos = vids,
                    selectedChannelSubscribed = subChannels.any { s -> s.channelId == channelId }
                )
            }
        }
    }

    fun loadPlaylist(playlistId: String) {
        viewModelScope.launch {
            val vids = if (playlistId == LIKED_VIRTUAL_PLAYLIST_ID) {
                container.catalogDao.getLikedVideos()
            } else {
                container.catalogDao.getPlaylistVideos(playlistId)
            }
            _uiState.update {
                it.copy(
                    selectedPlaylistId = playlistId,
                    selectedPlaylistVideos = vids
                )
            }
        }
    }

    fun triggerSyncNow() {
        viewModelScope.launch { container.syncEngine.syncAll() }
    }

    fun triggerLocalScan(confirmRootIds: Set<String> = emptySet()) {
        viewModelScope.launch { container.localScanner.scanAllRoots(confirmRootIds) }
    }

    fun refreshHomeAndLocal() {
        if (_isRefreshing.value) return
        viewModelScope.launch {
            _isRefreshing.value = true
            try {
                container.syncEngine.syncAll()
                container.localScanner.scanAllRoots()
                reloadAll()
            } finally {
                _isRefreshing.value = false
            }
        }
    }

    fun addLocalRoot(uri: Uri, kind: String) {
        viewModelScope.launch { container.localScanner.addLocalRoot(uri, kind) }
    }

    fun regrantLocalRoot(existingRoot: LocalRootRecord, newTreeUri: Uri) {
        viewModelScope.launch { container.localScanner.regrantLocalRoot(existingRoot, newTreeUri) }
    }

    fun removeLocalRoot(rootId: String) {
        viewModelScope.launch { container.catalogDao.removeLocalRoot(rootId) }
    }

    fun toggleSubscription(channelId: String, currentlySubscribed: Boolean) {
        viewModelScope.launch {
            container.syncDao.setChannelSubscription(channelId, !currentlySubscribed)
            playerController.refreshDetailState()
        }
    }

    fun setReaction(videoId: String, reaction: Int?, notInterested: Boolean) {
        viewModelScope.launch {
            container.syncDao.setVideoReaction(videoId, reaction, notInterested)
            playerController.refreshDetailState()
        }
    }

    fun removeHistoryItem(videoId: String) {
        viewModelScope.launch { container.syncDao.deleteWatchHistoryItem(videoId) }
    }

    fun clearAllWatchHistory(onDone: () -> Unit = {}) {
        viewModelScope.launch {
            container.syncDao.clearAllWatchHistory()
            onDone()
        }
    }

    fun createPlaylist(title: String, description: String) {
        viewModelScope.launch { container.syncDao.createPlaylist(title, description) }
    }

    fun renamePlaylist(playlistId: String, newTitle: String, newDescription: String) {
        viewModelScope.launch { container.syncDao.renamePlaylist(playlistId, newTitle, newDescription) }
    }

    fun deletePlaylist(playlistId: String) {
        viewModelScope.launch { container.syncDao.deletePlaylist(playlistId) }
    }

    fun addToPlaylist(playlistId: String, videoId: String) {
        viewModelScope.launch { container.syncDao.addVideoToPlaylist(playlistId, videoId) }
    }

    fun addToWatchLater(videoId: String) {
        addToPlaylist(ContractConstants.WATCH_LATER_PLAYLIST_ID, videoId)
    }

    fun removeFromPlaylist(playlistId: String, videoId: String) {
        viewModelScope.launch { container.syncDao.removeVideoFromPlaylist(playlistId, videoId) }
    }

    fun movePlaylistItem(playlistId: String, videoId: String, moveUp: Boolean) {
        viewModelScope.launch { container.syncDao.movePlaylistItem(playlistId, videoId, moveUp) }
    }

    fun saveSeriesAsPlaylist(seriesTitle: String, episodes: List<VideoWithChannel>, onSaved: (Int) -> Unit) {
        viewModelScope.launch {
            val playlistId = container.syncDao.createPlaylist(seriesTitle, "")
            episodes.forEach { ep ->
                container.syncDao.addVideoToPlaylist(playlistId, ep.video.videoId)
            }
            onSaved(episodes.size)
        }
    }

    fun startDownload(videoId: String, variant: VideoVariantRecord, title: String = "") {
        container.downloadManager.startDownload(videoId, variant, title = title)
        viewModelScope.launch {
            val cfg = container.localSettings.settings.value
            container.downloadManager.enforceStorageLimitLru(cfg.downloadStorageLimitGb, cfg.pinnedDownloadIds)
        }
    }

    fun downloadVideoById(videoId: String, onResult: (Boolean) -> Unit = {}) {
        viewModelScope.launch {
            val preferred = container.localSettings.settings.value.downloadPreferredHeight
            val started = container.downloadManager.downloadVideoById(videoId, preferredMaxHeight = preferred)
            if (started) {
                val cfg = container.localSettings.settings.value
                container.downloadManager.enforceStorageLimitLru(cfg.downloadStorageLimitGb, cfg.pinnedDownloadIds)
            }
            onResult(started)
        }
    }

    fun pauseDownload(videoId: String) {
        container.downloadManager.pauseDownload(videoId)
    }

    fun resumeDownload(videoId: String) {
        container.downloadManager.resumeDownload(videoId)
    }

    fun cancelDownload(videoId: String) {
        container.downloadManager.cancelDownload(videoId)
    }

    fun downloadPlaylistOffline(videos: List<VideoWithChannel>, onStarted: (Int) -> Unit) {
        viewModelScope.launch {
            val preferred = container.localSettings.settings.value.downloadPreferredHeight
            val started = container.downloadManager.downloadPlaylistVideos(
                videoIds = videos.map { it.video.videoId },
                preferredMaxHeight = preferred
            )
            onStarted(started)
        }
    }

    fun deleteDownload(videoId: String) {
        viewModelScope.launch {
            container.downloadManager.deleteDownload(videoId)
            reloadAll()
        }
    }

    fun togglePinDownload(videoId: String) {
        container.localSettings.togglePinnedDownload(videoId)
    }

    fun cleanupWatchedDownloads(onResult: (Int, Long) -> Unit) {
        viewModelScope.launch {
            val pinned = container.localSettings.settings.value.pinnedDownloadIds
            val res = container.downloadManager.cleanupWatchedDownloads(pinned)
            reloadAll()
            onResult(res.first, res.second)
        }
    }

    // --- OneTok Dedicated Cache ---

    fun cacheOneTokClips(count: Int) {
        container.oneTokCacheManager.cacheClips(_uiState.value.oneTokFeed, count)
    }

    fun clearOneTokCache(onDone: () -> Unit = {}) {
        viewModelScope.launch(Dispatchers.IO) {
            container.oneTokCacheManager.clearCache()
            withContext(Dispatchers.Main) { onDone() }
        }
    }

    // --- Local Hardware/App Settings ---

    fun setAppLanguage(langTag: String) {
        container.localSettings.setAppLanguage(langTag)
        val locales = when (langTag) {
            "nl" -> LocaleListCompat.forLanguageTags("nl")
            "en" -> LocaleListCompat.forLanguageTags("en")
            else -> LocaleListCompat.getEmptyLocaleList()
        }
        AppCompatDelegate.setApplicationLocales(locales)
    }

    fun setDownloadStorageLimitGb(gb: Int) {
        container.localSettings.setDownloadStorageLimitGb(gb)
        viewModelScope.launch {
            val pinned = container.localSettings.settings.value.pinnedDownloadIds
            container.downloadManager.enforceStorageLimitLru(gb, pinned)
            reloadAll()
        }
    }

    fun setDownloadPreferredHeight(height: Int) {
        container.localSettings.setDownloadPreferredHeight(height)
    }

    fun setResetProgressAfter10Days(enabled: Boolean) {
        container.localSettings.setResetProgressAfter10Days(enabled)
    }

    fun setBackgroundPlaybackEnabled(enabled: Boolean) {
        container.localSettings.setBackgroundPlaybackEnabled(enabled)
    }

    fun setLoadLocalExternalSrt(enabled: Boolean) {
        container.localSettings.setLoadLocalExternalSrt(enabled)
    }

    fun setOneTokAutoNext(enabled: Boolean) {
        container.localSettings.setOneTokAutoNext(enabled)
    }

    fun setBatteryFriendlyProfile(enabled: Boolean) {
        container.localSettings.setBatteryFriendlyProfile(enabled)
    }

    fun setGpuUpscalerEnabled(enabled: Boolean) {
        val cfg = container.localSettings.settings.value
        playerController.updateUpscalerLive(enabled, cfg.gpuUpscalerStrength, cfg.gpuUpscalerLowResOnly)
    }

    fun setGpuUpscalerStrength(strength: UpscalerStrength) {
        val cfg = container.localSettings.settings.value
        playerController.updateUpscalerLive(cfg.gpuUpscalerEnabled, strength, cfg.gpuUpscalerLowResOnly)
    }

    fun setGpuUpscalerLowResOnly(lowResOnly: Boolean) {
        val cfg = container.localSettings.settings.value
        playerController.updateUpscalerLive(cfg.gpuUpscalerEnabled, cfg.gpuUpscalerStrength, lowResOnly)
    }

    // --- Synchronized Preferences (§14.4) ---

    fun setTheme(theme: String) {
        viewModelScope.launch {
            container.syncDao.setUserPreference(ContractConstants.PREF_THEME, JSONObject.quote(theme))
        }
    }

    fun setAccentColor(hex: String) {
        if (!ContractConstants.HEX_COLOR_REGEX.matches(hex)) return
        viewModelScope.launch {
            container.syncDao.setUserPreference(ContractConstants.PREF_ACCENT_COLOR, JSONObject.quote(hex))
        }
    }

    fun setAutoplaySeries(enabled: Boolean) {
        viewModelScope.launch {
            container.syncDao.setUserPreference(ContractConstants.PREF_AUTOPLAY_SERIES, enabled.toString())
        }
    }

    fun setVolumeNormalization(enabled: Boolean) {
        viewModelScope.launch {
            container.syncDao.setUserPreference(ContractConstants.PREF_VOLUME_NORMALIZATION, enabled.toString())
        }
    }

    fun setPreferredMaxHeight(height: Int?) {
        viewModelScope.launch {
            val json = height?.toString() ?: "null"
            container.syncDao.setUserPreference(ContractConstants.PREF_MAX_HEIGHT, json)
        }
    }

    fun setPlaybackSpeed(speed: Float) {
        val clamped = speed.coerceIn(0.25f, 3.0f)
        viewModelScope.launch {
            container.syncDao.setUserPreference(ContractConstants.PREF_PLAYBACK_SPEED, clamped.toString())
        }
    }

    fun setPreferredSubtitleLanguage(lang: String?) {
        viewModelScope.launch {
            val trimmed = lang?.trim()?.takeIf { it.isNotEmpty() }
            val json = if (trimmed == null) "null" else JSONObject.quote(trimmed)
            container.syncDao.setUserPreference(ContractConstants.PREF_SUBTITLE_LANGUAGE, json)
        }
    }

    fun setSubtitleDisplayMode(mode: String) {
        viewModelScope.launch {
            container.syncDao.setUserPreference(ContractConstants.PREF_SUBTITLE_DISPLAY_MODE, JSONObject.quote(mode))
        }
    }

    fun toggleSponsorBlockCategory(category: String) {
        viewModelScope.launch {
            val current = _uiState.value.preferences.sponsorblockAutoskip.toMutableSet()
            if (!current.add(category)) current.remove(category)
            val arr = JSONArray().apply { current.sorted().forEach { put(it) } }
            container.syncDao.setUserPreference(ContractConstants.PREF_SPONSORBLOCK_AUTOSKIP, arr.toString())
        }
    }

    fun addCategoryKeyword(category: HomeCategory, keyword: String) {
        val clean = keyword.trim()
        if (clean.isEmpty()) return
        viewModelScope.launch {
            val updated = _uiState.value.preferences.customCategoryKeywords.toMutableMap()
            val key = category.prefKey
            val current = updated[key].orEmpty().toMutableList()
            if (current.none { it.equals(clean, ignoreCase = true) }) {
                current.add(clean)
                updated[key] = current
                saveCustomCategoriesMap(updated)
            }
        }
    }

    fun removeCategoryKeyword(category: HomeCategory, keyword: String) {
        viewModelScope.launch {
            val updated = _uiState.value.preferences.customCategoryKeywords.toMutableMap()
            val key = category.prefKey
            val filtered = updated[key].orEmpty().filterNot { it.equals(keyword, ignoreCase = true) }
            if (filtered.isEmpty()) updated.remove(key) else updated[key] = filtered
            saveCustomCategoriesMap(updated)
        }
    }

    private suspend fun saveCustomCategoriesMap(map: Map<String, List<String>>) {
        val obj = JSONObject()
        for ((k, v) in map) {
            obj.put(k, JSONArray().apply { v.forEach { put(it) } })
        }
        container.syncDao.setUserPreference(ContractConstants.PREF_CUSTOM_CATEGORY_KEYWORDS, obj.toString())
    }

    // --- Data Management (VACUUM INTO backup, integrity restore, Open JSON, Reset, Thumbnails) ---

    fun exportSqliteBackup(uri: Uri, onResult: (Boolean) -> Unit) {
        viewModelScope.launch {
            val ok = container.backupRestoreManager.exportSqliteBackupToUri(container.appContext, uri)
            onResult(ok)
        }
    }

    fun restoreSqliteBackup(uri: Uri, onResult: (Boolean) -> Unit) {
        viewModelScope.launch {
            val ok = container.backupRestoreManager.restoreSqliteFromUri(container.appContext, uri)
            if (ok) reloadAll()
            onResult(ok)
        }
    }

    fun exportOpenJson(uri: Uri, onResult: (Boolean) -> Unit) {
        viewModelScope.launch {
            val ok = container.backupRestoreManager.exportOpenJsonToUri(container.appContext, uri)
            onResult(ok)
        }
    }

    fun importOpenJson(uri: Uri, onResult: (Int) -> Unit) {
        viewModelScope.launch {
            val count = container.backupRestoreManager.importOpenJsonFromUri(container.appContext, uri)
            if (count >= 0) reloadAll()
            onResult(count)
        }
    }

    fun resetRecommendationAlgorithm(onDone: () -> Unit) {
        viewModelScope.launch {
            container.syncDao.resetRecommendationAlgorithm()
            reloadAll()
            onDone()
        }
    }

    @OptIn(coil.annotation.ExperimentalCoilApi::class)
    fun clearThumbnailCache(onDone: () -> Unit) {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                container.imageLoader.memoryCache?.clear()
                container.imageLoader.diskCache?.clear()
                container.downloadManager.thumbnailCacheDir().listFiles()?.forEach { it.delete() }
            }
            withContext(Dispatchers.Main) { onDone() }
        }
    }

    // --- Discovery & 1-Click Pairing (§4 & §5.4) ---

    fun updateManualHost(host: String) {
        _pairingState.update { it.copy(manualHost = host, errorKey = null) }
    }

    fun updateDeviceName(name: String) {
        _pairingState.update { it.copy(deviceName = name) }
    }

    fun startLanDiscovery() {
        viewModelScope.launch {
            _pairingState.update { it.copy(isDiscovering = true, errorKey = null, pairedSuccessName = null) }
            val deviceId = container.syncDao.getSyncState().deviceId
            val servers = container.discoveryClient.discoverServers(deviceId)
            _pairingState.update { it.copy(isDiscovering = false, discoveredServers = servers) }
        }
    }

    fun connectToDiscoveredServer(server: DiscoveredServer) {
        viewModelScope.launch {
            _pairingState.update { it.copy(isConnecting = true, errorKey = null, pairedSuccessName = null) }
            val verified = container.apiClient.verifyDiscoveredServer(server)
            if (verified == null) {
                _pairingState.update {
                    it.copy(
                        isConnecting = false,
                        errorKey = "unreachable",
                        errorArg = server.candidateHosts.firstOrNull() ?: server.name
                    )
                }
                return@launch
            }
            initiatePairingFlow(verified.first, server.httpPort, verified.second.name, verified.second.serverId)
        }
    }

    fun connectToManualHost() {
        val host = _pairingState.value.manualHost.trim()
        if (host.isEmpty()) return
        viewModelScope.launch {
            _pairingState.update { it.copy(isConnecting = true, errorKey = null, pairedSuccessName = null) }
            when (val health = container.apiClient.checkHealth(host, ContractConstants.HTTP_PORT, includeAuthHeaders = false)) {
                is ApiResult.Success -> {
                    initiatePairingFlow(host, ContractConstants.HTTP_PORT, health.data.name, health.data.serverId)
                }
                else -> {
                    _pairingState.update {
                        it.copy(isConnecting = false, errorKey = "unreachable", errorArg = host)
                    }
                }
            }
        }
    }

    private suspend fun initiatePairingFlow(host: String, port: Int, serverName: String, serverId: String) {
        val deviceName = _pairingState.value.deviceName
        when (val req = container.apiClient.requestPairing(host, port, deviceName)) {
            is ApiResult.Success -> {
                val r = req.data
                _pairingState.update {
                    it.copy(
                        isConnecting = false,
                        activeRequestId = r.requestId,
                        shortCode = r.shortCode,
                        targetHost = host,
                        targetServerName = serverName,
                        errorKey = null
                    )
                }
                startPairingPoll(host, port, serverId, serverName, r.requestId, r.pollIntervalMs, r.expiresAtMs)
            }
            is ApiResult.HttpError -> {
                _pairingState.update { it.copy(isConnecting = false, errorKey = req.errorCode, errorArg = host) }
            }
            is ApiResult.NetworkError -> {
                _pairingState.update { it.copy(isConnecting = false, errorKey = "unreachable", errorArg = host) }
            }
        }
    }

    private fun startPairingPoll(
        host: String,
        port: Int,
        expectedServerId: String,
        serverName: String,
        requestId: String,
        pollIntervalMs: Long,
        expiresAtMs: Long
    ) {
        pairingPollJob?.cancel()
        pairingPollJob = viewModelScope.launch {
            val startAt = System.currentTimeMillis()
            while (isActive) {
                delay(pollIntervalMs.coerceAtLeast(1000L))
                if (System.currentTimeMillis() - startAt >= ContractConstants.PAIR_TIMEOUT_MS ||
                    System.currentTimeMillis() > expiresAtMs + 5_000L
                ) {
                    _pairingState.update { it.copy(activeRequestId = null, shortCode = null, errorKey = "expired") }
                    return@launch
                }
                when (val statusRes = container.apiClient.pollPairingStatus(host, port, requestId)) {
                    is ApiResult.Success -> {
                        val s = statusRes.data
                        when (s.status) {
                            "approved" -> {
                                val token = s.pairToken
                                val sid = s.serverId ?: expectedServerId
                                if (!token.isNullOrBlank()) {
                                    container.tokenStore.saveToken(token)
                                    container.syncDao.savePairedServer(sid, serverName, host, port)
                                    _pairingState.update {
                                        it.copy(
                                            activeRequestId = null,
                                            shortCode = null,
                                            pairedSuccessName = serverName,
                                            errorKey = null
                                        )
                                    }
                                    container.syncEngine.syncAll()
                                } else {
                                    _pairingState.update {
                                        it.copy(activeRequestId = null, shortCode = null, errorKey = "expired")
                                    }
                                }
                                return@launch
                            }
                            "rejected" -> {
                                _pairingState.update { it.copy(activeRequestId = null, shortCode = null, errorKey = "rejected") }
                                return@launch
                            }
                            "expired", "consumed" -> {
                                _pairingState.update { it.copy(activeRequestId = null, shortCode = null, errorKey = "expired") }
                                return@launch
                            }
                        }
                    }
                    is ApiResult.HttpError -> {
                        if (statusRes.httpCode == 404) {
                            _pairingState.update { it.copy(activeRequestId = null, shortCode = null, errorKey = "expired") }
                            return@launch
                        }
                    }
                    is ApiResult.NetworkError -> Unit
                }
            }
        }
    }

    fun cancelPairing() {
        pairingPollJob?.cancel()
        _pairingState.update { it.copy(activeRequestId = null, shortCode = null, isConnecting = false) }
    }

    fun unpairServer() {
        viewModelScope.launch {
            runCatching { container.apiClient.unpairSelf() }
            container.tokenStore.clearToken()
            container.syncDao.clearPairedServer()
            container.syncEngine.syncAll()
        }
    }

    fun buildThumbnailUrl(videoId: String): String? {
        val localCached = container.downloadManager.getCachedThumbnailFile(videoId)
        if (localCached != null) {
            return Uri.fromFile(localCached).toString()
        }
        val st = _uiState.value.syncState ?: return null
        val host = st.serverHost ?: return null
        return container.apiClient.buildThumbnailUrl(host, st.httpPort, videoId)
    }

    fun buildAvatarUrl(channelId: String): String? {
        val st = _uiState.value.syncState ?: return null
        val host = st.serverHost ?: return null
        return container.apiClient.buildAvatarUrl(host, st.httpPort, channelId)
    }

    override fun onCleared() {
        pairingPollJob?.cancel()
        super.onCleared()
    }

    companion object {
        const val LIKED_VIRTUAL_PLAYLIST_ID = "__liked_videos__"

        fun factory(container: AppContainer): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    return OneTubeViewModel(container) as T
                }
            }
    }
}
