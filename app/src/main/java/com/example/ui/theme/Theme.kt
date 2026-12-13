package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.dp

val OneTubeShapes = Shapes(
    extraSmall = RoundedCornerShape(10.dp),
    small = RoundedCornerShape(14.dp),
    medium = RoundedCornerShape(20.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

/**
 * Supports all 5 CONTRACT.md §14.4 theme modes:
 * "amoled_dark" (default True AMOLED Dark #000000 / #121212 cards), "dark", "dark_gray",
 * "light", "system", combined with user-synchronized accent_color (#RRGGBB, default One UI Blue #3E8BFF).
 */
@Composable
fun OneTubeTheme(
    themeMode: String = "amoled_dark",
    accentHex: String = DefaultAccentHex,
    content: @Composable () -> Unit
) {
    val systemDark = isSystemInDarkTheme()
    val accent = parseHexColorOrDefault(accentHex)
    val onAccent = if (accent.luminance() > 0.55f) Color(0xFF0A0A0D) else Color.White

    val effectiveMode = when (themeMode) {
        "system" -> if (systemDark) "amoled_dark" else "light"
        else -> themeMode
    }

    val colorScheme = when (effectiveMode) {
        "light" -> lightColorScheme(
            primary = accent,
            onPrimary = onAccent,
            primaryContainer = accent.copy(alpha = 0.14f),
            onPrimaryContainer = accent,
            secondary = Color(0xFF3E4452),
            onSecondary = Color.White,
            background = LightBackground,
            onBackground = Color(0xFF111318),
            surface = LightSurface,
            onSurface = Color(0xFF111318),
            surfaceVariant = LightSurfaceVariant,
            onSurfaceVariant = Color(0xFF525866),
            outline = Color(0xFFD0D5DD)
        )
        "dark_gray" -> darkColorScheme(
            primary = accent,
            onPrimary = onAccent,
            primaryContainer = accent.copy(alpha = 0.22f),
            onPrimaryContainer = Color.White,
            secondary = Color(0xFFB5BAC6),
            onSecondary = Color(0xFF18191D),
            background = DarkGrayBackground,
            onBackground = Color(0xFFF3F4F6),
            surface = DarkGraySurface,
            onSurface = Color(0xFFF3F4F6),
            surfaceVariant = DarkGraySurfaceVariant,
            onSurfaceVariant = Color(0xFFB0B6C2),
            outline = Color(0xFF3E424C)
        )
        "dark" -> darkColorScheme(
            primary = accent,
            onPrimary = onAccent,
            primaryContainer = accent.copy(alpha = 0.22f),
            onPrimaryContainer = Color.White,
            secondary = Color(0xFFA8B0BF),
            onSecondary = Color(0xFF0D0E12),
            background = DarkBackground,
            onBackground = Color(0xFFF5F6FA),
            surface = DarkSurface,
            onSurface = Color(0xFFF5F6FA),
            surfaceVariant = DarkSurfaceVariant,
            onSurfaceVariant = Color(0xFF9EA6B6),
            outline = Color(0xFF2E3340)
        )
        else -> darkColorScheme( // "amoled_dark" default: True AMOLED #000000 + #121212 cards
            primary = accent,
            onPrimary = onAccent,
            primaryContainer = accent.copy(alpha = 0.22f),
            onPrimaryContainer = Color.White,
            secondary = Color(0xFFA5ABB8),
            onSecondary = Color.Black,
            background = AmoledBackground,
            onBackground = Color(0xFFF7F8FA),
            surface = AmoledSurface,
            onSurface = Color(0xFFF7F8FA),
            surfaceVariant = AmoledSurfaceVariant,
            onSurfaceVariant = Color(0xFF989FAD),
            outline = Color(0xFF26262F)
        )
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = OneTubeTypography,
        shapes = OneTubeShapes,
        content = content
    )
}
