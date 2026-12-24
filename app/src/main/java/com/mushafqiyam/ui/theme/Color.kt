package com.mushafqiyam.ui.theme

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color

// Warm Olive + Soft Bronze — Light
val LightBackground = Color(0xFFF3F2EC)
val LightSurface = Color(0xFFF8F7F2)
val LightSurfaceVariant = Color(0xFFE7E5DA)
val LightPrimary = Color(0xFF4A5D4E)
val LightOnPrimary = Color(0xFFFFFFFF)
val LightSecondary = Color(0xFF9E7348)
val LightOnSecondary = Color(0xFFFFFFFF)
val LightOutline = Color(0xFFD4D0C2)
val LightOnBackground = Color(0xFF232622)
val LightOnSurfaceVariant = Color(0xFF62665F)

// Warm Olive + Soft Bronze — Sepia
val SepiaBackground = Color(0xFFEAE1CF)
val SepiaSurface = Color(0xFFF0E7D6)
val SepiaSurfaceVariant = Color(0xFFDFD4BD)
val SepiaPrimary = Color(0xFF4E5742)
val SepiaOnPrimary = Color(0xFFF7F4EC)
val SepiaSecondary = Color(0xFF8E6138)
val SepiaOnSecondary = Color(0xFFFFFFFF)
val SepiaOutline = Color(0xFFC9BFA9)
val SepiaOnBackground = Color(0xFF2B261E)
val SepiaOnSurfaceVariant = Color(0xFF695F50)

// Warm Olive + Soft Bronze — Dark OLED (Qiyam Night)
val DarkBackground = Color(0xFF0D100D)
val DarkSurface = Color(0xFF141714)
val DarkSurfaceVariant = Color(0xFF1C211C)
val DarkPrimary = Color(0xFF90A892)
val DarkOnPrimary = Color(0xFF111A12)
val DarkSecondary = Color(0xFFC99F72)
val DarkOnSecondary = Color(0xFF1F160C)
val DarkOutline = Color(0xFF2A302A)
val DarkOnBackground = Color(0xFFE6E6E0)
val DarkOnSurfaceVariant = Color(0xFF94988F)

val LightOliveColorScheme = lightColorScheme(
    primary = LightPrimary,
    onPrimary = LightOnPrimary,
    secondary = LightSecondary,
    onSecondary = LightOnSecondary,
    background = LightBackground,
    onBackground = LightOnBackground,
    surface = LightSurface,
    onSurface = LightOnBackground,
    surfaceVariant = LightSurfaceVariant,
    onSurfaceVariant = LightOnSurfaceVariant,
    outline = LightOutline,
    outlineVariant = LightOutline
)

val SepiaOliveColorScheme = lightColorScheme(
    primary = SepiaPrimary,
    onPrimary = SepiaOnPrimary,
    secondary = SepiaSecondary,
    onSecondary = SepiaOnSecondary,
    background = SepiaBackground,
    onBackground = SepiaOnBackground,
    surface = SepiaSurface,
    onSurface = SepiaOnBackground,
    surfaceVariant = SepiaSurfaceVariant,
    onSurfaceVariant = SepiaOnSurfaceVariant,
    outline = SepiaOutline,
    outlineVariant = SepiaOutline
)

val DarkOliveColorScheme = darkColorScheme(
    primary = DarkPrimary,
    onPrimary = DarkOnPrimary,
    secondary = DarkSecondary,
    onSecondary = DarkOnSecondary,
    background = DarkBackground,
    onBackground = DarkOnBackground,
    surface = DarkSurface,
    onSurface = DarkOnBackground,
    surfaceVariant = DarkSurfaceVariant,
    onSurfaceVariant = DarkOnSurfaceVariant,
    outline = DarkOutline,
    outlineVariant = DarkOutline
)

@Immutable
data class MushafExtraColors(
    val pageBackground: Color,
    val chromeBackground: Color,
    val chromeBorder: Color,
    val activeHighlightFill: Color,
    val activeHighlightBorder: Color,
    val lookaheadHighlightFill: Color,
    val listeningWavePrimary: Color,
    val listeningWaveAccent: Color,
    val peekOverlayBg: Color,
    val peekOverlayText: Color,
    val isDarkPages: Boolean,
    val isSepiaPages: Boolean
)

val LightMushafExtraColors = MushafExtraColors(
    pageBackground = Color(0xFFF9F7F1),
    chromeBackground = LightSurface,
    chromeBorder = LightOutline,
    activeHighlightFill = Color(0x369E7348),
    activeHighlightBorder = LightSecondary,
    lookaheadHighlightFill = Color(0x184A5D4E),
    listeningWavePrimary = LightPrimary,
    listeningWaveAccent = LightSecondary,
    peekOverlayBg = Color(0xE0232622),
    peekOverlayText = Color(0xFFF8F7F2),
    isDarkPages = false,
    isSepiaPages = false
)

val SepiaMushafExtraColors = MushafExtraColors(
    pageBackground = Color(0xFFF2E9D8),
    chromeBackground = SepiaSurface,
    chromeBorder = SepiaOutline,
    activeHighlightFill = Color(0x2E8E6138),
    activeHighlightBorder = SepiaSecondary,
    lookaheadHighlightFill = Color(0x164E5742),
    listeningWavePrimary = SepiaPrimary,
    listeningWaveAccent = SepiaSecondary,
    peekOverlayBg = Color(0xE02B261E),
    peekOverlayText = Color(0xFFF7F4EC),
    isDarkPages = false,
    isSepiaPages = true
)

val DarkMushafExtraColors = MushafExtraColors(
    pageBackground = Color(0xFF101310),
    chromeBackground = DarkSurface,
    chromeBorder = DarkOutline,
    activeHighlightFill = Color(0x2EC99F72),
    activeHighlightBorder = DarkSecondary,
    lookaheadHighlightFill = Color(0x1A90A892),
    listeningWavePrimary = DarkPrimary,
    listeningWaveAccent = DarkSecondary,
    peekOverlayBg = Color(0xE6141714),
    peekOverlayText = DarkOnBackground,
    isDarkPages = true,
    isSepiaPages = false
)
