package com.example

import com.example.data.model.VideoReactionRecord
import com.example.data.model.VideoRecord
import com.example.data.model.VideoWithChannel
import com.example.data.model.WatchHistoryRecord
import com.example.domain.CategoryClassifier
import com.example.domain.HomeCategory
import com.example.domain.RecommendationEngine
import com.example.domain.RecommendationInput
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RecommendationEngineTest {

    private val nowMs = 1_750_000_000_000L
    private val dayMs = 86_400_000L

    private fun makeVideo(
        id: String,
        title: String = "Video $id",
        channelId: String = "ch_1",
        channelName: String = "Channel 1",
        isOneTok: Boolean = false,
        seriesId: String? = null,
        seriesPos: Int? = null,
        durationMs: Long = 600_000L
    ): VideoWithChannel {
        return VideoWithChannel(
            video = VideoRecord(
                videoId = id,
                channelId = channelId,
                seriesId = seriesId,
                seriesTitle = seriesId?.let { "Series $it" },
                seriesPosition = seriesPos,
                title = title,
                description = "",
                durationMs = durationMs,
                width = 1280,
                height = 720,
                uploadDate = "20260101",
                viewCount = 1000L,
                isOneTok = isOneTok,
                hasThumbnail = true,
                isAvailable = true,
                inServerCatalog = true,
                addedAt = nowMs,
                updatedAt = nowMs
            ),
            channelName = channelName,
            channelAvatarExt = null
        )
    }

    private fun makeHistory(
        videoId: String,
        positionMs: Long,
        durationMs: Long,
        completed: Boolean,
        lastWatchedAt: Long
    ) = WatchHistoryRecord(
        videoId = videoId,
        positionMs = positionMs,
        durationMs = durationMs,
        completed = completed,
        watchCount = 1,
        lastWatchedAt = lastWatchedAt,
        updatedAt = lastWatchedAt,
        deletedAt = null,
        deviceId = "dev_test",
        syncRev = 0L
    )

    private fun makeReaction(
        videoId: String,
        reaction: Int?,
        notInterested: Boolean
    ) = VideoReactionRecord(
        videoId = videoId,
        reaction = reaction,
        notInterested = notInterested,
        updatedAt = nowMs,
        deletedAt = null,
        deviceId = "dev_test",
        syncRev = 0L
    )

    @Test
    fun excludesOneTokAndNotInterested() {
        val vNormal = makeVideo("v_norm")
        val vOneTok = makeVideo("v_tok", isOneTok = true)
        val vHidden = makeVideo("v_hid")

        val res = RecommendationEngine.recommend(
            RecommendationInput(
                videos = listOf(vNormal, vOneTok, vHidden),
                watchHistory = emptyList(),
                reactions = listOf(makeReaction("v_hid", null, true)),
                subscribedChannelIds = emptySet(),
                watchLaterVideoIds = emptySet(),
                nowMs = nowMs
            )
        )

        val ids = res.feed.map { it.video.videoId }
        assertEquals(listOf("v_norm"), ids)
    }

    @Test
    fun continueWatchingPinnedFor3DaysAndResetDetectedAfter10Days() {
        val vRecent = makeVideo("v_recent")
        val vStalePin = makeVideo("v_stale_pin")
        val vExpired = makeVideo("v_expired")

        val history = listOf(
            makeHistory("v_recent", 60_000L, 600_000L, false, nowMs - 1 * dayMs),
            makeHistory("v_stale_pin", 60_000L, 600_000L, false, nowMs - 5 * dayMs),
            makeHistory("v_expired", 60_000L, 600_000L, false, nowMs - 12 * dayMs)
        )

        val res = RecommendationEngine.recommend(
            RecommendationInput(
                videos = listOf(vRecent, vStalePin, vExpired),
                watchHistory = history,
                reactions = emptyList(),
                subscribedChannelIds = emptySet(),
                watchLaterVideoIds = emptySet(),
                resetProgressAfter10Days = true,
                nowMs = nowMs
            )
        )

        assertEquals(listOf("v_recent"), res.continueWatching.map { it.video.videoId })
        assertEquals(setOf("v_expired"), res.expiredProgressVideoIds)
    }

    @Test
    fun watchLaterBoostAnd180DayCompletedCooldown() {
        val vPlain = makeVideo("v_plain", channelId = "ch_a")
        val vWatchLater = makeVideo("v_wl", channelId = "ch_b")
        val vCompletedRecent = makeVideo("v_done_recent", channelId = "ch_c")
        val vCompletedOld = makeVideo("v_done_old", channelId = "ch_d")

        val history = listOf(
            makeHistory("v_done_recent", 600_000L, 600_000L, true, nowMs - 30 * dayMs),
            makeHistory("v_done_old", 600_000L, 600_000L, true, nowMs - 200 * dayMs)
        )

        val res = RecommendationEngine.recommend(
            RecommendationInput(
                videos = listOf(vPlain, vWatchLater, vCompletedRecent, vCompletedOld),
                watchHistory = history,
                reactions = emptyList(),
                subscribedChannelIds = emptySet(),
                watchLaterVideoIds = setOf("v_wl"),
                nowMs = nowMs
            )
        )

        val ids = res.feed.map { it.video.videoId }
        assertEquals("v_wl", ids.first())
        assertFalse("Completed within 180d must be excluded", "v_done_recent" in ids)
        assertTrue("Completed > 180d ago should return", "v_done_old" in ids)
    }

    @Test
    fun sequentialSeriesRuleNeverRecommendsEp2BeforeEp1AndRecommendsNextAfterWatching() {
        val ep1 = makeVideo("ep1", seriesId = "ser_1", seriesPos = 1)
        val ep2 = makeVideo("ep2", seriesId = "ser_1", seriesPos = 2)
        val ep3 = makeVideo("ep3", seriesId = "ser_1", seriesPos = 3)

        val before = RecommendationEngine.recommend(
            RecommendationInput(
                videos = listOf(ep1, ep2, ep3),
                watchHistory = emptyList(),
                reactions = emptyList(),
                subscribedChannelIds = emptySet(),
                watchLaterVideoIds = emptySet(),
                nowMs = nowMs
            )
        )
        assertEquals(listOf("ep1"), before.feed.map { it.video.videoId })

        val afterEp1 = RecommendationEngine.recommend(
            RecommendationInput(
                videos = listOf(ep1, ep2, ep3),
                watchHistory = listOf(
                    makeHistory("ep1", 600_000L, 600_000L, true, nowMs - 2 * dayMs)
                ),
                reactions = emptyList(),
                subscribedChannelIds = emptySet(),
                watchLaterVideoIds = emptySet(),
                nowMs = nowMs
            )
        )
        assertEquals(listOf("ep2"), afterEp1.feed.map { it.video.videoId })
    }

    @Test
    fun diversityRuleNeverPlacesMoreThanTwoFromSameChannelConsecutively() {
        val videos = listOf(
            makeVideo("a1", channelId = "ch_a"),
            makeVideo("a2", channelId = "ch_a"),
            makeVideo("a3", channelId = "ch_a"),
            makeVideo("a4", channelId = "ch_a"),
            makeVideo("b1", channelId = "ch_b"),
            makeVideo("c1", channelId = "ch_c")
        )
        val res = RecommendationEngine.recommend(
            RecommendationInput(
                videos = videos,
                watchHistory = emptyList(),
                reactions = emptyList(),
                subscribedChannelIds = setOf("ch_a"),
                watchLaterVideoIds = emptySet(),
                nowMs = nowMs
            )
        )

        val channels = res.feed.map { it.video.channelId }
        for (i in 2 until channels.size) {
            assertFalse(
                "Found 3 consecutive videos from ${channels[i]} at index $i: $channels",
                channels[i] == channels[i - 1] && channels[i] == channels[i - 2]
            )
        }
    }

    @Test
    fun categoryClassifierUsesBuiltInAndCustomKeywords() {
        val gamingVid = makeVideo("g1", title = "Minecraft Hardcore Episode 1", channelName = "PixelCraft")
        val unknownVid = makeVideo("u1", title = "Factorio Megabase Blueprint", channelName = "FactoryBuilder")

        assertEquals(HomeCategory.GAMING, CategoryClassifier.classify(gamingVid))
        assertEquals(HomeCategory.OTHER, CategoryClassifier.classify(unknownVid))

        val reclassified = CategoryClassifier.classify(
            item = unknownVid,
            customCategoryKeywords = mapOf("gaming" to listOf("factorio"))
        )
        assertEquals(HomeCategory.GAMING, reclassified)
    }
}
