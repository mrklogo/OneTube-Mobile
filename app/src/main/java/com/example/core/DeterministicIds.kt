package com.example.core

import java.security.MessageDigest
import java.text.Normalizer
import java.util.Locale
import java.util.UUID

/**
 * Deterministic ID formulas (§9), title cleanup (§8.5), natural sorting (§8.7),
 * and FTS5 query normalization (§14.3) per OneTube System Contract v2.0.0.
 *
 * NEVER derives video_id, channel_id, or series_id from OS paths, drive letters,
 * mount points, or Android content:// URIs.
 */
object DeterministicIds {

    private val YT_BRACKET_REGEX = Regex("\\[([A-Za-z0-9_-]{11})\\]")
    private val NORM_RESOLUTION_REGEX = Regex(
        "(^| )(144|240|360|480|540|576|720|1080|1440|2160|4320)p([0-9]{2,3})?(?= |$)"
    )
    private val TITLE_RESOLUTION_REGEX = Regex(
        "(?i)(?<![^ _.()\\[\\]-])(144|240|360|480|540|576|720|1080|1440|2160|4320)p([0-9]{2,3})?(?![^ _.()\\[\\]-])"
    )
    private val EMPTY_BRACKETS_REGEX = Regex("\\(\\s*\\)|\\[\\s*\\]")
    private val MULTI_SPACE_REGEX = Regex(" +")
    private val WHITESPACE_REGEX = Regex("\\s+")
    private val SPACE_AFTER_OPEN_PAREN = Regex("\\(\\s+")
    private val SPACE_AFTER_OPEN_BRACKET = Regex("\\[\\s+")
    private val SPACE_BEFORE_CLOSE_PAREN = Regex("\\s+\\)")
    private val SPACE_BEFORE_CLOSE_BRACKET = Regex("\\s+\\]")

    /**
     * SHA-256 over UTF-8 bytes returning lowercase hex (§0.7).
     */
    fun sha256Hex(input: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(input.toByteArray(Charsets.UTF_8))
        val sb = StringBuilder(digest.size * 2)
        for (b in digest) {
            sb.append(HEX_CHARS[(b.toInt() ushr 4) and 0x0F])
            sb.append(HEX_CHARS[b.toInt() and 0x0F])
        }
        return sb.toString()
    }

    private val HEX_CHARS = charArrayOf(
        '0', '1', '2', '3', '4', '5', '6', '7',
        '8', '9', 'a', 'b', 'c', 'd', 'e', 'f'
    )

    /**
     * §9.1 Normalization function norm(s).
     */
    fun norm(input: String): String {
        // 1. Unicode NFKC
        val nfkc = Normalizer.normalize(input, Normalizer.Form.NFKC)
        // 2. Full Unicode lowercase, language-independent
        val lowered = nfkc.lowercase(Locale.ROOT)
        // 3. Replace any code point whose Unicode major category is NOT L, M, or N with U+0020
        val replaced = StringBuilder(lowered.length)
        var i = 0
        while (i < lowered.length) {
            val cp = lowered.codePointAt(i)
            val charCount = Character.charCount(cp)
            if (isLetterMarkOrNumber(cp)) {
                replaced.appendCodePoint(cp)
            } else {
                replaced.append(' ')
            }
            i += charCount
        }
        // 4. Remove resolution tags with single global replacement
        val withoutRes = NORM_RESOLUTION_REGEX.replace(replaced.toString(), " ")
        // 5. Collapse consecutive spaces to one space and trim
        return MULTI_SPACE_REGEX.replace(withoutRes, " ").trim()
    }

    private fun isLetterMarkOrNumber(codePoint: Int): Boolean {
        return when (Character.getType(codePoint).toByte()) {
            Character.UPPERCASE_LETTER,
            Character.LOWERCASE_LETTER,
            Character.TITLECASE_LETTER,
            Character.MODIFIER_LETTER,
            Character.OTHER_LETTER,
            Character.NON_SPACING_MARK,
            Character.ENCLOSING_MARK,
            Character.COMBINING_SPACING_MARK,
            Character.DECIMAL_DIGIT_NUMBER,
            Character.LETTER_NUMBER,
            Character.OTHER_NUMBER -> true
            else -> false
        }
    }

    /**
     * Extract filename stem (without the last extension).
     */
    fun fileStem(fileName: String): String {
        val lastDot = fileName.lastIndexOf('.')
        return if (lastDot > 0) fileName.substring(0, lastDot) else fileName
    }

    /**
     * Extract lowercase extension without dot, or empty string.
     */
    fun fileExtension(fileName: String): String {
        val lastDot = fileName.lastIndexOf('.')
        return if (lastDot > 0 && lastDot < fileName.length - 1) {
            fileName.substring(lastDot + 1).lowercase(Locale.ROOT)
        } else {
            ""
        }
    }

    /**
     * §9.2 Compute deterministic video_id from channel name, relative subfolders inside channel, and filename.
     *
     * @param channelName Raw channel folder name (or "Uncategorized" for root-level files).
     * @param subFoldersInsideChannel Raw folder names between channel folder and file (empty for loose uploads).
     * @param fileName Media filename including extension.
     */
    fun computeVideoId(
        channelName: String,
        subFoldersInsideChannel: List<String>,
        fileName: String
    ): String {
        val stem = fileStem(fileName)
        val matches = YT_BRACKET_REGEX.findAll(stem).toList()
        if (matches.isNotEmpty()) {
            return "yt_${matches.last().groupValues[1]}"
        }
        val normChannel = norm(channelName)
        val normTitleParts = buildList {
            for (folder in subFoldersInsideChannel) {
                add(norm(folder))
            }
            add(norm(stem))
        }
        val normTitle = normTitleParts.joinToString("/")
        val hash = sha256Hex("$normChannel/$normTitle").substring(0, 16)
        return "loc_$hash"
    }

    /**
     * Convenience overload taking a relative POSIX path inside a media root (e.g. "Kookkanaal/Seizoen 1/Aflevering 01_720p60.mp4").
     */
    fun computeIdsForRelativePath(
        relPath: String,
        isOneTok: Boolean = false
    ): ComputedPathIds {
        val segments = relPath.split('/').filter { it.isNotEmpty() }
        require(segments.isNotEmpty()) { "Relative path must not be empty" }

        val fileName = segments.last()
        val channelName: String
        val subFoldersInsideChannel: List<String>
        val seriesTitle: String?
        val seriesId: String?

        if (segments.size == 1) {
            channelName = ContractConstants.UNCATEGORIZED_CHANNEL_NAME
            subFoldersInsideChannel = emptyList()
            seriesTitle = null
            seriesId = null
        } else {
            channelName = segments[0]
            subFoldersInsideChannel = if (segments.size > 2) {
                segments.subList(1, segments.size - 1)
            } else {
                emptyList()
            }
            if (!isOneTok && subFoldersInsideChannel.isNotEmpty()) {
                seriesTitle = subFoldersInsideChannel[0]
                seriesId = computeSeriesId(channelName, seriesTitle)
            } else {
                seriesTitle = null
                seriesId = null
            }
        }

        val channelId = computeChannelId(channelName)
        val videoId = computeVideoId(channelName, subFoldersInsideChannel, fileName)
        val normChannel = norm(channelName)
        val normTitle = if (videoId.startsWith("yt_")) {
            null
        } else {
            (subFoldersInsideChannel.map { norm(it) } + norm(fileStem(fileName))).joinToString("/")
        }

        return ComputedPathIds(
            videoId = videoId,
            channelId = channelId,
            channelName = channelName,
            normChannel = normChannel,
            normTitle = normTitle,
            seriesId = seriesId,
            seriesTitle = seriesTitle,
            relPathInSeries = if (seriesId != null) {
                segments.subList(2, segments.size).joinToString("/")
            } else {
                null
            }
        )
    }

    /**
     * §9.3 Deterministic channel_id.
     */
    fun computeChannelId(channelName: String): String {
        val hash = sha256Hex(norm(channelName)).substring(0, 16)
        return "ch_$hash"
    }

    /**
     * §9.4 Deterministic series_id.
     */
    fun computeSeriesId(channelName: String, seriesFolderName: String): String {
        val hash = sha256Hex("${norm(channelName)}/${norm(seriesFolderName)}").substring(0, 16)
        return "se_$hash"
    }

    /**
     * §9.5 Indexer-local IDs (never synchronized).
     */
    fun computeLocalRootId(treeUriOrPath: String): String {
        return "lr_${sha256Hex(treeUriOrPath).substring(0, 16)}"
    }

    fun computeLocalVariantId(rootId: String, relPath: String): String {
        return "lv_${sha256Hex("$rootId/$relPath").substring(0, 16)}"
    }

    fun computeDownloadVariantId(sourceServerVariantId: String): String {
        val hexPart = sourceServerVariantId.removePrefix("va_")
        return "dl_${hexPart.take(16)}"
    }

    fun computeEmbeddedTrackId(variantId: String, streamIndex: Int): String {
        return "st_${sha256Hex("$variantId/e:$streamIndex").substring(0, 16)}"
    }

    fun computeSidecarTrackId(variantId: String, sidecarFileName: String): String {
        return "st_${sha256Hex("$variantId/s:$sidecarFileName").substring(0, 16)}"
    }

    fun generatePlaylistId(): String {
        val hex = generateUuidV4().replace("-", "")
        return "pl_$hex"
    }

    /**
     * Generate canonical lowercase UUIDv4 (§0.5).
     */
    fun generateUuidV4(): String = UUID.randomUUID().toString().lowercase(Locale.ROOT)

    /**
     * §8.5 Title cleanup without sidecar.
     */
    fun cleanTitleFromFileName(fileName: String): String {
        val stem = fileStem(fileName)
        var result = stem

        // 1. Replace LAST match of \[[A-Za-z0-9_-]{11}\] with one space
        val ytMatches = YT_BRACKET_REGEX.findAll(result).toList()
        if (ytMatches.isNotEmpty()) {
            val last = ytMatches.last()
            result = result.substring(0, last.range.first) + " " + result.substring(last.range.last + 1)
        }

        // 2. Remove all resolution tags
        result = TITLE_RESOLUTION_REGEX.replace(result, "")

        // 3. Replace every '_' with a space
        result = result.replace('_', ' ')

        // 4. Replace empty bracket pairs with one space
        result = EMPTY_BRACKETS_REGEX.replace(result, " ")

        // 5. Collapse whitespace to single space
        result = WHITESPACE_REGEX.replace(result, " ")

        // 6. Remove space directly after '(' or '[' and directly before ')' or ']', then trim
        result = SPACE_AFTER_OPEN_PAREN.replace(result, "(")
        result = SPACE_AFTER_OPEN_BRACKET.replace(result, "[")
        result = SPACE_BEFORE_CLOSE_PAREN.replace(result, ")")
        result = SPACE_BEFORE_CLOSE_BRACKET.replace(result, "]")
        result = result.trim()

        return result.ifEmpty { stem }
    }

    /**
     * §8.7 Natural sort comparator.
     */
    val NATURAL_COMPARATOR: Comparator<String> = Comparator { a, b ->
        compareNatural(a, b)
    }

    fun compareNatural(a: String, b: String): Int {
        val tokensA = tokenizeNatural(a)
        val tokensB = tokenizeNatural(b)
        val minLen = minOf(tokensA.size, tokensB.size)

        for (i in 0 until minLen) {
            val ta = tokensA[i]
            val tb = tokensB[i]
            if (ta.isDigits && tb.isDigits) {
                val cmp = compareAsciiUnsignedDigits(ta.text, tb.text)
                if (cmp != 0) return cmp
                // Equal numeric value: shorter run wins ("1" before "01")
                if (ta.text.length != tb.text.length) {
                    return ta.text.length.compareTo(tb.text.length)
                }
            } else {
                val la = ta.text.lowercase(Locale.ROOT)
                val lb = tb.text.lowercase(Locale.ROOT)
                val cmp = compareByCodePoints(la, lb)
                if (cmp != 0) return cmp
            }
        }
        if (tokensA.size != tokensB.size) {
            return tokensA.size.compareTo(tokensB.size)
        }
        // Final tie-breaker: original UTF-8 bytes
        return compareUtf8Bytes(a, b)
    }

    private data class NaturalToken(val text: String, val isDigits: Boolean)

    private fun tokenizeNatural(s: String): List<NaturalToken> {
        if (s.isEmpty()) return emptyList()
        val result = mutableListOf<NaturalToken>()
        var i = 0
        while (i < s.length) {
            val isDigit = s[i] in '0'..'9'
            val start = i
            i++
            while (i < s.length && (s[i] in '0'..'9') == isDigit) {
                i++
            }
            result.add(NaturalToken(s.substring(start, i), isDigit))
        }
        return result
    }

    private fun compareAsciiUnsignedDigits(a: String, b: String): Int {
        val trimmedA = a.trimStart('0').ifEmpty { "0" }
        val trimmedB = b.trimStart('0').ifEmpty { "0" }
        if (trimmedA.length != trimmedB.length) {
            return trimmedA.length.compareTo(trimmedB.length)
        }
        return trimmedA.compareTo(trimmedB)
    }

    private fun compareByCodePoints(a: String, b: String): Int {
        var ia = 0
        var ib = 0
        while (ia < a.length && ib < b.length) {
            val cpa = a.codePointAt(ia)
            val cpb = b.codePointAt(ib)
            if (cpa != cpb) return cpa.compareTo(cpb)
            ia += Character.charCount(cpa)
            ib += Character.charCount(cpb)
        }
        return (a.length - ia).compareTo(b.length - ib)
    }

    fun compareUtf8Bytes(a: String, b: String): Int {
        val ba = a.toByteArray(Charsets.UTF_8)
        val bb = b.toByteArray(Charsets.UTF_8)
        val min = minOf(ba.size, bb.size)
        for (i in 0 until min) {
            val ua = ba[i].toInt() and 0xFF
            val ub = bb[i].toInt() and 0xFF
            if (ua != ub) return ua.compareTo(ub)
        }
        return ba.size.compareTo(bb.size)
    }

    /**
     * §14.3 Safe FTS5 query builder. Returns null if no valid tokens remain.
     */
    fun buildFts5Query(rawQuery: String): String? {
        val normalized = Normalizer.normalize(rawQuery.trim(), Normalizer.Form.NFKC)
        if (normalized.isEmpty()) return null
        val tokens = normalized
            .split(WHITESPACE_REGEX)
            .map { it.replace("\"", "") }
            .filter { it.isNotEmpty() }
            .take(10)
        if (tokens.isEmpty()) return null
        return tokens.joinToString(" ") { "\"$it\"*" }
    }
}

data class ComputedPathIds(
    val videoId: String,
    val channelId: String,
    val channelName: String,
    val normChannel: String,
    val normTitle: String?,
    val seriesId: String?,
    val seriesTitle: String?,
    val relPathInSeries: String?
)
