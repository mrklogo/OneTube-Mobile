package com.example.data.db

import androidx.sqlite.SQLiteConnection
import androidx.sqlite.SQLiteDriver
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.execSQL
import com.example.core.ContractConstants
import com.example.core.DeterministicIds
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.Closeable
import java.io.File

/**
 * Bundled SQLite (≥ 3.45 via androidx.sqlite:sqlite-bundled) database engine for OneTube.
 * Enforces §14.1 PRAGMAs, WAL checkpoint on background/close, and serialized transactions.
 */
class OneTubeDatabase(
    private val dbPath: String,
    private val driver: SQLiteDriver = BundledSQLiteDriver()
) : Closeable {

    private val mutex = Mutex()
    private var connection: SQLiteConnection

    private val _dataVersion = MutableStateFlow(0L)
    val dataVersion: StateFlow<Long> = _dataVersion.asStateFlow()

    private val _dirtyChangeTick = MutableStateFlow(0L)
    val dirtyChangeTick: StateFlow<Long> = _dirtyChangeTick.asStateFlow()

    init {
        if (dbPath != ":memory:") {
            File(dbPath).parentFile?.mkdirs()
        }
        connection = driver.open(dbPath)
        OneTubeSchema.applyConnectionPragmas(connection)
        OneTubeSchema.initializeSchemaIfNeeded(connection)
        ensureInitialSingletonRows()
    }

    private fun ensureInitialSingletonRows() {
        val hasSyncState = connection.prepare("SELECT COUNT(*) FROM sync_state WHERE singleton = 1;").use { stmt ->
            stmt.step() && stmt.getInt(0) > 0
        }
        if (!hasSyncState) {
            val deviceId = DeterministicIds.generateUuidV4()
            connection.prepare(
                """
                INSERT INTO sync_state(singleton, device_id, http_port, last_sync_rev, catalog_rev, clock_offset_ms)
                VALUES (1, ?, ?, 0, 0, 0);
                """.trimIndent()
            ).use { stmt ->
                stmt.bindText(1, deviceId)
                stmt.bindInt(2, ContractConstants.HTTP_PORT)
                stmt.step()
            }
        }
        ensureWatchLaterPlaylist(connection)
    }

    fun ensureWatchLaterPlaylist(conn: SQLiteConnection) {
        val exists = conn.prepare("SELECT COUNT(*) FROM playlists WHERE playlist_id = ?;").use { stmt ->
            stmt.bindText(1, ContractConstants.WATCH_LATER_PLAYLIST_ID)
            stmt.step() && stmt.getInt(0) > 0
        }
        if (!exists) {
            val deviceId = conn.prepare("SELECT device_id FROM sync_state WHERE singleton = 1;").use { stmt ->
                if (stmt.step()) stmt.getText(0) else DeterministicIds.generateUuidV4()
            }
            val now = System.currentTimeMillis()
            conn.prepare(
                """
                INSERT INTO playlists(playlist_id, title, description, created_at, updated_at, deleted_at, device_id, sync_rev, is_dirty)
                VALUES (?, ?, '', ?, ?, NULL, ?, 0, 0);
                """.trimIndent()
            ).use { stmt ->
                stmt.bindText(1, ContractConstants.WATCH_LATER_PLAYLIST_ID)
                stmt.bindText(2, ContractConstants.WATCH_LATER_DEFAULT_TITLE)
                stmt.bindLong(3, now)
                stmt.bindLong(4, now)
                stmt.bindText(5, deviceId)
                stmt.step()
            }
        }
    }

    suspend fun <T> read(block: (SQLiteConnection) -> T): T = withContext(Dispatchers.IO) {
        mutex.withLock {
            block(connection)
        }
    }

    suspend fun <T> writeTransaction(
        notifyDirty: Boolean = false,
        block: (SQLiteConnection) -> T
    ): T = withContext(Dispatchers.IO) {
        val result = mutex.withLock {
            connection.execSQL("BEGIN IMMEDIATE;")
            try {
                val r = block(connection)
                connection.execSQL("COMMIT;")
                r
            } catch (t: Throwable) {
                runCatching { connection.execSQL("ROLLBACK;") }
                throw t
            }
        }
        _dataVersion.value += 1L
        if (notifyDirty) {
            _dirtyChangeTick.value += 1L
        }
        result
    }

    /**
     * §14.1 WAL checkpoint on backgrounding and clean shutdown.
     */
    suspend fun checkpointWalTruncate() = withContext(Dispatchers.IO) {
        mutex.withLock {
            runCatching {
                connection.prepare("PRAGMA wal_checkpoint(TRUNCATE);").use { stmt ->
                    stmt.step()
                }
            }
        }
    }

    fun checkpointWalTruncateBlocking() {
        runCatching {
            connection.prepare("PRAGMA wal_checkpoint(TRUNCATE);").use { stmt ->
                stmt.step()
            }
        }
    }

    /**
     * Safe live SQLite backup via VACUUM INTO (never raw file copy).
     */
    suspend fun vacuumInto(targetPath: String) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val escaped = targetPath.replace("'", "''")
            connection.execSQL("VACUUM INTO '$escaped';")
        }
    }

    /**
     * Atomically replaces the live database file with a verified backup file after closing WAL.
     */
    suspend fun replaceDatabaseFromVerifiedFile(verifiedBackupFile: File): Boolean = withContext(Dispatchers.IO) {
        if (dbPath == ":memory:") return@withContext false
        val ok = mutex.withLock {
            runCatching {
                checkpointWalTruncateBlocking()
                connection.close()
                val target = File(dbPath)
                File("$dbPath-wal").delete()
                File("$dbPath-shm").delete()
                verifiedBackupFile.copyTo(target, overwrite = true)
                connection = driver.open(dbPath)
                OneTubeSchema.applyConnectionPragmas(connection)
                OneTubeSchema.initializeSchemaIfNeeded(connection)
                ensureInitialSingletonRows()
                true
            }.getOrDefault(false)
        }
        if (ok) {
            _dataVersion.value += 1L
        }
        ok
    }

    override fun close() {
        checkpointWalTruncateBlocking()
        connection.close()
    }
}
