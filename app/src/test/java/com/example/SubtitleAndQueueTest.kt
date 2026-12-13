package com.example

import com.example.data.model.VideoRecord
import com.example.data.model.VideoWithChannel
import com.example.player.QueueRules
import com.example.player.SubtitleCueProcessor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SubtitleAndQueueTest {

    private fun makeItem(id: String, seriesId: String? = null, pos: Int? = null, playable: Boolean = true): VideoWithChannel {
        return VideoWithChannel(
            video = VideoRecord(
                videoId = id,
                channelId = "ch_1",
                seriesId = seriesId,
                seriesTitle = seriesId?.let { "Series $it" },
                seriesPosition = pos,
                title = "Ep $id",
                description = "",
                durationMs = 120_000L,
                width = 1280,
                height = 720,
                uploadDate = "20260101",
                viewCount = 0L,
                isOneTok = false,
                hasThumbnail = false,
                isAvailable = playable,
                inServerCatalog = playable,
                addedAt = 0L,
                updatedAt = 0L
            ),
            channelName = "Chan",
            channelAvatarExt = null
        )
    }

    @Test
    fun subtitleRollUpDeduplicatesRollingCaptionsAndCapsAtTwoLines() {
        val processor = SubtitleCueProcessor()
        val step1 = processor.processCueTexts(listOf("Hello world"), "roll_up_two_lines")
        assertEquals(listOf("Hello world"), step1)

        val step2 = processor.processCueTexts(listOf("Hello world\nHow are you?"), "roll_up_two_lines")
        assertEquals(listOf("Hello world", "How are you?"), step2)

        val step3 = processor.processCueTexts(listOf("How are you?", "How are you?"), "roll_up_two_lines")
        assertEquals(listOf("Hello world", "How are you?"), step3)

        val step4 = processor.processCueTexts(listOf("Third line arrives"), "roll_up_two_lines")
        assertEquals(listOf("How are you?", "Third line arrives"), step4)
    }

    @Test
    fun subtitleReplaceOnNextReplacesPreviousBuffer() {
        val processor = SubtitleCueProcessor()
        processor.processCueTexts(listOf("First cue"), "replace_on_next")
        val second = processor.processCueTexts(listOf("Second cue"), "replace_on_next")
        assertEquals(listOf("Second cue"), second)
    }

    @Test
    fun looseVideoProducesEmptyQueue() {
        val result = QueueRules.buildQueue(
            currentVideoId = "loose_1",
            seriesId = null,
            isOneTok = false,
            playlistVideos = null,
            seriesVideos = null
        )
        assertTrue("Loose videos must have no queue", result.queue.isEmpty())
        assertFalse(result.isSeriesQueue)
        assertFalse(result.isPlaylistQueue)
    }

    @Test
    fun seriesVideoSlicesQueueStrictlyFromCurrentEpisodeToEnd() {
        val eps = listOf(
            makeItem("ep1", seriesId = "ser_a", pos = 1),
            makeItem("ep2", seriesId = "ser_a", pos = 2),
            makeItem("ep3", seriesId = "ser_a", pos = 3),
            makeItem("ep4", seriesId = "ser_a", pos = 4)
        )
        val result = QueueRules.buildQueue(
            currentVideoId = "ep2",
            seriesId = "ser_a",
            isOneTok = false,
            playlistVideos = null,
            seriesVideos = eps
        )
        assertTrue(result.isSeriesQueue)
        assertEquals(0, result.startIndex)
        assertEquals(listOf("ep2", "ep3", "ep4"), result.queue.map { it.video.videoId })
    }
}
