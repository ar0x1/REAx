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
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.HourglassTop
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.freefall.android.R
import com.freefall.android.data.AgentVisualState
import com.freefall.android.ui.theme.Arq0nMotion
import com.freefall.android.ui.theme.Arq0nRadii
import com.freefall.android.ui.theme.Arq0nSpacing
import com.freefall.android.ui.theme.Arq0nTokens

/**
 * Official ARQ0N celestial star + orbital ring brand mark (`res/drawable-nodpi/ic_arq0n_logo.png`).
 */
@Composable
fun Arq0nMark(
    modifier: Modifier = Modifier,
    size: Dp = 32.dp,
    cornerRadius: Dp = 10.dp,
) {
    Image(
        painter = painterResource(id = R.drawable.ic_arq0n_logo),
        contentDescription = "ARQ0N logo",
        contentScale = ContentScale.Crop,
        modifier = modifier
            .size(size)
            .clip(RoundedCornerShape(cornerRadius))
            .background(Color.Black),
    )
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
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.bodySmall,
            color = c.textMuted,
        )
        if (!trailing.isNullOrBlank()) {
            Text(
                text = trailing,
                style = MaterialTheme.typography.bodySmall,
                color = c.textMuted,
            )
        }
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
        shape = RoundedCornerShape(Arq0nRadii.pill),
        color = dotColor.copy(alpha = 0.12f),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(dotColor),
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.bodySmall,
                color = dotColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
fun Arq0nIconTile(
    icon: ImageVector,
    tint: Color = Arq0nTokens.colors.textPrimary,
    containerColor: Color = Arq0nTokens.colors.surfaceElevated,
    size: Dp = 36.dp,
) {
    Box(
        modifier = Modifier
            .size(size)
            .clip(RoundedCornerShape(10.dp))
            .background(containerColor),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(size * 0.52f),
        )
    }
}

@Composable
fun Arq0nListRow(
    icon: ImageVector,
    title: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    value: String? = null,
    subtitle: String? = null,
    iconTint: Color = Arq0nTokens.colors.textPrimary,
    iconBg: Color = Arq0nTokens.colors.surfaceElevated,
    showChevron: Boolean = true,
) {
    val c = Arq0nTokens.colors
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clickable(onClick = onClick)
            .padding(horizontal = Arq0nSpacing.lg, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Arq0nIconTile(icon = icon, tint = iconTint, containerColor = iconBg)
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                color = c.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = c.textMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (!value.isNullOrBlank()) {
            Spacer(Modifier.width(8.dp))
            Text(
                text = value,
                style = MaterialTheme.typography.bodySmall,
                color = c.textSecondary,
                maxLines = 1,
            )
        }
        if (showChevron) {
            Spacer(Modifier.width(4.dp))
            Icon(
                imageVector = Icons.Rounded.ChevronRight,
                contentDescription = null,
                tint = c.textMuted,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

@Composable
fun Arq0nToggleRow(
    icon: ImageVector,
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
) {
    val c = Arq0nTokens.colors
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clickable { onCheckedChange(!checked) }
            .padding(horizontal = Arq0nSpacing.lg, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Arq0nIconTile(
            icon = icon,
            tint = if (checked) c.accent else c.textSecondary,
            containerColor = if (checked) c.accentMuted else c.surfaceElevated,
        )
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, style = MaterialTheme.typography.bodyMedium, color = c.textPrimary)
            if (!subtitle.isNullOrBlank()) {
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = c.textMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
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
        modifier = modifier.height(48.dp),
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
        Text(text = text, style = MaterialTheme.typography.labelMedium, color = if (enabled) c.onAccent else c.textMuted)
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
        modifier = modifier.height(48.dp),
        enabled = enabled,
        shape = RoundedCornerShape(Arq0nRadii.sm),
        border = BorderStroke(1.dp, if (enabled) c.border else c.divider),
        colors = ButtonDefaults.outlinedButtonColors(
            contentColor = c.textPrimary,
            disabledContentColor = c.textMuted,
        ),
    ) {
        Text(text = text, style = MaterialTheme.typography.labelMedium, color = if (enabled) c.textPrimary else c.textMuted)
    }
}

@Composable
fun Arq0nEmptyState(
    icon: ImageVector,
    title: String,
    subtitle: String,
    modifier: Modifier = Modifier,
) {
    val c = Arq0nTokens.colors
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 32.dp, horizontal = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier
                .size(56.dp)
                .clip(CircleShape)
                .background(c.surfaceElevated),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = c.textMuted,
                modifier = Modifier.size(26.dp),
            )
        }
        Spacer(Modifier.height(16.dp))
        Text(title, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
        Spacer(Modifier.height(4.dp))
        Text(subtitle, style = MaterialTheme.typography.bodySmall, color = c.textMuted, textAlign = TextAlign.Center)
    }
}

/**
 * Calm, tactile centerpiece orb featuring the official ARQ0N mark in IDLE state
 * and responsive state rings for all 8 voice/agent states.
 */
@Composable
fun Arq0nAgentStateOrb(
    state: AgentVisualState,
    modifier: Modifier = Modifier,
    size: Dp = 128.dp,
) {
    val c = Arq0nTokens.colors
    val infinite = rememberInfiniteTransition(label = "arq0n_hero_orb")
    val breathe by infinite.animateFloat(
        initialValue = 1f,
        targetValue = 1.14f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = Arq0nMotion.pulseMs, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "breathe",
    )
    val spin by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2000, easing = LinearEasing),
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

    val activePulse = state == AgentVisualState.LISTENING ||
        state == AgentVisualState.EXECUTING ||
        state == AgentVisualState.IDLE
    val showSpinner = state == AgentVisualState.PROCESSING || state == AgentVisualState.THINKING

    Box(
        modifier = modifier.size(size),
        contentAlignment = Alignment.Center,
    ) {
        if (activePulse) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .scale(if (state == AgentVisualState.IDLE) (0.94f + (breathe - 1f) * 0.4f) else breathe)
                    .alpha(if (state == AgentVisualState.IDLE) 0.10f else 0.22f)
                    .clip(CircleShape)
                    .background(if (state == AgentVisualState.IDLE) c.textPrimary else ringColor),
            )
        }

        Surface(
            modifier = Modifier.size(size * 0.80f),
            shape = CircleShape,
            color = if (state == AgentVisualState.IDLE) Color.Black else c.surface,
            border = BorderStroke(if (state == AgentVisualState.IDLE) 1.dp else 2.dp, ringColor),
        ) {
            Box(contentAlignment = Alignment.Center) {
                if (showSpinner) {
                    Canvas(modifier = Modifier.size(size * 0.68f)) {
                        drawArc(
                            color = ringColor,
                            startAngle = spin,
                            sweepAngle = 78f,
                            useCenter = false,
                            style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round),
                        )
                    }
                }
                if (state == AgentVisualState.IDLE) {
                    Image(
                        painter = painterResource(id = R.drawable.ic_arq0n_logo),
                        contentDescription = "Tap to talk",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .fillMaxSize()
                            .clip(CircleShape),
                    )
                } else {
                    val icon = when (state) {
                        AgentVisualState.LISTENING -> Icons.Rounded.GraphicEq
                        AgentVisualState.PROCESSING -> Icons.Rounded.HourglassTop
                        AgentVisualState.THINKING -> Icons.Rounded.Psychology
                        AgentVisualState.EXECUTING -> Icons.Rounded.PlayArrow
                        AgentVisualState.AWAITING_CONFIRM -> Icons.Rounded.WarningAmber
                        AgentVisualState.COMPLETED -> Icons.Rounded.Check
                        AgentVisualState.FAILED -> Icons.Rounded.Close
                        else -> Icons.Rounded.GraphicEq
                    }
                    Icon(
                        imageVector = icon,
                        contentDescription = state.displayLabel,
                        tint = ringColor,
                        modifier = Modifier.size(size * 0.34f),
                    )
                }
            }
        }
    }
}

/**
 * Minimal cold-start ARQ0N splash overlay showcasing the official logo on pure obsidian black.
 */
@Composable
fun Arq0nSplashOverlay(alpha: Float) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .alpha(alpha)
            .background(Color.Black),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Image(
                painter = painterResource(id = R.drawable.ic_arq0n_logo),
                contentDescription = "ARQ0N",
                contentScale = ContentScale.Fit,
                modifier = Modifier.size(168.dp),
            )
            Spacer(Modifier.height(12.dp))
            Text(
                text = "ARQ0N",
                style = MaterialTheme.typography.headlineMedium.copy(
                    letterSpacing = 8.sp,
                    fontWeight = FontWeight.Medium,
                ),
                color = Color(0xFFF5F5F7),
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = "by ar0x",
                style = MaterialTheme.typography.bodySmall.copy(letterSpacing = 2.sp),
                color = Color(0xFF71717A),
            )
        }
    }
}
