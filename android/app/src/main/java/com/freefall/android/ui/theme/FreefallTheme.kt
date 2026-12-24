package com.freefall.android.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * ARQ0N Design System — created by ar0x.
 *
 * Guided by 60/30/10 color balance, 8pt spacing grid, single sans-serif family
 * (max 4 sizes / 2 weights), opacity-driven hierarchy, and thumb-zone comfort.
 * ZERO purple, ZERO violet, ZERO loud AI gradients.
 */
@Immutable
data class Arq0nPalette(
    val isDark: Boolean,
    val canvas: Color,
    val surface: Color,
    val surfaceElevated: Color,
    val border: Color,
    val divider: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textMuted: Color,
    val accent: Color,
    val accentMuted: Color,
    val onAccent: Color,
    val success: Color,
    val successMuted: Color,
    val danger: Color,
    val dangerMuted: Color,
    val warning: Color,
    val warningMuted: Color,
)

// 60% obsidian base · 30% clean graphite + white ink · 10% Signal Amber accent
val Arq0nDarkPalette = Arq0nPalette(
    isDark = true,
    canvas = Color(0xFF09090B),
    surface = Color(0xFF131316),
    surfaceElevated = Color(0xFF1C1C21),
    border = Color(0xFF26262C),
    divider = Color(0xFF1E1E24),
    textPrimary = Color(0xFFF5F5F7),
    textSecondary = Color(0xB8F5F5F7), // ~72% opacity neutral
    textMuted = Color(0x7AF5F5F7),     // ~48% opacity neutral
    accent = Color(0xFFE5A024),
    accentMuted = Color(0x1EE5A024),   // ~12% subtle tint
    onAccent = Color(0xFF140D02),
    success = Color(0xFF22C55E),
    successMuted = Color(0x1E22C55E),
    danger = Color(0xFFEF4444),
    dangerMuted = Color(0x1EEF4444),
    warning = Color(0xFFE5A024),
    warningMuted = Color(0x1EE5A024),
)

val Arq0nLightPalette = Arq0nPalette(
    isDark = false,
    canvas = Color(0xFFF5F6F8),
    surface = Color(0xFFFFFFFF),
    surfaceElevated = Color(0xFFEEEFF2),
    border = Color(0xFFE2E4E9),
    divider = Color(0xFFECEEF2),
    textPrimary = Color(0xFF0F1115),
    textSecondary = Color(0xB30F1115), // ~70% opacity neutral
    textMuted = Color(0x730F1115),     // ~45% opacity neutral
    accent = Color(0xFFB47408),
    accentMuted = Color(0x18B47408),
    onAccent = Color(0xFFFFFFFF),
    success = Color(0xFF16A34A),
    successMuted = Color(0x1A16A34A),
    danger = Color(0xFFDC2626),
    dangerMuted = Color(0x1ADC2626),
    warning = Color(0xFFB47408),
    warningMuted = Color(0x18B47408),
)

// Strict 8-point spacing grid
object Arq0nSpacing {
    val xs = 4.dp
    val sm = 8.dp
    val md = 12.dp
    val lg = 16.dp
    val xl = 24.dp
    val xxl = 32.dp
}

// Smooth modern mobile card & control radii
object Arq0nRadii {
    val sm = 12.dp
    val md = 16.dp
    val lg = 20.dp
    val xl = 24.dp
    val pill = 999.dp
}

object Arq0nMotion {
    const val fastMs = 150
    const val standardMs = 260
    const val pulseMs = 1400
}

val LocalArq0nPalette = staticCompositionLocalOf { Arq0nDarkPalette }

object Arq0nTokens {
    val colors: Arq0nPalette
        @Composable
        @ReadOnlyComposable
        get() = LocalArq0nPalette.current
}

// Backward-compatible semantic aliases (zero purple)
val SkyAccent = Color(0xFFE5A024)
val SkyMuted = Color(0x1EE5A024)
val SurfaceBg = Color(0xFF09090B)
val CardBg = Color(0xFF131316)
val CardBorder = Color(0xFF26262C)
val DangerRed = Color(0xFFEF4444)
val SafeGreen = Color(0xFF22C55E)
val WarnAmber = Color(0xFFE5A024)
val TextPrimary = Color(0xFFF5F5F7)
val TextSecondary = Color(0xB8F5F5F7)

private fun buildColorScheme(p: Arq0nPalette) = if (p.isDark) {
    darkColorScheme(
        primary = p.accent,
        onPrimary = p.onAccent,
        primaryContainer = p.accentMuted,
        onPrimaryContainer = p.accent,
        secondary = Color(0xFFD4D4D8),
        onSecondary = Color(0xFF09090B),
        secondaryContainer = p.surfaceElevated,
        onSecondaryContainer = p.textPrimary,
        background = p.canvas,
        onBackground = p.textPrimary,
        surface = p.surface,
        onSurface = p.textPrimary,
        surfaceVariant = p.surfaceElevated,
        onSurfaceVariant = p.textSecondary,
        error = p.danger,
        onError = Color.White,
        outline = p.border,
        outlineVariant = p.divider,
    )
} else {
    lightColorScheme(
        primary = p.accent,
        onPrimary = p.onAccent,
        primaryContainer = p.accentMuted,
        onPrimaryContainer = p.accent,
        secondary = Color(0xFF3F3F46),
        onSecondary = Color.White,
        secondaryContainer = p.surfaceElevated,
        onSecondaryContainer = p.textPrimary,
        background = p.canvas,
        onBackground = p.textPrimary,
        surface = p.surface,
        onSurface = p.textPrimary,
        surfaceVariant = p.surfaceElevated,
        onSurfaceVariant = p.textSecondary,
        error = p.danger,
        onError = Color.White,
        outline = p.border,
        outlineVariant = p.divider,
    )
}

/**
 * Single clean font family · 4 sizes (26 / 16 / 14 / 12) · 2 weights (Medium / SemiBold).
 * Opacity provides calm hierarchy instead of heavy uppercase labels.
 */
private fun buildTypography(p: Arq0nPalette) = Typography(
    headlineMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontSize = 26.sp,
        lineHeight = 32.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = (-0.5).sp,
        color = p.textPrimary,
    ),
    headlineSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontSize = 26.sp,
        lineHeight = 32.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = (-0.4).sp,
        color = p.textPrimary,
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontSize = 16.sp,
        lineHeight = 22.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = (-0.2).sp,
        color = p.textPrimary,
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontSize = 14.sp,
        lineHeight = 20.sp,
        fontWeight = FontWeight.Medium,
        color = p.textPrimary,
    ),
    bodySmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        fontWeight = FontWeight.Medium,
        color = p.textSecondary,
    ),
    labelMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontSize = 14.sp,
        lineHeight = 18.sp,
        fontWeight = FontWeight.SemiBold,
        color = p.textPrimary,
    ),
    labelSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        fontWeight = FontWeight.Medium,
        color = p.textMuted,
    ),
)

private val Arq0nShapes = Shapes(
    small = RoundedCornerShape(Arq0nRadii.sm),
    medium = RoundedCornerShape(Arq0nRadii.md),
    large = RoundedCornerShape(Arq0nRadii.lg),
)

@Composable
fun Arq0nTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    val palette = if (darkTheme) Arq0nDarkPalette else Arq0nLightPalette
    CompositionLocalProvider(LocalArq0nPalette provides palette) {
        MaterialTheme(
            colorScheme = buildColorScheme(palette),
            typography = buildTypography(palette),
            shapes = Arq0nShapes,
            content = content,
        )
    }
}

@Composable
fun FreefallTheme(
    darkTheme: Boolean = true,
    content: @Composable () -> Unit,
) = Arq0nTheme(darkTheme = darkTheme, content = content)
