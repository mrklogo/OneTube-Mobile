package nl.onetube.data.preferences

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.Immutable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

enum class UpscalerStrength(val key: String, val casSharpness: Float) {
    LOW("low", 0.35f),
    NORMAL("normal", 0.65f),
    HIGH("high", 0.92f);

    companion object {
        fun fromKey(key: String?): UpscalerStrength =
            entries.firstOrNull { it.key == key } ?: NORMAL
    }
}

/**
 * Device-local settings that are hardware/storage specific and do not conflict across devices.
 * Cross-device settings (theme, accent_color, custom_category_keywords, etc.) live in user_preferences_sync.
 */
@Immutable
data class LocalAppSettings(
    val appLanguage: String = "system", // "system" | "nl" | "en"
    val backgroundPlaybackEnabled: Boolean = true,
    val gpuUpscalerEnabled: Boolean = false,
    val gpuUpscalerStrength: UpscalerStrength = UpscalerStrength.NORMAL,
    val gpuUpscalerLowResOnly: Boolean = true,
    val downloadStorageLimitGb: Int = 10,
    val downloadPreferredHeight: Int = 720,
    val resetProgressAfter10Days: Boolean = true,
    val loadLocalExternalSrt: Boolean = false,
    val oneTokAutoNext: Boolean = false,
    val batteryFriendlyProfile: Boolean = false,
    val pinnedDownloadIds: Set<String> = emptySet()
)

class LocalAppSettingsStore(context: Context) {

    private val prefs: SharedPreferences =
        context.getSharedPreferences("onetube_local_settings", Context.MODE_PRIVATE)

    private val _settings = MutableStateFlow(readAll())
    val settings: StateFlow<LocalAppSettings> = _settings.asStateFlow()

    private fun readAll(): LocalAppSettings = LocalAppSettings(
        appLanguage = prefs.getString(KEY_LANGUAGE, "system") ?: "system",
        backgroundPlaybackEnabled = prefs.getBoolean(KEY_BG_PLAYBACK, true),
        gpuUpscalerEnabled = prefs.getBoolean(KEY_UPSCALER_ENABLED, false),
        gpuUpscalerStrength = UpscalerStrength.fromKey(prefs.getString(KEY_UPSCALER_STRENGTH, UpscalerStrength.NORMAL.key)),
        gpuUpscalerLowResOnly = prefs.getBoolean(KEY_UPSCALER_LOW_RES_ONLY, true),
        downloadStorageLimitGb = prefs.getInt(KEY_DL_LIMIT_GB, 10).coerceIn(1, 256),
        downloadPreferredHeight = prefs.getInt(KEY_DL_HEIGHT, 720),
        resetProgressAfter10Days = prefs.getBoolean(KEY_RESET_10D, true),
        loadLocalExternalSrt = prefs.getBoolean(KEY_LOCAL_EXTERNAL_SRT, false),
        oneTokAutoNext = prefs.getBoolean(KEY_ONETOK_AUTO_NEXT, false),
        batteryFriendlyProfile = prefs.getBoolean(KEY_BATTERY_FRIENDLY, false),
        pinnedDownloadIds = prefs.getStringSet(KEY_PINNED_DOWNLOADS, emptySet())?.toSet() ?: emptySet()
    )

    fun setAppLanguage(lang: String) {
        prefs.edit().putString(KEY_LANGUAGE, lang).apply()
        _settings.update { it.copy(appLanguage = lang) }
    }

    fun setBackgroundPlaybackEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_BG_PLAYBACK, enabled).apply()
        _settings.update { it.copy(backgroundPlaybackEnabled = enabled) }
    }

    fun setGpuUpscalerEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_UPSCALER_ENABLED, enabled).apply()
        _settings.update { it.copy(gpuUpscalerEnabled = enabled) }
    }

    fun setGpuUpscalerStrength(strength: UpscalerStrength) {
        prefs.edit().putString(KEY_UPSCALER_STRENGTH, strength.key).apply()
        _settings.update { it.copy(gpuUpscalerStrength = strength) }
    }

    fun setGpuUpscalerLowResOnly(lowResOnly: Boolean) {
        prefs.edit().putBoolean(KEY_UPSCALER_LOW_RES_ONLY, lowResOnly).apply()
        _settings.update { it.copy(gpuUpscalerLowResOnly = lowResOnly) }
    }

    fun setDownloadStorageLimitGb(gb: Int) {
        val clamped = gb.coerceIn(1, 256)
        prefs.edit().putInt(KEY_DL_LIMIT_GB, clamped).apply()
        _settings.update { it.copy(downloadStorageLimitGb = clamped) }
    }

    fun setDownloadPreferredHeight(height: Int) {
        prefs.edit().putInt(KEY_DL_HEIGHT, height).apply()
        _settings.update { it.copy(downloadPreferredHeight = height) }
    }

    fun setResetProgressAfter10Days(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_RESET_10D, enabled).apply()
        _settings.update { it.copy(resetProgressAfter10Days = enabled) }
    }

    fun setLoadLocalExternalSrt(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_LOCAL_EXTERNAL_SRT, enabled).apply()
        _settings.update { it.copy(loadLocalExternalSrt = enabled) }
    }

    fun setOneTokAutoNext(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_ONETOK_AUTO_NEXT, enabled).apply()
        _settings.update { it.copy(oneTokAutoNext = enabled) }
    }

    fun setBatteryFriendlyProfile(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_BATTERY_FRIENDLY, enabled).apply()
        _settings.update { it.copy(batteryFriendlyProfile = enabled) }
    }

    fun togglePinnedDownload(videoId: String) {
        val current = _settings.value.pinnedDownloadIds.toMutableSet()
        if (!current.add(videoId)) current.remove(videoId)
        prefs.edit().putStringSet(KEY_PINNED_DOWNLOADS, current).apply()
        _settings.update { it.copy(pinnedDownloadIds = current.toSet()) }
    }

    fun hasRequestedNotificationPermission(): Boolean =
        prefs.getBoolean(KEY_NOTIF_PERM_REQUESTED, false)

    fun markNotificationPermissionRequested() {
        prefs.edit().putBoolean(KEY_NOTIF_PERM_REQUESTED, true).apply()
    }

    companion object {
        private const val KEY_LANGUAGE = "app_language"
        private const val KEY_BG_PLAYBACK = "background_playback_enabled"
        private const val KEY_UPSCALER_ENABLED = "gpu_upscaler_enabled"
        private const val KEY_UPSCALER_STRENGTH = "gpu_upscaler_strength"
        private const val KEY_UPSCALER_LOW_RES_ONLY = "gpu_upscaler_low_res_only"
        private const val KEY_DL_LIMIT_GB = "download_storage_limit_gb"
        private const val KEY_DL_HEIGHT = "download_preferred_height"
        private const val KEY_RESET_10D = "reset_progress_10d"
        private const val KEY_LOCAL_EXTERNAL_SRT = "load_local_external_srt"
        private const val KEY_ONETOK_AUTO_NEXT = "onetok_auto_next"
        private const val KEY_BATTERY_FRIENDLY = "battery_friendly_profile"
        private const val KEY_PINNED_DOWNLOADS = "pinned_download_ids"
        private const val KEY_NOTIF_PERM_REQUESTED = "notification_permission_requested"
    }
}
