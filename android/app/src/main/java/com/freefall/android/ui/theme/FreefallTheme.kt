package com.freefall.android.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

val SkyAccent = Color(0xFF38BDF8)
val SkyMuted = Color(0xFF0C4A6E)
val SurfaceBg = Color(0xFF0A0D12)
val CardBg = Color(0xFF121824)
val CardBorder = Color(0xFF1F2937)
val DangerRed = Color(0xFFEF4444)
val SafeGreen = Color(0xFF22C55E)
val WarnAmber = Color(0xFFF59E0B)
val TextPrimary = Color(0xFFF3F4F6)
val TextSecondary = Color(0xFF9CA3AF)

private val FreefallColors = darkColorScheme(
    primary = SkyAccent,
    onPrimary = Color(0xFF05131E),
    primaryContainer = SkyMuted,
    onPrimaryContainer = Color(0xFFE0F2FE),
    secondary = Color(0xFF818CF8),
    background = SurfaceBg,
    onBackground = TextPrimary,
    surface = CardBg,
    onSurface = TextPrimary,
    surfaceVariant = Color(0xFF1A2232),
    onSurfaceVariant = TextSecondary,
    error = DangerRed,
    outline = CardBorder,
)

private val FreefallTypography = Typography(
    headlineSmall = TextStyle(fontSize = 22.sp, fontWeight = FontWeight.Bold, color = TextPrimary),
    titleMedium = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary),
    bodyMedium = TextStyle(fontSize = 14.sp, lineHeight = 20.sp, color = TextPrimary),
    bodySmall = TextStyle(fontSize = 12.sp, lineHeight = 16.sp, color = TextSecondary),
    labelMedium = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.Medium, color = TextPrimary),
)

@Composable
fun FreefallTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = FreefallColors,
        typography = FreefallTypography,
        content = content,
    )
}
