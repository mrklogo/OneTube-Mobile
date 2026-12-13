package com.example.sync

import com.example.core.ContractConstants
import com.example.data.db.CatalogDao
import com.example.data.db.OneTubeDatabase
import com.example.data.db.ReceivedSyncKeys
import com.example.data.db.SyncBatch
import com.example.data.db.SyncDao
import com.example.data.security.PairTokenStore
import com.example.network.ApiResult
import com.example.network.OneTubeApiClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

sealed class ServerConnectionStatus {
    data object Unpaired : ServerConnectionStatus()
    data class Online(val serverName: String, val serverHost: String) : ServerConnectionStatus()
    data class Offline(val serverName: String?) : ServerConnectionStatus()
    data object VersionUnsupported : ServerConnectionStatus()
    data object AuthRevoked : ServerConnectionStatus()
}

/**
 * Coordinates catalog delta pulls (§7.8) and paginated 3-way sync (§15)
 * with debounce, periodic foreground sync, and single-flight execution.
 */
class SyncEngine(
    private val db: OneTubeDatabase,
    private val syncDao: SyncDao,
    private val apiClient: OneTubeApiClient,
    private val tokenStore: PairTokenStore,
    private val appScope: CoroutineScope,
    private val nowMsProvider: () -> Long = { System.currentTimeMillis() }
) {
    private val syncMutex = Mutex()
    private var debounceJob: Job? = null
    private var periodicJob: Job? = null

    private val _connectionStatus = MutableStateFlow<ServerConnectionStatus>(ServerConnectionStatus.Unpaired)
    val connectionStatus: StateFlow<ServerConnectionStatus> = _connectionStatus.asStateFlow()

    private val _isSyncing = MutableStateFlow(false)
    val isSyncing: StateFlow<Boolean> = _isSyncing.asStateFlow()

    init {
        // §15.6 Debounce 10 seconds after local dirty writes
        appScope.launch {
            var first = true
            db.dirtyChangeTick.collect {
                if (first) {
                    first = false
                    return@collect
                }
                scheduleDebouncedSync()
            }
        }
    }

    fun startForegroundPeriodicSync() {
        periodicJob?.cancel()
        periodicJob = appScope.launch {
            syncAll()
            while (isActive) {
                delay(ContractConstants.SYNC_FOREGROUND_INTERVAL_MS)
                syncAll()
            }
        }
    }

    fun stopForegroundPeriodicSync() {
        periodicJob?.cancel()
        periodicJob = null
    }

    fun onEnterBackground() {
        stopForegroundPeriodicSync()
        appScope.launch {
            try {
                // §15.6 best-effort sync on background
                runCatching { syncAll() }
                // §15.7 purge >365d clean local tombstones even while offline
                runCatching { syncDao.purgeOldLocalTombstones() }
            } finally {
                // §14.1 WAL checkpoint TRUNCATE always runs on process ON_STOP
                db.checkpointWalTruncate()
            }
        }
    }

    fun markAuthRevoked() {
        _connectionStatus.value = ServerConnectionStatus.AuthRevoked
    }

    fun markVersionUnsupported() {
        _connectionStatus.value = ServerConnectionStatus.VersionUnsupported
    }

    fun scheduleDebouncedSync() {
        debounceJob?.cancel()
        debounceJob = appScope.launch {
            delay(ContractConstants.SYNC_DEBOUNCE_MS)
            syncAll()
        }
    }

    suspend fun syncAll(): Boolean = syncMutex.withLock {
        val state = syncDao.getSyncState()
        val token = tokenStore.getToken()
        val host = state.serverHost
        if (state.serverId == null || host.isNullOrBlank() || token.isNullOrBlank()) {
            if (_connectionStatus.value != ServerConnectionStatus.AuthRevoked) {
                _connectionStatus.value = ServerConnectionStatus.Unpaired
            }
            return@withLock false
        }

        _isSyncing.value = true
        try {
            // §4.5.7 Startup / sync health check with automatic IP rediscovery on connect failure
            var activeHost = host
            var healthRes = apiClient.checkHealth(activeHost, state.httpPort, includeAuthHeaders = true)
            if (healthRes is ApiResult.NetworkError && healthRes.isConnectionFailure) {
                val rediscovered = apiClient.attemptSilentRediscoveryIfAllowed(failedHost = activeHost)
                if (rediscovered != null) {
                    activeHost = rediscovered
                    healthRes = apiClient.checkHealth(activeHost, state.httpPort, includeAuthHeaders = true)
                }
            }

            when (healthRes) {
                is ApiResult.Success -> {
                    when (healthRes.data.auth) {
                        "invalid", "revoked" -> {
                            tokenStore.clearToken()
                            _connectionStatus.value = ServerConnectionStatus.AuthRevoked
                            return@withLock false
                        }
                        "version_unsupported" -> {
                            _connectionStatus.value = ServerConnectionStatus.VersionUnsupported
                            return@withLock false
                        }
                        else -> {
                            _connectionStatus.value = ServerConnectionStatus.Online(
                                serverName = healthRes.data.name,
                                serverHost = activeHost
                            )
                        }
                    }
                }
                is ApiResult.HttpError -> {
                    if (healthRes.httpCode == 426) {
                        _connectionStatus.value = ServerConnectionStatus.VersionUnsupported
                    } else {
                        _connectionStatus.value = ServerConnectionStatus.Offline(state.serverName)
                    }
                    return@withLock false
                }
                is ApiResult.NetworkError -> {
                    _connectionStatus.value = ServerConnectionStatus.Offline(state.serverName)
                    return@withLock false
                }
            }

            val catalogOk = syncCatalogInternal()
            val userSyncOk = syncUserDataInternal()
            syncDao.purgeOldLocalTombstones()
            catalogOk && userSyncOk
        } finally {
            _isSyncing.value = false
        }
    }

    /**
     * §7.8 Paginated catalog sync with full_refresh_required and 410 cursor_expired handling.
     */
    private suspend fun syncCatalogInternal(): Boolean {
        var attempts = 0
        while (attempts < 2) {
            attempts++
            val state = syncDao.getSyncState()
            val since = state.catalogRev
            var cursor: String? = null
            var snapshotRev = since
            var isFullRefresh = (since == 0L)
            val seenVideoIds = mutableSetOf<String>()
            var cursorExpired = false

            while (true) {
                when (val res = apiClient.fetchCatalogPage(since = since, cursor = cursor)) {
                    is ApiResult.Success -> {
                        val page = res.data
                        snapshotRev = page.catalogRev
                        if (page.fullRefreshRequired) {
                            isFullRefresh = true
                        }
                        db.writeTransaction { conn ->
                            for (ch in page.channels) {
                                CatalogDao.upsertChannel(conn, ch)
                            }
                            for (v in page.videos) {
                                seenVideoIds.add(v.videoId)
                                CatalogDao.upsertServerVideo(conn, v)
                            }
                            if (!isFullRefresh) {
                                for (removedId in page.removedVideoIds) {
                                    conn.prepare("DELETE FROM video_variants WHERE video_id = ? AND origin = 'server';").use {
                                        it.bindText(1, removedId)
                                        it.step()
                                    }
                                    conn.prepare("UPDATE videos SET in_server_catalog = 0 WHERE video_id = ?;").use {
                                        it.bindText(1, removedId)
                                        it.step()
                                    }
                                }
                                CatalogDao.reconcileOrphanedCatalogRows(conn)
                            }
                        }
                        if (page.nextCursor == null) {
                            break
                        }
                        cursor = page.nextCursor
                    }
                    is ApiResult.HttpError -> {
                        if (res.httpCode == 410 && res.errorCode == "cursor_expired") {
                            cursorExpired = true
                            break
                        }
                        if (res.httpCode == 401) {
                            _connectionStatus.value = ServerConnectionStatus.AuthRevoked
                        } else if (res.httpCode == 426) {
                            _connectionStatus.value = ServerConnectionStatus.VersionUnsupported
                        }
                        return false
                    }
                    is ApiResult.NetworkError -> {
                        _connectionStatus.value = ServerConnectionStatus.Offline(state.serverName)
                        return false
                    }
                }
            }

            if (cursorExpired) continue

            // §7.8.7 After final page: prune unseen server-catalog rows if full refresh, then commit catalog_rev
            if (isFullRefresh) {
                db.writeTransaction { conn ->
                    val existingServerIds = conn.prepare(
                        "SELECT video_id FROM videos WHERE in_server_catalog = 1;"
                    ).use { stmt ->
                        buildList { while (stmt.step()) add(stmt.getText(0)) }
                    }
                    for (vid in existingServerIds) {
                        if (vid !in seenVideoIds) {
                            conn.prepare("DELETE FROM video_variants WHERE video_id = ? AND origin = 'server';").use {
                                it.bindText(1, vid)
                                it.step()
                            }
                            conn.prepare("UPDATE videos SET in_server_catalog = 0 WHERE video_id = ?;").use {
                                it.bindText(1, vid)
                                it.step()
                            }
                        }
                    }
                    CatalogDao.reconcileOrphanedCatalogRows(conn)
                }
            }
            syncDao.updateCatalogRev(snapshotRev)
            return true
        }
        return false
    }

    /**
     * §15.3–§15.7 Paginated 3-way user data sync.
     * Repeats immediately if dirty rows remain after committing a cycle.
     */
    private suspend fun syncUserDataInternal(): Boolean {
        var maxCycles = 10
        while (maxCycles-- > 0) {
            val state = syncDao.getSyncState()
            val lastSyncRev = state.lastSyncRev
            val dirtyBatch = syncDao.collectDirtyBatch(ContractConstants.SYNC_MAX_ROWS_PER_PUSH)
            val pushedTimestamps = dirtyBatch.toPushedTimestamps()

            var cursor: String? = null
            var firstPage = true
            var snapshotRev = lastSyncRev
            var fullResync = false
            var cursorExpired = false
            val receivedKeys = ReceivedSyncKeys()

            while (true) {
                val changesToSend = if (firstPage) dirtyBatch else SyncBatch()
                when (val res = apiClient.postSync(lastSyncRev = lastSyncRev, cursor = cursor, changes = changesToSend)) {
                    is ApiResult.Success -> {
                        val page = res.data
                        snapshotRev = page.serverRev
                        if (page.fullResyncRequired) {
                            fullResync = true
                        }
                        if (page.pushApplied && page.pushResults.totalCount > 0) {
                            syncDao.applySyncPage(
                                rowsToApply = page.pushResults,
                                pushedTimestamps = pushedTimestamps,
                                pushApplied = true
                            )
                            receivedKeys.record(page.pushResults)
                        }
                        if (page.changes.totalCount > 0) {
                            syncDao.applySyncPage(
                                rowsToApply = page.changes,
                                pushedTimestamps = pushedTimestamps,
                                pushApplied = page.pushApplied
                            )
                            receivedKeys.record(page.changes)
                        }
                        firstPage = false
                        if (page.nextCursor == null) {
                            break
                        }
                        cursor = page.nextCursor
                    }
                    is ApiResult.HttpError -> {
                        if (res.httpCode == 410 && res.errorCode == "cursor_expired") {
                            // Restart from current lastSyncRev in outer loop
                            cursorExpired = true
                            break
                        }
                        return false
                    }
                    is ApiResult.NetworkError -> {
                        _connectionStatus.value = ServerConnectionStatus.Offline(state.serverName)
                        return false
                    }
                }
            }

            if (cursorExpired) continue

            if (fullResync) {
                syncDao.pruneUnreceivedRowsAfterFullResync(receivedKeys)
            }
            syncDao.updateSyncCompleted(snapshotRev, nowMsProvider())

            // §15.6 / §15.7.5 If dirty rows remain, immediately start next sync cycle
            if (!syncDao.hasDirtyRows()) {
                return true
            }
        }
        return true
    }
}
