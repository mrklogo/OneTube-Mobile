package com.example.player

import com.example.data.model.VideoWithChannel

/**
 * Pure-Kotlin subtitle cue normalizer & rolling-caption deduplicator for Compose SubtitleOverlay.
 * Supports CONTRACT.md §12.5 display modes:
 * - "roll_up_two_lines": deduplicates YouTube rolling captions and shows at most 2 non-overlapping lines.
 * - "replace_on_next": replaces previous caption cleanly with the latest deduplicated lines.
 */
class SubtitleCueProcessor {

    private var historyLines: MutableList<String> = mutableListOf()

    fun reset() {
        historyLines.clear()
    }

    fun processCueTexts(rawCueTexts: List<String>, displayMode: String): List<String> {
        val incomingLines = rawCueTexts
            .flatMap { sanitizeRawCue(it).split('\n') }
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()

        if (incomingLines.isEmpty()) {
            if (displayMode == "replace_on_next") {
                historyLines.clear()
            }
            return emptyList()
        }

        if (displayMode == "replace_on_next") {
            val cleaned = deduplicatePrefixLines(incomingLines).takeLast(2)
            historyLines = cleaned.toMutableList()
            return cleaned
        }

        // "roll_up_two_lines": merge incoming lines without repeating previous lines or growing prefixes
        val merged = historyLines.toMutableList()
        for (line in incomingLines) {
            val last = merged.lastOrNull()
            when {
                last == null -> merged.add(line)
                last.equals(line, ignoreCase = true) -> {
                    // Exact repeat from rolling window; ignore
                }
                line.startsWith(last, ignoreCase = true) -> {
                    // Progressive word-by-word reveal on the same line: replace in place
                    merged[merged.lastIndex] = line
                }
                last.startsWith(line, ignoreCase = true) -> {
                    // Truncated overlap; keep longer line
                }
                merged.any { it.equals(line, ignoreCase = true) } -> {
                    // Already visible in 2-line buffer
                }
                else -> {
                    merged.add(line)
                }
            }
        }

        val visible = merged.takeLast(2)
        historyLines = visible.toMutableList()
        return visible
    }

    private fun deduplicatePrefixLines(lines: List<String>): List<String> {
        val out = mutableListOf<String>()
        for (line in lines) {
            val last = out.lastOrNull()
            if (last != null && line.startsWith(last, ignoreCase = true)) {
                out[out.lastIndex] = line
            } else if (last == null || !last.equals(line, ignoreCase = true)) {
                out.add(line)
            }
        }
        return out
    }

    companion object {
        private val ASS_TAG_REGEX = Regex("\\{[^}]*\\}")
        private val HTML_TAG_REGEX = Regex("<[^>]+>")
        private val MULTI_SPACE_REGEX = Regex("[ \\t\\r]+")

        fun sanitizeRawCue(raw: String): String {
            return raw
                .replace("\\N", "\n")
                .replace("\\n", "\n")
                .replace(ASS_TAG_REGEX, "")
                .replace(HTML_TAG_REGEX, "")
                .replace("&amp;", "&")
                .replace("&lt;", "<")
                .replace("&gt;", ">")
                .replace("&quot;", "\"")
                .replace("&#39;", "'")
                .lines()
                .map { it.replace(MULTI_SPACE_REGEX, " ").trim() }
                .filter { it.isNotEmpty() }
                .joinToString("\n")
        }
    }
}

data class QueueBuildResult(
    val queue: List<VideoWithChannel>,
    val startIndex: Int,
    val isPlaylistQueue: Boolean,
    val isSeriesQueue: Boolean
)

/**
 * Pure-Kotlin queue rules per CONTRACT.md §13.3 + series N..end slice rule:
 * - Loose upload outside playlist: NEVER a queue (emptyList).
 * - Series video from episode N: loads ONLY N..end (never jumps back to episode 1).
 * - Playlist: loads playable playlist videos starting at selected item.
 */
object QueueRules {
    fun buildQueue(
        currentVideoId: String,
        seriesId: String?,
        isOneTok: Boolean,
        playlistVideos: List<VideoWithChannel>?,
        seriesVideos: List<VideoWithChannel>?
    ): QueueBuildResult {
        if (playlistVideos != null) {
            val playable = playlistVideos.filter { it.isPlayable }
            val idx = playable.indexOfFirst { it.video.videoId == currentVideoId }.coerceAtLeast(0)
            return QueueBuildResult(
                queue = playable,
                startIndex = idx,
                isPlaylistQueue = true,
                isSeriesQueue = false
            )
        }
        if (seriesId != null && !isOneTok && !seriesVideos.isNullOrEmpty()) {
            val ordered = seriesVideos.filter { it.isPlayable }
            val idx = ordered.indexOfFirst { it.video.videoId == currentVideoId }
            val slice = if (idx >= 0) ordered.subList(idx, ordered.size) else ordered
            return QueueBuildResult(
                queue = slice,
                startIndex = 0,
                isPlaylistQueue = false,
                isSeriesQueue = true
            )
        }
        return QueueBuildResult(
            queue = emptyList(),
            startIndex = 0,
            isPlaylistQueue = false,
            isSeriesQueue = false
        )
    }
}
