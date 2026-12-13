package com.example.ui.theme

import androidx.compose.ui.graphics.Color

// One UI 9 True AMOLED Dark (#000000 background, #121212 cards) & CONTRACT.md §14.4 theme modes
val AmoledBackground = Color(0xFF000000)
val AmoledSurface = Color(0xFF121212)
val AmoledSurfaceVariant = Color(0xFF1C1C22)

val DarkBackground = Color(0xFF0D0E12)
val DarkSurface = Color(0xFF161820)
val DarkSurfaceVariant = Color(0xFF21242F)

val DarkGrayBackground = Color(0xFF1A1B1E)
val DarkGraySurface = Color(0xFF23252A)
val DarkGraySurfaceVariant = Color(0xFF2E3138)

val LightBackground = Color(0xFFF6F7FA)
val LightSurface = Color(0xFFFFFFFF)
val LightSurfaceVariant = Color(0xFFECEEF3)

// Default accent color: Helder One UI Blauw (#3E8BFF)
const val DefaultAccentHex = "#3E8BFF"
val DefaultAccentBlue = Color(0xFF3E8BFF)

val SponsorBlockSponsor = Color(0xFF00D400)
val SponsorBlockIntro = Color(0xFF00FFFF)
val SponsorBlockOutro = Color(0xFF0202ED)
val SponsorBlockSelfPromo = Color(0xFFFFFF00)
val SponsorBlockInteraction = Color(0xFFCC00FF)

val PresetAccentHexColors = listOf(
    "#3E8BFF", // Helder One UI Blauw (default)
    "#FF0033", // YouTube Crimson
    "#FF4D4F", // Coral Red
    "#FF6B00", // Signal Amber
    "#00C896", // Mint Emerald
    "#9E77ED"  // Electric Violet
)

fun parseHexColorOrDefault(hex: String, fallback: Color = DefaultAccentBlue): Color {
    return runCatching {
        val clean = hex.removePrefix("#")
        if (clean.length == 6) {
            Color((0xFF000000 or clean.toLong(16)).toInt())
        } else {
            fallback
        }
    }.getOrDefault(fallback)
}
