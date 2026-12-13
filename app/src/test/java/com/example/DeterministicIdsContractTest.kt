package com.example

import com.example.core.DeterministicIds
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.text.Normalizer

/**
 * Verifies all binding test vectors in CONTRACT.md §8.5, §8.7, §9.6, and §14.3.
 */
class DeterministicIdsContractTest {

    @Test
    fun contractSection9_6_allElevenTestVectors() {
        data class Vector(
            val id: Int,
            val relPath: String,
            val expectedNormChannel: String,
            val expectedNormTitle: String?,
            val expectedVideoId: String,
            val expectedChannelId: String
        )

        val nfcPath = Normalizer.normalize("Café Ünïcode/Épisode 01 - Début!! (360p).webm", Normalizer.Form.NFC)
        val nfdPath = Normalizer.normalize("Café Ünïcode/Épisode 01 - Début!! (360p).webm", Normalizer.Form.NFD)

        val vectors = listOf(
            Vector(1, "Rick Astley/Never Gonna Give You Up [dQw4w9WgXcQ].mkv", "rick astley", null, "yt_dQw4w9WgXcQ", "ch_8ff2483f2fbaa6c8"),
            Vector(2, "Rick Astley/Live/Never Gonna Give You Up (Live) [dQw4w9WgXcQ] 1080p.webm", "rick astley", null, "yt_dQw4w9WgXcQ", "ch_8ff2483f2fbaa6c8"),
            Vector(3, "Linus Tech Tips/My New PC_720p.mp4", "linus tech tips", "my new pc", "loc_eeeb18c26532dbd9", "ch_863dc1996730959b"),
            Vector(4, "Linus Tech Tips/My New PC_1080p.mkv", "linus tech tips", "my new pc", "loc_eeeb18c26532dbd9", "ch_863dc1996730959b"),
            Vector(5, "Linus  Tech-Tips/My  New PC!!.mp4", "linus tech tips", "my new pc", "loc_eeeb18c26532dbd9", "ch_863dc1996730959b"),
            Vector(6, nfcPath, "café ünïcode", "épisode 01 début", "loc_c2a28b4775b4225c", "ch_e8a1933626ee7e5e"),
            Vector(7, nfdPath, "café ünïcode", "épisode 01 début", "loc_c2a28b4775b4225c", "ch_e8a1933626ee7e5e"),
            Vector(8, "Kookkanaal/Seizoen 1/Aflevering 01_720p60.mp4", "kookkanaal", "seizoen 1/aflevering 01", "loc_3be6136fd0920ec3", "ch_b92edcb9a2ce7a7a"),
            Vector(9, "Kookkanaal/Seizoen 2/Aflevering 01_720p60.mp4", "kookkanaal", "seizoen 2/aflevering 01", "loc_eb561e1e26140950", "ch_b92edcb9a2ce7a7a"),
            Vector(10, "Losse clip [geen-yt-id].mp4", "uncategorized", "losse clip geen yt id", "loc_8e9085844e210c2b", "ch_770a5f097cd8e61e"),
            Vector(11, "ＦＵＬＬ　ＷＩＤＴＨ/Ｔｅｓｔ　１０８０ｐ.mkv", "full width", "test", "loc_8f3b3d2270b27f10", "ch_920c47335ffea2f5")
        )

        for (v in vectors) {
            val computed = DeterministicIds.computeIdsForRelativePath(v.relPath)
            assertEquals("Vector #${v.id} norm_channel", v.expectedNormChannel, computed.normChannel)
            assertEquals("Vector #${v.id} norm_title", v.expectedNormTitle, computed.normTitle)
            assertEquals("Vector #${v.id} video_id", v.expectedVideoId, computed.videoId)
            assertEquals("Vector #${v.id} channel_id", v.expectedChannelId, computed.channelId)
        }
    }

    @Test
    fun contractSection9_6_seriesIdsAndRegexCheck() {
        assertEquals("se_0c0ea7b246393ad0", DeterministicIds.computeSeriesId("Kookkanaal", "Seizoen 1"))
        assertEquals("se_9f747942103d2716", DeterministicIds.computeSeriesId("Kookkanaal", "Seizoen 2"))
        assertEquals("foo bar 300p 720px", DeterministicIds.norm("foo 720p 1080p60 bar 300p 720px"))
    }

    @Test
    fun contractSection5_3_tokenHashExample() {
        val hash = DeterministicIds.sha256Hex("3f9a1c0000000000000000000000000000000000000000000000000000a1b2c3")
        assertEquals("ba17cafe8b9e4c0e2883c45c3370d47db74e7165236e4efe3762dcf4575bee93", hash)
    }

    @Test
    fun contractSection8_5_titleWithoutSidecar() {
        assertEquals(
            "Never Gonna Give You Up (Live)",
            DeterministicIds.cleanTitleFromFileName("Never Gonna Give You Up (Live) [dQw4w9WgXcQ] 1080p.webm")
        )
        assertEquals(
            "My New PC",
            DeterministicIds.cleanTitleFromFileName("My New PC_720p.mp4")
        )
        assertEquals(
            "Épisode 01 - Début!!",
            DeterministicIds.cleanTitleFromFileName("Épisode 01 - Début!! (360p).webm")
        )
        assertEquals(
            "Concert (Live) [4K]",
            DeterministicIds.cleanTitleFromFileName("Concert (Live 720p) [4K].mkv")
        )
        assertEquals(
            "Page 300p x720p",
            DeterministicIds.cleanTitleFromFileName("Page 300p x720p.mp4")
        )
    }

    @Test
    fun contractSection8_7_naturalSortOrdering() {
        val unsorted = listOf("Ep 10.mp4", "Ep 01.mp4", "Ep 2.mp4", "Ep 1.mp4")
        val sorted = unsorted.sortedWith(DeterministicIds.NATURAL_COMPARATOR)
        assertEquals(listOf("Ep 1.mp4", "Ep 01.mp4", "Ep 2.mp4", "Ep 10.mp4"), sorted)
    }

    @Test
    fun contractSection14_3_fts5QueryBuilder() {
        assertEquals("\"rick\"* \"astley\"*", DeterministicIds.buildFts5Query("  rick   \"astley\"  "))
        assertNull(DeterministicIds.buildFts5Query("   \"\"   "))
    }
}
