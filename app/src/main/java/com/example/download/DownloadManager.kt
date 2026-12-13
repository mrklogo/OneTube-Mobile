package com.example.download

import android.content.Context
import android.os.StatFs
import androidx.compose.runtime.Immutable
import com.example.core.DeterministicIds
import com.example.data.db.CatalogDao
import com.example.data.db.SyncDao
import com.example.data.model.VideoVariantRecord
import com.example.network.OneTubeApiClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream

@Immutable
data class DownloadProgress(
    val videoId: String,
    val title: String = "",
    val bytesDownloaded: Long,
    val totalBytes: Long,
    val isRunning: Boolean,
    val isPaused: Boolean = false,
    val speedBytesPerSec: Long = 0L,
    val errorMessage: String? = null
) {
    val fraction: Float
        get() = if (totalBytes > 0L) (bytesDownloaded.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f) else 0f

    val speedMbPerSec: Double
        get() = speedBytesPerSec / 1_048_576.0
}

/**
 * Safe resumable offline video downloads per CONTRACT.md §7.10 & §16.1:
 * - Max 2 concurrent downloads via Semaphore(2).
 * - Writes to <dest>.part in externalFilesDir("downloads") (fallback filesDir/downloads).
 * - Saves ETag + total size; resumes with Range + If-Range (pause/resume/cancel supported).
 * - Handles 206 append, 200 restart on server modification, and 503 Retry-After.
 * - Also caches companion .webp thumbnail (cacheDir/thumbnails/) and text sidecar subtitles.
 * - Verifies exact total size before atomic rename and registers origin='download' variant (dl_*).
 */
class OneTubeDownloadManager(
    private val context: Context,
    private val apiClient: OneTubeApiClient,
    private val catalogDao: CatalogDao,
    private val syncDao: SyncDao,
    private val appScope: CoroutineScope
) {
    private val _downloads = MutableStateFlow<Map<String, DownloadProgress>>(emptyMap())
    val downloads: StateFlow<Map<String, DownloadProgress>> = _downloads.asStateFlow()

    private val activeJobs = mutableMapOf<String, Job>()
    private val pendingVariants = mutableMapOf<String, Pair<VideoVariantRecord, String>>()
    private val concurrencySemaphore = Semaphore(MAX_CONCURRENT_DOWNLOADS)

    private fun downloadsDir(): File {
        val dir = context.getExternalFilesDir("downloads") ?: File(context.filesDir, "downloads")
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    fun thumbnailCacheDir(): File {
        val dir = File(context.cacheDir, "thumbnails")
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    fun getCachedThumbnailFile(videoId: String): File? {
        val f = File(thumbnailCacheDir(), "$videoId.webp")
        return if (f.exists() && f.length() > 0L) f else null
    }

    fun startDownload(videoId: String, sourceVariant: VideoVariantRecord, title: String = "") {
        if (activeJobs[videoId]?.isActive == true) return
        pendingVariants[videoId] = sourceVariant to title
        _downloads.update {
            val prev = it[videoId]
            it + (videoId to DownloadProgress(
                videoId = videoId,
                title = title.ifBlank { prev?.title.orEmpty() },
                bytesDownloaded = prev?.bytesDownloaded ?: 0L,
                totalBytes = sourceVariant.sizeBytes,
                isRunning = true,
                isPaused = false,
                speedBytesPerSec = 0L
            ))
        }
        val job = appScope.launch(Dispatchers.IO) {
            concurrencySemaphore.withPermit {
                runDownload(videoId, sourceVariant, title)
            }
        }
        activeJobs[videoId] = job
    }

    fun pauseDownload(videoId: String) {
        activeJobs.remove(videoId)?.cancel()
        _downloads.update { map ->
            val current = map[videoId] ?: return@update map
            map + (videoId to current.copy(isRunning = false, isPaused = true, speedBytesPerSec = 0L))
        }
    }

    fun resumeDownload(videoId: String) {
        val saved = pendingVariants[videoId]
        if (saved != null) {
            startDownload(videoId, saved.first, saved.second)
        }
    }

    fun cancelDownload(videoId: String) {
        activeJobs.remove(videoId)?.cancel()
        pendingVariants.remove(videoId)
        _downloads.update { it - videoId }
    }

    suspend fun deleteDownload(videoId: String) {
        cancelDownload(videoId)
        val existing = catalogDao.getDownloadVariants(videoId)
        for (v in existing) {
            v.location?.let { path ->
                runCatching { File(path).delete() }
                runCatching { File("$path.part").delete() }
                runCatching { File("$path.meta").delete() }
            }
        }
        catalogDao.deleteDownloadVariant(videoId)
    }

    fun getUsedDownloadBytes(): Long {
        return downloadsDir().listFiles()
            ?.filter { it.isFile && !it.name.endsWith(".meta") }
            ?.sumOf { it.length() } ?: 0L
    }

    fun getAvailableFreeBytes(): Long {
        return runCatching {
            val stat = StatFs(downloadsDir().absolutePath)
            stat.availableBytes
        }.getOrDefault(0L)
    }

    /**
     * Removes watched (completed = 1), non-pinned downloads in oldest-watched order.
     * Returns Pair(removedCount, freedBytes).
     */
    suspend fun cleanupWatchedDownloads(pinnedIds: Set<String>): Pair<Int, Long> {
        val candidates = catalogDao.getDownloadedVariantsWithHistory()
            .filter { it.completed && it.videoId !in pinnedIds }
            .sortedBy { it.lastWatchedAt }

        var removed = 0
        var freed = 0L
        for (c in candidates) {
            freed += c.sizeBytes
            deleteDownload(c.videoId)
            removed++
        }
        return removed to freed
    }

    /**
     * Enforces configurable storage limit in GB via LRU eviction of watched, non-pinned downloads first.
     */
    suspend fun enforceStorageLimitLru(limitGb: Int, pinnedIds: Set<String>): Pair<Int, Long> {
        val limitBytes = limitGb.coerceAtLeast(1).toLong() * 1024L * 1024L * 1024L
        var used = getUsedDownloadBytes()
        if (used <= limitBytes) return 0 to 0L

        val candidates = catalogDao.getDownloadedVariantsWithHistory()
            .filter { it.videoId !in pinnedIds }
            .sortedWith(
                compareByDescending<com.example.data.db.DownloadedVariantInfo> { it.completed }
                    .thenBy { it.lastWatchedAt }
                    .thenBy { it.mtimeNs }
            )

        var removed = 0
        var freed = 0L
        for (c in candidates) {
            if (used <= limitBytes) break
            deleteDownload(c.videoId)
            used = (used - c.sizeBytes).coerceAtLeast(0L)
            freed += c.sizeBytes
            removed++
        }
        return removed to freed
    }

    suspend fun downloadVideoById(videoId: String, preferredMaxHeight: Int): Boolean {
        val detail = catalogDao.getVideoDetail(videoId) ?: return false
        if (detail.variants.any { it.origin == "download" && it.isAvailable }) return false
        val serverVariants = detail.variants.filter { it.origin == "server" && it.isAvailable }
        if (serverVariants.isEmpty()) return false
        val chosen = serverVariants
            .filter { it.height in 1..preferredMaxHeight }
            .maxByOrNull { it.height }
            ?: serverVariants.minByOrNull { it.height }
            ?: serverVariants.first()
        startDownload(videoId, chosen, detail.video.title)
        return true
    }

    suspend fun downloadPlaylistVideos(videoIds: List<String>, preferredMaxHeight: Int): Int {
        var started = 0
        for (vid in videoIds) {
            if (downloadVideoById(vid, preferredMaxHeight)) {
                started++
            }
        }
        return started
    }

    private suspend fun runDownload(videoId: String, sourceVariant: VideoVariantRecord, title: String) {
        val state = syncDao.getSyncState()
        val host = state.serverHost
        if (host.isNullOrBlank()) {
            _downloads.update {
                it + (videoId to DownloadProgress(videoId, title, 0, sourceVariant.sizeBytes, false, errorMessage = "offline"))
            }
            return
        }

        val resolvedTitle = title.ifBlank { catalogDao.getVideoDetail(videoId)?.video?.title.orEmpty() }
        val dlVariantId = DeterministicIds.computeDownloadVariantId(sourceVariant.variantId)
        val ext = sourceVariant.container
        val targetFile = File(downloadsDir(), "$dlVariantId.$ext")
        val partFile = File(downloadsDir(), "$dlVariantId.$ext.part")
        val metaFile = File(downloadsDir(), "$dlVariantId.$ext.meta")

        val streamUrl = apiClient.buildStreamUrl(
            host = host,
            port = state.httpPort,
            videoId = videoId,
            variantId = sourceVariant.variantId
        )

        var retries = 0
        while (retries < 4) {
            try {
                var existingBytes = if (partFile.exists()) partFile.length() else 0L
                val savedMeta = readMeta(metaFile)
                val savedEtag = savedMeta?.first
                var expectedTotal = savedMeta?.second ?: sourceVariant.sizeBytes

                val reqBuilder = Request.Builder().url(streamUrl).get()
                if (existingBytes > 0L && !savedEtag.isNullOrBlank()) {
                    reqBuilder.header("Range", "bytes=$existingBytes-")
                    reqBuilder.header("If-Range", savedEtag)
                } else {
                    existingBytes = 0L
                }

                _downloads.update {
                    it + (videoId to DownloadProgress(videoId, resolvedTitle, existingBytes, expectedTotal, true))
                }

                apiClient.mediaHttpClient.newCall(reqBuilder.build()).execute().use { response ->
                    if (response.code == 503) {
                        val retryAfterSec = response.header("Retry-After")?.toLongOrNull() ?: 5L
                        retries++
                        delay(retryAfterSec * 1000L)
                        return@use
                    }
                    if (!response.isSuccessful && response.code != 206) {
                        _downloads.update {
                            it + (videoId to DownloadProgress(videoId, resolvedTitle, existingBytes, expectedTotal, false, errorMessage = "HTTP ${response.code}"))
                        }
                        return
                    }

                    val etag = response.header("ETag") ?: sourceVariant.etag
                    val appendMode: Boolean
                    val startOffset: Long

                    if (response.code == 206) {
                        appendMode = true
                        startOffset = existingBytes
                        val contentRange = response.header("Content-Range")
                        val parsedTotal = contentRange?.substringAfterLast('/')?.toLongOrNull()
                        if (parsedTotal != null && parsedTotal > 0L) {
                            expectedTotal = parsedTotal
                        }
                    } else {
                        appendMode = false
                        startOffset = 0L
                        if (partFile.exists()) partFile.delete()
                        val contentLen = response.header("Content-Length")?.toLongOrNull()
                        if (contentLen != null && contentLen > 0L) {
                            expectedTotal = contentLen
                        }
                    }

                    writeMeta(metaFile, etag, expectedTotal)

                    val body = response.body ?: return
                    var written = startOffset
                    body.byteStream().use { input ->
                        FileOutputStream(partFile, appendMode).use { output ->
                            val buf = ByteArray(64 * 1024)
                            var lastEmit = System.currentTimeMillis()
                            var bytesSinceEmit = 0L
                            while (true) {
                                val read = input.read(buf)
                                if (read < 0) break
                                output.write(buf, 0, read)
                                written += read
                                bytesSinceEmit += read
                                val now = System.currentTimeMillis()
                                val elapsed = now - lastEmit
                                if (elapsed >= 250L) {
                                    val speed = (bytesSinceEmit * 1000L) / elapsed.coerceAtLeast(1L)
                                    lastEmit = now
                                    bytesSinceEmit = 0L
                                    _downloads.update {
                                        it + (videoId to DownloadProgress(
                                            videoId = videoId,
                                            title = resolvedTitle,
                                            bytesDownloaded = written,
                                            totalBytes = expectedTotal,
                                            isRunning = true,
                                            isPaused = false,
                                            speedBytesPerSec = speed
                                        ))
                                    }
                                }
                            }
                            output.flush()
                        }
                    }

                    // §7.10.4 Final size must match expected total size before atomic rename
                    if (expectedTotal > 0L && partFile.length() != expectedTotal) {
                        retries++
                        delay(1_000L)
                        return@use
                    }

                    if (targetFile.exists()) targetFile.delete()
                    val renamed = partFile.renameTo(targetFile)
                    if (!renamed) {
                        partFile.copyTo(targetFile, overwrite = true)
                        partFile.delete()
                    }
                    metaFile.delete()

                    // Companion .webp thumbnail & sidecar subtitles cached for 100% offline playback
                    cacheCompanionThumbnail(host, state.httpPort, videoId)
                    cacheCompanionSubtitles(host, state.httpPort, videoId, dlVariantId)

                    val downloadVariant = VideoVariantRecord(
                        variantId = dlVariantId,
                        videoId = videoId,
                        origin = "download",
                        rootId = null,
                        relPath = null,
                        location = targetFile.absolutePath,
                        container = sourceVariant.container,
                        width = sourceVariant.width,
                        height = sourceVariant.height,
                        videoCodec = sourceVariant.videoCodec,
                        audioCodec = sourceVariant.audioCodec,
                        bitrateKbps = sourceVariant.bitrateKbps,
                        sizeBytes = targetFile.length(),
                        mtimeNs = targetFile.lastModified() * 1_000_000L,
                        infoMtimeNs = null,
                        etag = etag,
                        isPrimary = false,
                        isAvailable = true
                    )
                    catalogDao.upsertDownloadVariant(downloadVariant)
                    _downloads.update { it - videoId }
                    activeJobs.remove(videoId)
                    pendingVariants.remove(videoId)
                    return
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                retries++
                if (retries >= 4) {
                    _downloads.update {
                        it + (videoId to DownloadProgress(
                            videoId = videoId,
                            title = resolvedTitle,
                            bytesDownloaded = partFile.length(),
                            totalBytes = sourceVariant.sizeBytes,
                            isRunning = false,
                            errorMessage = e.message
                        ))
                    }
                    activeJobs.remove(videoId)
                    return
                }
                delay(1_500L)
            }
        }
    }

    private fun cacheCompanionThumbnail(host: String, port: Int, videoId: String) {
        val thumbFile = File(thumbnailCacheDir(), "$videoId.webp")
        if (thumbFile.exists() && thumbFile.length() > 0L) return
        runCatching {
            val url = apiClient.buildThumbnailUrl(host, port, videoId)
            val req = Request.Builder().url(url).get().build()
            apiClient.mediaHttpClient.newCall(req).execute().use { resp ->
                if (resp.isSuccessful) {
                    val tmp = File(thumbnailCacheDir(), "$videoId.webp.part")
                    resp.body?.byteStream()?.use { inp ->
                        tmp.outputStream().use { out -> inp.copyTo(out) }
                    }
                    if (tmp.length() > 0L) {
                        tmp.renameTo(thumbFile)
                    } else {
                        tmp.delete()
                    }
                }
            }
        }
    }

    private suspend fun cacheCompanionSubtitles(host: String, port: Int, videoId: String, dlVariantId: String) {
        runCatching {
            val detail = catalogDao.getVideoDetail(videoId) ?: return
            val sidecars = detail.subtitleTracks.filter { it.source == "sidecar" && it.kind == "text" }
            for (track in sidecars) {
                val outFile = File(downloadsDir(), "${dlVariantId}_${track.trackId}.vtt")
                if (outFile.exists() && outFile.length() > 0L) continue
                val url = apiClient.buildSubtitleUrl(host, port, videoId, track.trackId, "vtt")
                val req = Request.Builder().url(url).get().build()
                apiClient.mediaHttpClient.newCall(req).execute().use { resp ->
                    if (resp.isSuccessful) {
                        resp.body?.byteStream()?.use { inp ->
                            outFile.outputStream().use { out -> inp.copyTo(out) }
                        }
                    }
                }
            }
        }
    }

    private fun readMeta(metaFile: File): Pair<String?, Long>? {
        if (!metaFile.exists()) return null
        return runCatching {
            val obj = JSONObject(metaFile.readText(Charsets.UTF_8))
            val etag = if (obj.isNull("etag")) null else obj.optString("etag")
            val total = obj.optLong("total_bytes", 0L)
            etag to total
        }.getOrNull()
    }

    private fun writeMeta(metaFile: File, etag: String?, totalBytes: Long) {
        runCatching {
            val obj = JSONObject().apply {
                if (etag == null) put("etag", JSONObject.NULL) else put("etag", etag)
                put("total_bytes", totalBytes)
            }
            metaFile.writeText(obj.toString(), Charsets.UTF_8)
        }
    }

    companion object {
        const val MAX_CONCURRENT_DOWNLOADS = 2
    }
}
