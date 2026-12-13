package com.example.scanner

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import androidx.documentfile.provider.DocumentFile
import com.example.core.ContractConstants
import com.example.core.DeterministicIds
import com.example.data.db.CatalogDao
import com.example.data.db.OneTubeDatabase
import com.example.data.model.ChannelRecord
import com.example.data.model.ChapterRecord
import com.example.data.model.CommentRecord
import com.example.data.model.LocalRootRecord
import com.example.data.model.SponsorBlockSegment
import com.example.data.model.SubtitleTrackRecord
import com.example.data.model.VideoRecord
import com.example.data.model.VideoVariantRecord
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.util.Locale
import kotlin.math.roundToLong

/**
 * Local SAF folder scanner per CONTRACT.md §8, §9, §10.4, §12.
 * Uses Android Storage Access Framework (ACTION_OPEN_DOCUMENT_TREE) — zero broad storage permissions.
 * Protects against disconnected/unmounted SD/USB storage using offline/degraded/suspect statuses.
 * Uses incremental folder (lastModified + child count) caching and one-time .webp thumbnail caching.
 */
class SafLocalScanner(
    private val context: Context,
    private val db: OneTubeDatabase,
    private val catalogDao: CatalogDao
) {
    private val scanMutex = Mutex()
    private val _isScanning = MutableStateFlow(false)
    val isScanning: StateFlow<Boolean> = _isScanning.asStateFlow()
    private val dirCachePrefs by lazy {
        context.getSharedPreferences("onetube_saf_dir_cache", Context.MODE_PRIVATE)
    }
    private val thumbnailCacheDir: File
        get() = File(context.cacheDir, "thumbnails").apply { mkdirs() }

    suspend fun addLocalRoot(treeUri: Uri, kind: String): LocalRootRecord {
        val doc = DocumentFile.fromTreeUri(context, treeUri)
        val displayName = doc?.name?.takeIf { it.isNotBlank() } ?: treeUri.lastPathSegment ?: kind
        val rootId = DeterministicIds.computeLocalRootId(treeUri.toString())
        val record = LocalRootRecord(
            rootId = rootId,
            kind = kind,
            location = treeUri.toString(),
            displayName = displayName,
            status = "online",
            lastScanAt = null
        )
        catalogDao.upsertLocalRoot(record)
        scanAllRoots()
        return record
    }

    /**
     * Re-grants SAF access for an offline root (e.g., expired permission or re-mounted SD/USB).
     * If the user selects the same tree URI, restores it in-place; if a new URI is picked,
     * registers it for the same kind and rescans without deleting existing video records.
     */
    suspend fun regrantLocalRoot(existingRoot: LocalRootRecord, newTreeUri: Uri): LocalRootRecord {
        val newUriStr = newTreeUri.toString()
        val newRootId = DeterministicIds.computeLocalRootId(newUriStr)
        val doc = runCatching { DocumentFile.fromTreeUri(context, newTreeUri) }.getOrNull()
        val displayName = doc?.name?.takeIf { it.isNotBlank() } ?: existingRoot.displayName
        val updated = LocalRootRecord(
            rootId = newRootId,
            kind = existingRoot.kind,
            location = newUriStr,
            displayName = displayName,
            status = "online",
            lastScanAt = null
        )
        catalogDao.upsertLocalRoot(updated)
        // Clear stale folder cache for this root so all files get re-verified as available
        dirCachePrefs.edit().apply {
            val prefix = "${updated.rootId}:"
            dirCachePrefs.all.keys.filter { it.startsWith(prefix) }.forEach { remove(it) }
        }.apply()
        scanAllRoots()
        return updated
    }

    suspend fun scanAllRoots(confirmRemovalsRootIds: Set<String> = emptySet()) = scanMutex.withLock {
        _isScanning.value = true
        try {
            val roots = catalogDao.getLocalRoots()
            for (root in roots) {
                scanSingleRoot(root, confirmRemovals = root.rootId in confirmRemovalsRootIds)
            }
        } finally {
            _isScanning.value = false
        }
    }

    private suspend fun scanSingleRoot(root: LocalRootRecord, confirmRemovals: Boolean) = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val treeUri = runCatching { Uri.parse(root.location) }.getOrNull()
        val hasPersistedGrant = treeUri != null && runCatching {
            val grants = context.contentResolver.persistedUriPermissions
            // If persisted grants are tracked by Android, require an active read grant for this tree
            grants.isEmpty() || grants.any { it.uri == treeUri && it.isReadPermission }
        }.getOrDefault(false)
        val rootDoc = if (hasPersistedGrant) {
            runCatching { DocumentFile.fromTreeUri(context, requireNotNull(treeUri)) }.getOrNull()
        } else null

        val existingVariants = db.read { conn ->
            conn.prepare(
                "SELECT variant_id, video_id, rel_path, size_bytes, mtime_ns, info_mtime_ns FROM video_variants WHERE root_id = ? AND origin = 'local';"
            ).use { stmt ->
                stmt.bindText(1, root.rootId)
                buildMap<String, ExistingLocalVariant> {
                    while (stmt.step()) {
                        val vid = stmt.getText(0)
                        put(
                            vid,
                            ExistingLocalVariant(
                                variantId = vid,
                                videoId = stmt.getText(1),
                                relPath = if (stmt.isNull(2)) "" else stmt.getText(2),
                                sizeBytes = stmt.getLong(3),
                                mtimeNs = if (stmt.isNull(4)) 0L else stmt.getLong(4),
                                infoMtimeNs = if (stmt.isNull(5)) null else stmt.getLong(5)
                            )
                        )
                    }
                }
            }
        }

        // §10.4 Offline check: expired SAF grant, missing, unreadable, or unmounted SD/USB
        val rootReadable = rootDoc != null && runCatching {
            rootDoc.exists() && rootDoc.isDirectory && rootDoc.canRead()
        }.getOrDefault(false)
        if (!rootReadable) {
            markRootOffline(root, now)
            return@withContext
        }

        val discoveredFiles = mutableListOf<DiscoveredMediaFile>()
        val skippedUnchangedVariantIds = mutableSetOf<String>()
        val updatedDirSignatures = mutableMapOf<String, String>()
        val channelAvatars = mutableMapOf<String, String>()
        var encounteredIoError = false

        val existingByFolderPrefix = existingVariants.values.groupBy { variant ->
            val slash = variant.relPath.lastIndexOf('/')
            if (slash > 0) variant.relPath.substring(0, slash) else ""
        }

        fun traverse(dir: DocumentFile, relSegments: List<String>) {
            val children = try {
                dir.listFiles()
            } catch (_: Exception) {
                encounteredIoError = true
                return
            }

            val folderRel = relSegments.joinToString("/")
            val dirCacheKey = "${root.rootId}:$folderRel"
            val dirMtime = dir.lastModified()
            val dirSig = "$dirMtime:${children.size}"
            val hasSubDirs = children.any { it.isDirectory && !(it.name ?: "").startsWith(".") }

            // Incremental fast-path: unchanged leaf folder (same lastModified + child count) with existing DB variants
            if (!confirmRemovals && dirMtime > 0L && !hasSubDirs) {
                val cachedSig = dirCachePrefs.getString(dirCacheKey, null)
                val cachedVariants = existingByFolderPrefix[folderRel].orEmpty()
                if (cachedSig == dirSig && cachedVariants.isNotEmpty()) {
                    cachedVariants.forEach { skippedUnchangedVariantIds.add(it.variantId) }
                    updatedDirSignatures[dirCacheKey] = dirSig
                    return
                }
            }
            if (dirMtime > 0L) {
                updatedDirSignatures[dirCacheKey] = dirSig
            }

            // Build lookup for sibling sidecars in this folder
            val filesByLowerName = mutableMapOf<String, DocumentFile>()
            val dirs = mutableListOf<DocumentFile>()
            val mediaDocs = mutableListOf<DocumentFile>()

            for (child in children) {
                val name = child.name ?: continue
                // §8.2.3 Ignore hidden files/folders starting with '.'
                if (name.startsWith(".")) continue
                if (child.isDirectory) {
                    dirs.add(child)
                } else if (child.isFile) {
                    filesByLowerName[name.lowercase(Locale.ROOT)] = child
                    val ext = DeterministicIds.fileExtension(name)
                    if (ext in ContractConstants.SUPPORTED_MEDIA_EXTENSIONS && child.length() > 0L) {
                        mediaDocs.add(child)
                    }
                }
            }

            // Detect channel avatar at depth 1 (inside channel folder)
            if (relSegments.size == 1) {
                val chId = DeterministicIds.computeChannelId(relSegments[0])
                for (ext in ContractConstants.SUPPORTED_AVATAR_EXTENSIONS) {
                    if (filesByLowerName.containsKey("avatar.$ext")) {
                        channelAvatars[chId] = ext
                        break
                    }
                }
            }

            for (mediaDoc in mediaDocs) {
                val fileName = mediaDoc.name ?: continue
                val relPath = (relSegments + fileName).joinToString("/")
                val stem = DeterministicIds.fileStem(fileName)
                val stemLower = stem.lowercase(Locale.ROOT)
                val fileLower = fileName.lowercase(Locale.ROOT)

                // §8.4 Sidecar lookup: X.info.json, then X.ext.info.json
                val infoDoc = filesByLowerName["$stemLower.info.json"]
                    ?: filesByLowerName["$fileLower.info.json"]

                // §7.12 Local sidecar thumbnail
                val thumbDoc = ContractConstants.SUPPORTED_THUMBNAIL_EXTENSIONS.firstNotNullOfOrNull { ext ->
                    filesByLowerName["$stemLower.$ext"]
                }

                // §12.2 Local sidecar subtitles: {stem}.{lang}.{ext} or {stem}.{ext}
                val sidecarSubtitles = mutableListOf<SidecarSubtitleFile>()
                for ((lowerName, subDoc) in filesByLowerName) {
                    val subExt = DeterministicIds.fileExtension(lowerName)
                    if (subExt !in ContractConstants.SUPPORTED_SUBTITLE_EXTENSIONS) continue
                    val subStem = DeterministicIds.fileStem(lowerName)
                    if (subStem == stemLower) {
                        sidecarSubtitles.add(SidecarSubtitleFile(subDoc.name ?: lowerName, subDoc.uri.toString(), subExt, null))
                    } else if (subStem.startsWith("$stemLower.")) {
                        val lang = subStem.removePrefix("$stemLower.").takeIf { it.isNotBlank() && !it.contains('.') }
                        sidecarSubtitles.add(SidecarSubtitleFile(subDoc.name ?: lowerName, subDoc.uri.toString(), subExt, lang))
                    }
                }

                discoveredFiles.add(
                    DiscoveredMediaFile(
                        doc = mediaDoc,
                        relPath = relPath,
                        fileName = fileName,
                        sizeBytes = mediaDoc.length(),
                        mtimeNs = mediaDoc.lastModified() * 1_000_000L,
                        infoDoc = infoDoc,
                        thumbDoc = thumbDoc,
                        sidecarSubtitles = sidecarSubtitles
                    )
                )
            }

            for (subDir in dirs) {
                val dirName = subDir.name ?: continue
                traverse(subDir, relSegments + dirName)
            }
        }

        traverse(rootDoc, emptyList())

        // §10.4 Empty mountpoint protection: 0 media files when DB had >= 1 active variant -> offline
        if (discoveredFiles.isEmpty() && skippedUnchangedVariantIds.isEmpty() && existingVariants.isNotEmpty()) {
            markRootOffline(root, now)
            return@withContext
        }

        val foundVariantIds = discoveredFiles.map { DeterministicIds.computeLocalVariantId(root.rootId, it.relPath) }.toSet() +
            skippedUnchangedVariantIds
        val missingVariantIds = existingVariants.keys - foundVariantIds

        // §10.4 Determine root status
        val newStatus = when {
            encounteredIoError -> "degraded"
            !confirmRemovals &&
                existingVariants.isNotEmpty() &&
                missingVariantIds.size >= ContractConstants.SUSPECT_MIN_MISSING_VARIANTS &&
                (missingVariantIds.size.toDouble() / existingVariants.size.toDouble()) >= ContractConstants.SUSPECT_MIN_MISSING_RATIO -> "suspect"
            else -> "online"
        }

        val isOneTokRoot = root.kind == "onetok"

        // Precompute IDs & series positions (§8.3.5 natural sort on path relative to series folder)
        val computedList = discoveredFiles.map { file ->
            file to DeterministicIds.computeIdsForRelativePath(file.relPath, isOneTok = isOneTokRoot)
        }

        val seriesPositions = mutableMapOf<String, Map<String, Int>>()
        computedList
            .filter { it.second.seriesId != null && it.second.relPathInSeries != null }
            .groupBy { it.second.seriesId!! }
            .forEach { (seriesId, entries) ->
                val sortedUniqueVideos = entries
                    .groupBy { it.second.videoId }
                    .map { (vid, group) ->
                        val bestRel = group.mapNotNull { it.second.relPathInSeries }
                            .minWith(DeterministicIds.NATURAL_COMPARATOR)
                        vid to bestRel
                    }
                    .sortedWith { a, b -> DeterministicIds.compareNatural(a.second, b.second) }

                seriesPositions[seriesId] = sortedUniqueVideos
                    .mapIndexed { idx, pair -> pair.first to (idx + 1) }
                    .toMap()
            }

        // Canonical channel display name: natural-sort first raw name per channel_id (§9.3)
        val channelNames = computedList
            .groupBy { it.second.channelId }
            .mapValues { (_, list) ->
                list.map { it.second.channelName }.distinct().minWith(DeterministicIds.NATURAL_COMPARATOR)
            }

        db.writeTransaction { conn ->
            // Upsert channels
            for ((chId, chName) in channelNames) {
                CatalogDao.upsertChannel(
                    conn,
                    ChannelRecord(
                        channelId = chId,
                        name = chName,
                        normName = DeterministicIds.norm(chName),
                        avatarExt = channelAvatars[chId],
                        catalogRev = 0L,
                        createdAt = now,
                        updatedAt = now
                    )
                )
            }

            // Upsert videos, variants, sidecars
            for ((file, ids) in computedList) {
                val variantId = DeterministicIds.computeLocalVariantId(root.rootId, file.relPath)
                val existing = existingVariants[variantId]
                val infoMtimeNs = file.infoDoc?.lastModified()?.times(1_000_000L)
                val mediaChanged = existing == null || existing.sizeBytes != file.sizeBytes || existing.mtimeNs != file.mtimeNs
                val infoChanged = existing == null || existing.infoMtimeNs != infoMtimeNs

                val parsedInfo = if (infoChanged && file.infoDoc != null) {
                    parseInfoJson(file.infoDoc)
                } else null

                val probed = if (mediaChanged) {
                    probeMediaDimensionsAndDuration(file.doc.uri)
                } else null

                val title = parsedInfo?.title ?: DeterministicIds.cleanTitleFromFileName(file.fileName)
                val durationMs = (probed?.durationMs?.takeIf { it > 0L }) ?: parsedInfo?.durationMs ?: 0L
                val width = probed?.width ?: 0
                val height = probed?.height ?: 0
                val seriesPos = ids.seriesId?.let { seriesPositions[it]?.get(ids.videoId) }
                val ext = DeterministicIds.fileExtension(file.fileName)

                // Cache sidecar thumbnail once as .webp in cacheDir/thumbnails/
                if (file.thumbDoc != null) {
                    cacheLocalThumbnailAsWebpOnce(ids.videoId, file.thumbDoc)
                }

                val videoRecord = VideoRecord(
                    videoId = ids.videoId,
                    channelId = ids.channelId,
                    title = title,
                    description = parsedInfo?.description.orEmpty(),
                    durationMs = durationMs,
                    uploadDate = parsedInfo?.uploadDate,
                    viewCount = parsedInfo?.viewCount,
                    likeCount = parsedInfo?.likeCount,
                    isOneTok = isOneTokRoot,
                    seriesId = if (seriesPos != null) ids.seriesId else null,
                    seriesTitle = if (seriesPos != null) ids.seriesTitle else null,
                    seriesPosition = seriesPos,
                    width = width,
                    height = height,
                    hasSubtitles = file.sidecarSubtitles.isNotEmpty(),
                    hasThumbnail = file.thumbDoc != null,
                    sponsorblockJson = parsedInfo?.sponsorblockJson ?: "[]",
                    isAvailable = true,
                    addedAt = now,
                    updatedAt = now,
                    catalogRev = 0L,
                    inServerCatalog = false,
                    inLocalIndex = true
                )
                CatalogDao.upsertLocalVideo(conn, videoRecord)

                val variantRecord = VideoVariantRecord(
                    variantId = variantId,
                    videoId = ids.videoId,
                    origin = "local",
                    rootId = root.rootId,
                    relPath = file.relPath,
                    location = file.doc.uri.toString(),
                    container = ext,
                    width = width,
                    height = height,
                    sizeBytes = file.sizeBytes,
                    mtimeNs = file.mtimeNs,
                    infoMtimeNs = infoMtimeNs,
                    isPrimary = true,
                    isAvailable = true
                )
                CatalogDao.upsertVariant(conn, variantRecord)

                // Upsert local sidecar subtitles
                conn.prepare("DELETE FROM subtitle_tracks WHERE variant_id = ? AND source = 'sidecar';").use {
                    it.bindText(1, variantId)
                    it.step()
                }
                file.sidecarSubtitles.forEachIndexed { idx, sub ->
                    val trackId = DeterministicIds.computeSidecarTrackId(variantId, sub.fileName)
                    val label = sub.language?.uppercase(Locale.ROOT) ?: "Track ${idx + 1}"
                    CatalogDao.upsertSubtitleTrack(
                        conn,
                        SubtitleTrackRecord(
                            trackId = trackId,
                            videoId = ids.videoId,
                            variantId = variantId,
                            source = "sidecar",
                            streamIndex = null,
                            sidecarName = sub.uriString,
                            codec = sub.ext,
                            kind = "text",
                            language = sub.language,
                            label = label
                        )
                    )
                }

                // Store parsed chapters & top-100 comments from .info.json if present
                if (parsedInfo != null && parsedInfo.chapters.isNotEmpty()) {
                    conn.prepare("DELETE FROM chapters WHERE video_id = ?;").use {
                        it.bindText(1, ids.videoId)
                        it.step()
                    }
                    for (ch in parsedInfo.chapters) {
                        conn.prepare("INSERT INTO chapters(video_id, idx, start_ms, end_ms, title) VALUES (?, ?, ?, ?, ?);").use { s ->
                            s.bindText(1, ids.videoId)
                            s.bindInt(2, ch.idx)
                            s.bindLong(3, ch.startMs)
                            s.bindLong(4, ch.endMs)
                            s.bindText(5, ch.title)
                            s.step()
                        }
                    }
                }
                if (parsedInfo != null && parsedInfo.comments.isNotEmpty()) {
                    conn.prepare("DELETE FROM comments_cache WHERE video_id = ?;").use {
                        it.bindText(1, ids.videoId)
                        it.step()
                    }
                    for (cm in parsedInfo.comments) {
                        conn.prepare(
                            "INSERT INTO comments_cache(video_id, rank, comment_id, author, text, like_count, published_at, is_pinned) VALUES (?, ?, ?, ?, ?, ?, ?, ?);"
                        ).use { s ->
                            s.bindText(1, ids.videoId)
                            s.bindInt(2, cm.rank)
                            s.bindText(3, cm.commentId)
                            s.bindText(4, cm.author)
                            s.bindText(5, cm.text)
                            s.bindLong(6, cm.likeCount)
                            if (cm.publishedAt == null) s.bindNull(7) else s.bindLong(7, cm.publishedAt)
                            s.bindInt(8, if (cm.isPinned) 1 else 0)
                            s.step()
                        }
                    }
                }
            }

            // §10.4 Only delete missing variants when status == online
            if (newStatus == "online") {
                for (missingId in missingVariantIds) {
                    conn.prepare("DELETE FROM video_variants WHERE variant_id = ?;").use {
                        it.bindText(1, missingId)
                        it.step()
                    }
                }
                CatalogDao.reconcileOrphanedCatalogRows(conn)
            }

            // Update root status
            conn.prepare(
                "UPDATE local_roots SET status = ?, last_scan_at = ? WHERE root_id = ?;"
            ).use { stmt ->
                stmt.bindText(1, newStatus)
                stmt.bindLong(2, now)
                stmt.bindText(3, root.rootId)
                stmt.step()
            }
        }

        if (newStatus == "online" && updatedDirSignatures.isNotEmpty()) {
            dirCachePrefs.edit().apply {
                for ((k, v) in updatedDirSignatures) putString(k, v)
            }.apply()
        }
    }

    private fun cacheLocalThumbnailAsWebpOnce(videoId: String, thumbDoc: DocumentFile) {
        val target = File(thumbnailCacheDir, "$videoId.webp")
        if (target.exists() && target.length() > 0L) return
        runCatching {
            val isWebp = thumbDoc.name?.lowercase(Locale.ROOT)?.endsWith(".webp") == true
            context.contentResolver.openInputStream(thumbDoc.uri)?.use { input ->
                if (isWebp) {
                    FileOutputStream(target).use { out -> input.copyTo(out) }
                } else {
                    val bmp = BitmapFactory.decodeStream(input) ?: return
                    try {
                        val format = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                            Bitmap.CompressFormat.WEBP_LOSSY
                        } else {
                            @Suppress("DEPRECATION")
                            Bitmap.CompressFormat.WEBP
                        }
                        FileOutputStream(target).use { out -> bmp.compress(format, 82, out) }
                    } finally {
                        bmp.recycle()
                    }
                }
            }
        }
    }

    private suspend fun markRootOffline(root: LocalRootRecord, now: Long) {
        db.writeTransaction { conn ->
            conn.prepare(
                "UPDATE video_variants SET is_available = 0 WHERE root_id = ? AND origin = 'local';"
            ).use { stmt ->
                stmt.bindText(1, root.rootId)
                stmt.step()
            }
            conn.prepare(
                """
                UPDATE videos
                   SET is_available = CASE
                       WHEN EXISTS(SELECT 1 FROM video_variants vv WHERE vv.video_id = videos.video_id AND vv.is_available = 1)
                       THEN 1 ELSE 0 END
                 WHERE video_id IN (SELECT video_id FROM video_variants WHERE root_id = ?);
                """.trimIndent()
            ).use { stmt ->
                stmt.bindText(1, root.rootId)
                stmt.step()
            }
            conn.prepare(
                "UPDATE local_roots SET status = 'offline', last_scan_at = ? WHERE root_id = ?;"
            ).use { stmt ->
                stmt.bindLong(1, now)
                stmt.bindText(2, root.rootId)
                stmt.step()
            }
        }
    }

    private fun probeMediaDimensionsAndDuration(uri: Uri): ProbedMedia? {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(context, uri)
            val durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            val width = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
            val height = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
            ProbedMedia(durationMs.coerceAtLeast(0L), width.coerceAtLeast(0), height.coerceAtLeast(0))
        } catch (_: Exception) {
            null
        } finally {
            runCatching { retriever.release() }
        }
    }

    /**
     * §8.4 Parse yt-dlp sidecar .info.json tolerating invalid/partial fields.
     */
    private fun parseInfoJson(doc: DocumentFile): ParsedInfoJson? {
        return runCatching {
            val raw = context.contentResolver.openInputStream(doc.uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
                ?: return null
            val obj = JSONObject(raw)
            val title = obj.optString("title", "").trim().takeIf { it.isNotEmpty() }
            val description = obj.optString("description", "")
            val uploadDate = obj.optString("upload_date", "").takeIf { ContractConstants.UPLOAD_DATE_REGEX.matches(it) }
            val viewCount = if (obj.has("view_count") && !obj.isNull("view_count")) {
                obj.optLong("view_count", -1L).takeIf { it >= 0L }
            } else null
            val likeCount = if (obj.has("like_count") && !obj.isNull("like_count")) {
                obj.optLong("like_count", -1L).takeIf { it >= 0L }
            } else null
            val durationMs = if (obj.has("duration") && !obj.isNull("duration")) {
                val secs = obj.optDouble("duration", -1.0)
                if (secs >= 0.0) (secs * 1000.0).roundToLong() else null
            } else null

            val chapters = buildList {
                val arr = obj.optJSONArray("chapters")
                if (arr != null) {
                    var idx = 0
                    for (i in 0 until arr.length()) {
                        val c = arr.optJSONObject(i) ?: continue
                        val startMs = (c.optDouble("start_time", -1.0) * 1000.0).roundToLong()
                        val endMs = (c.optDouble("end_time", -1.0) * 1000.0).roundToLong()
                        val cTitle = c.optString("title", "").trim()
                        if (startMs >= 0L && endMs > startMs) {
                            add(ChapterRecord("", idx++, startMs, endMs, cTitle))
                        }
                    }
                }
            }

            val sbSegments = buildList {
                val arr = obj.optJSONArray("sponsorblock_chapters")
                if (arr != null) {
                    for (i in 0 until arr.length()) {
                        val s = arr.optJSONObject(i) ?: continue
                        val startMs = (s.optDouble("start_time", -1.0) * 1000.0).roundToLong()
                        val endMs = (s.optDouble("end_time", -1.0) * 1000.0).roundToLong()
                        val cat = s.optString("category", "").trim()
                        val type = s.optString("type", "skip").trim()
                        if (startMs >= 0L && endMs > startMs && cat.isNotEmpty()) {
                            add(SponsorBlockSegment(startMs, endMs, cat, type))
                        }
                    }
                }
            }

            // §8.4 Top 100 root comments sorted by is_pinned DESC, like_count DESC, timestamp DESC, id ASC
            val rawComments = buildList {
                val arr = obj.optJSONArray("comments")
                if (arr != null) {
                    for (i in 0 until arr.length()) {
                        val cm = arr.optJSONObject(i) ?: continue
                        val parent = if (cm.isNull("parent")) null else cm.optString("parent", "")
                        if (!parent.isNullOrEmpty() && parent != "root") continue
                        val id = cm.optString("id", "").ifEmpty { "c_$i" }
                        val author = cm.optString("author", "").ifEmpty { "Unknown" }
                        val text = cm.optString("text", "")
                        val likes = cm.optLong("like_count", 0L).coerceAtLeast(0L)
                        val tsSec = if (cm.has("timestamp") && !cm.isNull("timestamp")) cm.optLong("timestamp", 0L) else 0L
                        val pinned = cm.optBoolean("is_pinned", false)
                        add(RawComment(id, author, text, likes, tsSec, pinned))
                    }
                }
            }
            val topComments = rawComments
                .sortedWith(
                    compareByDescending<RawComment> { it.isPinned }
                        .thenByDescending { it.likeCount }
                        .thenByDescending { it.timestampSec }
                        .thenBy { it.id }
                )
                .take(100)
                .mapIndexed { idx, c ->
                    CommentRecord(
                        videoId = "",
                        rank = idx + 1,
                        commentId = c.id,
                        author = c.author,
                        text = c.text,
                        likeCount = c.likeCount,
                        publishedAt = if (c.timestampSec > 0L) c.timestampSec * 1000L else null,
                        isPinned = c.isPinned
                    )
                }

            ParsedInfoJson(
                title = title,
                description = description,
                uploadDate = uploadDate,
                viewCount = viewCount,
                likeCount = likeCount,
                durationMs = durationMs,
                chapters = chapters,
                sponsorblockJson = SponsorBlockSegment.toJson(sbSegments),
                comments = topComments
            )
        }.getOrNull()
    }

    private data class ExistingLocalVariant(
        val variantId: String,
        val videoId: String,
        val relPath: String,
        val sizeBytes: Long,
        val mtimeNs: Long,
        val infoMtimeNs: Long?
    )

    private data class SidecarSubtitleFile(
        val fileName: String,
        val uriString: String,
        val ext: String,
        val language: String?
    )

    private data class DiscoveredMediaFile(
        val doc: DocumentFile,
        val relPath: String,
        val fileName: String,
        val sizeBytes: Long,
        val mtimeNs: Long,
        val infoDoc: DocumentFile?,
        val thumbDoc: DocumentFile?,
        val sidecarSubtitles: List<SidecarSubtitleFile>
    )

    private data class ProbedMedia(
        val durationMs: Long,
        val width: Int,
        val height: Int
    )

    private data class RawComment(
        val id: String,
        val author: String,
        val text: String,
        val likeCount: Long,
        val timestampSec: Long,
        val isPinned: Boolean
    )

    private data class ParsedInfoJson(
        val title: String?,
        val description: String,
        val uploadDate: String?,
        val viewCount: Long?,
        val likeCount: Long?,
        val durationMs: Long?,
        val chapters: List<ChapterRecord>,
        val sponsorblockJson: String,
        val comments: List<CommentRecord>
    )
}
