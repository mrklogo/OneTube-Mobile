package com.example.domain

import android.content.Context
import android.content.Intent
import android.net.Uri

enum class YtdlpCodec(val label: String, val vcodecFilter: String) {
    VP9("VP9", "vcodec^=vp9"),
    AV1("AV1", "vcodec^=av01"),
    H264("H.264", "vcodec^=avc1")
}

/**
 * Pure-Kotlin yt-dlp / YTDLnis command generator.
 * Always emits strictly relative -o output templates (never /storage/emulated/0/...),
 * automatically choosing the playlist template when `list=` is present vs single-video template,
 * MKV container, embedded SRT subtitles (nl-orig,en-orig), SponsorBlock, .info.json, and top-100 comments.
 */
object YtdlpCommandGenerator {

    const val YTDLNIS_PACKAGE = "com.deniscerri.ytdl"
    val SUPPORTED_QUALITIES: List<Int> = listOf(240, 360, 480, 720, 1080)

    const val PLAYLIST_OUTPUT_TEMPLATE =
        "%(uploader)s/%(playlist_title)s/%(playlist_index)02d - %(title)s [%(id)s].%(ext)s"

    const val SINGLE_VIDEO_OUTPUT_TEMPLATE =
        "%(uploader)s/%(title)s [%(id)s].%(ext)s"

    fun isPlaylistUrl(url: String): Boolean {
        return url.contains("list=", ignoreCase = true)
    }

    fun selectOutputTemplate(url: String): String {
        return if (isPlaylistUrl(url)) PLAYLIST_OUTPUT_TEMPLATE else SINGLE_VIDEO_OUTPUT_TEMPLATE
    }

    fun buildOptionsOnly(
        maxHeight: Int = 720,
        codec: YtdlpCodec = YtdlpCodec.VP9,
        url: String = ""
    ): String {
        val h = if (maxHeight in SUPPORTED_QUALITIES) maxHeight else 720
        val formatExpr = "bv*[height<=$h][${codec.vcodecFilter}]+ba/bv*[height<=$h]+ba/b[height<=$h]/b"
        val outputTemplate = selectOutputTemplate(url)
        return listOf(
            "-f \"$formatExpr\"",
            "--merge-output-format mkv",
            "--write-subs",
            "--write-auto-subs",
            "--sub-langs \"nl-orig,en-orig\"",
            "--convert-subs srt",
            "--embed-subs",
            "--sponsorblock-mark all",
            "--write-info-json",
            "--write-comments",
            "--extractor-args \"youtube:max_comments=100,all,100,100\"",
            "--write-thumbnail",
            "-o \"$outputTemplate\""
        ).joinToString(" ")
    }

    fun buildFullCommand(
        url: String,
        maxHeight: Int = 720,
        codec: YtdlpCodec = YtdlpCodec.VP9
    ): String {
        val options = buildOptionsOnly(maxHeight, codec, url)
        val trimmedUrl = url.trim().ifEmpty { "https://www.youtube.com/watch?v=VIDEO_ID" }
        val escapedUrl = trimmedUrl.replace("\"", "\\\"")
        return "yt-dlp $options \"$escapedUrl\""
    }

    fun isYtdlnisInstalled(context: Context): Boolean {
        return runCatching {
            context.packageManager.getPackageInfo(YTDLNIS_PACKAGE, 0)
            true
        }.getOrDefault(false)
    }

    fun buildOpenYtdlnisIntent(url: String): Intent {
        val cleanUrl = url.trim()
        return if (cleanUrl.isNotEmpty()) {
            Intent(Intent.ACTION_SEND).apply {
                setPackage(YTDLNIS_PACKAGE)
                type = "text/plain"
                putExtra(Intent.EXTRA_TEXT, cleanUrl)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        } else {
            Intent(Intent.ACTION_VIEW, Uri.parse("https://youtube.com")).apply {
                setPackage(YTDLNIS_PACKAGE)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }
    }
}
