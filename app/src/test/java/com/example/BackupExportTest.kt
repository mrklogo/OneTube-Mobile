package com.example

import com.example.data.backup.BackupRestoreManager
import com.example.data.db.OneTubeDatabase
import com.example.data.db.SyncDao
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.nio.file.Files

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class BackupExportTest {

    @Test
    fun sqliteVacuumIntoBackupAndIntegrityCheckRestoreRoundTrip() = runBlocking {
        val tempDir = Files.createTempDirectory("onetube_backup_test").toFile()
        try {
            val dbFile = File(tempDir, "onetube.db")
            val backupFile = File(tempDir, "backup.db")
            val corruptFile = File(tempDir, "corrupt.db")
            corruptFile.writeText("not a valid sqlite database")

            val db = OneTubeDatabase(dbFile.absolutePath)
            val syncDao = SyncDao(db)
            val backupMgr = BackupRestoreManager(db, syncDao)

            // Seed a user playlist and preference
            val playlistId = syncDao.createPlaylist("Offline Mix", "Roadtrip")
            syncDao.setUserPreference("theme", "\"dark\"")

            // Export safe VACUUM INTO backup
            assertTrue(backupMgr.createSqliteBackupToFile(backupFile))
            assertTrue(backupFile.exists() && backupFile.length() > 0L)

            // Corrupt file must fail integrity check & be rejected
            assertFalse(backupMgr.verifySqliteIntegrity(corruptFile))
            assertFalse(backupMgr.restoreSqliteFromFile(corruptFile))

            // Delete playlist in live DB, then restore from verified backup
            syncDao.deletePlaylist(playlistId)
            assertTrue(syncDao.getActivePlaylists().none { it.playlistId == playlistId })

            assertTrue(backupMgr.verifySqliteIntegrity(backupFile))
            assertTrue(backupMgr.restoreSqliteFromFile(backupFile))

            val restoredPlaylists = syncDao.getActivePlaylists()
            assertTrue(
                "Restored DB should contain backed up playlist",
                restoredPlaylists.any { it.playlistId == playlistId }
            )

            // Open JSON export + import marks imported rows is_dirty = 1
            val json = backupMgr.exportOpenJsonString()
            val db2 = OneTubeDatabase(File(tempDir, "onetube_import.db").absolutePath)
            val syncDao2 = SyncDao(db2)
            val backupMgr2 = BackupRestoreManager(db2, syncDao2)
            val importedCount = backupMgr2.importOpenJsonString(json)
            assertTrue("Should import records", importedCount > 0)
            assertTrue(
                "Imported playlist must be active",
                syncDao2.getActivePlaylists().any { it.playlistId == playlistId }
            )
            val dirty = syncDao2.collectDirtyBatch()
            assertTrue(
                "Imported records must be queued with is_dirty = 1",
                dirty.playlists.any { it.playlistId == playlistId }
            )

            db.close()
            db2.close()
        } finally {
            tempDir.deleteRecursively()
        }
    }
}
