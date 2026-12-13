package com.example.data.backup

import android.content.Context
import android.net.Uri
import androidx.sqlite.SQLiteDriver
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import com.example.data.db.OneTubeDatabase
import com.example.data.db.SyncDao
import com.example.data.model.ChannelSubscriptionRecord
import com.example.data.model.PlaylistItemRecord
import com.example.data.model.PlaylistRecord
import com.example.data.model.UserPreferenceRecord
import com.example.data.model.VideoReactionRecord
import com.example.data.model.WatchHistoryRecord
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Handles:
 * 1. Safe SQLite backups strictly via VACUUM INTO (never raw file copies).
 * 2. Safe SQLite restores validated via PRAGMA integrity_check before swapping live DB.
 * 3. Open JSON export/import of the 6 synchronized user tables (imported rows marked is_dirty = 1).
 */
class BackupRestoreManager(
    private val db: OneTubeDatabase,
    private val syncDao: SyncDao
) {

    /**
     * Creates a consistent SQLite snapshot using VACUUM INTO at [targetFile].
     */
    suspend fun createSqliteBackupToFile(targetFile: File): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            targetFile.parentFile?.mkdirs()
            if (targetFile.exists()) targetFile.delete()
            db.vacuumInto(targetFile.absolutePath)
            targetFile.exists() && targetFile.length() > 0L
        }.getOrDefault(false)
    }

    suspend fun exportSqliteBackupToUri(context: Context, uri: Uri): Boolean = withContext(Dispatchers.IO) {
        val tempFile = File(context.cacheDir, "onetube_backup_${System.currentTimeMillis()}.db")
        try {
            if (!createSqliteBackupToFile(tempFile)) return@withContext false
            context.contentResolver.openOutputStream(uri)?.use { out ->
                tempFile.inputStream().use { input -> input.copyTo(out) }
                out.flush()
            } ?: return@withContext false
            true
        } catch (_: Throwable) {
            false
        } finally {
            runCatching { tempFile.delete() }
        }
    }

    /**
     * Verifies SQLite file integrity using PRAGMA integrity_check and required table presence.
     */
    fun verifySqliteIntegrity(
        candidateFile: File,
        driver: SQLiteDriver = BundledSQLiteDriver()
    ): Boolean {
        if (!candidateFile.exists() || candidateFile.length() < 100L) return false
        return runCatching {
            val conn = driver.open(candidateFile.absolutePath)
            try {
                val integrityOk = conn.prepare("PRAGMA integrity_check;").use { stmt ->
                    stmt.step() && stmt.getText(0).equals("ok", ignoreCase = true)
                }
                if (!integrityOk) return@runCatching false

                val requiredTables = setOf("sync_state", "videos", "watch_history", "playlists")
                val foundTables = conn.prepare(
                    "SELECT name FROM sqlite_master WHERE type = 'table';"
                ).use { stmt ->
                    buildSet { while (stmt.step()) add(stmt.getText(0)) }
                }
                requiredTables.all { it in foundTables }
            } finally {
                runCatching { conn.close() }
            }
        }.getOrDefault(false)
    }

    suspend fun restoreSqliteFromFile(
        candidateFile: File,
        driver: SQLiteDriver = BundledSQLiteDriver()
    ): Boolean = withContext(Dispatchers.IO) {
        if (!verifySqliteIntegrity(candidateFile, driver)) return@withContext false
        db.replaceDatabaseFromVerifiedFile(candidateFile)
    }

    suspend fun restoreSqliteFromUri(context: Context, uri: Uri): Boolean = withContext(Dispatchers.IO) {
        val tempFile = File(context.cacheDir, "onetube_restore_${System.currentTimeMillis()}.db")
        try {
            context.contentResolver.openInputStream(uri)?.use { input ->
                tempFile.outputStream().use { out -> input.copyTo(out) }
            } ?: return@withContext false
            restoreSqliteFromFile(tempFile)
        } catch (_: Throwable) {
            false
        } finally {
            runCatching { tempFile.delete() }
        }
    }

    /**
     * Exports all 6 synchronized user tables to portable Open JSON format.
     */
    suspend fun exportOpenJsonString(): String {
        val snapshot = syncDao.exportAllSyncedTables()
        val root = JSONObject().apply {
            put("format", "onetube_open_sync_json")
            put("schema_version", 1)
            put("exported_at", System.currentTimeMillis())
            put("watch_history", JSONArray().apply {
                snapshot.watchHistory.forEach { r ->
                    put(JSONObject().apply {
                        put("video_id", r.videoId)
                        put("position_ms", r.positionMs)
                        put("duration_ms", r.durationMs)
                        put("completed", r.completed)
                        put("watch_count", r.watchCount)
                        put("last_watched_at", r.lastWatchedAt)
                        put("updated_at", r.updatedAt)
                        if (r.deletedAt == null) put("deleted_at", JSONObject.NULL) else put("deleted_at", r.deletedAt)
                    })
                }
            })
            put("video_reactions", JSONArray().apply {
                snapshot.videoReactions.forEach { r ->
                    put(JSONObject().apply {
                        put("video_id", r.videoId)
                        if (r.reaction == null) put("reaction", JSONObject.NULL) else put("reaction", r.reaction)
                        put("not_interested", r.notInterested)
                        put("updated_at", r.updatedAt)
                        if (r.deletedAt == null) put("deleted_at", JSONObject.NULL) else put("deleted_at", r.deletedAt)
                    })
                }
            })
            put("playlists", JSONArray().apply {
                snapshot.playlists.forEach { r ->
                    put(JSONObject().apply {
                        put("playlist_id", r.playlistId)
                        put("title", r.title)
                        put("description", r.description)
                        put("created_at", r.createdAt)
                        put("updated_at", r.updatedAt)
                        if (r.deletedAt == null) put("deleted_at", JSONObject.NULL) else put("deleted_at", r.deletedAt)
                    })
                }
            })
            put("playlist_items", JSONArray().apply {
                snapshot.playlistItems.forEach { r ->
                    put(JSONObject().apply {
                        put("playlist_id", r.playlistId)
                        put("video_id", r.videoId)
                        put("position", r.position)
                        put("added_at", r.addedAt)
                        put("updated_at", r.updatedAt)
                        if (r.deletedAt == null) put("deleted_at", JSONObject.NULL) else put("deleted_at", r.deletedAt)
                    })
                }
            })
            put("channel_subscriptions", JSONArray().apply {
                snapshot.channelSubscriptions.forEach { r ->
                    put(JSONObject().apply {
                        put("channel_id", r.channelId)
                        put("subscribed_at", r.subscribedAt)
                        put("updated_at", r.updatedAt)
                        if (r.deletedAt == null) put("deleted_at", JSONObject.NULL) else put("deleted_at", r.deletedAt)
                    })
                }
            })
            put("user_preferences_sync", JSONArray().apply {
                snapshot.userPreferences.forEach { r ->
                    put(JSONObject().apply {
                        put("pref_key", r.prefKey)
                        put("value_json", r.valueJson)
                        put("updated_at", r.updatedAt)
                        if (r.deletedAt == null) put("deleted_at", JSONObject.NULL) else put("deleted_at", r.deletedAt)
                    })
                }
            })
        }
        return root.toString(2)
    }

    /**
     * Imports Open JSON into the 6 synchronized tables, marking all imported rows is_dirty = 1.
     * Returns total imported row count, or -1 if invalid JSON.
     */
    suspend fun importOpenJsonString(jsonString: String): Int {
        return try {
            val root = JSONObject(jsonString)
            val deviceId = syncDao.getSyncState().deviceId

            val wh = mutableListOf<WatchHistoryRecord>()
            root.optJSONArray("watch_history")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val vid = o.optString("video_id").takeIf { it.isNotBlank() } ?: continue
                    wh.add(
                        WatchHistoryRecord(
                            videoId = vid,
                            positionMs = o.optLong("position_ms", 0L).coerceAtLeast(0L),
                            durationMs = o.optLong("duration_ms", 0L).coerceAtLeast(0L),
                            completed = o.optBoolean("completed", false),
                            watchCount = o.optInt("watch_count", 1).coerceAtLeast(0),
                            lastWatchedAt = o.optLong("last_watched_at", System.currentTimeMillis()),
                            updatedAt = o.optLong("updated_at", System.currentTimeMillis()),
                            deletedAt = if (o.isNull("deleted_at")) null else o.optLong("deleted_at"),
                            deviceId = deviceId,
                            syncRev = 0L,
                            isDirty = true
                        )
                    )
                }
            }

            val vr = mutableListOf<VideoReactionRecord>()
            root.optJSONArray("video_reactions")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val vid = o.optString("video_id").takeIf { it.isNotBlank() } ?: continue
                    val reaction = if (o.isNull("reaction")) null else o.optInt("reaction").takeIf { it == 1 || it == -1 }
                    val notInt = o.optBoolean("not_interested", false)
                    val deletedAt = if (o.isNull("deleted_at")) null else o.optLong("deleted_at")
                    val effectiveDeleted = if (reaction == null && !notInt && deletedAt == null) {
                        o.optLong("updated_at", System.currentTimeMillis())
                    } else deletedAt
                    vr.add(
                        VideoReactionRecord(
                            videoId = vid,
                            reaction = reaction,
                            notInterested = notInt,
                            updatedAt = o.optLong("updated_at", System.currentTimeMillis()),
                            deletedAt = effectiveDeleted,
                            deviceId = deviceId,
                            syncRev = 0L,
                            isDirty = true
                        )
                    )
                }
            }

            val pl = mutableListOf<PlaylistRecord>()
            root.optJSONArray("playlists")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val pid = o.optString("playlist_id").takeIf { it.isNotBlank() } ?: continue
                    pl.add(
                        PlaylistRecord(
                            playlistId = pid,
                            title = o.optString("title", "Playlist").take(150).ifBlank { "Playlist" },
                            description = o.optString("description", "").take(5000),
                            createdAt = o.optLong("created_at", System.currentTimeMillis()),
                            updatedAt = o.optLong("updated_at", System.currentTimeMillis()),
                            deletedAt = if (o.isNull("deleted_at")) null else o.optLong("deleted_at"),
                            deviceId = deviceId,
                            syncRev = 0L,
                            isDirty = true
                        )
                    )
                }
            }

            val pi = mutableListOf<PlaylistItemRecord>()
            root.optJSONArray("playlist_items")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val pid = o.optString("playlist_id").takeIf { it.isNotBlank() } ?: continue
                    val vid = o.optString("video_id").takeIf { it.isNotBlank() } ?: continue
                    pi.add(
                        PlaylistItemRecord(
                            playlistId = pid,
                            videoId = vid,
                            position = o.optDouble("position", 1024.0),
                            addedAt = o.optLong("added_at", System.currentTimeMillis()),
                            updatedAt = o.optLong("updated_at", System.currentTimeMillis()),
                            deletedAt = if (o.isNull("deleted_at")) null else o.optLong("deleted_at"),
                            deviceId = deviceId,
                            syncRev = 0L,
                            isDirty = true
                        )
                    )
                }
            }

            val cs = mutableListOf<ChannelSubscriptionRecord>()
            root.optJSONArray("channel_subscriptions")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val cid = o.optString("channel_id").takeIf { it.isNotBlank() } ?: continue
                    cs.add(
                        ChannelSubscriptionRecord(
                            channelId = cid,
                            subscribedAt = o.optLong("subscribed_at", System.currentTimeMillis()),
                            updatedAt = o.optLong("updated_at", System.currentTimeMillis()),
                            deletedAt = if (o.isNull("deleted_at")) null else o.optLong("deleted_at"),
                            deviceId = deviceId,
                            syncRev = 0L,
                            isDirty = true
                        )
                    )
                }
            }

            val up = mutableListOf<UserPreferenceRecord>()
            root.optJSONArray("user_preferences_sync")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val key = o.optString("pref_key").takeIf { it.isNotBlank() } ?: continue
                    val valueJson = o.optString("value_json", "null")
                    up.add(
                        UserPreferenceRecord(
                            prefKey = key,
                            valueJson = valueJson,
                            updatedAt = o.optLong("updated_at", System.currentTimeMillis()),
                            deletedAt = if (o.isNull("deleted_at")) null else o.optLong("deleted_at"),
                            deviceId = deviceId,
                            syncRev = 0L,
                            isDirty = true
                        )
                    )
                }
            }

            syncDao.importSyncedTablesDirty(wh, vr, pl, pi, cs, up)
            wh.size + vr.size + pl.size + pi.size + cs.size + up.size
        } catch (_: Throwable) {
            -1
        }
    }

    suspend fun exportOpenJsonToUri(context: Context, uri: Uri): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val content = exportOpenJsonString()
            context.contentResolver.openOutputStream(uri)?.use { out ->
                out.write(content.toByteArray(Charsets.UTF_8))
                out.flush()
            } ?: return@runCatching false
            true
        }.getOrDefault(false)
    }

    suspend fun importOpenJsonFromUri(context: Context, uri: Uri): Int = withContext(Dispatchers.IO) {
        runCatching {
            val text = context.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use {
                it.readText()
            } ?: return@runCatching -1
            importOpenJsonString(text)
        }.getOrDefault(-1)
    }
}
