package com.example.download

import android.content.Context
import com.example.data.db.SyncDao
import com.example.data.model.VideoWithChannel
import com.example.network.OneTubeApiClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream

data class OneTokCacheState(
    val cachedCount: Int = 0,
    val totalBytes: Long = 0L,
    val isCaching: Boolean = false,
    val completedCount: Int = 0,
    val targetCount: Int = 0
)

/**
 * Dedicated offline OneTok clip cache kept strictly separate from the regular Downloads storage cap.
 * Uses authenticated mediaHttpClient (header-only auth, never query-param tokens) and atomic .part renames.
 */
class OneTokCacheManager(
    private val context: Context,
    private val apiClient: OneTubeApiClient,
    private val syncDao: SyncDao,
    private val appScope: CoroutineScope
) {
    private val _state = MutableStateFlow(OneTokCacheState())
    val state: StateFlow<OneTokCacheState> = _state.asStateFlow()

    private var activeJob: Job? = null

    init {
        refreshStats()
    }

    private fun cacheDir(): File {
        val dir = context.getExternalFilesDir("onetok_cache") ?: File(context.filesDir, "onetok_cache")
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    fun getCachedFile(videoId: String): File? {
        val dir = cacheDir()
        val safeName = sanitizeId(videoId)
        val match = dir.listFiles()?.firstOrNull { file ->
            file.isFile && !file.name.endsWith(".part") && file.nameWithoutExtension == safeName && file.length() > 0L
        }
        return match
    }

    fun refreshStats() {
        val files = cacheDir().listFiles()?.filter { it.isFile && !it.name.endsWith(".part") }.orEmpty()
        val bytes = files.sumOf { it.length() }
        _state.update { it.copy(cachedCount = files.size, totalBytes = bytes) }
    }

    fun cacheClips(clips: List<VideoWithChannel>, count: Int) {
        if (activeJob?.isActive == true) return
        activeJob = appScope.launch(Dispatchers.IO) {
            val syncState = syncDao.getSyncState()
            val host = syncState.serverHost ?: return@launch
            val toCache = clips
                .filter { it.video.isOneTok && it.video.inServerCatalog && getCachedFile(it.video.videoId) == null }
                .take(count)

            if (toCache.isEmpty()) {
                refreshStats()
                return@launch
            }

            _state.update {
                it.copy(isCaching = true, completedCount = 0, targetCount = toCache.size)
            }

            var done = 0
            for (clip in toCache) {
                runCatching {
                    val streamUrl = apiClient.buildStreamUrl(
                        host = host,
                        port = syncState.httpPort,
                        videoId = clip.video.videoId,
                        maxHeight = 720
                    )
                    val req = Request.Builder().url(streamUrl).get().build()
                    apiClient.mediaHttpClient.newCall(req).execute().use { resp ->
                        if (resp.isSuccessful) {
                            val ext = when {
                                resp.header("Content-Type")?.contains("webm", true) == true -> "webm"
                                resp.header("Content-Type")?.contains("matroska", true) == true -> "mkv"
                                else -> "mp4"
                            }
                            val safeName = sanitizeId(clip.video.videoId)
                            val partFile = File(cacheDir(), "$safeName.$ext.part")
                            val finalFile = File(cacheDir(), "$safeName.$ext")
                            resp.body?.byteStream()?.use { input ->
                                FileOutputStream(partFile).use { out ->
                                    input.copyTo(out, bufferSize = 64 * 1024)
                                    out.flush()
                                }
                            }
                            if (partFile.exists() && partFile.length() > 0L) {
                                if (finalFile.exists()) finalFile.delete()
                                if (!partFile.renameTo(finalFile)) {
                                    partFile.copyTo(finalFile, overwrite = true)
                                    partFile.delete()
                                }
                            }
                        }
                    }
                }
                done++
                val files = cacheDir().listFiles()?.filter { it.isFile && !it.name.endsWith(".part") }.orEmpty()
                _state.update {
                    it.copy(
                        completedCount = done,
                        cachedCount = files.size,
                        totalBytes = files.sumOf { f -> f.length() }
                    )
                }
            }

            _state.update { it.copy(isCaching = false) }
            refreshStats()
        }
    }

    fun clearCache() {
        activeJob?.cancel()
        activeJob = null
        cacheDir().listFiles()?.forEach { runCatching { it.delete() } }
        _state.update { OneTokCacheState() }
    }

    private fun sanitizeId(videoId: String): String =
        videoId.replace(Regex("[^A-Za-z0-9_-]"), "_")
}
