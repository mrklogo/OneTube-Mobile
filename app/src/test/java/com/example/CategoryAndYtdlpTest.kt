package com.example

import com.example.domain.CategoryClassifier
import com.example.domain.HomeCategory
import com.example.domain.YtdlpCodec
import com.example.domain.YtdlpCommandGenerator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CategoryAndYtdlpTest {

    @Test
    fun defaultGamingKeywordsClassifyKnownChannelsAndTitles() {
        val gamingCases = listOf(
            "Swayle" to "100 Days Hardcore Survival",
            "CaseOh" to "Horror Game Night",
            "GrogTV" to "Building the worst car",
            "Bionic" to "Testing crazy traps",
            "Huge Deer" to "New episode",
            "Markiplier" to "Scary indie night",
            "Sword4000" to "1000 Players Civilization",
            "ish" to "State Experiment Season 2",
            "Creator" to "Minecraft redstone tutorial",
            "Creator" to "GTA online heist",
            "Creator" to "BeamNG realistic crashes"
        )
        for ((channel, title) in gamingCases) {
            val result = CategoryClassifier.classify(title = title, channelName = channel)
            assertEquals("Expected GAMING for $channel - $title", HomeCategory.GAMING, result)
        }
    }

    @Test
    fun shortKeywordBoundaryPreventsFalsePositives() {
        // "ish" must not match "English" or "British" or "finish"
        val nonGaming = CategoryClassifier.classify(
            title = "Cooking a British dish to finish dinner",
            channelName = "Chef Kitchen"
        )
        assertEquals(HomeCategory.OTHER, nonGaming)

        // "nos" must not match "dinosaurs"
        val nonNews = CategoryClassifier.classify(
            title = "Exploring dinosaurs in a museum",
            channelName = "Nature Vlog"
        )
        assertEquals(HomeCategory.OTHER, nonNews)
    }

    @Test
    fun defaultHistoryAndNewsKeywordsClassifyCorrectly() {
        val historyCases = listOf(
            "Geschiedenis Hustle" to "De Tachtigjarige Oorlog",
            "History With Hilbert" to "Early Dutch Republic",
            "Studio Massa" to "De Gouden Eeuw uitgelegd",
            "A Day In History" to "Roman Legion life"
        )
        for ((channel, title) in historyCases) {
            assertEquals(
                "Expected HISTORY for $channel - $title",
                HomeCategory.HISTORY,
                CategoryClassifier.classify(title = title, channelName = channel)
            )
        }

        val newsCases = listOf(
            "PowNews" to "Straatinterviews vandaag",
            "Politiek Inzicht" to "Coalitie onderhandelingen",
            "NOS" to "Avondjournaal overzicht",
            "Den Haag Vandaag" to "Politiek debat in de Tweede Kamer"
        )
        for ((channel, title) in newsCases) {
            assertEquals(
                "Expected NEWS for $channel - $title",
                HomeCategory.NEWS,
                CategoryClassifier.classify(title = title, channelName = channel)
            )
        }
    }

    @Test
    fun customSyncedKeywordsReclassifyImmediately() {
        val before = CategoryClassifier.classify(
            title = "My custom synth jam",
            channelName = "ModularLab"
        )
        assertEquals(HomeCategory.OTHER, before)

        val custom = mapOf("gaming" to listOf("modularlab"))
        val after = CategoryClassifier.classify(
            title = "My custom synth jam",
            channelName = "ModularLab",
            customCategoryKeywords = custom
        )
        assertEquals(HomeCategory.GAMING, after)
    }

    @Test
    fun ytdlpGeneratorSwitchesBetweenSingleVideoAndPlaylistRelativeTemplates() {
        val singleUrl = "https://www.youtube.com/watch?v=dQw4w9WgXcQ"
        val playlistUrl = "https://www.youtube.com/playlist?list=PL1234567890"
        val watchInPlaylistUrl = "https://www.youtube.com/watch?v=dQw4w9WgXcQ&list=PL1234567890"

        assertFalse(YtdlpCommandGenerator.isPlaylistUrl(singleUrl))
        assertTrue(YtdlpCommandGenerator.isPlaylistUrl(playlistUrl))
        assertTrue(YtdlpCommandGenerator.isPlaylistUrl(watchInPlaylistUrl))

        val singleCmd = YtdlpCommandGenerator.buildFullCommand(singleUrl, 720, YtdlpCodec.VP9)
        assertTrue(singleCmd.startsWith("yt-dlp "))
        assertTrue(singleCmd.contains(YtdlpCommandGenerator.SINGLE_VIDEO_OUTPUT_TEMPLATE))
        assertFalse(singleCmd.contains(YtdlpCommandGenerator.PLAYLIST_OUTPUT_TEMPLATE))
        assertTrue(singleCmd.contains("--merge-output-format mkv"))
        assertTrue(singleCmd.contains("--sub-langs \"nl-orig,en-orig\""))
        assertTrue(singleCmd.contains("--embed-subs"))
        assertTrue(singleCmd.contains("--convert-subs srt"))
        assertTrue(singleCmd.contains("--sponsorblock-mark all"))
        assertTrue(singleCmd.contains("--write-info-json"))
        assertTrue(singleCmd.contains("max_comments=100"))
        assertTrue(singleCmd.contains("vcodec^=vp9"))
        assertTrue(singleCmd.contains("height<=720"))
        assertFalse("Must never hardcode Android external storage paths", singleCmd.contains("/storage/emulated/0"))

        val playlistCmd = YtdlpCommandGenerator.buildFullCommand(playlistUrl, 1080, YtdlpCodec.AV1)
        assertTrue(playlistCmd.contains(YtdlpCommandGenerator.PLAYLIST_OUTPUT_TEMPLATE))
        assertTrue(playlistCmd.contains("vcodec^=av01"))
        assertTrue(playlistCmd.contains("height<=1080"))
        assertFalse(playlistCmd.contains("/storage/emulated/0"))

        val optionsOnlyH264 = YtdlpCommandGenerator.buildOptionsOnly(480, YtdlpCodec.H264, playlistUrl)
        assertFalse(optionsOnlyH264.startsWith("yt-dlp "))
        assertTrue(optionsOnlyH264.contains("vcodec^=avc1"))
        assertTrue(optionsOnlyH264.contains("height<=480"))
        assertTrue(optionsOnlyH264.contains(YtdlpCommandGenerator.PLAYLIST_OUTPUT_TEMPLATE))
        assertFalse(optionsOnlyH264.contains("/storage/emulated/0"))
    }
}
