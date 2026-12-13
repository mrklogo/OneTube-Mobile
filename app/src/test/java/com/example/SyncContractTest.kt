package com.example

import com.example.core.ContractConstants
import com.example.core.DeterministicIds
import com.example.data.db.CatalogDao
import com.example.data.db.OneTubeDatabase
import com.example.data.db.ReceivedSyncKeys
import com.example.data.db.SyncBatch
import com.example.data.db.SyncDao
import com.example.data.model.ChannelRecord
import com.example.data.model.PlaylistRecord
import com.example.data.model.VideoReactionRecord
import com.example.data.model.VideoRecord
import com.example.data.model.WatchHistoryRecord
import com.example.sync.ConflictOutcome
import com.example.sync.ThreeWayConflictResolver
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.floor

/**
 * Covers all 13 mandatory sync test scenarios in CONTRACT.md §15.8 plus bundled SQLite FTS5 & schema checks.
 */
class SyncContractTest {

    private val devA = "11111111-1111-4111-8111-111111111111"
    private val devB = "22222222-2222-4222-8222-222222222222"

    @Test
    fun scenario1_fastForwardAcceptsEvenWithSmallerTimestamp() {
        var rev = 10L
        val server = PlaylistRecord("pl_1", "ServerTitle", "", 100L, 5000L, null, devB, syncRev = 10L)
        val client = PlaylistRecord("pl_1", "ClientTitle", "", 100L, 4000L, null, devA, syncRev = 10L)
        val res = ThreeWayConflictResolver.resolvePlaylist(client, server, serverNowMs = 6000L) { ++rev }
        assertEquals(ConflictOutcome.ACCEPTED, res.outcome)
        assertEquals("ClientTitle", res.winningRow.title)
        assertEquals(11L, res.winningRow.syncRev)
    }

    @Test
    fun scenario2_lwwAndDeviceIdTieBreaker() {
        var rev = 20L
        val server = PlaylistRecord("pl_1", "ServerTitle", "", 100L, 2000L, null, devA, syncRev = 20L)
        val clientNewer = PlaylistRecord("pl_1", "ClientNewer", "", 100L, 2500L, null, devA, syncRev = 10L)
        val res1 = ThreeWayConflictResolver.resolvePlaylist(clientNewer, server, serverNowMs = 3000L) { ++rev }
        assertEquals(ConflictOutcome.ACCEPTED, res1.outcome)
        assertEquals("ClientNewer", res1.winningRow.title)

        // Equal updated_at: lexicographically largest device_id (devB > devA) wins
        val clientTieWin = PlaylistRecord("pl_1", "ClientTieWin", "", 100L, 2000L, null, devB, syncRev = 10L)
        val res2 = ThreeWayConflictResolver.resolvePlaylist(clientTieWin, server, serverNowMs = 3000L) { ++rev }
        assertEquals(ConflictOutcome.ACCEPTED, res2.outcome)
        assertEquals(devB, res2.winningRow.deviceId)
    }

    @Test
    fun scenario3_and_4_tombstoneBeatsOlderAndSimultaneousUpdate() {
        var rev = 30L
        val serverActive = PlaylistRecord("pl_1", "Active", "", 100L, 900L, null, devA, syncRev = 30L)
        val clientTomb = PlaylistRecord("pl_1", "Active", "", 100L, 1000L, deletedAt = 1000L, devB, syncRev = 20L)
        val res3 = ThreeWayConflictResolver.resolvePlaylist(clientTomb, serverActive, serverNowMs = 2000L) { ++rev }
        assertEquals(ConflictOutcome.ACCEPTED, res3.outcome)
        assertEquals(1000L, res3.winningRow.deletedAt)

        // Simultaneous delete (t=1000) vs active update (t=1000): tombstone wins
        val serverSimul = PlaylistRecord("pl_1", "Active", "", 100L, 1000L, null, devB, syncRev = 30L)
        val clientSimulTomb = PlaylistRecord("pl_1", "Active", "", 100L, 1000L, deletedAt = 1000L, devA, syncRev = 20L)
        val res4 = ThreeWayConflictResolver.resolvePlaylist(clientSimulTomb, serverSimul, serverNowMs = 2000L) { ++rev }
        assertEquals(ConflictOutcome.ACCEPTED, res4.outcome)
        assertNotNull(res4.winningRow.deletedAt)
    }

    @Test
    fun scenario5_recreationResurrectsTombstone() {
        var rev = 40L
        val serverTomb = PlaylistRecord("pl_1", "Old", "", 100L, 1000L, deletedAt = 1000L, devA, syncRev = 40L)
        val clientResurrect = PlaylistRecord("pl_1", "Reborn", "", 100L, 1500L, deletedAt = null, devB, syncRev = 20L)
        val res = ThreeWayConflictResolver.resolvePlaylist(clientResurrect, serverTomb, serverNowMs = 2000L) { ++rev }
        assertEquals(ConflictOutcome.ACCEPTED, res.outcome)
        assertNull(res.winningRow.deletedAt)
        assertEquals("Reborn", res.winningRow.title)
    }

    @Test
    fun scenario6_and_7_watchHistoryWithinAndOutside60sWindow() {
        var rev = 50L
        val serverWh = WatchHistoryRecord("yt_dQw4w9WgXcQ", 64000L, 213000L, false, 2, 100_000L, 100_000L, null, devA, 50L)
        val clientNear = WatchHistoryRecord("yt_dQw4w9WgXcQ", 61000L, 213000L, false, 3, 120_000L, 120_000L, null, devB, 40L)
        val resMerged = ThreeWayConflictResolver.resolveWatchHistory(clientNear, serverWh, serverNowMs = 130_000L) { ++rev }
        assertEquals(ConflictOutcome.MERGED, resMerged.outcome)
        assertEquals(64000L, resMerged.winningRow.positionMs)
        assertEquals(3, resMerged.winningRow.watchCount)

        // Outside 60s window (> 60000 ms diff) -> LWW (client at 200_000 wins with its own position 61000)
        val clientFar = WatchHistoryRecord("yt_dQw4w9WgXcQ", 61000L, 213000L, false, 3, 200_000L, 200_000L, null, devB, 40L)
        val resLww = ThreeWayConflictResolver.resolveWatchHistory(clientFar, serverWh, serverNowMs = 210_000L) { ++rev }
        assertEquals(ConflictOutcome.ACCEPTED, resLww.outcome)
        assertEquals(61000L, resLww.winningRow.positionMs)
    }

    @Test
    fun scenario8_and_9_clockOffsetAndFutureClamp() = runTest {
        // Scenario 8: client clock 10 minutes behind server; measured offset brings written updated_at within RTT of server_time
        val serverTime = 1_800_000_000_000L
        val clientBehindNow = serverTime - 600_000L
        val rtt = 40L
        val localMid = clientBehindNow + floor(rtt / 2.0).toLong()
        val offset = serverTime - localMid

        val db = OneTubeDatabase(":memory:")
        try {
            val syncDao = SyncDao(db, nowMsProvider = { clientBehindNow + rtt })
            syncDao.updateClockOffset(offset, clientBehindNow + rtt)
            syncDao.saveWatchProgress("yt_dQw4w9WgXcQ", 10_000L, 213_000L, incrementWatchCount = true)
            val dirty = syncDao.collectDirtyBatch()
            val writtenUpdatedAt = dirty.watchHistory.single().updatedAt
            assertTrue(kotlin.math.abs(writtenUpdatedAt - serverTime) <= rtt)
        } finally {
            db.close()
        }

        // Scenario 9: future clock > serverNow + 300000 clamped to serverNow
        val (clamped, _) = ThreeWayConflictResolver.clampFutureTimestamp(
            updatedAt = serverTime + 500_000L,
            deletedAt = null,
            serverNowMs = serverTime
        )
        assertEquals(serverTime, clamped)
    }

    @Test
    fun scenario10_11_12_13_fullResyncServerSwitchReactionsAndFts5() = runTest {
        // Scenario 10: full_resync_required predicate & local DB pruning of clean rows
        assertTrue(ThreeWayConflictResolver.isFullResyncRequired(lastSyncRev = 500L, minTombstoneRev = 1200L, globalRev = 5000L))
        assertFalse(ThreeWayConflictResolver.isFullResyncRequired(lastSyncRev = 0L, minTombstoneRev = 1200L, globalRev = 5000L))

        val db = OneTubeDatabase(":memory:")
        try {
            val catalogDao = CatalogDao(db)
            val syncDao = SyncDao(db)

            // Seed channel + video and verify FTS5 search (§14.3)
            db.writeTransaction { conn ->
                CatalogDao.upsertChannel(
                    conn,
                    ChannelRecord("ch_8ff2483f2fbaa6c8", "Rick Astley", "rick astley", null, 1L, 1000L, 1000L)
                )
                CatalogDao.upsertServerVideo(
                    conn,
                    VideoRecord(
                        videoId = "yt_dQw4w9WgXcQ",
                        channelId = "ch_8ff2483f2fbaa6c8",
                        title = "Never Gonna Give You Up",
                        durationMs = 213_000L,
                        addedAt = 1000L,
                        updatedAt = 1000L,
                        inServerCatalog = true
                    )
                )
            }
            val searchHits = catalogDao.searchVideos("never give")
            assertEquals(1, searchHits.size)
            assertEquals("yt_dQw4w9WgXcQ", searchHits.single().video.videoId)

            // Scenario 10 full resync clean prune preserves dirty rows and drops missing clean rows
            syncDao.applySyncPage(
                rowsToApply = SyncBatch(
                    watchHistory = listOf(
                        WatchHistoryRecord("yt_dQw4w9WgXcQ", 5000L, 213_000L, false, 1, 1000L, 1000L, null, devA, 10L)
                    )
                ),
                pushedTimestamps = SyncBatch().toPushedTimestamps(),
                pushApplied = false
            )
            syncDao.pruneUnreceivedRowsAfterFullResync(ReceivedSyncKeys())
            assertTrue(catalogDao.getWatchHistoryVideos().isEmpty())

            // Scenario 11 pagination batch limit enforcement
            val plId = syncDao.createPlaylist("My List", "")
            syncDao.addVideoToPlaylist(plId, "yt_dQw4w9WgXcQ")
            val limitedBatch = syncDao.collectDirtyBatch(maxRows = 1)
            assertEquals(1, limitedBatch.totalCount)

            // Scenario 12 server switch (§5.5) resets last_sync_rev=0, catalog_rev=0, marks all rows dirty with sync_rev=0
            syncDao.savePairedServer("6f1c2d3e-4b5a-4c7d-8e9f-0a1b2c3d4e5f", "Server 1", "192.168.1.10")
            syncDao.updateSyncCompleted(99L, 2000L)
            syncDao.updateCatalogRev(55L)
            syncDao.savePairedServer("7a2b3c4d-5e6f-4a8b-9c0d-1e2f3a4b5c6d", "Server 2", "192.168.1.20")
            val afterSwitch = syncDao.getSyncState()
            assertEquals(0L, afterSwitch.lastSyncRev)
            assertEquals(0L, afterSwitch.catalogRev)
            assertTrue(syncDao.hasDirtyRows())

            // Scenario 13: video_reactions with not_interested=true and reaction=null is valid; clearing both writes tombstone
            syncDao.setVideoReaction("loc_eeeb18c26532dbd9", reaction = null, notInterested = true)
            val activeReaction = syncDao.collectDirtyBatch().videoReactions.single { it.videoId == "loc_eeeb18c26532dbd9" }
            assertNull(activeReaction.reaction)
            assertTrue(activeReaction.notInterested)
            assertNull(activeReaction.deletedAt)
            assertTrue(ThreeWayConflictResolver.isValidVideoReactionRow(activeReaction))

            syncDao.setVideoReaction("loc_eeeb18c26532dbd9", reaction = null, notInterested = false)
            val tombReaction = syncDao.collectDirtyBatch().videoReactions.single { it.videoId == "loc_eeeb18c26532dbd9" }
            assertNotNull(tombReaction.deletedAt)
            assertEquals(tombReaction.updatedAt, tombReaction.deletedAt)

            val invalidActiveReaction = VideoReactionRecord("loc_eeeb18c26532dbd9", null, false, 3000L, null, devA, 0L)
            assertFalse(ThreeWayConflictResolver.isValidVideoReactionRow(invalidActiveReaction))
        } finally {
            db.close()
        }
    }
}
