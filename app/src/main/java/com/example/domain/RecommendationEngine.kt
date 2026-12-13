package com.example.domain

import com.example.core.ContractConstants
import com.example.data.model.VideoReactionRecord
import com.example.data.model.VideoWithChannel
import com.example.data.model.WatchHistoryRecord

data class RecommendationInput(
    val videos: List<VideoWithChannel>,
    val watchHistory: List<WatchHistoryRecord>,
    val reactions: List<VideoReactionRecord>,
    val subscribedChannelIds: Set<String>,
    val watchLaterVideoIds: Set<String>,
    val folderPathsByVideoId: Map<String, String> = emptyMap(),
    val customCategoryKeywords: Map<String, List<String>> = emptyMap(),
    val resetProgressAfter10Days: Boolean = true,
    val nowMs: Long
)

data class RecommendationResult(
    val continueWatching: List<VideoWithChannel>,
    val feed: List<VideoWithChannel>,
    val expiredProgressVideoIds: Set<String>
)

/**
 * 100% offline deterministic recommendation engine operating on local SQLite snapshots:
 * - Always excludes is_onetok = 1 and active not_interested = 1.
 * - Continue Watching (highest priority): position_ms >= 5000, completed = 0, pinned <= 3 days;
 *   optional progress reset after 10 days of inactivity.
 * - Watch Later (pl_watch_later) strong boost.
 * - 6-month (180 days) cooldown for completed videos.
 * - Sequential series rule: never recommend ep. 2+ before ep. 1 is watched;
 *   after watching ep. N within 30 days, strongly boost ep. N+1.
 * - Channel affinity (subscriptions, likes, watch time, mild not_interested penalty)
 *   and diversity constraint (never > 2 consecutive videos from the same channel).
 */
object RecommendationEngine {

    const val PIN_CONTINUE_WATCHING_MS: Long = 3L * 24L * 60L * 60L * 1000L
    const val RESET_PROGRESS_INACTIVE_MS: Long = 10L * 24L * 60L * 60L * 1000L
    const val SERIES_NEXT_EPISODE_WINDOW_MS: Long = 30L * 24L * 60L * 60L * 1000L
    const val COMPLETED_COOLDOWN_MS: Long = 180L * 24L * 60L * 60L * 1000L

    fun recommend(input: RecommendationInput): RecommendationResult {
        val historyByVideo = input.watchHistory
            .filter { it.deletedAt == null }
            .associateBy { it.videoId }

        val activeReactions = input.reactions.filter { it.deletedAt == null }
        val reactionByVideo = activeReactions.associateBy { it.videoId }
        val videoById = input.videos.associateBy { it.video.videoId }

        // Detect unfinished videos inactive > 10 days when auto-reset is enabled
        val expiredProgressIds = mutableSetOf<String>()
        if (input.resetProgressAfter10Days) {
            for (wh in historyByVideo.values) {
                if (!wh.completed &&
                    wh.positionMs >= ContractConstants.WATCH_RESUME_THRESHOLD_MS &&
                    (input.nowMs - wh.lastWatchedAt) > RESET_PROGRESS_INACTIVE_MS
                ) {
                    expiredProgressIds.add(wh.videoId)
                }
            }
        }

        // Precompute per-channel affinity signals from subscriptions, likes, watch time, and not_interested
        val channelLikes = mutableMapOf<String, Int>()
        val channelNotInterested = mutableMapOf<String, Int>()
        for (rx in activeReactions) {
            val chId = videoById[rx.videoId]?.video?.channelId ?: continue
            if (rx.reaction == 1) channelLikes[chId] = (channelLikes[chId] ?: 0) + 1
            if (rx.notInterested) channelNotInterested[chId] = (channelNotInterested[chId] ?: 0) + 1
        }
        val channelWatchMinutes = mutableMapOf<String, Double>()
        for (wh in historyByVideo.values) {
            val chId = videoById[wh.videoId]?.video?.channelId ?: continue
            val watchedMs = if (wh.completed) maxOf(wh.positionMs, wh.durationMs) else wh.positionMs
            val mins = watchedMs.coerceAtLeast(0L) / 60_000.0
            channelWatchMinutes[chId] = (channelWatchMinutes[chId] ?: 0.0) + mins
        }

        // Group non-OneTok videos by series_id to enforce sequential series progression
        val seriesGroups = input.videos
            .filter { !it.video.isOneTok && it.video.seriesId != null }
            .groupBy { it.video.seriesId!! }
            .mapValues { (_, eps) ->
                eps.sortedWith(compareBy<VideoWithChannel>({ it.video.seriesPosition ?: Int.MAX_VALUE }, { it.video.videoId }))
            }

        data class SeriesPolicy(
            val allowedEpisodeIds: Set<String>,
            val nextEpisodeBoostId: String?
        )

        val seriesPolicyMap = mutableMapOf<String, SeriesPolicy>()
        for ((seriesId, episodes) in seriesGroups) {
            if (episodes.isEmpty()) continue
            val firstEp = episodes.first()
            val firstWh = historyByVideo[firstEp.video.videoId]
            val firstWatched = firstWh != null && (firstWh.completed || firstWh.watchCount > 0 || firstWh.positionMs >= ContractConstants.WATCH_RESUME_THRESHOLD_MS)

            if (!firstWatched) {
                // Episode 1 has not been watched: NEVER recommend episodes 2+
                seriesPolicyMap[seriesId] = SeriesPolicy(
                    allowedEpisodeIds = setOf(firstEp.video.videoId),
                    nextEpisodeBoostId = null
                )
            } else {
                // Find highest watched episode index and whether it was watched within 30 days
                var highestWatchedIdx = -1
                var latestWatchedAt = 0L
                episodes.forEachIndexed { idx, ep ->
                    val wh = historyByVideo[ep.video.videoId]
                    val watched = wh != null && (wh.completed || wh.watchCount > 0 || wh.positionMs >= ContractConstants.WATCH_RESUME_THRESHOLD_MS)
                    if (watched) {
                        highestWatchedIdx = idx
                        if (wh!!.lastWatchedAt > latestWatchedAt) {
                            latestWatchedAt = wh.lastWatchedAt
                        }
                    }
                }
                val nextIdx = highestWatchedIdx + 1
                val nextEp = episodes.getOrNull(nextIdx)
                val within30Days = (input.nowMs - latestWatchedAt) <= SERIES_NEXT_EPISODE_WINDOW_MS
                val allowed = mutableSetOf<String>()
                // Allow currently unfinished episodes (for continue watching) + next sequential episode
                episodes.forEachIndexed { idx, ep ->
                    val wh = historyByVideo[ep.video.videoId]
                    val isUnfinished = wh != null && !wh.completed && wh.positionMs >= ContractConstants.WATCH_RESUME_THRESHOLD_MS
                    if (idx <= highestWatchedIdx || isUnfinished || idx == nextIdx) {
                        allowed.add(ep.video.videoId)
                    }
                }
                seriesPolicyMap[seriesId] = SeriesPolicy(
                    allowedEpisodeIds = allowed,
                    nextEpisodeBoostId = if (within30Days && nextEp != null) nextEp.video.videoId else null
                )
            }
        }

        val continueWatchingList = mutableListOf<Pair<VideoWithChannel, Long>>()
        val candidateScored = mutableListOf<Pair<VideoWithChannel, Double>>()

        for (item in input.videos) {
            val v = item.video
            // Hard exclusion 1: OneTok clips never appear in Home recommendations
            if (v.isOneTok) continue
            // Hard exclusion 2: Active not_interested = 1 excluded
            val rx = reactionByVideo[v.videoId]
            if (rx?.notInterested == true) continue

            val wh = historyByVideo[v.videoId]
            val isResetExpired = v.videoId in expiredProgressIds
            val effectivePositionMs = if (isResetExpired) 0L else (wh?.positionMs ?: item.watchPositionMs)
            val effectiveItem = if (isResetExpired) {
                item.copy(watchPositionMs = 0L, watchCompleted = false)
            } else {
                item
            }

            // Hard exclusion 3: 6-month (180 day) cooldown on completed videos
            if (wh != null && wh.completed && (input.nowMs - wh.lastWatchedAt) < COMPLETED_COOLDOWN_MS) {
                continue
            }

            // Check Continue Watching pinning (position_ms >= 5000, completed = 0, inactive <= 3 days)
            val isContinueWatchingPinned = wh != null &&
                !wh.completed &&
                !isResetExpired &&
                effectivePositionMs >= ContractConstants.WATCH_RESUME_THRESHOLD_MS &&
                (input.nowMs - wh.lastWatchedAt) <= PIN_CONTINUE_WATCHING_MS

            if (isContinueWatchingPinned) {
                continueWatchingList.add(effectiveItem to wh!!.lastWatchedAt)
                continue
            }

            // Enforce sequential series rule
            val seriesId = v.seriesId
            var seriesNextBoost = 0.0
            if (seriesId != null) {
                val policy = seriesPolicyMap[seriesId]
                if (policy != null) {
                    if (v.videoId !in policy.allowedEpisodeIds) {
                        continue
                    }
                    if (policy.nextEpisodeBoostId == v.videoId) {
                        seriesNextBoost = 55.0
                    }
                }
            }

            // Compute recommendation score
            var score = 10.0

            // Watch Later strong boost
            if (v.videoId in input.watchLaterVideoIds) {
                score += 45.0
            }

            // Sequential next episode boost
            score += seriesNextBoost

            // Channel affinity: subscription + likes + watch time - mild not_interested penalty
            if (v.channelId in input.subscribedChannelIds) {
                score += 25.0
            }
            val likes = (channelLikes[v.channelId] ?: 0).coerceAtMost(10)
            score += likes * 4.0

            val watchMins = (channelWatchMinutes[v.channelId] ?: 0.0).coerceAtMost(180.0)
            score += watchMins * 0.12

            val hiddenFromChannel = (channelNotInterested[v.channelId] ?: 0).coerceAtMost(5)
            score -= hiddenFromChannel * 5.0

            // Own video like/dislike signal
            if (rx?.reaction == 1) score += 6.0
            if (rx?.reaction == -1) score -= 20.0

            // Recency tie-breaker (bounded 0..10)
            val ageDays = ((input.nowMs - v.addedAt).coerceAtLeast(0L) / 86_400_000.0)
            score += (10.0 / (1.0 + ageDays / 14.0))

            candidateScored.add(effectiveItem to score)
        }

        val sortedContinueWatching = continueWatchingList
            .sortedByDescending { it.second }
            .map { it.first }

        val rankedCandidates = candidateScored
            .sortedWith(
                compareByDescending<Pair<VideoWithChannel, Double>> { it.second }
                    .thenByDescending { it.first.video.uploadDate.orEmpty() }
                    .thenByDescending { it.first.video.addedAt }
                    .thenBy { it.first.video.videoId }
            )
            .map { it.first }

        val diversifiedCandidates = enforceChannelDiversity(rankedCandidates, maxConsecutivePerChannel = 2)
        val combinedFeed = enforceChannelDiversity(
            sortedContinueWatching + diversifiedCandidates,
            maxConsecutivePerChannel = 2,
            preserveLeadingCount = sortedContinueWatching.size
        )

        return RecommendationResult(
            continueWatching = sortedContinueWatching,
            feed = combinedFeed,
            expiredProgressVideoIds = expiredProgressIds
        )
    }

    /**
     * Reorders a ranked list so that at most [maxConsecutivePerChannel] videos from the same
     * channel appear back-to-back, while preserving relative priority order as closely as possible.
     */
    fun enforceChannelDiversity(
        items: List<VideoWithChannel>,
        maxConsecutivePerChannel: Int = 2,
        preserveLeadingCount: Int = 0
    ): List<VideoWithChannel> {
        if (items.size <= maxConsecutivePerChannel) return items
        val result = ArrayList<VideoWithChannel>(items.size)
        val pinnedCount = preserveLeadingCount.coerceIn(0, items.size)
        for (i in 0 until pinnedCount) {
            result.add(items[i])
        }
        val pool = ArrayDeque<VideoWithChannel>(items.drop(pinnedCount))

        while (pool.isNotEmpty()) {
            val lastChannels = result.takeLast(maxConsecutivePerChannel).map { it.video.channelId }
            val blockedChannel = if (lastChannels.size == maxConsecutivePerChannel && lastChannels.distinct().size == 1) {
                lastChannels.first()
            } else null

            val pickIdx = if (blockedChannel == null) {
                0
            } else {
                pool.indexOfFirst { it.video.channelId != blockedChannel }
            }

            if (pickIdx >= 0) {
                result.add(pool.removeAt(pickIdx))
            } else {
                // Only videos from blockedChannel remain; append in order
                result.add(pool.removeFirst())
            }
        }
        return result
    }

    /**
     * Builds "Similar videos" shown below the player (excluding current video, OneTok, and not_interested).
     */
    fun recommendSimilarVideos(
        current: VideoWithChannel,
        allVideos: List<VideoWithChannel>,
        reactions: List<VideoReactionRecord>,
        customCategoryKeywords: Map<String, List<String>> = emptyMap(),
        limit: Int = 12
    ): List<VideoWithChannel> {
        val hiddenIds = reactions.filter { it.deletedAt == null && it.notInterested }.map { it.videoId }.toSet()
        val currentCat = CategoryClassifier.classify(current, customCategoryKeywords = customCategoryKeywords)
        val currentTokens = current.video.title.lowercase().split(Regex("[^\\p{L}\\p{N}]+")).filter { it.length >= 3 }.toSet()

        return allVideos
            .asSequence()
            .filter { !it.video.isOneTok && it.video.videoId != current.video.videoId && it.video.videoId !in hiddenIds }
            .map { candidate ->
                var score = 0.0
                if (candidate.video.channelId == current.video.channelId) score += 20.0
                if (current.video.seriesId != null && candidate.video.seriesId == current.video.seriesId) score -= 5.0 // already in queue
                val cat = CategoryClassifier.classify(candidate, customCategoryKeywords = customCategoryKeywords)
                if (cat == currentCat && cat != HomeCategory.OTHER) score += 15.0
                val tokens = candidate.video.title.lowercase().split(Regex("[^\\p{L}\\p{N}]+")).filter { it.length >= 3 }.toSet()
                score += (tokens intersect currentTokens).size * 4.0
                if (candidate.isPlayable) score += 2.0
                candidate to score
            }
            .sortedByDescending { it.second }
            .take(limit)
            .map { it.first }
            .toList()
    }
}
