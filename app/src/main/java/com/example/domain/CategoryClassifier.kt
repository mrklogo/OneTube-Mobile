package com.example.domain

import com.example.data.model.VideoWithChannel
import java.util.Locale

enum class HomeCategory(val prefKey: String) {
    ALL("all"),
    SUBSCRIBED("subscribed"),
    GAMING("gaming"),
    HISTORY("history"),
    NEWS("news"),
    OTHER("other"),
    OFFLINE_ONLY("offline_only");

    companion object {
        val editableCategories: List<HomeCategory> = listOf(GAMING, HISTORY, NEWS)
    }
}

/**
 * Classifies videos and channels into Gaming, History, News, or Other using built-in
 * case-insensitive keywords merged with user-defined keywords synced via user_preferences_sync
 * (`custom_category_keywords`), matching folder name, channel name, and video title.
 */
object CategoryClassifier {

    val defaultKeywords: Map<HomeCategory, List<String>> = mapOf(
        HomeCategory.GAMING to listOf(
            "swayle", "caseoh", "grogtv", "bionic", "huge deer", "markiplier",
            "sword4000", "ish", "minecraft", "gta", "beamng",
            "gaming", "gamer", "gameplay", "let's play", "lets play", "walkthrough",
            "playthrough", "speedrun", "fortnite", "valorant", "zelda",
            "nintendo", "playstation", "xbox", "steam", "esports", "boss fight",
            "rpg", "fps", "modpack", "spel", "spellen", "gamen"
        ),
        HomeCategory.HISTORY to listOf(
            "geschiedenis hustle", "history with hilbert", "studio massa", "a day in history",
            "geschiedenis", "history", "historical", "historisch", "documentary",
            "documentaire", "ancient", "oudheid", "medieval", "middeleeuwen",
            "ww1", "ww2", "world war", "wereldoorlog", "empire", "rome", "romeins",
            "vikings", "timeline", "battle", "slag om", "biografie", "biography",
            "century", "eeuw", "archeology", "archeologie"
        ),
        HomeCategory.NEWS to listOf(
            "pownews", "politiek inzicht", "nieuws", "nos", "politiek",
            "news", "breaking", "journaal", "bbc", "cnn",
            "politics", "economy", "economie", "geopolitics",
            "reportage", "actualiteit", "current events", "update", "analysis",
            "analyse", "debat", "debate", "verkiezingen", "election", "wereldnieuws"
        )
    )

    /**
     * Resolves merged keywords (built-in + custom synced keywords) for an editable category.
     */
    fun getKeywordsFor(
        category: HomeCategory,
        customCategoryKeywords: Map<String, List<String>>
    ): List<String> {
        val base = defaultKeywords[category].orEmpty()
        val custom = extractCustomKeywords(category, customCategoryKeywords)
        return (base + custom)
            .map { it.trim().lowercase(Locale.ROOT) }
            .filter { it.isNotEmpty() }
            .distinct()
    }

    fun extractCustomKeywords(
        category: HomeCategory,
        customCategoryKeywords: Map<String, List<String>>
    ): List<String> {
        return customCategoryKeywords.entries
            .filter { (k, _) ->
                val kl = k.trim().lowercase(Locale.ROOT)
                kl == category.prefKey ||
                    (category == HomeCategory.HISTORY && kl == "geschiedenis") ||
                    (category == HomeCategory.NEWS && kl == "nieuws")
            }
            .flatMap { it.value }
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinctBy { it.lowercase(Locale.ROOT) }
    }

    /**
     * Classifies a video using its folder path (if available), channel name, series title, and title.
     * Short keywords like "ish" or "nos" use word-boundary matching to avoid false substring hits.
     */
    fun classify(
        title: String,
        channelName: String,
        folderPath: String? = null,
        seriesTitle: String? = null,
        customCategoryKeywords: Map<String, List<String>> = emptyMap()
    ): HomeCategory {
        val haystack = buildString {
            if (!folderPath.isNullOrBlank()) {
                append(folderPath)
                append(' ')
            }
            append(channelName)
            append(' ')
            if (!seriesTitle.isNullOrBlank()) {
                append(seriesTitle)
                append(' ')
            }
            append(title)
        }.lowercase(Locale.ROOT)

        val scores = mutableMapOf<HomeCategory, Int>()
        for (cat in HomeCategory.editableCategories) {
            val keywords = getKeywordsFor(cat, customCategoryKeywords)
            var score = 0
            for (kw in keywords) {
                if (matchesKeyword(haystack, kw)) {
                    score += if (kw.length >= 6) 3 else 2
                }
            }
            if (score > 0) scores[cat] = score
        }

        return scores.maxByOrNull { it.value }?.key ?: HomeCategory.OTHER
    }

    fun classify(
        item: VideoWithChannel,
        folderPath: String? = null,
        customCategoryKeywords: Map<String, List<String>> = emptyMap()
    ): HomeCategory = classify(
        title = item.video.title,
        channelName = item.channelName,
        folderPath = folderPath,
        seriesTitle = item.video.seriesTitle,
        customCategoryKeywords = customCategoryKeywords
    )

    private fun matchesKeyword(haystack: String, keyword: String): Boolean {
        if (keyword.length <= 3) {
            val regex = Regex("(^|[^\\p{L}\\p{N}])${Regex.escape(keyword)}([^\\p{L}\\p{N}]|$)")
            return regex.containsMatchIn(haystack)
        }
        return haystack.contains(keyword)
    }
}
