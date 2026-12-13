package com.example

import com.example.core.ContractConstants
import com.example.core.DeterministicIds
import com.example.data.db.CatalogDao
import com.example.data.db.OneTubeDatabase
import com.example.data.db.SyncDao
import com.example.data.model.ChannelRecord
import com.example.data.model.VideoRecord
import com.example.data.model.VideoVariantRecord
import com.example.data.security.PairTokenStore
import com.example.domain.YtdlpCodec
import com.example.domain.YtdlpCommandGenerator
import com.example.network.LanDiscoveryClient
import com.example.network.OneTubeApiClient
import com.example.ui.components.FormatUtils
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.nio.file.Files

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ContractEdgeCasesTest {

    private class MemoryTokenStore : PairTokenStore {
        private var token: String? = null
        override fun getToken(): String? = token
        override fun saveToken(token: String) { this.token = token }
        override fun clearToken() { this.token = null }
    }

    @Test
    fun ytdlpNeverUsesPlaylistFallbackExpressionAndMatchesExactTemplates() {
        val singleCmd = YtdlpCommandGenerator.buildFullCommand(
            url = "https://www.youtube.com/watch?v=dQw4w9WgXcQ",
            maxHeight = 720,
            codec = YtdlpCodec.VP9
        )
        val playlistCmd = YtdlpCommandGenerator.buildFullCommand(
            url = "https://www.youtube.com/playlist?list=PLabcdef123456",
            maxHeight = 720,
            codec = YtdlpCodec.VP9
        )

        assertFalse("Must never use %(playlist_title|Videos)s", singleCmd.contains("%(playlist_title|Videos)s"))
        assertFalse("Must never use %(playlist_title|Videos)s", playlistCmd.contains("%(playlist_title|Videos)s"))
        assertTrue(singleCmd.contains("-o \"%(uploader)s/%(title)s [%(id)s].%(ext)s\""))
        assertTrue(playlistCmd.contains("-o \"%(uploader)s/%(playlist_title)s/%(playlist_index)02d - %(title)s [%(id)s].%(ext)s\""))
    }

    @Test
    fun walCheckpointTruncateAndTombstonePurgeNeverDeletesDirtyTombstones() = runBlocking {
        val tempDir = Files.createTempDirectory("onetube_wal_purge_test").toFile()
        try {
            var fakeNow = 2_000_000_000_000L
            val db = OneTubeDatabase(File(tempDir, "onetube.db").absolutePath)
            val syncDao = SyncDao(db) { fakeNow }

            val oldTs = fakeNow - ContractConstants.TOMBSTONE_RETENTION_MS - 10_000L
            val freshTs = fakeNow - 1_000_000L

            db.writeTransaction { conn ->
                val deviceId = conn.prepare("SELECT device_id FROM sync_state WHERE singleton = 1;").use {
                    it.step(); it.getText(0)
                }
                // 1) Old clean tombstone -> MUST be purged
                conn.prepare(
                    "INSERT INTO video_reactions(video_id, reaction, not_interested, updated_at, deleted_at, device_id, sync_rev, is_dirty) VALUES ('yt_oldclean001', NULL, 0, ?, ?, ?, 1, 0);"
                ).use { s -> s.bindLong(1, oldTs); s.bindLong(2, oldTs); s.bindText(3, deviceId); s.step() }

                // 2) Old DIRTY tombstone -> MUST NEVER be purged
                conn.prepare(
                    "INSERT INTO video_reactions(video_id, reaction, not_interested, updated_at, deleted_at, device_id, sync_rev, is_dirty) VALUES ('yt_olddirty001', NULL, 0, ?, ?, ?, 1, 1);"
                ).use { s -> s.bindLong(1, oldTs); s.bindLong(2, oldTs); s.bindText(3, deviceId); s.step() }

                // 3) Fresh clean tombstone -> MUST survive
                conn.prepare(
                    "INSERT INTO video_reactions(video_id, reaction, not_interested, updated_at, deleted_at, device_id, sync_rev, is_dirty) VALUES ('yt_freshcln001', NULL, 0, ?, ?, ?, 1, 0);"
                ).use { s -> s.bindLong(1, freshTs); s.bindLong(2, freshTs); s.bindText(3, deviceId); s.step() }
            }

            syncDao.purgeOldLocalTombstones()
            db.checkpointWalTruncate()

            val remaining = db.read { conn ->
                conn.prepare("SELECT video_id FROM video_reactions;").use { s ->
                    buildSet { while (s.step()) add(s.getText(0)) }
                }
            }

            assertFalse("Old clean tombstone must be purged", "yt_oldclean001" in remaining)
            assertTrue("Old dirty tombstone must NEVER be purged", "yt_olddirty001" in remaining)
            assertTrue("Fresh clean tombstone must be preserved", "yt_freshcln001" in remaining)

            db.close()
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun serverSwitchKeepsLocalAndDownloadVariantsAndMarksAllSixSyncTablesDirty() = runBlocking {
        val db = OneTubeDatabase(":memory:")
        val syncDao = SyncDao(db)
        val now = System.currentTimeMillis()

        // Pair initial server A
        syncDao.savePairedServer("srv-aaa", "Server A", "192.168.1.10", 8765)
        syncDao.updateCatalogRev(42L)
        syncDao.updateSyncCompleted(19L, now)

        val chId = DeterministicIds.computeChannelId("TestChannel")
        db.writeTransaction { conn ->
            CatalogDao.upsertChannel(conn, ChannelRecord(chId, "TestChannel", "testchannel", null, 42L, now, now))
            // Server-only video
            CatalogDao.upsertServerVideo(
                conn,
                VideoRecord(
                    videoId = "yt_srvonly0001", channelId = chId, title = "Server Only",
                    addedAt = now, updatedAt = now, catalogRev = 42L, inServerCatalog = true
                )
            )
            CatalogDao.upsertVariant(
                conn,
                VideoVariantRecord("srv_v1", "yt_srvonly0001", "server", null, null, null, "mkv", 1280, 720, sizeBytes = 1000L)
            )
            // Video with both server & download variant
            CatalogDao.upsertServerVideo(
                conn,
                VideoRecord(
                    videoId = "yt_dlkeep00001", channelId = chId, title = "Downloaded Copy",
                    addedAt = now, updatedAt = now, catalogRev = 42L, inServerCatalog = true
                )
            )
            CatalogDao.upsertVariant(
                conn,
                VideoVariantRecord("srv_v2", "yt_dlkeep00001", "server", null, null, null, "mkv", 1280, 720, sizeBytes = 1000L)
            )
            CatalogDao.upsertVariant(
                conn,
                VideoVariantRecord("dl_v2", "yt_dlkeep00001", "download", null, null, "/tmp/v2.mkv", "mkv", 1280, 720, sizeBytes = 1000L)
            )
            // Local SAF video
            CatalogDao.upsertLocalVideo(
                conn,
                VideoRecord(
                    videoId = "yt_localkeep01", channelId = chId, title = "Local SAF",
                    addedAt = now, updatedAt = now, inLocalIndex = true
                )
            )
            CatalogDao.upsertVariant(
                conn,
                VideoVariantRecord("loc_v3", "yt_localkeep01", "local", "rt_1", "TestChannel/a.mkv", "content://a", "mkv", 1280, 720, sizeBytes = 1000L)
            )
        }

        // Seed rows in all 6 sync tables and mark them clean (is_dirty = 0, sync_rev = 19)
        syncDao.saveWatchProgress("yt_localkeep01", 10_000L, 60_000L, incrementWatchCount = true)
        syncDao.setVideoReaction("yt_localkeep01", 1, false)
        val plId = syncDao.createPlaylist("My List")
        syncDao.addVideoToPlaylist(plId, "yt_localkeep01")
        syncDao.setChannelSubscription(chId, true)
        syncDao.setUserPreference("theme", "\"dark\"")
        db.writeTransaction { conn ->
            for (t in listOf("watch_history", "video_reactions", "playlists", "playlist_items", "channel_subscriptions", "user_preferences_sync")) {
                conn.prepare("UPDATE $t SET is_dirty = 0, sync_rev = 19;").use { it.step() }
            }
        }

        // Switch to Server B (§5.5)
        syncDao.savePairedServer("srv-bbb", "Server B", "192.168.1.20", 8765)

        val state = syncDao.getSyncState()
        assertEquals(0L, state.lastSyncRev)
        assertEquals(0L, state.catalogRev)

        val variantsAfter = db.read { conn ->
            conn.prepare("SELECT variant_id FROM video_variants;").use { s ->
                buildSet { while (s.step()) add(s.getText(0)) }
            }
        }
        assertFalse("Server variants must be removed", "srv_v1" in variantsAfter || "srv_v2" in variantsAfter)
        assertTrue("Download variant must survive server switch", "dl_v2" in variantsAfter)
        assertTrue("Local SAF variant must survive server switch", "loc_v3" in variantsAfter)

        // All rows in all 6 sync tables must now have is_dirty = 1 and sync_rev = 0
        db.read { conn ->
            for (t in listOf("watch_history", "video_reactions", "playlists", "playlist_items", "channel_subscriptions", "user_preferences_sync")) {
                val nonDirty = conn.prepare("SELECT COUNT(*) FROM $t WHERE is_dirty != 1 OR sync_rev != 0;").use {
                    it.step(); it.getInt(0)
                }
                assertEquals("All rows in $t must be marked is_dirty=1, sync_rev=0", 0, nonDirty)
            }
        }
        db.close()
    }

    @Test
    fun playlistDeleteTombstonesAllItemsWithExactSameTimestampAndFractionalIndexingRenumbers() = runBlocking {
        val db = OneTubeDatabase(":memory:")
        val syncDao = SyncDao(db)

        val plId = syncDao.createPlaylist("Queue")
        syncDao.addVideoToPlaylist(plId, "yt_aaaaaaaaaa1")
        syncDao.addVideoToPlaylist(plId, "yt_aaaaaaaaaa2")
        syncDao.addVideoToPlaylist(plId, "yt_aaaaaaaaaa3")

        // Verify initial +1024.0 spacing
        val initialPositions = db.read { conn ->
            conn.prepare("SELECT video_id, position FROM playlist_items WHERE playlist_id = ? ORDER BY position ASC;").use { s ->
                s.bindText(1, plId)
                buildList { while (s.step()) add(s.getText(0) to s.getDouble(1)) }
            }
        }
        assertEquals(listOf("yt_aaaaaaaaaa1" to 1024.0, "yt_aaaaaaaaaa2" to 2048.0, "yt_aaaaaaaaaa3" to 3072.0), initialPositions)

        // Move item 3 up -> midpoint (1024 + 2048) / 2 = 1536.0
        syncDao.movePlaylistItem(plId, "yt_aaaaaaaaaa3", moveUp = true)
        val afterMid = db.read { conn ->
            conn.prepare("SELECT position FROM playlist_items WHERE playlist_id = ? AND video_id = 'yt_aaaaaaaaaa3';").use { s ->
                s.bindText(1, plId); s.step(); s.getDouble(0)
            }
        }
        assertEquals(1536.0, afterMid, 1e-6)

        // Force tiny gap < 1e-9 between items 1 and 3 and move item 2 between them -> triggers 1024.0 * i renumber
        db.writeTransaction { conn ->
            conn.prepare("UPDATE playlist_items SET position = 100.0 WHERE playlist_id = ? AND video_id = 'yt_aaaaaaaaaa1';").use { s -> s.bindText(1, plId); s.step() }
            conn.prepare("UPDATE playlist_items SET position = 100.0000000005 WHERE playlist_id = ? AND video_id = 'yt_aaaaaaaaaa3';").use { s -> s.bindText(1, plId); s.step() }
            conn.prepare("UPDATE playlist_items SET position = 200.0 WHERE playlist_id = ? AND video_id = 'yt_aaaaaaaaaa2';").use { s -> s.bindText(1, plId); s.step() }
        }
        syncDao.movePlaylistItem(plId, "yt_aaaaaaaaaa2", moveUp = true)
        val renumbered = db.read { conn ->
            conn.prepare("SELECT position FROM playlist_items WHERE playlist_id = ? ORDER BY position ASC;").use { s ->
                s.bindText(1, plId)
                buildList { while (s.step()) add(s.getDouble(0)) }
            }
        }
        assertEquals(listOf(1024.0, 2048.0, 3072.0), renumbered)

        // Deleting playlist tombstones playlist and all its items with EXACT same updated_at
        syncDao.deletePlaylist(plId)
        val (plUpdated, plDeleted) = db.read { conn ->
            conn.prepare("SELECT updated_at, deleted_at FROM playlists WHERE playlist_id = ?;").use { s ->
                s.bindText(1, plId); s.step(); s.getLong(0) to s.getLong(1)
            }
        }
        assertEquals(plUpdated, plDeleted)
        val itemTimestamps = db.read { conn ->
            conn.prepare("SELECT updated_at, deleted_at FROM playlist_items WHERE playlist_id = ?;").use { s ->
                s.bindText(1, plId)
                buildList { while (s.step()) add(s.getLong(0) to s.getLong(1)) }
            }
        }
        assertEquals(3, itemTimestamps.size)
        for ((u, d) in itemTimestamps) {
            assertEquals("Item updated_at must equal playlist deletion updated_at", plUpdated, u)
            assertEquals("Item deleted_at must equal playlist deletion updated_at", plUpdated, d)
        }
        db.close()
    }

    @Test
    fun reactionClearingWritesTombstoneWatchRulesChannelNaturalSortAndLowBandwidthUrl() = runBlocking {
        val db = OneTubeDatabase(":memory:")
        val syncDao = SyncDao(db)

        // Reaction tombstone when both reaction and not_interested are cleared
        syncDao.setVideoReaction("yt_react000001", 1, false)
        syncDao.setVideoReaction("yt_react000001", null, false)
        val (reactUpdated, reactDeleted) = db.read { conn ->
            conn.prepare("SELECT updated_at, deleted_at FROM video_reactions WHERE video_id = 'yt_react000001';").use { s ->
                s.step()
                s.getLong(0) to (if (s.isNull(1)) null else s.getLong(1))
            }
        }
        assertNotNull("Clearing both reaction and not_interested must write tombstone", reactDeleted)
        assertEquals(reactUpdated, reactDeleted)

        // Watch progress rules: watch_count + 1 only on new start; completed >= 0.95 * duration
        syncDao.saveWatchProgress("yt_watch000001", 10_000L, 100_000L, incrementWatchCount = true)
        syncDao.saveWatchProgress("yt_watch000001", 50_000L, 100_000L, incrementWatchCount = false) // resume/tick
        val mid = syncDao.getAllWatchHistory().first { it.videoId == "yt_watch000001" }
        assertEquals(1, mid.watchCount)
        assertFalse(mid.completed)

        syncDao.saveWatchProgress("yt_watch000001", 95_000L, 100_000L, incrementWatchCount = false)
        val done = syncDao.getAllWatchHistory().first { it.videoId == "yt_watch000001" }
        assertEquals(1, done.watchCount)
        assertTrue("Position >= 95% must mark completed = true", done.completed)

        // Natural sort on channel display name for identical channel_id (§9.3 / §8.7)
        val chId = DeterministicIds.computeChannelId("CaseOh")
        val now = System.currentTimeMillis()
        db.writeTransaction { conn ->
            CatalogDao.upsertChannel(conn, ChannelRecord(chId, "caseoh", "caseoh", null, 0L, now, now))
            CatalogDao.upsertChannel(conn, ChannelRecord(chId, "CaseOh", "caseoh", null, 0L, now, now))
        }
        val storedName = db.read { conn ->
            conn.prepare("SELECT name FROM channels WHERE channel_id = ?;").use { s ->
                s.bindText(1, chId); s.step(); s.getText(0)
            }
        }
        assertEquals("Natural sort prefers 'CaseOh' over 'caseoh'", "CaseOh", storedName)

        // Deterministic fallback avatar color (safe even across arbitrary channel IDs)
        val c1 = FormatUtils.avatarColorForChannelId(chId)
        val c2 = FormatUtils.avatarColorForChannelId(chId)
        assertEquals(c1, c2)

        // Low-bandwidth ?max_height=240 and ?max_height=360 URLs
        val api = OneTubeApiClient(syncDao, MemoryTokenStore(), LanDiscoveryClient(null))
        val url240 = api.buildStreamUrl("169.254.10.2", 8765, "yt_watch000001", variantId = null, maxHeight = 240)
        val url360 = api.buildStreamUrl("169.254.10.2", 8765, "yt_watch000001", variantId = null, maxHeight = 360)
        assertEquals("http://169.254.10.2:8765/api/v1/stream/yt_watch000001?max_height=240", url240)
        assertEquals("http://169.254.10.2:8765/api/v1/stream/yt_watch000001?max_height=360", url360)

        val nullDeletedAfterReactivate = run {
            syncDao.setVideoReaction("yt_react000001", -1, false)
            db.read { conn ->
                conn.prepare("SELECT deleted_at FROM video_reactions WHERE video_id = 'yt_react000001';").use { s ->
                    s.step(); if (s.isNull(0)) null else s.getLong(0)
                }
            }
        }
        assertNull(nullDeletedAfterReactivate)
        db.close()
    }
}
