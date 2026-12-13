package com.example

import android.app.Application
import android.content.Context
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import coil.ImageLoader
import com.example.core.ContractConstants
import com.example.data.backup.BackupRestoreManager
import com.example.data.db.CatalogDao
import com.example.data.db.OneTubeDatabase
import com.example.data.db.SyncDao
import com.example.data.preferences.LocalAppSettingsStore
import com.example.data.security.AndroidKeystoreTokenStore
import com.example.data.security.PairTokenStore
import com.example.download.OneTokCacheManager
import com.example.download.OneTubeDownloadManager
import com.example.network.LanDiscoveryClient
import com.example.network.OneTubeApiClient
import com.example.network.OneTubeNetworkMonitor
import com.example.player.OneTubePlayerController
import com.example.scanner.SafLocalScanner
import com.example.sync.SyncEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Manual constructor-injection container holding application singletons,
 * including the shared OneTubePlayerController used by both UI overlay and MediaSessionService.
 */
class AppContainer(context: Context) {

    val appContext: Context = context.applicationContext
    val appScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    val database: OneTubeDatabase = OneTubeDatabase(
        dbPath = appContext.getDatabasePath(ContractConstants.DB_NAME).absolutePath
    )
    val catalogDao: CatalogDao = CatalogDao(database)
    val syncDao: SyncDao = SyncDao(database)
    val localSettings: LocalAppSettingsStore = LocalAppSettingsStore(appContext)
    val tokenStore: PairTokenStore = AndroidKeystoreTokenStore(appContext)
    val discoveryClient: LanDiscoveryClient = LanDiscoveryClient(appContext)
    val networkMonitor: OneTubeNetworkMonitor = OneTubeNetworkMonitor(appContext)
    val backupRestoreManager: BackupRestoreManager = BackupRestoreManager(database, syncDao)

    lateinit var syncEngine: SyncEngine
        private set

    val apiClient: OneTubeApiClient = OneTubeApiClient(
        syncDao = syncDao,
        tokenStore = tokenStore,
        discoveryClient = discoveryClient,
        onAuthRevoked = {
            if (::syncEngine.isInitialized) syncEngine.markAuthRevoked()
        },
        onVersionUnsupported = {
            if (::syncEngine.isInitialized) syncEngine.markVersionUnsupported()
        }
    )

    val downloadManager: OneTubeDownloadManager
    val oneTokCacheManager: OneTokCacheManager
    val localScanner: SafLocalScanner
    val imageLoader: ImageLoader
    val playerController: OneTubePlayerController

    /** Fixed per-app-session seed for OneTok feed ordering (§11.2). */
    val oneTokSessionSeed: Long = System.nanoTime()

    init {
        syncEngine = SyncEngine(
            db = database,
            syncDao = syncDao,
            apiClient = apiClient,
            tokenStore = tokenStore,
            appScope = appScope
        )
        downloadManager = OneTubeDownloadManager(
            context = appContext,
            apiClient = apiClient,
            catalogDao = catalogDao,
            syncDao = syncDao,
            appScope = appScope
        )
        oneTokCacheManager = OneTokCacheManager(
            context = appContext,
            apiClient = apiClient,
            syncDao = syncDao,
            appScope = appScope
        )
        localScanner = SafLocalScanner(
            context = appContext,
            db = database,
            catalogDao = catalogDao
        )
        // Coil ImageLoader uses mediaHttpClient so thumbnail/avatar requests carry auth headers (§5.2)
        imageLoader = ImageLoader.Builder(appContext)
            .okHttpClient(apiClient.mediaHttpClient)
            .crossfade(true)
            .build()

        playerController = OneTubePlayerController(
            context = appContext,
            catalogDao = catalogDao,
            syncDao = syncDao,
            apiClient = apiClient,
            localSettingsStore = localSettings,
            scope = appScope
        )

        appScope.launch {
            apiClient.ensureDeviceIdCached()
        }

        // §15.6 Trigger sync when LAN network becomes available (without NET_CAPABILITY_VALIDATED)
        networkMonitor.start {
            appScope.launch {
                syncEngine.syncAll()
            }
        }
    }
}

class OneTubeApplication : Application() {

    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)

        // §14.1 WAL checkpoint on backgrounding + §15.6 foreground/background sync + background playback check
        ProcessLifecycleOwner.get().lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onStart(owner: LifecycleOwner) {
                container.syncEngine.startForegroundPeriodicSync()
            }

            override fun onStop(owner: LifecycleOwner) {
                container.playerController.onAppBackgrounded()
                container.syncEngine.onEnterBackground()
            }
        })
    }
}
