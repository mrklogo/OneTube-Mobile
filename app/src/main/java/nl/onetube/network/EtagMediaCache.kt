package nl.onetube.network

import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import java.io.File
import java.io.IOException
import java.security.MessageDigest

/**
 * Lightweight disk cache for HTTP ETag / If-None-Match (304 Not Modified) revalidation
 * of OneTube thumbnails, channel avatars, and sidecar subtitles (§6.4, §7.11-7.13).
 *
 * Keyed by normalized URL path + query so cache survives LAN IP changes.
 */
class EtagDiskCache(
    private val cacheDir: File,
    private val maxEntries: Int = 512
) {
    data class CachedEntry(
        val etag: String,
        val contentType: String?,
        val bytes: ByteArray,
        val file: File
    )

    private val lock = Any()

    init {
        cacheDir.mkdirs()
    }

    fun get(cacheKey: String): CachedEntry? = synchronized(lock) {
        val hash = sha256Hex(cacheKey)
        val metaFile = File(cacheDir, "$hash.meta")
        val dataFile = File(cacheDir, "$hash.bin")
        if (!metaFile.exists() || !dataFile.exists()) return null
        val lines = runCatching { metaFile.readLines(Charsets.UTF_8) }.getOrNull() ?: return null
        val etag = lines.getOrNull(0)?.trim().orEmpty()
        if (etag.isEmpty()) return null
        val contentType = lines.getOrNull(1)?.trim()?.takeIf { it.isNotEmpty() }
        val bytes = runCatching { dataFile.readBytes() }.getOrNull() ?: return null
        val now = System.currentTimeMillis()
        runCatching { dataFile.setLastModified(now) }
        CachedEntry(
            etag = etag,
            contentType = contentType,
            bytes = bytes,
            file = dataFile
        )
    }

    fun getFile(cacheKey: String): File? = synchronized(lock) {
        val hash = sha256Hex(cacheKey)
        val dataFile = File(cacheDir, "$hash.bin")
        if (dataFile.exists() && dataFile.length() > 0L) dataFile else null
    }

    fun put(cacheKey: String, etag: String, contentType: String?, bytes: ByteArray): File = synchronized(lock) {
        cacheDir.mkdirs()
        val hash = sha256Hex(cacheKey)
        val metaFile = File(cacheDir, "$hash.meta")
        val dataFile = File(cacheDir, "$hash.bin")
        val tmpData = File(cacheDir, "$hash.bin.tmp")
        val tmpMeta = File(cacheDir, "$hash.meta.tmp")

        tmpData.writeBytes(bytes)
        tmpMeta.writeText("$etag\n${contentType.orEmpty()}\n", Charsets.UTF_8)

        if (!tmpData.renameTo(dataFile)) {
            dataFile.writeBytes(bytes)
            tmpData.delete()
        }
        if (!tmpMeta.renameTo(metaFile)) {
            metaFile.writeText("$etag\n${contentType.orEmpty()}\n", Charsets.UTF_8)
            tmpMeta.delete()
        }

        evictIfNeededLocked()
        dataFile
    }

    fun clear() = synchronized(lock) {
        cacheDir.listFiles()?.forEach { runCatching { it.delete() } }
    }

    private fun evictIfNeededLocked() {
        val dataFiles = cacheDir.listFiles { f -> f.isFile && f.name.endsWith(".bin") } ?: return
        if (dataFiles.size <= maxEntries) return
        val toRemove = dataFiles.sortedBy { it.lastModified() }.take(dataFiles.size - maxEntries)
        for (file in toRemove) {
            val prefix = file.name.removeSuffix(".bin")
            runCatching { file.delete() }
            runCatching { File(cacheDir, "$prefix.meta").delete() }
        }
    }

    private fun sha256Hex(input: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
        val sb = StringBuilder(digest.size * 2)
        for (b in digest) {
            sb.append(HEX_CHARS[(b.toInt() ushr 4) and 0x0F])
            sb.append(HEX_CHARS[b.toInt() and 0x0F])
        }
        return sb.toString()
    }

    companion object {
        private val HEX_CHARS = "0123456789abcdef".toCharArray()
    }
}

/**
 * OkHttp interceptor adding If-None-Match conditional requests and transparent 304 Not Modified /
 * offline cache fallback for OneTube thumbnails, avatars, and subtitles (§6.4, §7.11-7.13).
 */
class EtagConditionalInterceptor(
    private val cache: EtagDiskCache
) : Interceptor {

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        if (!request.method.equals("GET", ignoreCase = true) || !isCacheablePath(request.url.encodedPath)) {
            return chain.proceed(request)
        }

        val cacheKey = buildCacheKey(request.url.encodedPath, request.url.encodedQuery)
        val cached = cache.get(cacheKey)

        val outgoingRequest = if (cached != null && request.header("If-None-Match").isNullOrBlank()) {
            request.newBuilder()
                .header("If-None-Match", cached.etag)
                .build()
        } else {
            request
        }

        val response = try {
            chain.proceed(outgoingRequest)
        } catch (io: IOException) {
            if (cached != null) {
                return buildCachedResponse(
                    request = outgoingRequest,
                    protocol = Protocol.HTTP_1_1,
                    cached = cached,
                    cacheStatus = "offline-hit"
                )
            }
            throw io
        }

        if (response.code == 304 && cached != null) {
            val protocol = response.protocol
            response.close()
            return buildCachedResponse(
                request = outgoingRequest,
                protocol = protocol,
                cached = cached,
                cacheStatus = "304-hit"
            )
        }

        if (response.code == 200) {
            val etag = response.header("ETag")
            val body = response.body
            if (!etag.isNullOrBlank() && body != null) {
                val contentLength = body.contentLength()
                if (contentLength in -1L..MAX_CACHEABLE_BYTES) {
                    val mediaType = body.contentType()
                    val bytes = body.bytes()
                    if (bytes.size <= MAX_CACHEABLE_BYTES) {
                        cache.put(cacheKey, etag, mediaType?.toString(), bytes)
                    }
                    return response.newBuilder()
                        .header(HEADER_CACHE_STATUS, "network")
                        .body(bytes.toResponseBody(mediaType))
                        .build()
                }
            }
        }

        return response
    }

    private fun buildCachedResponse(
        request: okhttp3.Request,
        protocol: Protocol,
        cached: EtagDiskCache.CachedEntry,
        cacheStatus: String
    ): Response {
        val mediaType = cached.contentType?.toMediaTypeOrNull()
        return Response.Builder()
            .request(request)
            .protocol(protocol)
            .code(200)
            .message("OK")
            .header("ETag", cached.etag)
            .header(HEADER_CACHE_STATUS, cacheStatus)
            .apply {
                if (!cached.contentType.isNullOrBlank()) {
                    header("Content-Type", cached.contentType)
                }
            }
            .body(cached.bytes.toResponseBody(mediaType))
            .build()
    }

    companion object {
        const val HEADER_CACHE_STATUS = "X-OneTube-Cache"
        private const val MAX_CACHEABLE_BYTES = 12L * 1024L * 1024L

        fun isCacheablePath(encodedPath: String): Boolean {
            return encodedPath.startsWith("/api/v1/media/thumbnail/") ||
                encodedPath.startsWith("/api/v1/media/avatar/") ||
                encodedPath.startsWith("/api/v1/subtitles/")
        }

        fun buildCacheKey(encodedPath: String, encodedQuery: String?): String {
            return if (encodedQuery.isNullOrBlank()) encodedPath else "$encodedPath?$encodedQuery"
        }
    }
}
