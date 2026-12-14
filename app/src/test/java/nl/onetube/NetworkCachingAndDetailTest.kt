package nl.onetube

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import nl.onetube.data.db.CatalogDao
import nl.onetube.data.db.OneTubeDatabase
import nl.onetube.data.db.SyncDao
import nl.onetube.data.security.PairTokenStore
import nl.onetube.network.ApiResult
import nl.onetube.network.EtagConditionalInterceptor
import nl.onetube.network.LanDiscoveryClient
import nl.onetube.network.OneTubeApiClient
import okhttp3.Request
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.InetSocketAddress
import java.nio.file.Files
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import java.util.zip.GZIPOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class NetworkCachingAndDetailTest {

    private class MemoryTokenStore(private var token: String? = "test_pair_token_0123456789abcdef") : PairTokenStore {
        override fun getToken(): String? = token
        override fun saveToken(token: String) { this.token = token }
        override fun clearToken() { this.token = null }
    }

    private fun gzipBytes(text: String): ByteArray {
        val baos = ByteArrayOutputStream()
        GZIPOutputStream(baos).use { it.write(text.toByteArray(Charsets.UTF_8)) }
        return baos.toByteArray()
    }

    @Test
    fun applicationIdAndNamespaceAreFinalNlOnetube() {
        assertEquals("nl.onetube", BuildConfig.APPLICATION_ID)
    }

    @Test
    fun jsonDetailUsesGzipAndPersistsAllFieldsWhileStreamAndMediaNeverSendGzip() = runBlocking {
        val tempDir = Files.createTempDirectory("onetube_detail_gzip_test").toFile()
        val capturedDetailAcceptEncoding = AtomicReference<String>("")
        val capturedStreamAcceptEncoding = AtomicReference<String>("")
        val capturedMediaAcceptEncoding = AtomicReference<String>("")

        val videoId = "yt_dQw4w9WgXcQ"
        val channelId = nl.onetube.core.DeterministicIds.computeChannelId("Test Creator")
        val detailJson = """
            {
              "video_id": "$videoId",
              "channel_id": "$channelId",
              "title": "Detail Fetch Test Video",
              "description": "Full server video description saved to SQLite.",
              "duration_ms": 213000,
              "upload_date": "2024-06-15",
              "view_count": 42000,
              "like_count": 1337,
              "is_onetok": false,
              "width": 1920,
              "height": 1080,
              "has_subtitles": true,
              "has_thumbnail": true,
              "is_available": true,
              "added_at_ms": 1718400000000,
              "catalog_rev": 7,
              "channel": {
                "channel_id": "$channelId",
                "name": "Test Creator",
                "has_avatar": true,
                "catalog_rev": 7,
                "video_count": 10,
                "onetok_count": 2
              },
              "variants": [
                {
                  "variant_id": "v_1080p",
                  "container": "mp4",
                  "width": 1920,
                  "height": 1080,
                  "video_codec": "avc1",
                  "audio_codec": "mp4a",
                  "bitrate_kbps": 4500,
                  "size_bytes": 12345678,
                  "etag": "\"var-1080\"",
                  "is_primary": true,
                  "is_available": true
                }
              ],
              "subtitle_tracks": [
                {
                  "track_id": "sub_nl_1",
                  "variant_id": "v_1080p",
                  "source": "sidecar",
                  "stream_index": null,
                  "codec": "vtt",
                  "kind": "text",
                  "language": "nl",
                  "label": "Nederlands",
                  "is_forced": false,
                  "is_default_in_file": false
                }
              ],
              "chapters": [
                { "index": 0, "start_ms": 0, "end_ms": 60000, "title": "Intro" },
                { "index": 1, "start_ms": 60000, "end_ms": 213000, "title": "Hoofddeel" }
              ],
              "sponsorblock_segments": [
                { "start_ms": 15000, "end_ms": 30000, "category": "sponsor", "action": "skip" }
              ],
              "comments": [
                {
                  "rank": 1,
                  "comment_id": "c_1",
                  "author": "Viewer",
                  "text": "Geweldige video!",
                  "like_count": 99,
                  "published_at_ms": 1718410000000,
                  "is_pinned": true
                }
              ]
            }
        """.trimIndent()

        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/api/v1/library/video/$videoId") { ex ->
            capturedDetailAcceptEncoding.set(ex.requestHeaders.getFirst("Accept-Encoding").orEmpty())
            val gz = gzipBytes(detailJson)
            ex.responseHeaders.add("Content-Type", "application/json; charset=utf-8")
            ex.responseHeaders.add("Content-Encoding", "gzip")
            ex.sendResponseHeaders(200, gz.size.toLong())
            ex.responseBody.use { it.write(gz) }
        }
        server.createContext("/api/v1/stream/$videoId") { ex ->
            capturedStreamAcceptEncoding.set(ex.requestHeaders.getFirst("Accept-Encoding").orEmpty())
            val payload = ByteArray(16) { it.toByte() }
            ex.responseHeaders.add("Content-Type", "video/mp4")
            ex.sendResponseHeaders(200, payload.size.toLong())
            ex.responseBody.use { it.write(payload) }
        }
        server.createContext("/api/v1/media/thumbnail/$videoId") { ex ->
            capturedMediaAcceptEncoding.set(ex.requestHeaders.getFirst("Accept-Encoding").orEmpty())
            val payload = byteArrayOf(1, 2, 3, 4)
            ex.responseHeaders.add("Content-Type", "image/webp")
            ex.responseHeaders.add("ETag", "\"thumb-v1\"")
            ex.sendResponseHeaders(200, payload.size.toLong())
            ex.responseBody.use { it.write(payload) }
        }
        server.start()

        try {
            val port = server.address.port
            val context = ApplicationProvider.getApplicationContext<Context>()
            val db = OneTubeDatabase(File(tempDir, "onetube.db").absolutePath)
            val syncDao = SyncDao(db)
            val catalogDao = CatalogDao(db)
            syncDao.savePairedServer("srv_test", "TestServer", "127.0.0.1", port)

            val apiClient = OneTubeApiClient(
                syncDao = syncDao,
                tokenStore = MemoryTokenStore(),
                discoveryClient = LanDiscoveryClient(context),
                mediaCacheDir = File(tempDir, "cache")
            )

            // 1. JSON detail request sends Accept-Encoding: gzip and decompresses gzipped JSON
            val result = apiClient.fetchVideoDetail(videoId)
            assertTrue("Expected Success but got $result", result is ApiResult.Success)
            assertTrue(
                "JSON API must request gzip encoding, got '${capturedDetailAcceptEncoding.get()}'",
                capturedDetailAcceptEncoding.get().contains("gzip", ignoreCase = true)
            )
            val data = (result as ApiResult.Success).data
            catalogDao.saveVideoDetailFromServer(
                video = data.video,
                channel = data.channel,
                variants = data.variants,
                subtitles = data.subtitleTracks,
                chapters = data.chapters,
                comments = data.comments
            )

            // Verify all detail tables saved locally in SQLite
            val stored = catalogDao.getVideoDetail(videoId)
            assertNotNull(stored)
            assertEquals("Full server video description saved to SQLite.", stored!!.video.description)
            assertEquals(1, stored.variants.size)
            assertEquals("v_1080p", stored.variants.first().variantId)
            assertEquals(1, stored.subtitleTracks.size)
            assertEquals("sub_nl_1", stored.subtitleTracks.first().trackId)
            assertEquals(2, stored.chapters.size)
            assertEquals("Intro", stored.chapters[0].title)
            assertEquals(1, stored.sponsorBlockSegments.size)
            assertEquals("sponsor", stored.sponsorBlockSegments[0].category)
            assertEquals(1, stored.comments.size)
            assertEquals("Geweldige video!", stored.comments[0].text)

            // 2. /stream and /media/* must NEVER send Accept-Encoding: gzip
            apiClient.mediaHttpClient.newCall(
                Request.Builder().url(apiClient.buildStreamUrl("127.0.0.1", port, videoId)).get().build()
            ).execute().use { resp ->
                assertEquals(200, resp.code)
            }
            assertFalse(
                "/stream must never send gzip, got '${capturedStreamAcceptEncoding.get()}'",
                capturedStreamAcceptEncoding.get().contains("gzip", ignoreCase = true)
            )

            apiClient.mediaCacheHttpClient.newCall(
                Request.Builder().url(apiClient.buildThumbnailUrl("127.0.0.1", port, videoId)).get().build()
            ).execute().use { resp ->
                assertEquals(200, resp.code)
            }
            assertFalse(
                "/media/* must never send gzip, got '${capturedMediaAcceptEncoding.get()}'",
                capturedMediaAcceptEncoding.get().contains("gzip", ignoreCase = true)
            )

            db.close()
        } finally {
            server.stop(0)
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun etagAndIfNoneMatch304WorksForThumbnailsAvatarsAndSubtitlesIncludingOfflineFallback() = runBlocking {
        val tempDir = Files.createTempDirectory("onetube_etag_304_test").toFile()
        val thumbHits = AtomicInteger(0)
        val avatarHits = AtomicInteger(0)
        val subHits = AtomicInteger(0)
        val thumbBytes = "WEBP_THUMBNAIL_PAYLOAD".toByteArray(Charsets.UTF_8)
        val avatarBytes = "WEBP_AVATAR_PAYLOAD".toByteArray(Charsets.UTF_8)
        val vttBytes = "WEBVTT\n\n00:00:01.000 --> 00:00:03.000\nHallo OneTube\n".toByteArray(Charsets.UTF_8)

        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/api/v1/media/thumbnail/yt_abc12345678") { ex ->
            thumbHits.incrementAndGet()
            val inm = ex.requestHeaders.getFirst("If-None-Match")
            if (inm == "\"etag-thumb-1\"") {
                ex.sendResponseHeaders(304, -1)
                ex.close()
            } else {
                ex.responseHeaders.add("Content-Type", "image/webp")
                ex.responseHeaders.add("ETag", "\"etag-thumb-1\"")
                ex.sendResponseHeaders(200, thumbBytes.size.toLong())
                ex.responseBody.use { it.write(thumbBytes) }
            }
        }
        server.createContext("/api/v1/media/avatar/ch_test123") { ex ->
            avatarHits.incrementAndGet()
            val inm = ex.requestHeaders.getFirst("If-None-Match")
            if (inm == "\"etag-avatar-1\"") {
                ex.sendResponseHeaders(304, -1)
                ex.close()
            } else {
                ex.responseHeaders.add("Content-Type", "image/webp")
                ex.responseHeaders.add("ETag", "\"etag-avatar-1\"")
                ex.sendResponseHeaders(200, avatarBytes.size.toLong())
                ex.responseBody.use { it.write(avatarBytes) }
            }
        }
        server.createContext("/api/v1/subtitles/yt_abc12345678/sub_nl") { ex ->
            subHits.incrementAndGet()
            val inm = ex.requestHeaders.getFirst("If-None-Match")
            if (inm == "\"etag-sub-1\"") {
                ex.sendResponseHeaders(304, -1)
                ex.close()
            } else {
                ex.responseHeaders.add("Content-Type", "text/vtt; charset=utf-8")
                ex.responseHeaders.add("ETag", "\"etag-sub-1\"")
                ex.sendResponseHeaders(200, vttBytes.size.toLong())
                ex.responseBody.use { it.write(vttBytes) }
            }
        }
        server.start()

        val port = server.address.port
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = OneTubeDatabase(File(tempDir, "onetube.db").absolutePath)
        val syncDao = SyncDao(db)
        val apiClient = OneTubeApiClient(
            syncDao = syncDao,
            tokenStore = MemoryTokenStore(),
            discoveryClient = LanDiscoveryClient(context),
            mediaCacheDir = File(tempDir, "cache")
        )

        try {
            // Thumbnail: 1st fetch = 200 network, 2nd fetch = 304 cached hit
            val thumbUrl = apiClient.buildThumbnailUrl("127.0.0.1", port, "yt_abc12345678")
            apiClient.mediaCacheHttpClient.newCall(Request.Builder().url(thumbUrl).get().build()).execute().use { r1 ->
                assertEquals(200, r1.code)
                assertEquals("network", r1.header(EtagConditionalInterceptor.HEADER_CACHE_STATUS))
                assertArrayEquals(thumbBytes, r1.body!!.bytes())
            }
            apiClient.mediaCacheHttpClient.newCall(Request.Builder().url(thumbUrl).get().build()).execute().use { r2 ->
                assertEquals(200, r2.code)
                assertEquals("304-hit", r2.header(EtagConditionalInterceptor.HEADER_CACHE_STATUS))
                assertArrayEquals(thumbBytes, r2.body!!.bytes())
            }
            assertEquals(2, thumbHits.get())

            // Avatar: 1st fetch = 200 network, 2nd fetch = 304 cached hit
            val avatarUrl = apiClient.buildAvatarUrl("127.0.0.1", port, "ch_test123")
            apiClient.mediaCacheHttpClient.newCall(Request.Builder().url(avatarUrl).get().build()).execute().use { r1 ->
                assertEquals(200, r1.code)
                assertEquals("network", r1.header(EtagConditionalInterceptor.HEADER_CACHE_STATUS))
                assertArrayEquals(avatarBytes, r1.body!!.bytes())
            }
            apiClient.mediaCacheHttpClient.newCall(Request.Builder().url(avatarUrl).get().build()).execute().use { r2 ->
                assertEquals(200, r2.code)
                assertEquals("304-hit", r2.header(EtagConditionalInterceptor.HEADER_CACHE_STATUS))
                assertArrayEquals(avatarBytes, r2.body!!.bytes())
            }
            assertEquals(2, avatarHits.get())

            // Subtitle: 1st fetch = 200 network, 2nd fetch = 304 cached hit via fetchSubtitleCachedFile
            val subFile1 = apiClient.fetchSubtitleCachedFile("127.0.0.1", port, "yt_abc12345678", "sub_nl", "vtt")
            assertNotNull(subFile1)
            assertEquals(String(vttBytes, Charsets.UTF_8), subFile1!!.readText(Charsets.UTF_8))

            val subFile2 = apiClient.fetchSubtitleCachedFile("127.0.0.1", port, "yt_abc12345678", "sub_nl", "vtt")
            assertNotNull(subFile2)
            assertEquals(String(vttBytes, Charsets.UTF_8), subFile2!!.readText(Charsets.UTF_8))
            assertEquals(2, subHits.get())

            // Stop server to simulate offline mode: ETag cache serves thumbnail & subtitle cleanly!
            server.stop(0)

            apiClient.mediaCacheHttpClient.newCall(Request.Builder().url(thumbUrl).get().build()).execute().use { offlineThumb ->
                assertEquals(200, offlineThumb.code)
                assertEquals("offline-hit", offlineThumb.header(EtagConditionalInterceptor.HEADER_CACHE_STATUS))
                assertArrayEquals(thumbBytes, offlineThumb.body!!.bytes())
            }

            val offlineSub = apiClient.fetchSubtitleCachedFile("127.0.0.1", port, "yt_abc12345678", "sub_nl", "vtt")
            assertNotNull(offlineSub)
            assertEquals(String(vttBytes, Charsets.UTF_8), offlineSub!!.readText(Charsets.UTF_8))
        } finally {
            runCatching { server.stop(0) }
            db.close()
            tempDir.deleteRecursively()
        }
    }
}
