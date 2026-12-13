package com.example.sync

import com.example.core.ContractConstants
import com.example.data.model.PlaylistRecord
import com.example.data.model.VideoReactionRecord
import com.example.data.model.WatchHistoryRecord
import kotlin.math.abs

enum class ConflictOutcome {
    ACCEPTED,
    MERGED,
    REJECTED
}

data class ResolutionResult<T>(
    val outcome: ConflictOutcome,
    val winningRow: T
)

/**
 * Exact normative 3-way conflict resolution logic per CONTRACT.md §15.2, §15.5, §15.7.
 * Used for deterministic verification of all 13 mandatory sync test scenarios (§15.8).
 */
object ThreeWayConflictResolver {

    /**
     * §15.2.5 Clamp client updated_at (and deleted_at) if > serverNow + 300000 ms.
     */
    fun clampFutureTimestamp(updatedAt: Long, deletedAt: Long?, serverNowMs: Long): Pair<Long, Long?> {
        val clamped = if (updatedAt > serverNowMs + ContractConstants.SERVER_FUTURE_CLOCK_LIMIT_MS) {
            serverNowMs
        } else {
            updatedAt
        }
        val clampedDel = if (deletedAt != null) clamped else null
        return clamped to clampedDel
    }

    /**
     * §15.7 Determine whether full_resync_required must be true.
     */
    fun isFullResyncRequired(
        lastSyncRev: Long,
        minTombstoneRev: Long,
        globalRev: Long
    ): Boolean {
        return (lastSyncRev > 0L && lastSyncRev < minTombstoneRev) || (lastSyncRev > globalRev)
    }

    /**
     * §15.3 Validate video_reactions active row invariant.
     */
    fun isValidVideoReactionRow(row: VideoReactionRecord): Boolean {
        if (row.deletedAt != null && row.deletedAt != row.updatedAt) return false
        if (row.reaction != null && row.reaction != 1 && row.reaction != -1) return false
        if (row.deletedAt == null && row.reaction == null && !row.notInterested) return false
        return true
    }

    /**
     * §15.5 Resolve conflict for watch_history (supports Step 5 60s position-merge).
     */
    fun resolveWatchHistory(
        clientRow: WatchHistoryRecord,
        serverRow: WatchHistoryRecord?,
        serverNowMs: Long,
        nextRev: () -> Long
    ): ResolutionResult<WatchHistoryRecord> {
        val (clampedUp, clampedDel) = clampFutureTimestamp(clientRow.updatedAt, clientRow.deletedAt, serverNowMs)
        val c = clientRow.copy(updatedAt = clampedUp, deletedAt = clampedDel)

        // Step 1: S does not exist
        if (serverRow == null) {
            return ResolutionResult(ConflictOutcome.ACCEPTED, c.copy(syncRev = nextRev(), isDirty = false))
        }
        // Step 2: Fast-forward (S.sync_rev == base)
        if (serverRow.syncRev == c.syncRev) {
            return ResolutionResult(ConflictOutcome.ACCEPTED, c.copy(syncRev = nextRev(), isDirty = false))
        }

        val cTomb = c.deletedAt != null
        val sTomb = serverRow.deletedAt != null

        // Step 3: Both tombstone
        if (cTomb && sTomb) {
            return if (c.updatedAt > serverRow.updatedAt) {
                ResolutionResult(ConflictOutcome.ACCEPTED, c.copy(syncRev = nextRev(), isDirty = false))
            } else {
                ResolutionResult(ConflictOutcome.REJECTED, serverRow)
            }
        }

        // Step 4: Exactly one tombstone
        if (cTomb != sTomb) {
            val tomb = if (cTomb) c else serverRow
            val active = if (cTomb) serverRow else c
            val tombWins = tomb.updatedAt >= active.updatedAt
            val clientWins = if (tombWins) cTomb else !cTomb
            return if (clientWins) {
                ResolutionResult(ConflictOutcome.ACCEPTED, c.copy(syncRev = nextRev(), isDirty = false))
            } else {
                ResolutionResult(ConflictOutcome.REJECTED, serverRow)
            }
        }

        // Step 5: Both active, watch_history, and abs(C.updated_at - S.updated_at) <= 60000
        if (abs(c.updatedAt - serverRow.updatedAt) <= ContractConstants.WATCH_HISTORY_MERGE_WINDOW_MS) {
            val mergedUpdatedAt = maxOf(c.updatedAt, serverRow.updatedAt)
            val mergedDeviceId = when {
                c.updatedAt > serverRow.updatedAt -> c.deviceId
                serverRow.updatedAt > c.updatedAt -> serverRow.deviceId
                else -> maxOf(c.deviceId, serverRow.deviceId)
            }
            val merged = WatchHistoryRecord(
                videoId = c.videoId,
                positionMs = maxOf(c.positionMs, serverRow.positionMs),
                durationMs = maxOf(c.durationMs, serverRow.durationMs),
                completed = c.completed || serverRow.completed,
                watchCount = maxOf(c.watchCount, serverRow.watchCount),
                lastWatchedAt = maxOf(c.lastWatchedAt, serverRow.lastWatchedAt),
                updatedAt = mergedUpdatedAt,
                deletedAt = null,
                deviceId = mergedDeviceId,
                syncRev = nextRev(),
                isDirty = false
            )
            return ResolutionResult(ConflictOutcome.MERGED, merged)
        }

        // Step 6: LWW (highest updated_at, tie-breaker lexicographically largest device_id)
        val clientWins = (c.updatedAt > serverRow.updatedAt) ||
            (c.updatedAt == serverRow.updatedAt && c.deviceId > serverRow.deviceId)
        return if (clientWins) {
            ResolutionResult(ConflictOutcome.ACCEPTED, c.copy(syncRev = nextRev(), isDirty = false))
        } else {
            ResolutionResult(ConflictOutcome.REJECTED, serverRow)
        }
    }

    /**
     * §15.5 Resolve conflict for generic LWW / tombstone table (e.g. playlists).
     */
    fun resolvePlaylist(
        clientRow: PlaylistRecord,
        serverRow: PlaylistRecord?,
        serverNowMs: Long,
        nextRev: () -> Long
    ): ResolutionResult<PlaylistRecord> {
        val (clampedUp, clampedDel) = clampFutureTimestamp(clientRow.updatedAt, clientRow.deletedAt, serverNowMs)
        val c = clientRow.copy(updatedAt = clampedUp, deletedAt = clampedDel)

        if (serverRow == null) {
            return ResolutionResult(ConflictOutcome.ACCEPTED, c.copy(syncRev = nextRev(), isDirty = false))
        }
        if (serverRow.syncRev == c.syncRev) {
            return ResolutionResult(ConflictOutcome.ACCEPTED, c.copy(syncRev = nextRev(), isDirty = false))
        }
        val cTomb = c.deletedAt != null
        val sTomb = serverRow.deletedAt != null
        if (cTomb && sTomb) {
            return if (c.updatedAt > serverRow.updatedAt) {
                ResolutionResult(ConflictOutcome.ACCEPTED, c.copy(syncRev = nextRev(), isDirty = false))
            } else {
                ResolutionResult(ConflictOutcome.REJECTED, serverRow)
            }
        }
        if (cTomb != sTomb) {
            val tomb = if (cTomb) c else serverRow
            val active = if (cTomb) serverRow else c
            val tombWins = tomb.updatedAt >= active.updatedAt
            val clientWins = if (tombWins) cTomb else !cTomb
            return if (clientWins) {
                ResolutionResult(ConflictOutcome.ACCEPTED, c.copy(syncRev = nextRev(), isDirty = false))
            } else {
                ResolutionResult(ConflictOutcome.REJECTED, serverRow)
            }
        }
        val clientWins = (c.updatedAt > serverRow.updatedAt) ||
            (c.updatedAt == serverRow.updatedAt && c.deviceId > serverRow.deviceId)
        return if (clientWins) {
            ResolutionResult(ConflictOutcome.ACCEPTED, c.copy(syncRev = nextRev(), isDirty = false))
        } else {
            ResolutionResult(ConflictOutcome.REJECTED, serverRow)
        }
    }
}
