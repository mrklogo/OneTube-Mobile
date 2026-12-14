package nl.onetube.network

import nl.onetube.core.ContractConstants
import nl.onetube.core.DeterministicIds
import nl.onetube.data.db.SyncBatch
import nl.onetube.data.db.SyncDao
import nl.onetube.data.model.ChannelRecord
import nl.onetube.data.model.ChannelSubscriptionRecord
import nl.onetube.data.model.ChapterRecord
import nl.onetube.data.model.CommentRecord
import nl.onetube.data.model.PlaylistItemRecord
import nl.onetube.data.model.PlaylistRecord
import nl.onetube.data.model.SponsorBlockSegment
import nl.onetube.data.model.SubtitleTrackRecord
import nl.onetube.data.model.UserPreferenceRecord
import nl.onetube.data.model.VideoReactionRecord
import nl.onetube.data.model.VideoRecord
import nl.onetube.data.model.VideoVariantRecord
import nl.onetube.data.model.WatchHistoryRecord
import nl.onetube.data.security.PairTokenStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketException
import java.net.SocketTimeoutException
import java.util.concurrent.TimeUnit
import kotlin.math.floor

sealed class ApiResult<out T> {
    data class Success<T>(val data: T) : ApiResult<T>()
    data class HttpError(
        val httpCode: Int,
        val errorCode: String,
        val message: String,
        val retryAfterSeconds: Long? = null
    ) : ApiResult<Nothing>()
    data class NetworkError(val cause: Throwable, val isConnectionFailure: Boolean) : ApiResult<Nothing>()
}

data class HealthResponse(
    val status: String,
    val serverId: String,
    val name: String,
    val version: String,
    val apiVersion: String,
    val serverTimeMs: Long,
    val pairingRequired: Boolean,
    val scanInProgress: Boolean,
    val auth: String
)

data class PairRequestResponse(
    val requestId: String,
    val status: String,
    val shortCode: String,
    val expiresAtMs: Long,
    val pollIntervalMs: Long
)

data class PairStatusResponse(
    val requestId: String,
    val status: String,
    val serverId: String?,
    val pairToken: String?
)

data class CatalogPageResponse(
    val catalogRev: Long,
    val minCatalogRev: Long,
    val fullRefreshRequired: Boolean,
    val channels: List<ChannelRecord>,
    val videos: List<VideoRecord>,
    val removedVideoIds: List<String>,
    val removedChannelIds: List<String>,
    val nextCursor: String?
)

data class VideoDetailResponse(
    val video: VideoRecord,
    val channel: ChannelRecord,
    val variants: List<VideoVariantRecord>,
    val subtitleTracks: List<SubtitleTrackRecord>,
    val chapters: List<ChapterRecord>,
    val comments: List<CommentRecord>
)

data class SyncPushResultItem(
    val table: String,
    val result: String, // "accepted" | "merged" | "rejected"
    val row: Any
)

data class SyncResponse(
    val serverTimeMs: Long,
    val serverRev: Long,
    val minTombstoneRev: Long,
    val fullResyncRequired: Boolean,
    val pushApplied: Boolean,
    val pushResults: SyncBatch,
    val changes: SyncBatch,
    val nextCursor: String?
)

/**
 * Complete OneTube REST API v1 client (§3, §4.5, §5, §6, §7, §15).
 * Enforces strict timeouts (3s connect / 15s API read / 30s stream read),
 * single-flight automatic IP rediscovery, clock offset measurement, and header-only auth.
 */
class OneTubeApiClient(
    private val syncDao: SyncDao,
    private val tokenStore: PairTokenStore,
    private val discoveryClient: LanDiscoveryClient,
    private val onAuthRevoked: () -> Unit = {},
    private val onVersionUnsupported: () -> Unit = {},
    private val nowMsProvider: () -> Long = { System.currentTimeMillis() },
    private val mediaCacheDir: File? = null
) {
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()
    private val rediscoveryMutex = Mutex()

    val etagCache: EtagDiskCache? = mediaCacheDir?.let { EtagDiskCache(File(it, "etag_media_cache")) }

    /**
     * JSON API client (§6.4): OkHttp's BridgeInterceptor automatically sends `Accept-Encoding: gzip`
     * on all JSON requests and transparently gunzips responses when `Content-Encoding: gzip`.
     */
    val apiHttpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(ContractConstants.CONNECT_TIMEOUT_MS, TimeUnit.MILLISECONDS)
        .readTimeout(ContractConstants.API_READ_TIMEOUT_MS, TimeUnit.MILLISECONDS)
        .writeTimeout(ContractConstants.API_READ_TIMEOUT_MS, TimeUnit.MILLISECONDS)
        .retryOnConnectionFailure(false)
        .build()

    /**
     * Stream & media client with 30s read timeout (§3.5), auth headers injected automatically,
     * and explicit Accept-Encoding: identity on /stream and /media endpoints (§6.4: never gzip binary streams/media).
     * Shared with Media3 OkHttpDataSource.Factory and download manager.
     */
    val mediaHttpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(ContractConstants.CONNECT_TIMEOUT_MS, TimeUnit.MILLISECONDS)
        .readTimeout(ContractConstants.STREAM_READ_TIMEOUT_MS, TimeUnit.MILLISECONDS)
        .writeTimeout(ContractConstants.API_READ_TIMEOUT_MS, TimeUnit.MILLISECONDS)
        .addInterceptor { chain ->
            val original = chain.request()
            val builder = applyAuthAndEncodingHeaders(original)
            chain.proceed(builder.build())
        }
        .build()

    /**
     * Media & subtitle client with ETag / If-None-Match (304 Not Modified) disk caching (§6.4, §7.11-7.13).
     * Used by Coil ImageLoader (thumbnails/avatars) and subtitle fetching.
     */
    val mediaCacheHttpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(ContractConstants.CONNECT_TIMEOUT_MS, TimeUnit.MILLISECONDS)
        .readTimeout(ContractConstants.STREAM_READ_TIMEOUT_MS, TimeUnit.MILLISECONDS)
        .writeTimeout(ContractConstants.API_READ_TIMEOUT_MS, TimeUnit.MILLISECONDS)
        .addInterceptor { chain ->
            val original = chain.request()
            val builder = applyAuthAndEncodingHeaders(original)
            chain.proceed(builder.build())
        }
        .apply {
            val cache = etagCache
            if (cache != null) {
                addInterceptor(EtagConditionalInterceptor(cache))
            }
        }
        .build()

    private fun applyAuthAndEncodingHeaders(original: Request): Request.Builder {
        val builder = original.newBuilder()
            .header(ContractConstants.HEADER_CLIENT_VERSION, ContractConstants.CLIENT_VERSION)
        val deviceId = cachedDeviceId
        val token = tokenStore.getToken()
        if (!deviceId.isNullOrBlank()) {
            builder.header(ContractConstants.HEADER_DEVICE_ID, deviceId)
        }
        if (!token.isNullOrBlank()) {
            builder.header(ContractConstants.HEADER_PAIR_TOKEN, token)
        }
        // §6.4 Never send Accept-Encoding: gzip on /stream or /media/* endpoints
        val path = original.url.encodedPath
        if (path.contains("/stream/") || path.contains("/media/")) {
            builder.header("Accept-Encoding", "identity")
        }
        return builder
    }

    @Volatile
    private var cachedDeviceId: String? = null

    suspend fun ensureDeviceIdCached(): String {
        val current = cachedDeviceId
        if (!current.isNullOrBlank()) return current
        val id = syncDao.getSyncState().deviceId
        cachedDeviceId = id
        return id
    }

    fun buildStreamUrl(
        host: String,
        port: Int,
        videoId: String,
        variantId: String? = null,
        maxHeight: Int? = null
    ): String {
        val builder = HttpUrl.Builder()
            .scheme("http")
            .host(host)
            .port(port)
            .addPathSegments("api/v1/stream")
            .addPathSegment(videoId)
        if (!variantId.isNullOrBlank()) {
            builder.addQueryParameter("variant_id", variantId)
        } else if (maxHeight != null) {
            builder.addQueryParameter("max_height", maxHeight.toString())
        }
        return builder.build().toString()
    }

    fun buildSubtitleUrl(host: String, port: Int, videoId: String, trackId: String, format: String = "vtt"): String {
        return HttpUrl.Builder()
            .scheme("http")
            .host(host)
            .port(port)
            .addPathSegments("api/v1/subtitles")
            .addPathSegment(videoId)
            .addPathSegment(trackId)
            .addQueryParameter("format", format)
            .build()
            .toString()
    }

    fun buildThumbnailUrl(host: String, port: Int, videoId: String): String {
        return HttpUrl.Builder()
            .scheme("http")
            .host(host)
            .port(port)
            .addPathSegments("api/v1/media/thumbnail")
            .addPathSegment(videoId)
            .build()
            .toString()
    }

    fun buildAvatarUrl(host: String, port: Int, channelId: String): String {
        return HttpUrl.Builder()
            .scheme("http")
            .host(host)
            .port(port)
            .addPathSegments("api/v1/media/avatar")
            .addPathSegment(channelId)
            .build()
            .toString()
    }

    /**
     * §7.11 Fetches or revalidates (via ETag / If-None-Match 304) a server subtitle file
     * and returns a local file path for Media3 playback (with offline cached fallback).
     */
    suspend fun fetchSubtitleCachedFile(
        host: String,
        port: Int,
        videoId: String,
        trackId: String,
        format: String = "vtt"
    ): File? = withContext(Dispatchers.IO) {
        val dir = mediaCacheDir?.let { File(it, "subtitles_vtt") } ?: return@withContext null
        dir.mkdirs()
        val safeName = "${videoId}_${trackId}.$format".replace(Regex("[^A-Za-z0-9._-]"), "_")
        val outFile = File(dir, safeName)
        ensureDeviceIdCached()
        val url = buildSubtitleUrl(host, port, videoId, trackId, format)
        val req = Request.Builder().url(url).get().build()
        try {
            mediaCacheHttpClient.newCall(req).execute().use { resp ->
                if (resp.isSuccessful) {
                    val bytes = resp.body?.bytes()
                    if (bytes != null && bytes.isNotEmpty()) {
                        outFile.writeBytes(bytes)
                        return@withContext outFile
                    }
                }
            }
        } catch (_: Throwable) {
            // Fall through to cached file if available
        }
        if (outFile.exists() && outFile.length() > 0L) outFile else null
    }

    /**
     * §7.1 GET /api/v1/health with RTT clock-offset update (§15.2).
     */
    suspend fun checkHealth(
        host: String,
        port: Int = ContractConstants.HTTP_PORT,
        includeAuthHeaders: Boolean = true
    ): ApiResult<HealthResponse> {
        val deviceId = ensureDeviceIdCached()
        val token = if (includeAuthHeaders) tokenStore.getToken() else null
        val url = "http://$host:$port${ContractConstants.API_BASE_PATH}/health"
        val reqBuilder = Request.Builder().url(url).get()
        if (includeAuthHeaders && !token.isNullOrBlank()) {
            reqBuilder
                .header(ContractConstants.HEADER_PAIR_TOKEN, token)
                .header(ContractConstants.HEADER_DEVICE_ID, deviceId)
                .header(ContractConstants.HEADER_CLIENT_VERSION, ContractConstants.CLIENT_VERSION)
        }
        val t0 = nowMsProvider()
        return executeRaw(reqBuilder.build()) { bodyStr ->
            val t1 = nowMsProvider()
            val obj = JSONObject(bodyStr)
            val serverTimeMs = obj.getLong("server_time_ms")
            maybeRecordClockOffset(t0, t1, serverTimeMs)
            HealthResponse(
                status = obj.optString("status", "ok"),
                serverId = obj.getString("server_id"),
                name = obj.optString("name", host),
                version = obj.optString("version", "2.0.0"),
                apiVersion = obj.optString("api_version", ContractConstants.API_VERSION),
                serverTimeMs = serverTimeMs,
                pairingRequired = obj.optBoolean("pairing_required", true),
                scanInProgress = obj.optBoolean("scan_in_progress", false),
                auth = obj.optString("auth", "none")
            )
        }
    }

    /**
     * §4.4.5 Verify candidate IPs for a discovered server and return the first reachable host.
     */
    suspend fun verifyDiscoveredServer(server: DiscoveredServer): Pair<String, HealthResponse>? {
        for (host in server.candidateHosts) {
            val res = checkHealth(host, server.httpPort, includeAuthHeaders = false)
            if (res is ApiResult.Success && res.data.serverId == server.serverId) {
                return host to res.data
            }
        }
        return null
    }

    /**
     * §7.2 POST /api/v1/pair/request
     */
    suspend fun requestPairing(
        host: String,
        port: Int,
        deviceName: String
    ): ApiResult<PairRequestResponse> {
        val deviceId = ensureDeviceIdCached()
        val bodyJson = JSONObject().apply {
            put("device_id", deviceId)
            put("device_name", deviceName.trim().take(64).ifEmpty { "Android" })
            put("platform", ContractConstants.PLATFORM_ANDROID)
            put("client_version", ContractConstants.CLIENT_VERSION)
        }.toString()

        val req = Request.Builder()
            .url("http://$host:$port${ContractConstants.API_BASE_PATH}/pair/request")
            .header(ContractConstants.HEADER_DEVICE_ID, deviceId)
            .header(ContractConstants.HEADER_CLIENT_VERSION, ContractConstants.CLIENT_VERSION)
            .post(bodyJson.toRequestBody(jsonMediaType))
            .build()

        return executeRaw(req) { bodyStr ->
            val obj = JSONObject(bodyStr)
            PairRequestResponse(
                requestId = obj.getString("request_id"),
                status = obj.getString("status"),
                shortCode = obj.getString("short_code"),
                expiresAtMs = obj.getLong("expires_at_ms"),
                pollIntervalMs = obj.optLong("poll_interval_ms", ContractConstants.PAIR_POLL_INTERVAL_MS)
            )
        }
    }

    /**
     * §7.5 GET /api/v1/pair/status/{request_id}
     */
    suspend fun pollPairingStatus(
        host: String,
        port: Int,
        requestId: String
    ): ApiResult<PairStatusResponse> {
        val deviceId = ensureDeviceIdCached()
        val req = Request.Builder()
            .url("http://$host:$port${ContractConstants.API_BASE_PATH}/pair/status/$requestId")
            .header(ContractConstants.HEADER_DEVICE_ID, deviceId)
            .header(ContractConstants.HEADER_CLIENT_VERSION, ContractConstants.CLIENT_VERSION)
            .get()
            .build()

        return executeRaw(req) { bodyStr ->
            val obj = JSONObject(bodyStr)
            PairStatusResponse(
                requestId = obj.getString("request_id"),
                status = obj.getString("status"),
                serverId = if (obj.isNull("server_id")) null else obj.optString("server_id"),
                pairToken = if (obj.isNull("pair_token")) null else obj.optString("pair_token")
            )
        }
    }

    /**
     * §7.7 DELETE /api/v1/pair/devices/{device_id} (self-unpair)
     */
    suspend fun unpairSelf(): ApiResult<Unit> {
        val deviceId = ensureDeviceIdCached()
        return executeAuthenticatedWithRediscovery { host, port, token ->
            val req = Request.Builder()
                .url("http://$host:$port${ContractConstants.API_BASE_PATH}/pair/devices/$deviceId")
                .header(ContractConstants.HEADER_PAIR_TOKEN, token)
                .header(ContractConstants.HEADER_DEVICE_ID, deviceId)
                .header(ContractConstants.HEADER_CLIENT_VERSION, ContractConstants.CLIENT_VERSION)
                .delete()
                .build()
            executeRaw(req) { Unit }
        }
    }

    /**
     * §7.8 GET /api/v1/library/catalog
     */
    suspend fun fetchCatalogPage(
        since: Long,
        limit: Int = ContractConstants.CATALOG_DEFAULT_LIMIT,
        cursor: String? = null,
        type: String? = null
    ): ApiResult<CatalogPageResponse> {
        val deviceId = ensureDeviceIdCached()
        return executeAuthenticatedWithRediscovery { host, port, token ->
            val urlBuilder = HttpUrl.Builder()
                .scheme("http")
                .host(host)
                .port(port)
                .addPathSegments("api/v1/library/catalog")
                .addQueryParameter("since", since.toString())
                .addQueryParameter("limit", limit.toString())
            if (type != null) urlBuilder.addQueryParameter("type", type)
            if (cursor != null) urlBuilder.addQueryParameter("cursor", cursor)

            val req = Request.Builder()
                .url(urlBuilder.build())
                .header(ContractConstants.HEADER_PAIR_TOKEN, token)
                .header(ContractConstants.HEADER_DEVICE_ID, deviceId)
                .header(ContractConstants.HEADER_CLIENT_VERSION, ContractConstants.CLIENT_VERSION)
                .get()
                .build()

            executeRaw(req) { bodyStr -> parseCatalogPage(bodyStr) }
        }
    }

    /**
     * §7.9 GET /api/v1/library/video/{video_id}
     */
    suspend fun fetchVideoDetail(videoId: String): ApiResult<VideoDetailResponse> {
        val deviceId = ensureDeviceIdCached()
        return executeAuthenticatedWithRediscovery { host, port, token ->
            val req = Request.Builder()
                .url("http://$host:$port${ContractConstants.API_BASE_PATH}/library/video/$videoId")
                .header(ContractConstants.HEADER_PAIR_TOKEN, token)
                .header(ContractConstants.HEADER_DEVICE_ID, deviceId)
                .header(ContractConstants.HEADER_CLIENT_VERSION, ContractConstants.CLIENT_VERSION)
                .get()
                .build()
            executeRaw(req) { bodyStr -> parseVideoDetail(bodyStr) }
        }
    }

    /**
     * §7.14 & §15.3–15.4 POST /api/v1/sync
     */
    suspend fun postSync(
        lastSyncRev: Long,
        cursor: String?,
        changes: SyncBatch
    ): ApiResult<SyncResponse> {
        val deviceId = ensureDeviceIdCached()
        return executeAuthenticatedWithRediscovery { host, port, token ->
            val payload = JSONObject().apply {
                put("device_id", deviceId)
                put("last_sync_rev", lastSyncRev)
                if (cursor == null) put("cursor", JSONObject.NULL) else put("cursor", cursor)
                put("client_time_ms", nowMsProvider())
                put("changes", serializeSyncBatch(changes))
            }.toString()

            val req = Request.Builder()
                .url("http://$host:$port${ContractConstants.API_BASE_PATH}/sync")
                .header(ContractConstants.HEADER_PAIR_TOKEN, token)
                .header(ContractConstants.HEADER_DEVICE_ID, deviceId)
                .header(ContractConstants.HEADER_CLIENT_VERSION, ContractConstants.CLIENT_VERSION)
                .post(payload.toRequestBody(jsonMediaType))
                .build()

            val t0 = nowMsProvider()
            executeRaw(req) { bodyStr ->
                val t1 = nowMsProvider()
                val parsed = parseSyncResponse(bodyStr)
                maybeRecordClockOffset(t0, t1, parsed.serverTimeMs)
                parsed
            }
        }
    }

    /**
     * §4.5 Single-flight automatic IP rediscovery on socket-level connect failure (max 1x/30s).
     */
    suspend fun attemptSilentRediscoveryIfAllowed(failedHost: String? = null): String? {
        return rediscoveryMutex.withLock {
            val state = syncDao.getSyncState()
            val storedServerId = state.serverId ?: return@withLock null
            // If another concurrent caller just rediscovered a new IP, reuse it immediately
            if (failedHost != null && !state.serverHost.isNullOrBlank() && state.serverHost != failedHost) {
                return@withLock state.serverHost
            }
            val now = nowMsProvider()
            val lastAttempt = state.lastDiscoveryAt ?: 0L
            if (now - lastAttempt < ContractConstants.REDISCOVERY_MIN_INTERVAL_MS) {
                return@withLock null
            }
            syncDao.recordDiscoveryAttempt(now)
            val discovered = discoveryClient.discoverServers(
                deviceId = state.deviceId,
                targetServerId = storedServerId
            )
            for (srv in discovered) {
                val verified = verifyDiscoveredServer(srv)
                if (verified != null) {
                    val newHost = verified.first
                    syncDao.updateServerHost(newHost, nowMsProvider())
                    return@withLock newHost
                }
            }
            null
        }
    }

    private suspend fun <T> executeAuthenticatedWithRediscovery(
        call: suspend (host: String, port: Int, token: String) -> ApiResult<T>
    ): ApiResult<T> {
        val state = syncDao.getSyncState()
        val host = state.serverHost
        val token = tokenStore.getToken()
        if (host.isNullOrBlank() || token.isNullOrBlank()) {
            return ApiResult.HttpError(401, "auth_missing", "Not paired to a server")
        }

        val firstResult = call(host, state.httpPort, token)
        if (firstResult is ApiResult.NetworkError && firstResult.isConnectionFailure) {
            val newHost = attemptSilentRediscoveryIfAllowed(failedHost = host)
            if (!newHost.isNullOrBlank()) {
                return handleGlobalErrors(call(newHost, state.httpPort, token))
            }
        }
        return handleGlobalErrors(firstResult)
    }

    private fun <T> handleGlobalErrors(result: ApiResult<T>): ApiResult<T> {
        if (result is ApiResult.HttpError) {
            when {
                result.httpCode == 401 && (result.errorCode == "auth_invalid" || result.errorCode == "device_revoked") -> {
                    tokenStore.clearToken()
                    onAuthRevoked()
                }
                result.httpCode == 426 -> {
                    onVersionUnsupported()
                }
            }
        }
        return result
    }

    private suspend fun <T> executeRaw(
        request: Request,
        parser: suspend (String) -> T
    ): ApiResult<T> = withContext(Dispatchers.IO) {
        try {
            apiHttpClient.newCall(request).execute().use { response ->
                val bodyStr = response.body?.string().orEmpty()
                if (response.isSuccessful) {
                    ApiResult.Success(parser(bodyStr))
                } else {
                    val retryAfter = response.header("Retry-After")?.toLongOrNull()
                    val (errCode, errMsg) = parseErrorBody(bodyStr, response.code)
                    ApiResult.HttpError(response.code, errCode, errMsg, retryAfter)
                }
            }
        } catch (e: IOException) {
            ApiResult.NetworkError(e, isConnectionLevelFailure(e))
        } catch (e: Exception) {
            ApiResult.NetworkError(e, false)
        }
    }

    /**
     * §4.5.1 Trigger check: connect timeout, ECONNREFUSED, EHOSTUNREACH, ENETUNREACH.
     * Read timeout on an already established connection is NOT a trigger.
     */
    private fun isConnectionLevelFailure(e: IOException): Boolean {
        return when (e) {
            is ConnectException, is NoRouteToHostException -> true
            is SocketTimeoutException -> {
                val msg = e.message?.lowercase().orEmpty()
                msg.contains("connect") || msg.contains("failed to connect")
            }
            is SocketException -> {
                val msg = e.message?.lowercase().orEmpty()
                msg.contains("unreachable") ||
                    msg.contains("refused") ||
                    msg.contains("econnrefused") ||
                    msg.contains("enetunreach") ||
                    msg.contains("ehostunreach") ||
                    msg.contains("no route to host")
            }
            else -> false
        }
    }

    private suspend fun maybeRecordClockOffset(t0: Long, t1: Long, serverTimeMs: Long) {
        val rtt = t1 - t0
        if (rtt in 0..ContractConstants.CLOCK_OFFSET_MAX_RTT_MS) {
            val localEpochMs = t0 + floor(rtt / 2.0).toLong()
            val offset = serverTimeMs - localEpochMs
            syncDao.updateClockOffset(offset, t1)
        }
    }

    private fun parseErrorBody(body: String, httpCode: Int): Pair<String, String> {
        return runCatching {
            val err = JSONObject(body).getJSONObject("error")
            err.optString("code", "http_$httpCode") to err.optString("message", "HTTP $httpCode")
        }.getOrElse {
            "http_$httpCode" to "HTTP $httpCode"
        }
    }

    private fun parseCatalogPage(bodyStr: String): CatalogPageResponse {
        val obj = JSONObject(bodyStr)
        val now = nowMsProvider()
        val channelsArr = obj.optJSONArray("channels") ?: JSONArray()
        val channels = buildList {
            for (i in 0 until channelsArr.length()) {
                val c = channelsArr.getJSONObject(i)
                add(parseChannelJson(c, now))
            }
        }
        val videosArr = obj.optJSONArray("videos") ?: JSONArray()
        val videos = buildList {
            for (i in 0 until videosArr.length()) {
                val v = videosArr.getJSONObject(i)
                add(parseCatalogVideoJson(v, now))
            }
        }
        val removedVideos = obj.optJSONArray("removed_video_ids")?.toStringList().orEmpty()
        val removedChannels = obj.optJSONArray("removed_channel_ids")?.toStringList().orEmpty()

        return CatalogPageResponse(
            catalogRev = obj.getLong("catalog_rev"),
            minCatalogRev = obj.optLong("min_catalog_rev", 0L),
            fullRefreshRequired = obj.optBoolean("full_refresh_required", false),
            channels = channels,
            videos = videos,
            removedVideoIds = removedVideos,
            removedChannelIds = removedChannels,
            nextCursor = if (obj.isNull("next_cursor")) null else obj.optString("next_cursor").ifEmpty { null }
        )
    }

    private fun parseVideoDetail(bodyStr: String): VideoDetailResponse {
        val obj = JSONObject(bodyStr)
        val now = nowMsProvider()
        val channel = parseChannelJson(obj.getJSONObject("channel"), now)
        val baseVideo = parseCatalogVideoJson(obj, now)
        val sbArr = obj.optJSONArray("sponsorblock_segments") ?: JSONArray()
        val sbSegments = buildList {
            for (i in 0 until sbArr.length()) {
                val s = sbArr.getJSONObject(i)
                add(
                    SponsorBlockSegment(
                        startMs = s.getLong("start_ms"),
                        endMs = s.getLong("end_ms"),
                        category = s.getString("category"),
                        action = s.optString("action", "skip")
                    )
                )
            }
        }
        val video = baseVideo.copy(
            description = obj.optString("description", ""),
            sponsorblockJson = SponsorBlockSegment.toJson(sbSegments)
        )

        val variantsArr = obj.optJSONArray("variants") ?: JSONArray()
        val variants = buildList {
            for (i in 0 until variantsArr.length()) {
                val vr = variantsArr.getJSONObject(i)
                add(
                    VideoVariantRecord(
                        variantId = vr.getString("variant_id"),
                        videoId = video.videoId,
                        origin = "server",
                        rootId = null,
                        relPath = null,
                        location = null,
                        container = vr.getString("container"),
                        width = vr.optInt("width", 0),
                        height = vr.optInt("height", 0),
                        videoCodec = if (vr.isNull("video_codec")) null else vr.optString("video_codec"),
                        audioCodec = if (vr.isNull("audio_codec")) null else vr.optString("audio_codec"),
                        bitrateKbps = if (vr.isNull("bitrate_kbps")) null else vr.optInt("bitrate_kbps"),
                        sizeBytes = vr.getLong("size_bytes"),
                        mtimeNs = null,
                        infoMtimeNs = null,
                        etag = if (vr.isNull("etag")) null else vr.optString("etag"),
                        isPrimary = vr.optBoolean("is_primary", false),
                        isAvailable = vr.optBoolean("is_available", true)
                    )
                )
            }
        }

        val subsArr = obj.optJSONArray("subtitle_tracks") ?: JSONArray()
        val subtitles = buildList {
            for (i in 0 until subsArr.length()) {
                val st = subsArr.getJSONObject(i)
                add(
                    SubtitleTrackRecord(
                        trackId = st.getString("track_id"),
                        videoId = video.videoId,
                        variantId = st.getString("variant_id"),
                        source = st.getString("source"),
                        streamIndex = if (st.isNull("stream_index")) null else st.optInt("stream_index"),
                        sidecarName = null,
                        codec = st.getString("codec"),
                        kind = st.getString("kind"),
                        language = if (st.isNull("language")) null else st.optString("language"),
                        label = st.getString("label"),
                        isForced = st.optBoolean("is_forced", false),
                        isDefaultInFile = st.optBoolean("is_default_in_file", false)
                    )
                )
            }
        }

        val chaptersArr = obj.optJSONArray("chapters") ?: JSONArray()
        val chapters = buildList {
            for (i in 0 until chaptersArr.length()) {
                val ch = chaptersArr.getJSONObject(i)
                val start = ch.getLong("start_ms")
                val end = ch.getLong("end_ms")
                if (end > start) {
                    add(
                        ChapterRecord(
                            videoId = video.videoId,
                            idx = ch.optInt("index", i),
                            startMs = start,
                            endMs = end,
                            title = ch.optString("title", "")
                        )
                    )
                }
            }
        }

        val commentsArr = obj.optJSONArray("comments") ?: JSONArray()
        val comments = buildList {
            for (i in 0 until commentsArr.length()) {
                val cm = commentsArr.getJSONObject(i)
                val rank = cm.optInt("rank", i + 1)
                if (rank in 1..100) {
                    add(
                        CommentRecord(
                            videoId = video.videoId,
                            rank = rank,
                            commentId = cm.getString("comment_id"),
                            author = cm.getString("author"),
                            text = cm.getString("text"),
                            likeCount = cm.optLong("like_count", 0L).coerceAtLeast(0L),
                            publishedAt = if (cm.isNull("published_at_ms")) null else cm.optLong("published_at_ms"),
                            isPinned = cm.optBoolean("is_pinned", false)
                        )
                    )
                }
            }
        }

        return VideoDetailResponse(
            video = video,
            channel = channel,
            variants = variants,
            subtitleTracks = subtitles,
            chapters = chapters,
            comments = comments
        )
    }

    private fun parseChannelJson(c: JSONObject, now: Long): ChannelRecord {
        val name = c.getString("name")
        return ChannelRecord(
            channelId = c.getString("channel_id"),
            name = name,
            normName = DeterministicIds.norm(name),
            avatarExt = if (c.optBoolean("has_avatar", false)) "jpg" else null,
            catalogRev = c.optLong("catalog_rev", 0L),
            createdAt = now,
            updatedAt = now,
            videoCount = c.optInt("video_count", 0),
            onetokCount = c.optInt("onetok_count", 0)
        )
    }

    private fun parseCatalogVideoJson(v: JSONObject, now: Long): VideoRecord {
        return VideoRecord(
            videoId = v.getString("video_id"),
            channelId = v.getString("channel_id"),
            title = v.getString("title"),
            durationMs = v.optLong("duration_ms", 0L).coerceAtLeast(0L),
            uploadDate = if (v.isNull("upload_date")) null else v.optString("upload_date").takeIf { ContractConstants.UPLOAD_DATE_REGEX.matches(it) },
            viewCount = if (v.isNull("view_count")) null else v.optLong("view_count"),
            likeCount = if (v.isNull("like_count")) null else v.optLong("like_count"),
            isOneTok = v.optBoolean("is_onetok", false),
            seriesId = if (v.isNull("series_id")) null else v.optString("series_id"),
            seriesTitle = if (v.isNull("series_title")) null else v.optString("series_title"),
            seriesPosition = if (v.isNull("series_position")) null else v.optInt("series_position"),
            width = v.optInt("width", 0),
            height = v.optInt("height", 0),
            hasSubtitles = v.optBoolean("has_subtitles", false),
            hasThumbnail = v.optBoolean("has_thumbnail", false),
            isAvailable = v.optBoolean("is_available", true),
            addedAt = v.optLong("added_at_ms", now),
            updatedAt = now,
            catalogRev = v.optLong("catalog_rev", 0L),
            inServerCatalog = true
        )
    }

    private fun serializeSyncBatch(batch: SyncBatch): JSONObject {
        return JSONObject().apply {
            put("watch_history", JSONArray().apply {
                for (r in batch.watchHistory) {
                    put(JSONObject().apply {
                        put("video_id", r.videoId)
                        put("position_ms", r.positionMs)
                        put("duration_ms", r.durationMs)
                        put("completed", r.completed)
                        put("watch_count", r.watchCount)
                        put("last_watched_at", r.lastWatchedAt)
                        put("updated_at", r.updatedAt)
                        put("deleted_at", r.deletedAt ?: JSONObject.NULL)
                        put("device_id", r.deviceId)
                        put("sync_rev", r.syncRev)
                    })
                }
            })
            put("video_reactions", JSONArray().apply {
                for (r in batch.videoReactions) {
                    put(JSONObject().apply {
                        put("video_id", r.videoId)
                        put("reaction", r.reaction ?: JSONObject.NULL)
                        put("not_interested", r.notInterested)
                        put("updated_at", r.updatedAt)
                        put("deleted_at", r.deletedAt ?: JSONObject.NULL)
                        put("device_id", r.deviceId)
                        put("sync_rev", r.syncRev)
                    })
                }
            })
            put("playlists", JSONArray().apply {
                for (r in batch.playlists) {
                    put(JSONObject().apply {
                        put("playlist_id", r.playlistId)
                        put("title", r.title)
                        put("description", r.description)
                        put("created_at", r.createdAt)
                        put("updated_at", r.updatedAt)
                        put("deleted_at", r.deletedAt ?: JSONObject.NULL)
                        put("device_id", r.deviceId)
                        put("sync_rev", r.syncRev)
                    })
                }
            })
            put("playlist_items", JSONArray().apply {
                for (r in batch.playlistItems) {
                    put(JSONObject().apply {
                        put("playlist_id", r.playlistId)
                        put("video_id", r.videoId)
                        put("position", r.position)
                        put("added_at", r.addedAt)
                        put("updated_at", r.updatedAt)
                        put("deleted_at", r.deletedAt ?: JSONObject.NULL)
                        put("device_id", r.deviceId)
                        put("sync_rev", r.syncRev)
                    })
                }
            })
            put("channel_subscriptions", JSONArray().apply {
                for (r in batch.channelSubscriptions) {
                    put(JSONObject().apply {
                        put("channel_id", r.channelId)
                        put("subscribed_at", r.subscribedAt)
                        put("updated_at", r.updatedAt)
                        put("deleted_at", r.deletedAt ?: JSONObject.NULL)
                        put("device_id", r.deviceId)
                        put("sync_rev", r.syncRev)
                    })
                }
            })
            put("user_preferences_sync", JSONArray().apply {
                for (r in batch.userPreferences) {
                    put(JSONObject().apply {
                        put("pref_key", r.prefKey)
                        put("value_json", r.valueJson)
                        put("updated_at", r.updatedAt)
                        put("deleted_at", r.deletedAt ?: JSONObject.NULL)
                        put("device_id", r.deviceId)
                        put("sync_rev", r.syncRev)
                    })
                }
            })
        }
    }

    private fun parseSyncResponse(bodyStr: String): SyncResponse {
        val obj = JSONObject(bodyStr)
        val pushArr = obj.optJSONArray("push_results") ?: JSONArray()
        val pushWh = mutableListOf<WatchHistoryRecord>()
        val pushVr = mutableListOf<VideoReactionRecord>()
        val pushPl = mutableListOf<PlaylistRecord>()
        val pushPi = mutableListOf<PlaylistItemRecord>()
        val pushCs = mutableListOf<ChannelSubscriptionRecord>()
        val pushUp = mutableListOf<UserPreferenceRecord>()

        for (i in 0 until pushArr.length()) {
            val item = pushArr.getJSONObject(i)
            val table = item.getString("table")
            val row = item.getJSONObject("row")
            when (table) {
                "watch_history" -> pushWh.add(parseWatchHistoryJson(row))
                "video_reactions" -> pushVr.add(parseVideoReactionJson(row))
                "playlists" -> pushPl.add(parsePlaylistJson(row))
                "playlist_items" -> pushPi.add(parsePlaylistItemJson(row))
                "channel_subscriptions" -> pushCs.add(parseChannelSubJson(row))
                "user_preferences_sync" -> pushUp.add(parseUserPrefJson(row))
            }
        }

        val changesObj = obj.optJSONObject("changes") ?: JSONObject()
        val changesBatch = SyncBatch(
            watchHistory = changesObj.optJSONArray("watch_history")?.mapObjects { parseWatchHistoryJson(it) }.orEmpty(),
            videoReactions = changesObj.optJSONArray("video_reactions")?.mapObjects { parseVideoReactionJson(it) }.orEmpty(),
            playlists = changesObj.optJSONArray("playlists")?.mapObjects { parsePlaylistJson(it) }.orEmpty(),
            playlistItems = changesObj.optJSONArray("playlist_items")?.mapObjects { parsePlaylistItemJson(it) }.orEmpty(),
            channelSubscriptions = changesObj.optJSONArray("channel_subscriptions")?.mapObjects { parseChannelSubJson(it) }.orEmpty(),
            userPreferences = changesObj.optJSONArray("user_preferences_sync")?.mapObjects { parseUserPrefJson(it) }.orEmpty()
        )

        return SyncResponse(
            serverTimeMs = obj.getLong("server_time_ms"),
            serverRev = obj.getLong("server_rev"),
            minTombstoneRev = obj.optLong("min_tombstone_rev", 0L),
            fullResyncRequired = obj.optBoolean("full_resync_required", false),
            pushApplied = obj.optBoolean("push_applied", false),
            pushResults = SyncBatch(pushWh, pushVr, pushPl, pushPi, pushCs, pushUp),
            changes = changesBatch,
            nextCursor = if (obj.isNull("next_cursor")) null else obj.optString("next_cursor").ifEmpty { null }
        )
    }

    private fun parseWatchHistoryJson(o: JSONObject) = WatchHistoryRecord(
        videoId = o.getString("video_id"),
        positionMs = o.getLong("position_ms"),
        durationMs = o.getLong("duration_ms"),
        completed = o.getBoolean("completed"),
        watchCount = o.getInt("watch_count"),
        lastWatchedAt = o.getLong("last_watched_at"),
        updatedAt = o.getLong("updated_at"),
        deletedAt = if (o.isNull("deleted_at")) null else o.getLong("deleted_at"),
        deviceId = o.getString("device_id"),
        syncRev = o.getLong("sync_rev"),
        isDirty = false
    )

    private fun parseVideoReactionJson(o: JSONObject) = VideoReactionRecord(
        videoId = o.getString("video_id"),
        reaction = if (o.isNull("reaction")) null else o.getInt("reaction"),
        notInterested = o.getBoolean("not_interested"),
        updatedAt = o.getLong("updated_at"),
        deletedAt = if (o.isNull("deleted_at")) null else o.getLong("deleted_at"),
        deviceId = o.getString("device_id"),
        syncRev = o.getLong("sync_rev"),
        isDirty = false
    )

    private fun parsePlaylistJson(o: JSONObject) = PlaylistRecord(
        playlistId = o.getString("playlist_id"),
        title = o.getString("title"),
        description = o.optString("description", ""),
        createdAt = o.getLong("created_at"),
        updatedAt = o.getLong("updated_at"),
        deletedAt = if (o.isNull("deleted_at")) null else o.getLong("deleted_at"),
        deviceId = o.getString("device_id"),
        syncRev = o.getLong("sync_rev"),
        isDirty = false
    )

    private fun parsePlaylistItemJson(o: JSONObject) = PlaylistItemRecord(
        playlistId = o.getString("playlist_id"),
        videoId = o.getString("video_id"),
        position = o.getDouble("position"),
        addedAt = o.getLong("added_at"),
        updatedAt = o.getLong("updated_at"),
        deletedAt = if (o.isNull("deleted_at")) null else o.getLong("deleted_at"),
        deviceId = o.getString("device_id"),
        syncRev = o.getLong("sync_rev"),
        isDirty = false
    )

    private fun parseChannelSubJson(o: JSONObject) = ChannelSubscriptionRecord(
        channelId = o.getString("channel_id"),
        subscribedAt = o.getLong("subscribed_at"),
        updatedAt = o.getLong("updated_at"),
        deletedAt = if (o.isNull("deleted_at")) null else o.getLong("deleted_at"),
        deviceId = o.getString("device_id"),
        syncRev = o.getLong("sync_rev"),
        isDirty = false
    )

    private fun parseUserPrefJson(o: JSONObject) = UserPreferenceRecord(
        prefKey = o.getString("pref_key"),
        valueJson = o.getString("value_json"),
        updatedAt = o.getLong("updated_at"),
        deletedAt = if (o.isNull("deleted_at")) null else o.getLong("deleted_at"),
        deviceId = o.getString("device_id"),
        syncRev = o.getLong("sync_rev"),
        isDirty = false
    )

    private fun JSONArray.toStringList(): List<String> = buildList {
        for (i in 0 until length()) add(getString(i))
    }

    private fun <T> JSONArray.mapObjects(transform: (JSONObject) -> T): List<T> = buildList {
        for (i in 0 until length()) add(transform(getJSONObject(i)))
    }
}
