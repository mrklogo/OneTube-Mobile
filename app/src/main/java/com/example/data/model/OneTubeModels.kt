package com.example.data.model

import androidx.compose.runtime.Immutable
import com.example.core.ContractConstants
import org.json.JSONArray
import org.json.JSONObject

@Immutable
data class ChannelRecord(
    val channelId: String,
    val name: String,
    val normName: String,
    val avatarExt: String?,
    val catalogRev: Long,
    val createdAt: Long,
    val updatedAt: Long,
    val removedAt: Long? = null,
    val videoCount: Int = 0,
    val onetokCount: Int = 0
)

@Immutable
data class VideoRecord(
    val rowId: Long = 0L,
    val videoId: String,
    val channelId: String,
    val title: String,
    val description: String = "",
    val durationMs: Long = 0L,
    val uploadDate: String? = null,
    val viewCount: Long? = null,
    val likeCount: Long? = null,
    val isOneTok: Boolean = false,
    val seriesId: String? = null,
    val seriesTitle: String? = null,
    val seriesPosition: Int? = null,
    val width: Int = 0,
    val height: Int = 0,
    val hasSubtitles: Boolean = false,
    val hasThumbnail: Boolean = false,
    val sponsorblockJson: String = "[]",
    val isAvailable: Boolean = true,
    val addedAt: Long,
    val updatedAt: Long,
    val catalogRev: Long = 0L,
    val removedAt: Long? = null,
    val inServerCatalog: Boolean = false,
    val inLocalIndex: Boolean = false
)

@Immutable
data class VideoWithChannel(
    val video: VideoRecord,
    val channelName: String,
    val channelAvatarExt: String?,
    val watchPositionMs: Long = 0L,
    val watchCompleted: Boolean = false,
    val hasDownloadVariant: Boolean = false,
    val hasLocalVariant: Boolean = false,
    val primaryLocalThumbnailUri: String? = null,
    val primaryCodec: String? = null
) {
    val isPlayable: Boolean
        get() = video.isAvailable || hasDownloadVariant || hasLocalVariant

    val qualityBadgeText: String?
        get() {
            val h = video.height
            val codecLabel = primaryCodec?.uppercase()?.let { c ->
                when {
                    c.contains("AV01") || c.contains("AV1") -> "AV1"
                    c.contains("VP9") -> "VP9"
                    c.contains("HEVC") || c.contains("H265") || c.contains("HVC1") -> "HEVC"
                    c.contains("AVC") || c.contains("H264") -> "H.264"
                    else -> c.take(6)
                }
            }
            val resLabel = when {
                h >= 2160 -> "4K"
                h > 0 -> "${h}p"
                else -> null
            }
            return listOfNotNull(resLabel, codecLabel).joinToString(" ").ifBlank { null }
        }
}

@Immutable
data class VideoVariantRecord(
    val variantId: String,
    val videoId: String,
    val origin: String, // "server" | "local" | "download"
    val rootId: String?,
    val relPath: String?,
    val location: String?,
    val container: String, // "mkv" | "mp4" | "webm"
    val width: Int = 0,
    val height: Int = 0,
    val videoCodec: String? = null,
    val audioCodec: String? = null,
    val bitrateKbps: Int? = null,
    val sizeBytes: Long,
    val mtimeNs: Long? = null,
    val infoMtimeNs: Long? = null,
    val etag: String? = null,
    val isPrimary: Boolean = false,
    val isAvailable: Boolean = true
)

@Immutable
data class SubtitleTrackRecord(
    val trackId: String,
    val videoId: String,
    val variantId: String,
    val source: String, // "embedded" | "sidecar"
    val streamIndex: Int?,
    val sidecarName: String?,
    val codec: String,
    val kind: String, // "text" | "bitmap"
    val language: String?,
    val label: String,
    val isForced: Boolean = false,
    val isDefaultInFile: Boolean = false
)

@Immutable
data class ChapterRecord(
    val videoId: String,
    val idx: Int,
    val startMs: Long,
    val endMs: Long,
    val title: String
)

@Immutable
data class CommentRecord(
    val videoId: String,
    val rank: Int,
    val commentId: String,
    val author: String,
    val text: String,
    val likeCount: Long = 0L,
    val publishedAt: Long? = null,
    val isPinned: Boolean = false
)

@Immutable
data class SponsorBlockSegment(
    val startMs: Long,
    val endMs: Long,
    val category: String,
    val action: String // "skip" | "mute" | "poi" | "chapter"
) {
    companion object {
        fun parseList(json: String): List<SponsorBlockSegment> {
            return try {
                val arr = JSONArray(json)
                buildList {
                    for (i in 0 until arr.length()) {
                        val obj = arr.optJSONObject(i) ?: continue
                        val start = obj.optLong("start_ms", -1L)
                        val end = obj.optLong("end_ms", -1L)
                        val category = obj.optString("category", "")
                        val action = obj.optString("action", "skip")
                        if (start >= 0 && end > start && category.isNotEmpty()) {
                            add(SponsorBlockSegment(start, end, category, action))
                        }
                    }
                }
            } catch (_: Exception) {
                emptyList()
            }
        }

        fun toJson(segments: List<SponsorBlockSegment>): String {
            val arr = JSONArray()
            for (seg in segments) {
                arr.put(
                    JSONObject().apply {
                        put("start_ms", seg.startMs)
                        put("end_ms", seg.endMs)
                        put("category", seg.category)
                        put("action", seg.action)
                    }
                )
            }
            return arr.toString()
        }
    }
}

@Immutable
data class WatchHistoryRecord(
    val videoId: String,
    val positionMs: Long,
    val durationMs: Long,
    val completed: Boolean,
    val watchCount: Int,
    val lastWatchedAt: Long,
    val updatedAt: Long,
    val deletedAt: Long?,
    val deviceId: String,
    val syncRev: Long,
    val isDirty: Boolean = false
)

@Immutable
data class VideoReactionRecord(
    val videoId: String,
    val reaction: Int?, // 1, -1, or null
    val notInterested: Boolean,
    val updatedAt: Long,
    val deletedAt: Long?,
    val deviceId: String,
    val syncRev: Long,
    val isDirty: Boolean = false
)

@Immutable
data class PlaylistRecord(
    val playlistId: String,
    val title: String,
    val description: String,
    val createdAt: Long,
    val updatedAt: Long,
    val deletedAt: Long?,
    val deviceId: String,
    val syncRev: Long,
    val isDirty: Boolean = false,
    val itemCount: Int = 0
)

@Immutable
data class PlaylistItemRecord(
    val playlistId: String,
    val videoId: String,
    val position: Double,
    val addedAt: Long,
    val updatedAt: Long,
    val deletedAt: Long?,
    val deviceId: String,
    val syncRev: Long,
    val isDirty: Boolean = false
)

@Immutable
data class ChannelSubscriptionRecord(
    val channelId: String,
    val subscribedAt: Long,
    val updatedAt: Long,
    val deletedAt: Long?,
    val deviceId: String,
    val syncRev: Long,
    val isDirty: Boolean = false
)

@Immutable
data class UserPreferenceRecord(
    val prefKey: String,
    val valueJson: String,
    val updatedAt: Long,
    val deletedAt: Long?,
    val deviceId: String,
    val syncRev: Long,
    val isDirty: Boolean = false
)

@Immutable
data class SyncStateRecord(
    val deviceId: String,
    val serverId: String?,
    val serverName: String?,
    val serverHost: String?,
    val httpPort: Int = ContractConstants.HTTP_PORT,
    val lastSyncRev: Long = 0L,
    val catalogRev: Long = 0L,
    val clockOffsetMs: Long = 0L,
    val clockOffsetMeasuredAt: Long? = null,
    val lastSyncAt: Long? = null,
    val lastDiscoveryAt: Long? = null
)

@Immutable
data class LocalRootRecord(
    val rootId: String,
    val kind: String, // "media" | "onetok"
    val location: String, // SAF tree URI
    val displayName: String,
    val status: String, // "online" | "offline" | "degraded" | "suspect"
    val lastScanAt: Long? = null
)

@Immutable
data class VideoDetail(
    val video: VideoRecord,
    val channel: ChannelRecord,
    val variants: List<VideoVariantRecord>,
    val subtitleTracks: List<SubtitleTrackRecord>,
    val chapters: List<ChapterRecord>,
    val sponsorBlockSegments: List<SponsorBlockSegment>,
    val comments: List<CommentRecord>,
    val watchHistory: WatchHistoryRecord?,
    val reaction: VideoReactionRecord?,
    val isSubscribed: Boolean
)

/**
 * Strongly-typed view of the 10 known synchronized preferences (§14.4).
 */
@Immutable
data class UserPreferences(
    val preferredSubtitleLanguage: String? = null,
    val playbackSpeed: Float = 1.0f,
    val autoplaySeries: Boolean = true,
    val preferredMaxHeight: Int? = null,
    val sponsorblockAutoskip: Set<String> = setOf("sponsor"),
    val theme: String = "amoled_dark",
    val accentColor: String = "#3E8BFF",
    val volumeNormalization: Boolean = false,
    val subtitleDisplayMode: String = "roll_up_two_lines",
    val customCategoryKeywords: Map<String, List<String>> = emptyMap()
) {
    companion object {
        fun fromRecords(records: List<UserPreferenceRecord>): UserPreferences {
            val active = records.filter { it.deletedAt == null }.associateBy { it.prefKey }

            val subLang = active[ContractConstants.PREF_SUBTITLE_LANGUAGE]?.valueJson?.let { raw ->
                parseJsonStringOrNull(raw)
            }
            val speed = active[ContractConstants.PREF_PLAYBACK_SPEED]?.valueJson
                ?.toFloatOrNull()?.coerceIn(0.25f, 3.0f) ?: 1.0f
            val autoplay = active[ContractConstants.PREF_AUTOPLAY_SERIES]?.valueJson
                ?.toBooleanStrictOrNull() ?: true
            val maxHeight = active[ContractConstants.PREF_MAX_HEIGHT]?.valueJson
                ?.trim()?.let { if (it == "null") null else it.toIntOrNull() }
                ?.takeIf { it in ContractConstants.VALID_MAX_HEIGHTS }
            val sbAuto = active[ContractConstants.PREF_SPONSORBLOCK_AUTOSKIP]?.valueJson?.let { raw ->
                try {
                    val arr = JSONArray(raw)
                    buildSet {
                        for (i in 0 until arr.length()) {
                            arr.optString(i).takeIf { it.isNotBlank() }?.let { add(it) }
                        }
                    }
                } catch (_: Exception) {
                    setOf("sponsor")
                }
            } ?: setOf("sponsor")
            val theme = active[ContractConstants.PREF_THEME]?.valueJson
                ?.let { parseJsonStringOrNull(it) }
                ?.takeIf { it in ContractConstants.VALID_THEMES } ?: "amoled_dark"
            val accent = active[ContractConstants.PREF_ACCENT_COLOR]?.valueJson
                ?.let { parseJsonStringOrNull(it) }
                ?.takeIf { ContractConstants.HEX_COLOR_REGEX.matches(it) } ?: "#3E8BFF"
            val normVol = active[ContractConstants.PREF_VOLUME_NORMALIZATION]?.valueJson
                ?.toBooleanStrictOrNull() ?: false
            val subMode = active[ContractConstants.PREF_SUBTITLE_DISPLAY_MODE]?.valueJson
                ?.let { parseJsonStringOrNull(it) }
                ?.takeIf { it in ContractConstants.VALID_SUBTITLE_MODES } ?: "roll_up_two_lines"
            val categories = active[ContractConstants.PREF_CUSTOM_CATEGORY_KEYWORDS]?.valueJson?.let { raw ->
                try {
                    val obj = JSONObject(raw)
                    buildMap {
                        val keys = obj.keys()
                        while (keys.hasNext()) {
                            val k = keys.next()
                            val arr = obj.optJSONArray(k) ?: continue
                            val words = buildList {
                                for (i in 0 until arr.length()) {
                                    arr.optString(i).trim().takeIf { it.isNotEmpty() }?.let { add(it) }
                                }
                            }
                            if (k.isNotBlank() && words.isNotEmpty()) {
                                put(k, words)
                            }
                        }
                    }
                } catch (_: Exception) {
                    emptyMap()
                }
            } ?: emptyMap()

            return UserPreferences(
                preferredSubtitleLanguage = subLang,
                playbackSpeed = speed,
                autoplaySeries = autoplay,
                preferredMaxHeight = maxHeight,
                sponsorblockAutoskip = sbAuto,
                theme = theme,
                accentColor = accent,
                volumeNormalization = normVol,
                subtitleDisplayMode = subMode,
                customCategoryKeywords = categories
            )
        }

        private fun parseJsonStringOrNull(raw: String): String? {
            val trimmed = raw.trim()
            if (trimmed == "null" || trimmed.isEmpty()) return null
            return try {
                JSONArray("[$trimmed]").optString(0).takeIf { !JSONArray("[$trimmed]").isNull(0) }
            } catch (_: Exception) {
                trimmed.trim('"')
            }
        }
    }
}
