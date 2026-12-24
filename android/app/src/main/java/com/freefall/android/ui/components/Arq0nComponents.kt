package com.freefall.android.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.HourglassTop
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.freefall.android.data.AgentVisualState
import com.freefall.android.ui.theme.Arq0nMotion
import com.freefall.android.ui.theme.Arq0nRadii
import com.freefall.android.ui.theme.Arq0nSpacing
import com.freefall.android.ui.theme.Arq0nTokens

/**
 * Original geometric ARQ0N brand mark:
 * chamfered octagon frame + zero-core aperture + diagonal Q0 vector cut.
 */
@Composable
fun Arq0nMark(
    modifier: Modifier = Modifier,
    size: Dp = 28.dp,
    primaryColor: Color = Arq0nTokens.colors.textPrimary,
    accentColor: Color = Arq0nTokens.colors.accent,
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val strokeOuter = w * 0.085f
        val strokeInner = w * 0.068f
        val pad = w * 0.12f
        val cut = (w - 2 * pad) * 0.25f

        val octagon = Path().apply {
            moveTo(pad + cut, pad)
            lineTo(w - pad - cut, pad)
            lineTo(w - pad, pad + cut)
            lineTo(w - pad, h - pad - cut)
            lineTo(w - pad - cut, h - pad)
            lineTo(pad + cut, h - pad)
            lineTo(pad, h - pad - cut)
            lineTo(pad, pad + cut)
            close()
        }
        drawPath(
            path = octagon,
            color = primaryColor,
            style = Stroke(width = strokeOuter, join = StrokeJoin.Miter),
        )

        val innerPad = w * 0.34f
        drawRect(
            color = accentColor,
            topLeft = Offset(innerPad, innerPad),
            size = Size(w - 2 * innerPad, h - 2 * innerPad),
            style = Stroke(width = strokeInner, join = StrokeJoin.Miter),
        )

        drawLine(
            color = accentColor,
            start = Offset(w * 0.56f, h * 0.56f),
            end = Offset(w * 0.80f, h * 0.80f),
            strokeWidth = strokeOuter * 0.92f,
            cap = StrokeCap.Square,
        )

        drawCircle(
            color = primaryColor,
            radius = w * 0.048f,
            center = Offset(w * 0.5f, h * 0.5f),
        )
    }
}

@Composable
fun Arq0nPanel(
    modifier: Modifier = Modifier,
    borderColor: Color = Arq0nTokens.colors.border,
    backgroundColor: Color = Arq0nTokens.colors.surface,
    contentPadding: PaddingValues = PaddingValues(Arq0nSpacing.lg),
    content: @Composable ColumnScope.() -> Unit,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(Arq0nRadii.md),
        color = backgroundColor,
        border = BorderStroke(1.dp, borderColor),
    ) {
        Column(modifier = Modifier.padding(contentPadding), content = content)
    }
}

@Composable
fun Arq0nSectionLabel(
    title: String,
    modifier: Modifier = Modifier,
    trailing: String? = null,
) {
    val c = Arq0nTokens.colors
    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = title.uppercase(),
                style = MaterialTheme.typography.labelSmall,
                color = c.textSecondary,
            )
            if (!trailing.isNullOrBlank()) {
                Text(
                    text = trailing,
                    style = MaterialTheme.typography.labelSmall,
                    color = c.textMuted,
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        HorizontalDivider(thickness = 1.dp, color = c.divider)
    }
}

@Composable
fun Arq0nStatusPill(
    label: String,
    dotColor: Color,
    modifier: Modifier = Modifier,
) {
    val c = Arq0nTokens.colors
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(Arq0nRadii.sm),
        color = c.surfaceElevated,
        border = BorderStroke(1.dp, c.border),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(dotColor),
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = label.uppercase(),
                style = MaterialTheme.typography.labelSmall,
                color = c.textPrimary,
                maxLines = 1,
            )
        }
    }
}

@Composable
fun Arq0nPrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    loading: Boolean = false,
) {
    val c = Arq0nTokens.colors
    Button(
        onClick = onClick,
        modifier = modifier.height(44.dp),
        enabled = enabled && !loading,
        shape = RoundedCornerShape(Arq0nRadii.sm),
        colors = ButtonDefaults.buttonColors(
            containerColor = c.accent,
            contentColor = c.onAccent,
            disabledContainerColor = c.surfaceElevated,
            disabledContentColor = c.textMuted,
        ),
        elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp),
    ) {
        if (loading) {
            CircularProgressIndicator(
                modifier = Modifier.size(16.dp),
                strokeWidth = 2.dp,
                color = c.textPrimary,
            )
            Spacer(Modifier.width(8.dp))
        }
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium.copy(
                fontFamily = FontFamily.SansSerif,
                fontWeight = FontWeight.SemiBold,
                fontSize = 13.sp,
                letterSpacing = 0.1.sp,
            ),
        )
    }
}

@Composable
fun Arq0nSecondaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val c = Arq0nTokens.colors
    OutlinedButton(
        onClick = onClick,
        modifier = modifier.height(44.dp),
        enabled = enabled,
        shape = RoundedCornerShape(Arq0nRadii.sm),
        border = BorderStroke(1.dp, if (enabled) c.border else c.divider),
        colors = ButtonDefaults.outlinedButtonColors(
            contentColor = c.textPrimary,
            disabledContentColor = c.textMuted,
        ),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium.copy(
                fontFamily = FontFamily.SansSerif,
                fontWeight = FontWeight.Medium,
                fontSize = 13.sp,
                letterSpacing = 0.1.sp,
            ),
        )
    }
}

@Composable
fun Arq0nSettingToggle(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    val c = Arq0nTokens.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, style = MaterialTheme.typography.bodyMedium, color = c.textPrimary)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = c.onAccent,
                checkedTrackColor = c.accent,
                uncheckedThumbColor = c.textSecondary,
                uncheckedTrackColor = c.surfaceElevated,
                uncheckedBorderColor = c.border,
            ),
        )
    }
}

@Composable
fun Arq0nEmptyState(
    title: String,
    subtitle: String,
    modifier: Modifier = Modifier,
) {
    val c = Arq0nTokens.colors
    Arq0nPanel(modifier = modifier) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Arq0nMark(size = 36.dp, primaryColor = c.textMuted, accentColor = c.accent)
            Spacer(Modifier.height(12.dp))
            Text(title, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
            Spacer(Modifier.height(4.dp))
            Text(subtitle, style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center)
        }
    }
}

/**
 * Minimal architectural voice/AI state indicator supporting ALL 8 ARQ0N states:
 * IDLE, LISTENING, PROCESSING, THINKING, EXECUTING, AWAITING_CONFIRM, COMPLETED, FAILED.
 */
@Composable
fun Arq0nAgentStateOrb(
    state: AgentVisualState,
    modifier: Modifier = Modifier,
    size: Dp = 64.dp,
) {
    val c = Arq0nTokens.colors
    val infinite = rememberInfiniteTransition(label = "arq0n_state_orb")
    val pulse by infinite.animateFloat(
        initialValue = 1f,
        targetValue = 1.12f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = Arq0nMotion.pulseMs, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "pulse",
    )
    val spin by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "spin",
    )

    val ringColor by animateColorAsState(
        targetValue = when (state) {
            AgentVisualState.IDLE -> c.border
            AgentVisualState.LISTENING -> c.accent
            AgentVisualState.PROCESSING -> c.textPrimary
            AgentVisualState.THINKING -> c.accent
            AgentVisualState.EXECUTING -> c.success
            AgentVisualState.AWAITING_CONFIRM -> c.warning
            AgentVisualState.COMPLETED -> c.success
            AgentVisualState.FAILED -> c.danger
        },
        animationSpec = tween(Arq0nMotion.standardMs),
        label = "ring_color",
    )

    val activePulse = state == AgentVisualState.LISTENING || state == AgentVisualState.EXECUTING
    val showSpinner = state == AgentVisualState.PROCESSING || state == AgentVisualState.THINKING

    val icon = when (state) {
        AgentVisualState.IDLE -> Icons.Rounded.Mic
        AgentVisualState.LISTENING -> Icons.Rounded.GraphicEq
        AgentVisualState.PROCESSING -> Icons.Rounded.HourglassTop
        AgentVisualState.THINKING -> Icons.Rounded.Psychology
        AgentVisualState.EXECUTING -> Icons.Rounded.PlayArrow
        AgentVisualState.AWAITING_CONFIRM -> Icons.Rounded.WarningAmber
        AgentVisualState.COMPLETED -> Icons.Rounded.Check
        AgentVisualState.FAILED -> Icons.Rounded.Close
    }

    Box(
        modifier = modifier.size(size),
        contentAlignment = Alignment.Center,
    ) {
        // Outer subtle precision pulse ring (never heavy glow)
        if (activePulse) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .scale(pulse)
                    .alpha(0.32f)
                    .clip(RoundedCornerShape(Arq0nRadii.lg))
                    .background(ringColor),
            )
        }
        Surface(
            modifier = Modifier.fillMaxSize(),
            shape = RoundedCornerShape(Arq0nRadii.lg),
            color = c.surfaceElevated,
            border = BorderStroke(if (state == AgentVisualState.IDLE) 1.dp else 1.5.dp, ringColor),
        ) {
            Box(contentAlignment = Alignment.Center) {
                if (showSpinner) {
                    Canvas(modifier = Modifier.size(size * 0.72f)) {
                        drawArc(
                            color = ringColor,
                            startAngle = spin,
                            sweepAngle = 72f,
                            useCenter = false,
                            style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Square),
                        )
                    }
                }
                Icon(
                    imageVector = icon,
                    contentDescription = state.displayLabel,
                    tint = if (state == AgentVisualState.IDLE) c.textPrimary else ringColor,
                    modifier = Modifier.size(size * 0.42f),
                )
            }
        }
    }
}

/**
 * Minimal cold-start ARQ0N splash overlay (fades cleanly into the control centre).
 */
@Composable
fun Arq0nSplashOverlay(alpha: Float) {
    val c = Arq0nTokens.colors
    Box(
        modifier = Modifier
            .fillMaxSize()
            .alpha(alpha)
            .background(c.canvas),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Arq0nMark(size = 76.dp, primaryColor = c.textPrimary, accentColor = c.accent)
            Spacer(Modifier.height(20.dp))
            Text(
                text = "ARQ0N",
                style = MaterialTheme.typography.headlineMedium.copy(
                    letterSpacing = 6.sp,
                    fontWeight = FontWeight.SemiBold,
                ),
                color = c.textPrimary,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = "BY AR0X",
                style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 3.sp),
                color = c.textMuted,
            )
        }
    }
}
