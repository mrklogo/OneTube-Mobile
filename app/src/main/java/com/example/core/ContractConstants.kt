package com.example.core

/**
 * Binding constants from OneTube System Contract v2.0.0 (§0–§17).
 */
object ContractConstants {
    const val CLIENT_VERSION = "2.0.0"
    const val CLIENT_MAJOR_VERSION = 2
    const val API_VERSION = "v1"
    const val API_BASE_PATH = "/api/v1"
    const val PLATFORM_ANDROID = "android"

    // §3 Network & Ports
    const val HTTP_PORT = 8765
    const val UDP_DISCOVERY_PORT = 47821
    const val CONNECT_TIMEOUT_MS = 3_000L
    const val API_READ_TIMEOUT_MS = 15_000L
    const val STREAM_READ_TIMEOUT_MS = 30_000L

    // §4 Discovery
    const val DISCOVER_MAGIC = "ONETUBE_DISCOVER_V1"
    const val ANNOUNCE_MAGIC = "ONETUBE_ANNOUNCE_V1"
    const val DISCOVERY_MAX_DATAGRAM_BYTES = 512
    val DISCOVERY_SEND_OFFSETS_MS = longArrayOf(0L, 400L, 800L)
    const val DISCOVERY_LISTEN_WINDOW_MS = 2_000L
    const val REDISCOVERY_MIN_INTERVAL_MS = 30_000L

    // §5 Auth & Pairing
    const val HEADER_PAIR_TOKEN = "X-OneTube-Pair-Token"
    const val HEADER_DEVICE_ID = "X-OneTube-Device-Id"
    const val HEADER_CLIENT_VERSION = "X-OneTube-Client-Version"
    const val HEADER_SERVER_VERSION = "X-OneTube-Server-Version"
    const val HEADER_SERVER_ID = "X-OneTube-Server-Id"
    const val HEADER_VARIANT_ID = "X-OneTube-Variant-Id"

    const val PAIR_POLL_INTERVAL_MS = 1_000L
    const val PAIR_TIMEOUT_MS = 300_000L

    // §7 & §15 Sync & Limits
    const val CATALOG_DEFAULT_LIMIT = 500
    const val SYNC_MAX_ROWS_PER_PUSH = 5_000
    const val CLOCK_OFFSET_MAX_RTT_MS = 2_000L
    const val SERVER_FUTURE_CLOCK_LIMIT_MS = 300_000L
    const val WATCH_HISTORY_MERGE_WINDOW_MS = 60_000L
    const val TOMBSTONE_RETENTION_MS = 31_536_000_000L // 365 days
    const val SYNC_DEBOUNCE_MS = 10_000L
    const val SYNC_FOREGROUND_INTERVAL_MS = 300_000L // 5 min

    // §13 Playback
    const val WATCH_HISTORY_SAVE_INTERVAL_MS = 10_000L
    const val WATCH_COMPLETED_RATIO = 0.95
    const val WATCH_RESUME_THRESHOLD_MS = 5_000L

    // §14 Database & Playlists
    const val DB_NAME = "onetube.db"
    const val DB_USER_VERSION = 1
    const val WATCH_LATER_PLAYLIST_ID = "pl_watch_later"
    const val WATCH_LATER_DEFAULT_TITLE = "Later kijken"
    const val PLAYLIST_POSITION_STEP = 1024.0
    const val PLAYLIST_RENUMBER_EPSILON = 1e-9

    // §10.4 Disconnected drives
    const val SUSPECT_MIN_MISSING_VARIANTS = 10
    const val SUSPECT_MIN_MISSING_RATIO = 0.50

    // §8 Media
    val SUPPORTED_MEDIA_EXTENSIONS = setOf("mkv", "mp4", "webm")
    val SUPPORTED_SUBTITLE_EXTENSIONS = setOf("srt", "vtt", "ass", "ssa")
    val SUPPORTED_THUMBNAIL_EXTENSIONS = listOf("jpg", "jpeg", "webp", "png")
    val SUPPORTED_AVATAR_EXTENSIONS = listOf("jpg", "png", "webp")
    val BITMAP_SUBTITLE_CODECS = setOf(
        "hdmv_pgs_subtitle",
        "dvd_subtitle",
        "dvb_subtitle",
        "xsub"
    )
    const val UNCATEGORIZED_CHANNEL_NAME = "Uncategorized"

    // §14.4 Known Preferences
    const val PREF_SUBTITLE_LANGUAGE = "preferred_subtitle_language"
    const val PREF_PLAYBACK_SPEED = "playback_speed"
    const val PREF_AUTOPLAY_SERIES = "autoplay_series"
    const val PREF_MAX_HEIGHT = "preferred_max_height"
    const val PREF_SPONSORBLOCK_AUTOSKIP = "sponsorblock_autoskip"
    const val PREF_THEME = "theme"
    const val PREF_ACCENT_COLOR = "accent_color"
    const val PREF_VOLUME_NORMALIZATION = "volume_normalization"
    const val PREF_SUBTITLE_DISPLAY_MODE = "subtitle_display_mode"
    const val PREF_CUSTOM_CATEGORY_KEYWORDS = "custom_category_keywords"

    val VALID_MAX_HEIGHTS = listOf(144, 240, 360, 480, 720, 1080, 1440, 2160, 4320)
    val VALID_THEMES = listOf("system", "light", "dark", "amoled_dark", "dark_gray")
    val VALID_SUBTITLE_MODES = listOf("roll_up_two_lines", "replace_on_next")

    // Regex Validators (§0, §5, §9, §14)
    val UUID_V4_REGEX = Regex("^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$")
    val PAIR_TOKEN_REGEX = Regex("^[0-9a-f]{64}$")
    val VIDEO_ID_REGEX = Regex("^(yt_[A-Za-z0-9_-]{11}|loc_[0-9a-f]{16})$")
    val CHANNEL_ID_REGEX = Regex("^ch_[0-9a-f]{16}$")
    val SERIES_ID_REGEX = Regex("^se_[0-9a-f]{16}$")
    val PLAYLIST_ID_REGEX = Regex("^pl_([0-9a-f]{32}|watch_later)$")
    val PREF_KEY_REGEX = Regex("^[a-z][a-z0-9_]{0,63}$")
    val HEX_COLOR_REGEX = Regex("^#[0-9A-Fa-f]{6}$")
    val UPLOAD_DATE_REGEX = Regex("^\\d{8}$")
}
