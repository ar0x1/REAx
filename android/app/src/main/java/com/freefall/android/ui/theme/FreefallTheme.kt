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
 * Palette philosophy:
 * - Obsidian graphite, charcoal, black, crisp white, neutral steel greys.
 * - Distinctive secondary accent: Signal Amber (#E5A024 dark / #B47408 light).
 * - ZERO purple, ZERO violet, ZERO generic AI gradients.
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

val Arq0nDarkPalette = Arq0nPalette(
    isDark = true,
    canvas = Color(0xFF090A0B),
    surface = Color(0xFF111315),
    surfaceElevated = Color(0xFF181B1E),
    border = Color(0xFF252A30),
    divider = Color(0xFF1D2126),
    textPrimary = Color(0xFFF4F5F6),
    textSecondary = Color(0xFF8B949E),
    textMuted = Color(0xFF5C6570),
    accent = Color(0xFFE5A024),
    accentMuted = Color(0xFF2B200B),
    onAccent = Color(0xFF140D02),
    success = Color(0xFF22C55E),
    successMuted = Color(0xFF0E2617),
    danger = Color(0xFFEF4444),
    dangerMuted = Color(0xFF2D1214),
    warning = Color(0xFFE5A024),
    warningMuted = Color(0xFF2B200B),
)

val Arq0nLightPalette = Arq0nPalette(
    isDark = false,
    canvas = Color(0xFFF5F6F7),
    surface = Color(0xFFFFFFFF),
    surfaceElevated = Color(0xFFECEEF0),
    border = Color(0xFFD5DBE0),
    divider = Color(0xFFE4E8EC),
    textPrimary = Color(0xFF0D0F12),
    textSecondary = Color(0xFF525B66),
    textMuted = Color(0xFF7B848E),
    accent = Color(0xFFB47408),
    accentMuted = Color(0xFFFBF0DA),
    onAccent = Color(0xFFFFFFFF),
    success = Color(0xFF15803D),
    successMuted = Color(0xFFE7F6EC),
    danger = Color(0xFFDC2626),
    dangerMuted = Color(0xFFFDECEC),
    warning = Color(0xFFB47408),
    warningMuted = Color(0xFFFBF0DA),
)

object Arq0nSpacing {
    val xs = 4.dp
    val sm = 8.dp
    val md = 12.dp
    val lg = 16.dp
    val xl = 24.dp
}

object Arq0nRadii {
    val sm = 6.dp
    val md = 10.dp
    val lg = 12.dp
}

object Arq0nMotion {
    const val fastMs = 150
    const val standardMs = 260
    const val pulseMs = 1100
}

val LocalArq0nPalette = staticCompositionLocalOf { Arq0nDarkPalette }

object Arq0nTokens {
    val colors: Arq0nPalette
        @Composable
        @ReadOnlyComposable
        get() = LocalArq0nPalette.current
}

// Backward-compatible semantic aliases (all strictly zero-purple ARQ0N values)
val SkyAccent = Color(0xFFE5A024)
val SkyMuted = Color(0xFF2B200B)
val SurfaceBg = Color(0xFF090A0B)
val CardBg = Color(0xFF111315)
val CardBorder = Color(0xFF252A30)
val DangerRed = Color(0xFFEF4444)
val SafeGreen = Color(0xFF22C55E)
val WarnAmber = Color(0xFFE5A024)
val TextPrimary = Color(0xFFF4F5F6)
val TextSecondary = Color(0xFF8B949E)

private fun buildColorScheme(p: Arq0nPalette) = if (p.isDark) {
    darkColorScheme(
        primary = p.accent,
        onPrimary = p.onAccent,
        primaryContainer = p.accentMuted,
        onPrimaryContainer = p.accent,
        secondary = Color(0xFFD0D7DE),
        onSecondary = Color(0xFF0D0F12),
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
        secondary = Color(0xFF374151),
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

private fun buildTypography(p: Arq0nPalette) = Typography(
    headlineMedium = TextStyle(
        fontSize = 24.sp,
        lineHeight = 30.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = (-0.5).sp,
        color = p.textPrimary,
    ),
    headlineSmall = TextStyle(
        fontSize = 20.sp,
        lineHeight = 26.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = (-0.3).sp,
        color = p.textPrimary,
    ),
    titleMedium = TextStyle(
        fontSize = 15.sp,
        lineHeight = 20.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = (-0.1).sp,
        color = p.textPrimary,
    ),
    bodyMedium = TextStyle(
        fontSize = 14.sp,
        lineHeight = 20.sp,
        color = p.textPrimary,
    ),
    bodySmall = TextStyle(
        fontSize = 12.sp,
        lineHeight = 17.sp,
        color = p.textSecondary,
    ),
    labelMedium = TextStyle(
        fontSize = 11.sp,
        lineHeight = 14.sp,
        fontWeight = FontWeight.Medium,
        fontFamily = FontFamily.Monospace,
        letterSpacing = 0.6.sp,
        color = p.textPrimary,
    ),
    labelSmall = TextStyle(
        fontSize = 10.sp,
        lineHeight = 12.sp,
        fontWeight = FontWeight.Medium,
        fontFamily = FontFamily.Monospace,
        letterSpacing = 0.9.sp,
        color = p.textSecondary,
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
