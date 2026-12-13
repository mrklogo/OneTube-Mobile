package com.example.data.db

import androidx.sqlite.SQLiteConnection
import androidx.sqlite.SQLiteStatement
import com.example.core.ContractConstants
import com.example.core.DeterministicIds
import com.example.data.model.ChannelSubscriptionRecord
import com.example.data.model.PlaylistItemRecord
import com.example.data.model.PlaylistRecord
import com.example.data.model.SyncStateRecord
import com.example.data.model.UserPreferenceRecord
import com.example.data.model.UserPreferences
import com.example.data.model.VideoReactionRecord
import com.example.data.model.WatchHistoryRecord
import kotlin.math.abs

/**
 * Queries and clock-corrected local writes for sync_state and the 6 synchronized tables (§5.5, §14.4, §15).
 */
class SyncDao(
    private val db: OneTubeDatabase,
    private val nowMsProvider: () -> Long = { System.currentTimeMillis() }
) {

    suspend fun getSyncState(): SyncStateRecord = db.read { conn ->
        readSyncState(conn)
    }

    suspend fun updateClockOffset(offsetMs: Long, measuredAtMs: Long) = db.writeTransaction { conn ->
        conn.prepare(
            "UPDATE sync_state SET clock_offset_ms = ?, clock_offset_measured_at = ? WHERE singleton = 1;"
        ).use { stmt ->
            stmt.bindLong(1, offsetMs)
            stmt.bindLong(2, measuredAtMs)
            stmt.step()
        }
    }

    suspend fun updateServerHost(newHost: String, discoveryAtMs: Long) = db.writeTransaction { conn ->
        conn.prepare(
            "UPDATE sync_state SET server_host = ?, last_discovery_at = ? WHERE singleton = 1;"
        ).use { stmt ->
            stmt.bindText(1, newHost)
            stmt.bindLong(2, discoveryAtMs)
            stmt.step()
        }
    }

    suspend fun recordDiscoveryAttempt(discoveryAtMs: Long) = db.writeTransaction { conn ->
        conn.prepare("UPDATE sync_state SET last_discovery_at = ? WHERE singleton = 1;").use { stmt ->
            stmt.bindLong(1, discoveryAtMs)
            stmt.step()
        }
    }

    suspend fun updateCatalogRev(catalogRev: Long) = db.writeTransaction { conn ->
        conn.prepare("UPDATE sync_state SET catalog_rev = ? WHERE singleton = 1;").use { stmt ->
            stmt.bindLong(1, catalogRev)
            stmt.step()
        }
    }

    suspend fun updateSyncCompleted(serverRev: Long, syncAtMs: Long) = db.writeTransaction { conn ->
        conn.prepare(
            "UPDATE sync_state SET last_sync_rev = ?, last_sync_at = ? WHERE singleton = 1;"
        ).use { stmt ->
            stmt.bindLong(1, serverRev)
            stmt.bindLong(2, syncAtMs)
            stmt.step()
        }
    }

    /**
     * §5.4.7 & §5.5 Save pairing target. If server_id changed, perform full server switch reset:
     * 1. Remove server catalog rows (keep local/download variants).
     * 2. Reset last_sync_rev = 0 and catalog_rev = 0.
     * 3. Mark all rows in all 6 synced tables is_dirty = 1, sync_rev = 0, device_id = own device_id (keep timestamps).
     */
    suspend fun savePairedServer(
        serverId: String,
        serverName: String,
        serverHost: String,
        httpPort: Int = ContractConstants.HTTP_PORT
    ) = db.writeTransaction(notifyDirty = true) { conn ->
        val current = readSyncState(conn)
        val switchedServer = current.serverId != null && current.serverId != serverId

        if (switchedServer) {
            // 1. Remove server variants and server-only catalog rows
            conn.prepare("DELETE FROM video_variants WHERE origin = 'server';").use { it.step() }
            conn.prepare("UPDATE videos SET in_server_catalog = 0;").use { it.step() }
            CatalogDao.reconcileOrphanedCatalogRows(conn)

            // 2 & 3. Mark all 6 synced tables dirty with sync_rev = 0, device_id = own device_id
            val tables = listOf(
                "watch_history",
                "video_reactions",
                "playlists",
                "playlist_items",
                "channel_subscriptions",
                "user_preferences_sync"
            )
            for (table in tables) {
                conn.prepare(
                    "UPDATE $table SET is_dirty = 1, sync_rev = 0, device_id = ?;"
                ).use { stmt ->
                    stmt.bindText(1, current.deviceId)
                    stmt.step()
                }
            }
        }

        conn.prepare(
            """
            UPDATE sync_state
               SET server_id = ?,
                   server_name = ?,
                   server_host = ?,
                   http_port = ?,
                   last_sync_rev = CASE WHEN ? THEN 0 ELSE last_sync_rev END,
                   catalog_rev = CASE WHEN ? THEN 0 ELSE catalog_rev END
             WHERE singleton = 1;
            """.trimIndent()
        ).use { stmt ->
            stmt.bindText(1, serverId)
            stmt.bindText(2, serverName)
            stmt.bindText(3, serverHost)
            stmt.bindInt(4, httpPort)
            stmt.bindInt(5, if (switchedServer) 1 else 0)
            stmt.bindInt(6, if (switchedServer) 1 else 0)
            stmt.step()
        }
    }

    suspend fun clearPairedServer() = db.writeTransaction { conn ->
        conn.prepare(
            """
            UPDATE sync_state
               SET server_id = NULL,
                   server_name = NULL,
                   server_host = NULL,
                   last_sync_rev = 0,
                   catalog_rev = 0
             WHERE singleton = 1;
            """.trimIndent()
        ).use { it.step() }
        conn.prepare("DELETE FROM video_variants WHERE origin = 'server';").use { it.step() }
        conn.prepare("UPDATE videos SET in_server_catalog = 0;").use { it.step() }
        CatalogDao.reconcileOrphanedCatalogRows(conn)
    }

    // --- Watch History (§13.2) ---

    suspend fun saveWatchProgress(
        videoId: String,
        positionMs: Long,
        durationMs: Long,
        incrementWatchCount: Boolean
    ) = db.writeTransaction(notifyDirty = true) { conn ->
        val state = readSyncState(conn)
        val existing = conn.prepare(
            "SELECT video_id, position_ms, duration_ms, completed, watch_count, last_watched_at, updated_at, deleted_at, device_id, sync_rev, is_dirty FROM watch_history WHERE video_id = ?;"
        ).use { stmt ->
            stmt.bindText(1, videoId)
            if (stmt.step()) readWatchHistory(stmt) else null
        }

        val prevUpdated = existing?.updatedAt ?: 0L
        val updatedAt = nextStrictlyIncreasingTimestamp(state.clockOffsetMs, prevUpdated)
        val safePos = positionMs.coerceAtLeast(0L)
        val safeDur = durationMs.coerceAtLeast(existing?.durationMs ?: 0L)
        val completed = if (safeDur > 0 && safePos.toDouble() >= ContractConstants.WATCH_COMPLETED_RATIO * safeDur) {
            true
        } else {
            existing?.takeIf { it.deletedAt == null }?.completed == true && safePos >= (safeDur * 0.95).toLong()
        }
        val prevCount = existing?.takeIf { it.deletedAt == null }?.watchCount ?: 0
        val newCount = if (incrementWatchCount) prevCount + 1 else prevCount.coerceAtLeast(1)
        val baseRev = existing?.syncRev ?: 0L

        conn.prepare(
            """
            INSERT INTO watch_history(
                video_id, position_ms, duration_ms, completed, watch_count, last_watched_at,
                updated_at, deleted_at, device_id, sync_rev, is_dirty
            ) VALUES (?, ?, ?, ?, ?, ?, ?, NULL, ?, ?, 1)
            ON CONFLICT(video_id) DO UPDATE SET
                position_ms = excluded.position_ms,
                duration_ms = excluded.duration_ms,
                completed = excluded.completed,
                watch_count = excluded.watch_count,
                last_watched_at = excluded.last_watched_at,
                updated_at = excluded.updated_at,
                deleted_at = NULL,
                device_id = excluded.device_id,
                is_dirty = 1;
            """.trimIndent()
        ).use { stmt ->
            stmt.bindText(1, videoId)
            stmt.bindLong(2, safePos)
            stmt.bindLong(3, safeDur)
            stmt.bindInt(4, if (completed) 1 else 0)
            stmt.bindInt(5, newCount)
            stmt.bindLong(6, updatedAt)
            stmt.bindLong(7, updatedAt)
            stmt.bindText(8, state.deviceId)
            stmt.bindLong(9, baseRev)
            stmt.step()
        }
    }

    suspend fun deleteWatchHistoryItem(videoId: String) = db.writeTransaction(notifyDirty = true) { conn ->
        val state = readSyncState(conn)
        val prevUpdated = queryPreviousUpdatedAt(conn, "watch_history", "video_id = ?", listOf(videoId)) ?: return@writeTransaction
        val updatedAt = nextStrictlyIncreasingTimestamp(state.clockOffsetMs, prevUpdated)
        conn.prepare(
            "UPDATE watch_history SET updated_at = ?, deleted_at = ?, device_id = ?, is_dirty = 1 WHERE video_id = ?;"
        ).use { stmt ->
            stmt.bindLong(1, updatedAt)
            stmt.bindLong(2, updatedAt)
            stmt.bindText(3, state.deviceId)
            stmt.bindText(4, videoId)
            stmt.step()
        }
    }

    // --- Video Reactions (§14.4, §15.8 #13) ---

    suspend fun setVideoReaction(
        videoId: String,
        reaction: Int?,
        notInterested: Boolean
    ) = db.writeTransaction(notifyDirty = true) { conn ->
        val state = readSyncState(conn)
        val existing = conn.prepare(
            "SELECT video_id, reaction, not_interested, updated_at, deleted_at, device_id, sync_rev, is_dirty FROM video_reactions WHERE video_id = ?;"
        ).use { stmt ->
            stmt.bindText(1, videoId)
            if (stmt.step()) readVideoReaction(stmt) else null
        }

        val prevUpdated = existing?.updatedAt ?: 0L
        val updatedAt = nextStrictlyIncreasingTimestamp(state.clockOffsetMs, prevUpdated)
        val isTombstone = (reaction == null && !notInterested)
        val deletedAt = if (isTombstone) updatedAt else null
        val baseRev = existing?.syncRev ?: 0L

        conn.prepare(
            """
            INSERT INTO video_reactions(
                video_id, reaction, not_interested, updated_at, deleted_at, device_id, sync_rev, is_dirty
            ) VALUES (?, ?, ?, ?, ?, ?, ?, 1)
            ON CONFLICT(video_id) DO UPDATE SET
                reaction = excluded.reaction,
                not_interested = excluded.not_interested,
                updated_at = excluded.updated_at,
                deleted_at = excluded.deleted_at,
                device_id = excluded.device_id,
                is_dirty = 1;
            """.trimIndent()
        ).use { stmt ->
            stmt.bindText(1, videoId)
            if (reaction == null) stmt.bindNull(2) else stmt.bindInt(2, reaction)
            stmt.bindInt(3, if (notInterested) 1 else 0)
            stmt.bindLong(4, updatedAt)
            if (deletedAt == null) stmt.bindNull(5) else stmt.bindLong(5, deletedAt)
            stmt.bindText(6, state.deviceId)
            stmt.bindLong(7, baseRev)
            stmt.step()
        }
    }

    // --- Subscriptions (§14.4) ---

    suspend fun setChannelSubscription(channelId: String, subscribed: Boolean) = db.writeTransaction(notifyDirty = true) { conn ->
        val state = readSyncState(conn)
        val existing = conn.prepare(
            "SELECT subscribed_at, updated_at, sync_rev FROM channel_subscriptions WHERE channel_id = ?;"
        ).use { stmt ->
            stmt.bindText(1, channelId)
            if (stmt.step()) Triple(stmt.getLong(0), stmt.getLong(1), stmt.getLong(2)) else null
        }
        val updatedAt = nextStrictlyIncreasingTimestamp(state.clockOffsetMs, existing?.second ?: 0L)
        val subscribedAt = if (subscribed) updatedAt else (existing?.first ?: updatedAt)
        val deletedAt = if (subscribed) null else updatedAt
        val baseRev = existing?.third ?: 0L

        conn.prepare(
            """
            INSERT INTO channel_subscriptions(channel_id, subscribed_at, updated_at, deleted_at, device_id, sync_rev, is_dirty)
            VALUES (?, ?, ?, ?, ?, ?, 1)
            ON CONFLICT(channel_id) DO UPDATE SET
                subscribed_at = excluded.subscribed_at,
                updated_at = excluded.updated_at,
                deleted_at = excluded.deleted_at,
                device_id = excluded.device_id,
                is_dirty = 1;
            """.trimIndent()
        ).use { stmt ->
            stmt.bindText(1, channelId)
            stmt.bindLong(2, subscribedAt)
            stmt.bindLong(3, updatedAt)
            if (deletedAt == null) stmt.bindNull(4) else stmt.bindLong(4, deletedAt)
            stmt.bindText(5, state.deviceId)
            stmt.bindLong(6, baseRev)
            stmt.step()
        }
    }

    // --- Playlists & Fractional Item Positions (§14.4) ---

    suspend fun getActivePlaylists(): List<PlaylistRecord> = db.read { conn ->
        conn.prepare(
            """
            SELECT p.playlist_id, p.title, p.description, p.created_at, p.updated_at, p.deleted_at,
                   p.device_id, p.sync_rev, p.is_dirty,
                   (SELECT COUNT(*) FROM playlist_items pi WHERE pi.playlist_id = p.playlist_id AND pi.deleted_at IS NULL) AS item_cnt
            FROM playlists p
            WHERE p.deleted_at IS NULL
            ORDER BY CASE WHEN p.playlist_id = 'pl_watch_later' THEN 0 ELSE 1 END ASC,
                     p.created_at ASC;
            """.trimIndent()
        ).use { stmt ->
            buildList {
                while (stmt.step()) {
                    add(
                        PlaylistRecord(
                            playlistId = stmt.getText(0),
                            title = stmt.getText(1),
                            description = stmt.getText(2),
                            createdAt = stmt.getLong(3),
                            updatedAt = stmt.getLong(4),
                            deletedAt = if (stmt.isNull(5)) null else stmt.getLong(5),
                            deviceId = stmt.getText(6),
                            syncRev = stmt.getLong(7),
                            isDirty = stmt.getInt(8) == 1,
                            itemCount = stmt.getInt(9)
                        )
                    )
                }
            }
        }
    }

    suspend fun createPlaylist(title: String, description: String = ""): String = db.writeTransaction(notifyDirty = true) { conn ->
        val trimmed = title.trim().take(150).ifEmpty { "Playlist" }
        val desc = description.trim().take(5000)
        val state = readSyncState(conn)
        val playlistId = DeterministicIds.generatePlaylistId()
        val now = nextStrictlyIncreasingTimestamp(state.clockOffsetMs, 0L)
        conn.prepare(
            """
            INSERT INTO playlists(playlist_id, title, description, created_at, updated_at, deleted_at, device_id, sync_rev, is_dirty)
            VALUES (?, ?, ?, ?, ?, NULL, ?, 0, 1);
            """.trimIndent()
        ).use { stmt ->
            stmt.bindText(1, playlistId)
            stmt.bindText(2, trimmed)
            stmt.bindText(3, desc)
            stmt.bindLong(4, now)
            stmt.bindLong(5, now)
            stmt.bindText(6, state.deviceId)
            stmt.step()
        }
        playlistId
    }

    /**
     * §14.4 Deleting a playlist writes a tombstone on the playlist AND all its items with the same updated_at.
     */
    suspend fun deletePlaylist(playlistId: String) = db.writeTransaction(notifyDirty = true) { conn ->
        if (playlistId == ContractConstants.WATCH_LATER_PLAYLIST_ID) return@writeTransaction
        val state = readSyncState(conn)
        val maxPrev = maxOf(
            queryPreviousUpdatedAt(conn, "playlists", "playlist_id = ?", listOf(playlistId)) ?: 0L,
            conn.prepare("SELECT COALESCE(MAX(updated_at), 0) FROM playlist_items WHERE playlist_id = ?;").use {
                it.bindText(1, playlistId)
                if (it.step()) it.getLong(0) else 0L
            }
        )
        val updatedAt = nextStrictlyIncreasingTimestamp(state.clockOffsetMs, maxPrev)
        conn.prepare(
            "UPDATE playlists SET updated_at = ?, deleted_at = ?, device_id = ?, is_dirty = 1 WHERE playlist_id = ?;"
        ).use { stmt ->
            stmt.bindLong(1, updatedAt)
            stmt.bindLong(2, updatedAt)
            stmt.bindText(3, state.deviceId)
            stmt.bindText(4, playlistId)
            stmt.step()
        }
        conn.prepare(
            "UPDATE playlist_items SET updated_at = ?, deleted_at = ?, device_id = ?, is_dirty = 1 WHERE playlist_id = ? AND deleted_at IS NULL;"
        ).use { stmt ->
            stmt.bindLong(1, updatedAt)
            stmt.bindLong(2, updatedAt)
            stmt.bindText(3, state.deviceId)
            stmt.bindText(4, playlistId)
            stmt.step()
        }
    }

    suspend fun addVideoToPlaylist(playlistId: String, videoId: String) = db.writeTransaction(notifyDirty = true) { conn ->
        db.ensureWatchLaterPlaylist(conn)
        val state = readSyncState(conn)
        val existing = conn.prepare(
            "SELECT position, added_at, updated_at, deleted_at, sync_rev FROM playlist_items WHERE playlist_id = ? AND video_id = ?;"
        ).use { stmt ->
            stmt.bindText(1, playlistId)
            stmt.bindText(2, videoId)
            if (stmt.step()) {
                listOf(stmt.getDouble(0), stmt.getLong(1), stmt.getLong(2), !stmt.isNull(3), stmt.getLong(4))
            } else null
        }
        if (existing != null && existing[3] == false) {
            return@writeTransaction // Already active in playlist
        }

        val maxPos = conn.prepare(
            "SELECT MAX(position) FROM playlist_items WHERE playlist_id = ? AND deleted_at IS NULL;"
        ).use { stmt ->
            stmt.bindText(1, playlistId)
            if (stmt.step() && !stmt.isNull(0)) stmt.getDouble(0) else null
        }
        val nextPos = (maxPos ?: 0.0) + ContractConstants.PLAYLIST_POSITION_STEP
        val prevUpdated = (existing?.get(2) as? Long) ?: 0L
        val updatedAt = nextStrictlyIncreasingTimestamp(state.clockOffsetMs, prevUpdated)
        val baseRev = (existing?.get(4) as? Long) ?: 0L

        conn.prepare(
            """
            INSERT INTO playlist_items(playlist_id, video_id, position, added_at, updated_at, deleted_at, device_id, sync_rev, is_dirty)
            VALUES (?, ?, ?, ?, ?, NULL, ?, ?, 1)
            ON CONFLICT(playlist_id, video_id) DO UPDATE SET
                position = excluded.position,
                added_at = excluded.added_at,
                updated_at = excluded.updated_at,
                deleted_at = NULL,
                device_id = excluded.device_id,
                is_dirty = 1;
            """.trimIndent()
        ).use { stmt ->
            stmt.bindText(1, playlistId)
            stmt.bindText(2, videoId)
            stmt.bindDouble(3, nextPos)
            stmt.bindLong(4, updatedAt)
            stmt.bindLong(5, updatedAt)
            stmt.bindText(6, state.deviceId)
            stmt.bindLong(7, baseRev)
            stmt.step()
        }
    }

    suspend fun removeVideoFromPlaylist(playlistId: String, videoId: String) = db.writeTransaction(notifyDirty = true) { conn ->
        val state = readSyncState(conn)
        val prevUpdated = queryPreviousUpdatedAt(
            conn,
            "playlist_items",
            "playlist_id = ? AND video_id = ?",
            listOf(playlistId, videoId)
        ) ?: return@writeTransaction
        val updatedAt = nextStrictlyIncreasingTimestamp(state.clockOffsetMs, prevUpdated)
        conn.prepare(
            "UPDATE playlist_items SET updated_at = ?, deleted_at = ?, device_id = ?, is_dirty = 1 WHERE playlist_id = ? AND video_id = ?;"
        ).use { stmt ->
            stmt.bindLong(1, updatedAt)
            stmt.bindLong(2, updatedAt)
            stmt.bindText(3, state.deviceId)
            stmt.bindText(4, playlistId)
            stmt.bindText(5, videoId)
            stmt.step()
        }
    }

    /**
     * §14.4 Reorder playlist item using fractional indexing ((a + b) / 2), renumbering to 1024.0 * i if diff < 1e-9.
     */
    suspend fun movePlaylistItem(playlistId: String, videoId: String, moveUp: Boolean) = db.writeTransaction(notifyDirty = true) { conn ->
        val items = conn.prepare(
            """
            SELECT video_id, position, updated_at
            FROM playlist_items
            WHERE playlist_id = ? AND deleted_at IS NULL
            ORDER BY position ASC, video_id ASC;
            """.trimIndent()
        ).use { stmt ->
            stmt.bindText(1, playlistId)
            buildList {
                while (stmt.step()) add(Triple(stmt.getText(0), stmt.getDouble(1), stmt.getLong(2)))
            }
        }
        val idx = items.indexOfFirst { it.first == videoId }
        if (idx < 0) return@writeTransaction
        val targetIdx = if (moveUp) idx - 1 else idx + 1
        if (targetIdx !in items.indices) return@writeTransaction

        val state = readSyncState(conn)
        val reordered = items.toMutableList()
        val moved = reordered.removeAt(idx)
        reordered.add(targetIdx, moved)

        val prevPos = if (targetIdx > 0) reordered[targetIdx - 1].second else null
        val nextPos = if (targetIdx < reordered.lastIndex) reordered[targetIdx + 1].second else null

        val newPos = when {
            prevPos == null && nextPos != null -> nextPos / 2.0
            prevPos != null && nextPos == null -> prevPos + ContractConstants.PLAYLIST_POSITION_STEP
            prevPos != null && nextPos != null -> (prevPos + nextPos) / 2.0
            else -> ContractConstants.PLAYLIST_POSITION_STEP
        }

        val needsRenumber = (prevPos != null && abs(newPos - prevPos) < ContractConstants.PLAYLIST_RENUMBER_EPSILON) ||
            (nextPos != null && abs(nextPos - newPos) < ContractConstants.PLAYLIST_RENUMBER_EPSILON)

        if (needsRenumber) {
            reordered.forEachIndexed { i, item ->
                val updatedAt = nextStrictlyIncreasingTimestamp(state.clockOffsetMs, item.third)
                val pos = ContractConstants.PLAYLIST_POSITION_STEP * (i + 1)
                conn.prepare(
                    "UPDATE playlist_items SET position = ?, updated_at = ?, device_id = ?, is_dirty = 1 WHERE playlist_id = ? AND video_id = ?;"
                ).use { stmt ->
                    stmt.bindDouble(1, pos)
                    stmt.bindLong(2, updatedAt)
                    stmt.bindText(3, state.deviceId)
                    stmt.bindText(4, playlistId)
                    stmt.bindText(5, item.first)
                    stmt.step()
                }
            }
        } else {
            val updatedAt = nextStrictlyIncreasingTimestamp(state.clockOffsetMs, moved.third)
            conn.prepare(
                "UPDATE playlist_items SET position = ?, updated_at = ?, device_id = ?, is_dirty = 1 WHERE playlist_id = ? AND video_id = ?;"
            ).use { stmt ->
                stmt.bindDouble(1, newPos)
                stmt.bindLong(2, updatedAt)
                stmt.bindText(3, state.deviceId)
                stmt.bindText(4, playlistId)
                stmt.bindText(5, videoId)
                stmt.step()
            }
        }
    }

    // --- User Preferences (§14.4) ---

    suspend fun getUserPreferences(): UserPreferences = db.read { conn ->
        val records = conn.prepare(
            "SELECT pref_key, value_json, updated_at, deleted_at, device_id, sync_rev, is_dirty FROM user_preferences_sync;"
        ).use { stmt ->
            buildList {
                while (stmt.step()) add(readUserPreference(stmt))
            }
        }
        UserPreferences.fromRecords(records)
    }

    suspend fun setUserPreference(prefKey: String, valueJson: String) = db.writeTransaction(notifyDirty = true) { conn ->
        require(ContractConstants.PREF_KEY_REGEX.matches(prefKey)) { "Invalid pref_key: $prefKey" }
        val state = readSyncState(conn)
        val existing = conn.prepare(
            "SELECT updated_at, sync_rev FROM user_preferences_sync WHERE pref_key = ?;"
        ).use { stmt ->
            stmt.bindText(1, prefKey)
            if (stmt.step()) Pair(stmt.getLong(0), stmt.getLong(1)) else null
        }
        val updatedAt = nextStrictlyIncreasingTimestamp(state.clockOffsetMs, existing?.first ?: 0L)
        val baseRev = existing?.second ?: 0L
        conn.prepare(
            """
            INSERT INTO user_preferences_sync(pref_key, value_json, updated_at, deleted_at, device_id, sync_rev, is_dirty)
            VALUES (?, ?, ?, NULL, ?, ?, 1)
            ON CONFLICT(pref_key) DO UPDATE SET
                value_json = excluded.value_json,
                updated_at = excluded.updated_at,
                deleted_at = NULL,
                device_id = excluded.device_id,
                is_dirty = 1;
            """.trimIndent()
        ).use { stmt ->
            stmt.bindText(1, prefKey)
            stmt.bindText(2, valueJson)
            stmt.bindLong(3, updatedAt)
            stmt.bindText(4, state.deviceId)
            stmt.bindLong(5, baseRev)
            stmt.step()
        }
    }

    // --- Additional Sync-Safe Queries & Mutations ---

    suspend fun getAllWatchHistory(): List<WatchHistoryRecord> = db.read { conn ->
        conn.prepare(
            "SELECT video_id, position_ms, duration_ms, completed, watch_count, last_watched_at, updated_at, deleted_at, device_id, sync_rev, is_dirty FROM watch_history WHERE deleted_at IS NULL;"
        ).use { stmt ->
            buildList { while (stmt.step()) add(readWatchHistory(stmt)) }
        }
    }

    suspend fun getAllVideoReactions(): List<VideoReactionRecord> = db.read { conn ->
        conn.prepare(
            "SELECT video_id, reaction, not_interested, updated_at, deleted_at, device_id, sync_rev, is_dirty FROM video_reactions WHERE deleted_at IS NULL;"
        ).use { stmt ->
            buildList { while (stmt.step()) add(readVideoReaction(stmt)) }
        }
    }

    suspend fun getWatchLaterVideoIds(): Set<String> = db.read { conn ->
        conn.prepare(
            "SELECT video_id FROM playlist_items WHERE playlist_id = ? AND deleted_at IS NULL;"
        ).use { stmt ->
            stmt.bindText(1, ContractConstants.WATCH_LATER_PLAYLIST_ID)
            buildSet { while (stmt.step()) add(stmt.getText(0)) }
        }
    }

    suspend fun clearAllWatchHistory() = db.writeTransaction(notifyDirty = true) { conn ->
        val state = readSyncState(conn)
        val rows = conn.prepare("SELECT video_id, updated_at FROM watch_history WHERE deleted_at IS NULL;").use { stmt ->
            buildList { while (stmt.step()) add(stmt.getText(0) to stmt.getLong(1)) }
        }
        for ((videoId, prevUpdated) in rows) {
            val updatedAt = nextStrictlyIncreasingTimestamp(state.clockOffsetMs, prevUpdated)
            conn.prepare(
                "UPDATE watch_history SET updated_at = ?, deleted_at = ?, device_id = ?, is_dirty = 1 WHERE video_id = ?;"
            ).use { stmt ->
                stmt.bindLong(1, updatedAt)
                stmt.bindLong(2, updatedAt)
                stmt.bindText(3, state.deviceId)
                stmt.bindText(4, videoId)
                stmt.step()
            }
        }
    }

    suspend fun resetExpiredWatchProgress(videoIds: Set<String>) {
        if (videoIds.isEmpty()) return
        db.writeTransaction(notifyDirty = true) { conn ->
            val state = readSyncState(conn)
            for (videoId in videoIds) {
                val prevUpdated = queryPreviousUpdatedAt(conn, "watch_history", "video_id = ? AND deleted_at IS NULL AND completed = 0 AND position_ms > 0", listOf(videoId))
                    ?: continue
                val updatedAt = nextStrictlyIncreasingTimestamp(state.clockOffsetMs, prevUpdated)
                conn.prepare(
                    "UPDATE watch_history SET position_ms = 0, updated_at = ?, device_id = ?, is_dirty = 1 WHERE video_id = ?;"
                ).use { stmt ->
                    stmt.bindLong(1, updatedAt)
                    stmt.bindText(2, state.deviceId)
                    stmt.bindText(3, videoId)
                    stmt.step()
                }
            }
        }
    }

    /**
     * Resets recommendation affinity & clears all not_interested flags via valid sync mutations/tombstones.
     */
    suspend fun resetRecommendationAlgorithm() = db.writeTransaction(notifyDirty = true) { conn ->
        val state = readSyncState(conn)
        val reactions = conn.prepare(
            "SELECT video_id, reaction, not_interested, updated_at FROM video_reactions WHERE deleted_at IS NULL AND not_interested = 1;"
        ).use { stmt ->
            buildList {
                while (stmt.step()) {
                    add(
                        Triple(
                            stmt.getText(0),
                            if (stmt.isNull(1)) null else stmt.getInt(1),
                            stmt.getLong(3)
                        )
                    )
                }
            }
        }
        for ((videoId, reaction, prevUpdated) in reactions) {
            val updatedAt = nextStrictlyIncreasingTimestamp(state.clockOffsetMs, prevUpdated)
            if (reaction == null) {
                // Both reaction=null & not_interested=0 -> valid tombstone per CONTRACT.md §14.4
                conn.prepare(
                    "UPDATE video_reactions SET not_interested = 0, updated_at = ?, deleted_at = ?, device_id = ?, is_dirty = 1 WHERE video_id = ?;"
                ).use { stmt ->
                    stmt.bindLong(1, updatedAt)
                    stmt.bindLong(2, updatedAt)
                    stmt.bindText(3, state.deviceId)
                    stmt.bindText(4, videoId)
                    stmt.step()
                }
            } else {
                conn.prepare(
                    "UPDATE video_reactions SET not_interested = 0, updated_at = ?, device_id = ?, is_dirty = 1 WHERE video_id = ?;"
                ).use { stmt ->
                    stmt.bindLong(1, updatedAt)
                    stmt.bindText(2, state.deviceId)
                    stmt.bindText(3, videoId)
                    stmt.step()
                }
            }
        }

        val prevPrefUpdated = queryPreviousUpdatedAt(conn, "user_preferences_sync", "pref_key = ?", listOf("algorithm_reset_at")) ?: 0L
        val resetTs = nextStrictlyIncreasingTimestamp(state.clockOffsetMs, prevPrefUpdated)
        conn.prepare(
            """
            INSERT INTO user_preferences_sync(pref_key, value_json, updated_at, deleted_at, device_id, sync_rev, is_dirty)
            VALUES ('algorithm_reset_at', ?, ?, NULL, ?, 0, 1)
            ON CONFLICT(pref_key) DO UPDATE SET
                value_json = excluded.value_json,
                updated_at = excluded.updated_at,
                deleted_at = NULL,
                device_id = excluded.device_id,
                is_dirty = 1;
            """.trimIndent()
        ).use { stmt ->
            stmt.bindText(1, resetTs.toString())
            stmt.bindLong(2, resetTs)
            stmt.bindText(3, state.deviceId)
            stmt.step()
        }
    }

    suspend fun renamePlaylist(playlistId: String, newTitle: String, newDescription: String) = db.writeTransaction(notifyDirty = true) { conn ->
        if (playlistId == ContractConstants.WATCH_LATER_PLAYLIST_ID) return@writeTransaction
        val trimmed = newTitle.trim().take(150).ifEmpty { return@writeTransaction }
        val desc = newDescription.trim().take(5000)
        val state = readSyncState(conn)
        val prevUpdated = queryPreviousUpdatedAt(conn, "playlists", "playlist_id = ?", listOf(playlistId)) ?: return@writeTransaction
        val updatedAt = nextStrictlyIncreasingTimestamp(state.clockOffsetMs, prevUpdated)
        conn.prepare(
            "UPDATE playlists SET title = ?, description = ?, updated_at = ?, device_id = ?, is_dirty = 1 WHERE playlist_id = ?;"
        ).use { stmt ->
            stmt.bindText(1, trimmed)
            stmt.bindText(2, desc)
            stmt.bindLong(3, updatedAt)
            stmt.bindText(4, state.deviceId)
            stmt.bindText(5, playlistId)
            stmt.step()
        }
    }

    suspend fun exportAllSyncedTables(): SyncBatch = db.read { conn ->
        val wh = conn.prepare("SELECT video_id, position_ms, duration_ms, completed, watch_count, last_watched_at, updated_at, deleted_at, device_id, sync_rev, is_dirty FROM watch_history;").use { s ->
            buildList { while (s.step()) add(readWatchHistory(s)) }
        }
        val vr = conn.prepare("SELECT video_id, reaction, not_interested, updated_at, deleted_at, device_id, sync_rev, is_dirty FROM video_reactions;").use { s ->
            buildList { while (s.step()) add(readVideoReaction(s)) }
        }
        val pl = conn.prepare("SELECT playlist_id, title, description, created_at, updated_at, deleted_at, device_id, sync_rev, is_dirty FROM playlists;").use { s ->
            buildList { while (s.step()) add(readPlaylist(s)) }
        }
        val pi = conn.prepare("SELECT playlist_id, video_id, position, added_at, updated_at, deleted_at, device_id, sync_rev, is_dirty FROM playlist_items;").use { s ->
            buildList { while (s.step()) add(readPlaylistItem(s)) }
        }
        val cs = conn.prepare("SELECT channel_id, subscribed_at, updated_at, deleted_at, device_id, sync_rev, is_dirty FROM channel_subscriptions;").use { s ->
            buildList { while (s.step()) add(readChannelSubscription(s)) }
        }
        val up = conn.prepare("SELECT pref_key, value_json, updated_at, deleted_at, device_id, sync_rev, is_dirty FROM user_preferences_sync;").use { s ->
            buildList { while (s.step()) add(readUserPreference(s)) }
        }
        SyncBatch(wh, vr, pl, pi, cs, up)
    }

    suspend fun importSyncedTablesDirty(
        watchHistory: List<WatchHistoryRecord>,
        videoReactions: List<VideoReactionRecord>,
        playlists: List<PlaylistRecord>,
        playlistItems: List<PlaylistItemRecord>,
        channelSubscriptions: List<ChannelSubscriptionRecord>,
        userPreferences: List<UserPreferenceRecord>
    ) = db.writeTransaction(notifyDirty = true) { conn ->
        val state = readSyncState(conn)
        for (r in watchHistory) {
            val prev = queryPreviousUpdatedAt(conn, "watch_history", "video_id = ?", listOf(r.videoId)) ?: 0L
            val ts = nextStrictlyIncreasingTimestamp(state.clockOffsetMs, maxOf(prev, r.updatedAt))
            conn.prepare(
                """
                INSERT INTO watch_history(video_id, position_ms, duration_ms, completed, watch_count, last_watched_at, updated_at, deleted_at, device_id, sync_rev, is_dirty)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, 0, 1)
                ON CONFLICT(video_id) DO UPDATE SET
                    position_ms = excluded.position_ms, duration_ms = excluded.duration_ms, completed = excluded.completed,
                    watch_count = excluded.watch_count, last_watched_at = excluded.last_watched_at,
                    updated_at = excluded.updated_at, deleted_at = excluded.deleted_at, device_id = excluded.device_id, is_dirty = 1;
                """.trimIndent()
            ).use { s ->
                s.bindText(1, r.videoId)
                s.bindLong(2, r.positionMs)
                s.bindLong(3, r.durationMs)
                s.bindInt(4, if (r.completed) 1 else 0)
                s.bindInt(5, r.watchCount)
                s.bindLong(6, r.lastWatchedAt)
                s.bindLong(7, ts)
                if (r.deletedAt == null) s.bindNull(8) else s.bindLong(8, ts)
                s.bindText(9, state.deviceId)
                s.step()
            }
        }
        for (r in videoReactions) {
            val prev = queryPreviousUpdatedAt(conn, "video_reactions", "video_id = ?", listOf(r.videoId)) ?: 0L
            val ts = nextStrictlyIncreasingTimestamp(state.clockOffsetMs, maxOf(prev, r.updatedAt))
            conn.prepare(
                """
                INSERT INTO video_reactions(video_id, reaction, not_interested, updated_at, deleted_at, device_id, sync_rev, is_dirty)
                VALUES (?, ?, ?, ?, ?, ?, 0, 1)
                ON CONFLICT(video_id) DO UPDATE SET
                    reaction = excluded.reaction, not_interested = excluded.not_interested,
                    updated_at = excluded.updated_at, deleted_at = excluded.deleted_at, device_id = excluded.device_id, is_dirty = 1;
                """.trimIndent()
            ).use { s ->
                s.bindText(1, r.videoId)
                if (r.reaction == null) s.bindNull(2) else s.bindInt(2, r.reaction)
                s.bindInt(3, if (r.notInterested) 1 else 0)
                s.bindLong(4, ts)
                if (r.deletedAt == null) s.bindNull(5) else s.bindLong(5, ts)
                s.bindText(6, state.deviceId)
                s.step()
            }
        }
        for (r in playlists) {
            val prev = queryPreviousUpdatedAt(conn, "playlists", "playlist_id = ?", listOf(r.playlistId)) ?: 0L
            val ts = nextStrictlyIncreasingTimestamp(state.clockOffsetMs, maxOf(prev, r.updatedAt))
            conn.prepare(
                """
                INSERT INTO playlists(playlist_id, title, description, created_at, updated_at, deleted_at, device_id, sync_rev, is_dirty)
                VALUES (?, ?, ?, ?, ?, ?, ?, 0, 1)
                ON CONFLICT(playlist_id) DO UPDATE SET
                    title = excluded.title, description = excluded.description,
                    updated_at = excluded.updated_at, deleted_at = excluded.deleted_at, device_id = excluded.device_id, is_dirty = 1;
                """.trimIndent()
            ).use { s ->
                s.bindText(1, r.playlistId)
                s.bindText(2, r.title)
                s.bindText(3, r.description)
                s.bindLong(4, r.createdAt)
                s.bindLong(5, ts)
                if (r.deletedAt == null) s.bindNull(6) else s.bindLong(6, ts)
                s.bindText(7, state.deviceId)
                s.step()
            }
        }
        for (r in playlistItems) {
            val prev = queryPreviousUpdatedAt(conn, "playlist_items", "playlist_id = ? AND video_id = ?", listOf(r.playlistId, r.videoId)) ?: 0L
            val ts = nextStrictlyIncreasingTimestamp(state.clockOffsetMs, maxOf(prev, r.updatedAt))
            conn.prepare(
                """
                INSERT INTO playlist_items(playlist_id, video_id, position, added_at, updated_at, deleted_at, device_id, sync_rev, is_dirty)
                VALUES (?, ?, ?, ?, ?, ?, ?, 0, 1)
                ON CONFLICT(playlist_id, video_id) DO UPDATE SET
                    position = excluded.position, added_at = excluded.added_at,
                    updated_at = excluded.updated_at, deleted_at = excluded.deleted_at, device_id = excluded.device_id, is_dirty = 1;
                """.trimIndent()
            ).use { s ->
                s.bindText(1, r.playlistId)
                s.bindText(2, r.videoId)
                s.bindDouble(3, r.position)
                s.bindLong(4, r.addedAt)
                s.bindLong(5, ts)
                if (r.deletedAt == null) s.bindNull(6) else s.bindLong(6, ts)
                s.bindText(7, state.deviceId)
                s.step()
            }
        }
        for (r in channelSubscriptions) {
            val prev = queryPreviousUpdatedAt(conn, "channel_subscriptions", "channel_id = ?", listOf(r.channelId)) ?: 0L
            val ts = nextStrictlyIncreasingTimestamp(state.clockOffsetMs, maxOf(prev, r.updatedAt))
            conn.prepare(
                """
                INSERT INTO channel_subscriptions(channel_id, subscribed_at, updated_at, deleted_at, device_id, sync_rev, is_dirty)
                VALUES (?, ?, ?, ?, ?, 0, 1)
                ON CONFLICT(channel_id) DO UPDATE SET
                    subscribed_at = excluded.subscribed_at,
                    updated_at = excluded.updated_at, deleted_at = excluded.deleted_at, device_id = excluded.device_id, is_dirty = 1;
                """.trimIndent()
            ).use { s ->
                s.bindText(1, r.channelId)
                s.bindLong(2, r.subscribedAt)
                s.bindLong(3, ts)
                if (r.deletedAt == null) s.bindNull(4) else s.bindLong(4, ts)
                s.bindText(5, state.deviceId)
                s.step()
            }
        }
        for (r in userPreferences) {
            if (!ContractConstants.PREF_KEY_REGEX.matches(r.prefKey)) continue
            val prev = queryPreviousUpdatedAt(conn, "user_preferences_sync", "pref_key = ?", listOf(r.prefKey)) ?: 0L
            val ts = nextStrictlyIncreasingTimestamp(state.clockOffsetMs, maxOf(prev, r.updatedAt))
            conn.prepare(
                """
                INSERT INTO user_preferences_sync(pref_key, value_json, updated_at, deleted_at, device_id, sync_rev, is_dirty)
                VALUES (?, ?, ?, ?, ?, 0, 1)
                ON CONFLICT(pref_key) DO UPDATE SET
                    value_json = excluded.value_json,
                    updated_at = excluded.updated_at, deleted_at = excluded.deleted_at, device_id = excluded.device_id, is_dirty = 1;
                """.trimIndent()
            ).use { s ->
                s.bindText(1, r.prefKey)
                s.bindText(2, r.valueJson)
                s.bindLong(3, ts)
                if (r.deletedAt == null) s.bindNull(4) else s.bindLong(4, ts)
                s.bindText(5, state.deviceId)
                s.step()
            }
        }
        db.ensureWatchLaterPlaylist(conn)
    }

    // --- Dirty row extraction & Sync Response application (§15.3, §15.6, §15.7) ---

    suspend fun hasDirtyRows(): Boolean = db.read { conn ->
        val tables = listOf(
            "watch_history",
            "video_reactions",
            "playlists",
            "playlist_items",
            "channel_subscriptions",
            "user_preferences_sync"
        )
        tables.any { table ->
            conn.prepare("SELECT EXISTS(SELECT 1 FROM $table WHERE is_dirty = 1 LIMIT 1);").use { stmt ->
                stmt.step() && stmt.getInt(0) == 1
            }
        }
    }

    suspend fun collectDirtyBatch(maxRows: Int = ContractConstants.SYNC_MAX_ROWS_PER_PUSH): SyncBatch = db.read { conn ->
        var remaining = maxRows
        val wh = conn.prepare(
            "SELECT video_id, position_ms, duration_ms, completed, watch_count, last_watched_at, updated_at, deleted_at, device_id, sync_rev, is_dirty FROM watch_history WHERE is_dirty = 1 LIMIT ?;"
        ).use { stmt ->
            stmt.bindInt(1, remaining)
            buildList { while (stmt.step()) add(readWatchHistory(stmt)) }
        }
        remaining -= wh.size

        val vr = if (remaining > 0) {
            conn.prepare(
                "SELECT video_id, reaction, not_interested, updated_at, deleted_at, device_id, sync_rev, is_dirty FROM video_reactions WHERE is_dirty = 1 LIMIT ?;"
            ).use { stmt ->
                stmt.bindInt(1, remaining)
                buildList { while (stmt.step()) add(readVideoReaction(stmt)) }
            }
        } else emptyList()
        remaining -= vr.size

        val pl = if (remaining > 0) {
            conn.prepare(
                "SELECT playlist_id, title, description, created_at, updated_at, deleted_at, device_id, sync_rev, is_dirty FROM playlists WHERE is_dirty = 1 LIMIT ?;"
            ).use { stmt ->
                stmt.bindInt(1, remaining)
                buildList { while (stmt.step()) add(readPlaylist(stmt)) }
            }
        } else emptyList()
        remaining -= pl.size

        val pi = if (remaining > 0) {
            conn.prepare(
                "SELECT playlist_id, video_id, position, added_at, updated_at, deleted_at, device_id, sync_rev, is_dirty FROM playlist_items WHERE is_dirty = 1 LIMIT ?;"
            ).use { stmt ->
                stmt.bindInt(1, remaining)
                buildList { while (stmt.step()) add(readPlaylistItem(stmt)) }
            }
        } else emptyList()
        remaining -= pi.size

        val cs = if (remaining > 0) {
            conn.prepare(
                "SELECT channel_id, subscribed_at, updated_at, deleted_at, device_id, sync_rev, is_dirty FROM channel_subscriptions WHERE is_dirty = 1 LIMIT ?;"
            ).use { stmt ->
                stmt.bindInt(1, remaining)
                buildList { while (stmt.step()) add(readChannelSubscription(stmt)) }
            }
        } else emptyList()
        remaining -= cs.size

        val up = if (remaining > 0) {
            conn.prepare(
                "SELECT pref_key, value_json, updated_at, deleted_at, device_id, sync_rev, is_dirty FROM user_preferences_sync WHERE is_dirty = 1 LIMIT ?;"
            ).use { stmt ->
                stmt.bindInt(1, remaining)
                buildList { while (stmt.step()) add(readUserPreference(stmt)) }
            }
        } else emptyList()

        SyncBatch(wh, vr, pl, pi, cs, up)
    }

    /**
     * §15.6 Apply one sync response page in a single transaction, respecting dirty rows modified mid-flight.
     */
    suspend fun applySyncPage(
        rowsToApply: SyncBatch,
        pushedTimestamps: PushedKeyTimestamps,
        pushApplied: Boolean
    ) = db.writeTransaction { conn ->
        for (r in rowsToApply.watchHistory) {
            val local = conn.prepare(
                "SELECT updated_at, is_dirty FROM watch_history WHERE video_id = ?;"
            ).use { s -> s.bindText(1, r.videoId); if (s.step()) Pair(s.getLong(0), s.getInt(1) == 1) else null }
            if (shouldAcceptRemoteRow(local, pushedTimestamps.watchHistory[r.videoId], pushApplied)) {
                conn.prepare(
                    """
                    INSERT OR REPLACE INTO watch_history(
                        video_id, position_ms, duration_ms, completed, watch_count, last_watched_at,
                        updated_at, deleted_at, device_id, sync_rev, is_dirty
                    ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 0);
                    """.trimIndent()
                ).use { s ->
                    s.bindText(1, r.videoId)
                    s.bindLong(2, r.positionMs)
                    s.bindLong(3, r.durationMs)
                    s.bindInt(4, if (r.completed) 1 else 0)
                    s.bindInt(5, r.watchCount)
                    s.bindLong(6, r.lastWatchedAt)
                    s.bindLong(7, r.updatedAt)
                    if (r.deletedAt == null) s.bindNull(8) else s.bindLong(8, r.deletedAt)
                    s.bindText(9, r.deviceId)
                    s.bindLong(10, r.syncRev)
                    s.step()
                }
            }
        }

        for (r in rowsToApply.videoReactions) {
            val local = conn.prepare(
                "SELECT updated_at, is_dirty FROM video_reactions WHERE video_id = ?;"
            ).use { s -> s.bindText(1, r.videoId); if (s.step()) Pair(s.getLong(0), s.getInt(1) == 1) else null }
            if (shouldAcceptRemoteRow(local, pushedTimestamps.videoReactions[r.videoId], pushApplied)) {
                conn.prepare(
                    """
                    INSERT OR REPLACE INTO video_reactions(
                        video_id, reaction, not_interested, updated_at, deleted_at, device_id, sync_rev, is_dirty
                    ) VALUES (?, ?, ?, ?, ?, ?, ?, 0);
                    """.trimIndent()
                ).use { s ->
                    s.bindText(1, r.videoId)
                    if (r.reaction == null) s.bindNull(2) else s.bindInt(2, r.reaction)
                    s.bindInt(3, if (r.notInterested) 1 else 0)
                    s.bindLong(4, r.updatedAt)
                    if (r.deletedAt == null) s.bindNull(5) else s.bindLong(5, r.deletedAt)
                    s.bindText(6, r.deviceId)
                    s.bindLong(7, r.syncRev)
                    s.step()
                }
            }
        }

        for (r in rowsToApply.playlists) {
            val local = conn.prepare(
                "SELECT updated_at, is_dirty FROM playlists WHERE playlist_id = ?;"
            ).use { s -> s.bindText(1, r.playlistId); if (s.step()) Pair(s.getLong(0), s.getInt(1) == 1) else null }
            if (shouldAcceptRemoteRow(local, pushedTimestamps.playlists[r.playlistId], pushApplied)) {
                conn.prepare(
                    """
                    INSERT OR REPLACE INTO playlists(
                        playlist_id, title, description, created_at, updated_at, deleted_at, device_id, sync_rev, is_dirty
                    ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, 0);
                    """.trimIndent()
                ).use { s ->
                    s.bindText(1, r.playlistId)
                    s.bindText(2, r.title)
                    s.bindText(3, r.description)
                    s.bindLong(4, r.createdAt)
                    s.bindLong(5, r.updatedAt)
                    if (r.deletedAt == null) s.bindNull(6) else s.bindLong(6, r.deletedAt)
                    s.bindText(7, r.deviceId)
                    s.bindLong(8, r.syncRev)
                    s.step()
                }
            }
        }

        for (r in rowsToApply.playlistItems) {
            val key = r.playlistId to r.videoId
            val local = conn.prepare(
                "SELECT updated_at, is_dirty FROM playlist_items WHERE playlist_id = ? AND video_id = ?;"
            ).use { s ->
                s.bindText(1, r.playlistId)
                s.bindText(2, r.videoId)
                if (s.step()) Pair(s.getLong(0), s.getInt(1) == 1) else null
            }
            if (shouldAcceptRemoteRow(local, pushedTimestamps.playlistItems[key], pushApplied)) {
                conn.prepare(
                    """
                    INSERT OR REPLACE INTO playlist_items(
                        playlist_id, video_id, position, added_at, updated_at, deleted_at, device_id, sync_rev, is_dirty
                    ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, 0);
                    """.trimIndent()
                ).use { s ->
                    s.bindText(1, r.playlistId)
                    s.bindText(2, r.videoId)
                    s.bindDouble(3, r.position)
                    s.bindLong(4, r.addedAt)
                    s.bindLong(5, r.updatedAt)
                    if (r.deletedAt == null) s.bindNull(6) else s.bindLong(6, r.deletedAt)
                    s.bindText(7, r.deviceId)
                    s.bindLong(8, r.syncRev)
                    s.step()
                }
            }
        }

        for (r in rowsToApply.channelSubscriptions) {
            val local = conn.prepare(
                "SELECT updated_at, is_dirty FROM channel_subscriptions WHERE channel_id = ?;"
            ).use { s -> s.bindText(1, r.channelId); if (s.step()) Pair(s.getLong(0), s.getInt(1) == 1) else null }
            if (shouldAcceptRemoteRow(local, pushedTimestamps.channelSubscriptions[r.channelId], pushApplied)) {
                conn.prepare(
                    """
                    INSERT OR REPLACE INTO channel_subscriptions(
                        channel_id, subscribed_at, updated_at, deleted_at, device_id, sync_rev, is_dirty
                    ) VALUES (?, ?, ?, ?, ?, ?, 0);
                    """.trimIndent()
                ).use { s ->
                    s.bindText(1, r.channelId)
                    s.bindLong(2, r.subscribedAt)
                    s.bindLong(3, r.updatedAt)
                    if (r.deletedAt == null) s.bindNull(4) else s.bindLong(4, r.deletedAt)
                    s.bindText(5, r.deviceId)
                    s.bindLong(6, r.syncRev)
                    s.step()
                }
            }
        }

        for (r in rowsToApply.userPreferences) {
            val local = conn.prepare(
                "SELECT updated_at, is_dirty FROM user_preferences_sync WHERE pref_key = ?;"
            ).use { s -> s.bindText(1, r.prefKey); if (s.step()) Pair(s.getLong(0), s.getInt(1) == 1) else null }
            if (shouldAcceptRemoteRow(local, pushedTimestamps.userPreferences[r.prefKey], pushApplied)) {
                conn.prepare(
                    """
                    INSERT OR REPLACE INTO user_preferences_sync(
                        pref_key, value_json, updated_at, deleted_at, device_id, sync_rev, is_dirty
                    ) VALUES (?, ?, ?, ?, ?, ?, 0);
                    """.trimIndent()
                ).use { s ->
                    s.bindText(1, r.prefKey)
                    s.bindText(2, r.valueJson)
                    s.bindLong(3, r.updatedAt)
                    if (r.deletedAt == null) s.bindNull(4) else s.bindLong(4, r.deletedAt)
                    s.bindText(5, r.deviceId)
                    s.bindLong(6, r.syncRev)
                    s.step()
                }
            }
        }
    }

    /**
     * §15.7 After final page of full_resync_required = true, physically delete clean local rows not received from server.
     */
    suspend fun pruneUnreceivedRowsAfterFullResync(received: ReceivedSyncKeys) = db.writeTransaction { conn ->
        pruneSingleKeyTable(conn, "watch_history", "video_id", received.watchHistory)
        pruneSingleKeyTable(conn, "video_reactions", "video_id", received.videoReactions)
        pruneSingleKeyTable(conn, "playlists", "playlist_id", received.playlists)
        pruneSingleKeyTable(conn, "channel_subscriptions", "channel_id", received.channelSubscriptions)
        pruneSingleKeyTable(conn, "user_preferences_sync", "pref_key", received.userPreferences)

        val existingItems = conn.prepare(
            "SELECT playlist_id, video_id FROM playlist_items WHERE is_dirty = 0;"
        ).use { stmt ->
            buildList { while (stmt.step()) add(stmt.getText(0) to stmt.getText(1)) }
        }
        for ((pid, vid) in existingItems) {
            if ((pid to vid) !in received.playlistItems) {
                conn.prepare(
                    "DELETE FROM playlist_items WHERE playlist_id = ? AND video_id = ? AND is_dirty = 0;"
                ).use { s ->
                    s.bindText(1, pid)
                    s.bindText(2, vid)
                    s.step()
                }
            }
        }
        db.ensureWatchLaterPlaylist(conn)
    }

    /**
     * §15.7 Local tombstone purge (> 365 days, is_dirty = 0 only).
     */
    suspend fun purgeOldLocalTombstones() = db.writeTransaction { conn ->
        val state = readSyncState(conn)
        val threshold = (nowMsProvider() + state.clockOffsetMs) - ContractConstants.TOMBSTONE_RETENTION_MS
        val tables = listOf(
            "watch_history",
            "video_reactions",
            "playlists",
            "playlist_items",
            "channel_subscriptions",
            "user_preferences_sync"
        )
        for (table in tables) {
            conn.prepare(
                "DELETE FROM $table WHERE is_dirty = 0 AND deleted_at IS NOT NULL AND deleted_at < ?;"
            ).use { stmt ->
                stmt.bindLong(1, threshold)
                stmt.step()
            }
        }
    }

    private fun pruneSingleKeyTable(
        conn: SQLiteConnection,
        table: String,
        keyCol: String,
        receivedKeys: Set<String>
    ) {
        val cleanKeys = conn.prepare("SELECT $keyCol FROM $table WHERE is_dirty = 0;").use { stmt ->
            buildList { while (stmt.step()) add(stmt.getText(0)) }
        }
        for (key in cleanKeys) {
            if (key !in receivedKeys) {
                conn.prepare("DELETE FROM $table WHERE $keyCol = ? AND is_dirty = 0;").use { s ->
                    s.bindText(1, key)
                    s.step()
                }
            }
        }
    }

    private fun shouldAcceptRemoteRow(
        local: Pair<Long, Boolean>?,
        pushedUpdatedAt: Long?,
        pushApplied: Boolean
    ): Boolean {
        if (local == null) return true
        val (localUpdatedAt, localIsDirty) = local
        if (!localIsDirty) return true
        return pushApplied && pushedUpdatedAt != null && pushedUpdatedAt == localUpdatedAt
    }

    /**
     * §15.2.4 Clock-corrected strictly increasing updated_at.
     */
    fun nextStrictlyIncreasingTimestamp(clockOffsetMs: Long, previousUpdatedAt: Long): Long {
        val correctedNow = nowMsProvider() + clockOffsetMs
        return maxOf(correctedNow, previousUpdatedAt + 1L)
    }

    private fun queryPreviousUpdatedAt(
        conn: SQLiteConnection,
        table: String,
        whereClause: String,
        args: List<String>
    ): Long? {
        return conn.prepare("SELECT updated_at FROM $table WHERE $whereClause;").use { stmt ->
            args.forEachIndexed { idx, v -> stmt.bindText(idx + 1, v) }
            if (stmt.step()) stmt.getLong(0) else null
        }
    }

    private fun readSyncState(conn: SQLiteConnection): SyncStateRecord {
        return conn.prepare(
            """
            SELECT device_id, server_id, server_name, server_host, http_port, last_sync_rev,
                   catalog_rev, clock_offset_ms, clock_offset_measured_at, last_sync_at, last_discovery_at
            FROM sync_state WHERE singleton = 1;
            """.trimIndent()
        ).use { stmt ->
            require(stmt.step()) { "sync_state singleton row missing" }
            SyncStateRecord(
                deviceId = stmt.getText(0),
                serverId = if (stmt.isNull(1)) null else stmt.getText(1),
                serverName = if (stmt.isNull(2)) null else stmt.getText(2),
                serverHost = if (stmt.isNull(3)) null else stmt.getText(3),
                httpPort = stmt.getInt(4),
                lastSyncRev = stmt.getLong(5),
                catalogRev = stmt.getLong(6),
                clockOffsetMs = stmt.getLong(7),
                clockOffsetMeasuredAt = if (stmt.isNull(8)) null else stmt.getLong(8),
                lastSyncAt = if (stmt.isNull(9)) null else stmt.getLong(9),
                lastDiscoveryAt = if (stmt.isNull(10)) null else stmt.getLong(10)
            )
        }
    }

    companion object {
        fun readWatchHistory(stmt: SQLiteStatement): WatchHistoryRecord = WatchHistoryRecord(
            videoId = stmt.getText(0),
            positionMs = stmt.getLong(1),
            durationMs = stmt.getLong(2),
            completed = stmt.getInt(3) == 1,
            watchCount = stmt.getInt(4),
            lastWatchedAt = stmt.getLong(5),
            updatedAt = stmt.getLong(6),
            deletedAt = if (stmt.isNull(7)) null else stmt.getLong(7),
            deviceId = stmt.getText(8),
            syncRev = stmt.getLong(9),
            isDirty = stmt.getInt(10) == 1
        )

        fun readVideoReaction(stmt: SQLiteStatement): VideoReactionRecord = VideoReactionRecord(
            videoId = stmt.getText(0),
            reaction = if (stmt.isNull(1)) null else stmt.getInt(1),
            notInterested = stmt.getInt(2) == 1,
            updatedAt = stmt.getLong(3),
            deletedAt = if (stmt.isNull(4)) null else stmt.getLong(4),
            deviceId = stmt.getText(5),
            syncRev = stmt.getLong(6),
            isDirty = stmt.getInt(7) == 1
        )

        fun readPlaylist(stmt: SQLiteStatement): PlaylistRecord = PlaylistRecord(
            playlistId = stmt.getText(0),
            title = stmt.getText(1),
            description = stmt.getText(2),
            createdAt = stmt.getLong(3),
            updatedAt = stmt.getLong(4),
            deletedAt = if (stmt.isNull(5)) null else stmt.getLong(5),
            deviceId = stmt.getText(6),
            syncRev = stmt.getLong(7),
            isDirty = stmt.getInt(8) == 1
        )

        fun readPlaylistItem(stmt: SQLiteStatement): PlaylistItemRecord = PlaylistItemRecord(
            playlistId = stmt.getText(0),
            videoId = stmt.getText(1),
            position = stmt.getDouble(2),
            addedAt = stmt.getLong(3),
            updatedAt = stmt.getLong(4),
            deletedAt = if (stmt.isNull(5)) null else stmt.getLong(5),
            deviceId = stmt.getText(6),
            syncRev = stmt.getLong(7),
            isDirty = stmt.getInt(8) == 1
        )

        fun readChannelSubscription(stmt: SQLiteStatement): ChannelSubscriptionRecord = ChannelSubscriptionRecord(
            channelId = stmt.getText(0),
            subscribedAt = stmt.getLong(1),
            updatedAt = stmt.getLong(2),
            deletedAt = if (stmt.isNull(3)) null else stmt.getLong(3),
            deviceId = stmt.getText(4),
            syncRev = stmt.getLong(5),
            isDirty = stmt.getInt(6) == 1
        )

        fun readUserPreference(stmt: SQLiteStatement): UserPreferenceRecord = UserPreferenceRecord(
            prefKey = stmt.getText(0),
            valueJson = stmt.getText(1),
            updatedAt = stmt.getLong(2),
            deletedAt = if (stmt.isNull(3)) null else stmt.getLong(3),
            deviceId = stmt.getText(4),
            syncRev = stmt.getLong(5),
            isDirty = stmt.getInt(6) == 1
        )
    }
}

data class SyncBatch(
    val watchHistory: List<WatchHistoryRecord> = emptyList(),
    val videoReactions: List<VideoReactionRecord> = emptyList(),
    val playlists: List<PlaylistRecord> = emptyList(),
    val playlistItems: List<PlaylistItemRecord> = emptyList(),
    val channelSubscriptions: List<ChannelSubscriptionRecord> = emptyList(),
    val userPreferences: List<UserPreferenceRecord> = emptyList()
) {
    val totalCount: Int
        get() = watchHistory.size + videoReactions.size + playlists.size +
            playlistItems.size + channelSubscriptions.size + userPreferences.size

    fun toPushedTimestamps(): PushedKeyTimestamps = PushedKeyTimestamps(
        watchHistory = watchHistory.associate { it.videoId to it.updatedAt },
        videoReactions = videoReactions.associate { it.videoId to it.updatedAt },
        playlists = playlists.associate { it.playlistId to it.updatedAt },
        playlistItems = playlistItems.associate { (it.playlistId to it.videoId) to it.updatedAt },
        channelSubscriptions = channelSubscriptions.associate { it.channelId to it.updatedAt },
        userPreferences = userPreferences.associate { it.prefKey to it.updatedAt }
    )
}

data class PushedKeyTimestamps(
    val watchHistory: Map<String, Long> = emptyMap(),
    val videoReactions: Map<String, Long> = emptyMap(),
    val playlists: Map<String, Long> = emptyMap(),
    val playlistItems: Map<Pair<String, String>, Long> = emptyMap(),
    val channelSubscriptions: Map<String, Long> = emptyMap(),
    val userPreferences: Map<String, Long> = emptyMap()
)

class ReceivedSyncKeys {
    val watchHistory = mutableSetOf<String>()
    val videoReactions = mutableSetOf<String>()
    val playlists = mutableSetOf<String>()
    val playlistItems = mutableSetOf<Pair<String, String>>()
    val channelSubscriptions = mutableSetOf<String>()
    val userPreferences = mutableSetOf<String>()

    fun record(batch: SyncBatch) {
        batch.watchHistory.forEach { watchHistory.add(it.videoId) }
        batch.videoReactions.forEach { videoReactions.add(it.videoId) }
        batch.playlists.forEach { playlists.add(it.playlistId) }
        batch.playlistItems.forEach { playlistItems.add(it.playlistId to it.videoId) }
        batch.channelSubscriptions.forEach { channelSubscriptions.add(it.channelId) }
        batch.userPreferences.forEach { userPreferences.add(it.prefKey) }
    }
}
