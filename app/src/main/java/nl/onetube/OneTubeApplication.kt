package nl.onetube

import android.app.Application
import android.content.Context
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import coil.ImageLoader
import nl.onetube.core.ContractConstants
import nl.onetube.data.backup.BackupRestoreManager
import nl.onetube.data.db.CatalogDao
import nl.onetube.data.db.OneTubeDatabase
import nl.onetube.data.db.SyncDao
import nl.onetube.data.preferences.LocalAppSettingsStore
import nl.onetube.data.security.AndroidKeystoreTokenStore
import nl.onetube.data.security.PairTokenStore
import nl.onetube.download.OneTokCacheManager
import nl.onetube.download.OneTubeDownloadManager
import nl.onetube.network.LanDiscoveryClient
import nl.onetube.network.OneTubeApiClient
import nl.onetube.network.OneTubeNetworkMonitor
import nl.onetube.player.OneTubePlayerController
import nl.onetube.scanner.SafLocalScanner
import nl.onetube.sync.SyncEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.io.File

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

    private var authRevokedHandler: (() -> Unit)? = null
    private var versionUnsupportedHandler: (() -> Unit)? = null

    val apiClient: OneTubeApiClient = OneTubeApiClient(
        syncDao = syncDao,
        tokenStore = tokenStore,
        discoveryClient = discoveryClient,
        onAuthRevoked = { authRevokedHandler?.invoke() },
        onVersionUnsupported = { versionUnsupportedHandler?.invoke() },
        mediaCacheDir = File(appContext.cacheDir, "http_etag_cache")
    )

    val syncEngine: SyncEngine = SyncEngine(
        db = database,
        syncDao = syncDao,
        apiClient = apiClient,
        tokenStore = tokenStore,
        appScope = appScope
    )

    val downloadManager: OneTubeDownloadManager
    val oneTokCacheManager: OneTokCacheManager
    val localScanner: SafLocalScanner
    val imageLoader: ImageLoader
    val playerController: OneTubePlayerController

    /** Fixed per-app-session seed for OneTok feed ordering (§11.2). */
    val oneTokSessionSeed: Long = System.nanoTime()

    init {
        authRevokedHandler = { syncEngine.markAuthRevoked() }
        versionUnsupportedHandler = { syncEngine.markVersionUnsupported() }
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
        // Coil ImageLoader uses mediaCacheHttpClient for auth headers (§5.2), identity encoding (§6.4), and ETag/304 caching (§7.12-7.13)
        imageLoader = ImageLoader.Builder(appContext)
            .okHttpClient(apiClient.mediaCacheHttpClient)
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
