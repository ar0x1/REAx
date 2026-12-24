package com.freefall.android.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material.icons.rounded.VideocamOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.freefall.android.data.AgentVisualState
import com.freefall.android.data.ConnectionStatus
import com.freefall.android.data.FeedEntry
import com.freefall.android.data.FeedKind
import com.freefall.android.data.FreefallSettings
import com.freefall.android.protocol.SessionMode
import com.freefall.android.ui.components.Arq0nAgentStateOrb
import com.freefall.android.ui.components.Arq0nEmptyState
import com.freefall.android.ui.components.Arq0nMark
import com.freefall.android.ui.components.Arq0nPanel
import com.freefall.android.ui.components.Arq0nSectionLabel
import com.freefall.android.ui.components.Arq0nStatusPill
import com.freefall.android.ui.theme.Arq0nRadii
import com.freefall.android.ui.theme.Arq0nSpacing
import com.freefall.android.ui.theme.Arq0nTokens
import com.freefall.android.vision.ScreenCaptureState

@Composable
fun TalkScreen(
    settings: FreefallSettings,
    connectionStatus: ConnectionStatus,
    statusLabel: String,
    brainInfo: String?,
    agentState: AgentVisualState,
    currentTaskLabel: String,
    visionStatusLabel: String,
    recordingVoice: Boolean,
    captureRunning: Boolean,
    overlayEnabled: Boolean,
    emergencyStopped: Boolean,
    captureState: ScreenCaptureState,
    pausedForSecureScreen: Boolean,
    feed: List<FeedEntry>,
    onSelectMode: (SessionMode) -> Unit,
    onSendText: (String) -> Unit,
    onStartVoice: () -> Unit,
    onStopVoice: () -> Unit,
    onConnectToggle: () -> Unit,
    onToggleCapture: () -> Unit,
    onToggleOverlay: () -> Unit,
    onResumeFromSecure: () -> Unit,
    onOpenSettings: () -> Unit,
    onEmergencyStop: () -> Unit,
) {
    val c = Arq0nTokens.colors
    var draft by remember { mutableStateOf("") }

    val effectiveState = when {
        emergencyStopped -> AgentVisualState.FAILED
        recordingVoice -> AgentVisualState.LISTENING
        else -> agentState
    }

    val stateDotColor = when (effectiveState) {
        AgentVisualState.IDLE -> if (connectionStatus == ConnectionStatus.CONNECTED || connectionStatus == ConnectionStatus.DEMO) c.success else c.textMuted
        AgentVisualState.LISTENING, AgentVisualState.THINKING, AgentVisualState.AWAITING_CONFIRM -> c.accent
        AgentVisualState.PROCESSING -> c.textPrimary
        AgentVisualState.EXECUTING, AgentVisualState.COMPLETED -> c.success
        AgentVisualState.FAILED -> c.danger
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(c.canvas)
            .padding(horizontal = Arq0nSpacing.lg, vertical = Arq0nSpacing.md),
    ) {
        // Branded ARQ0N Command Header
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Arq0nMark(size = 28.dp)
                Spacer(Modifier.width(10.dp))
                Column {
                    Text(
                        text = "ARQ0N",
                        style = MaterialTheme.typography.titleMedium.copy(
                            letterSpacing = 2.6.sp,
                            fontWeight = FontWeight.SemiBold,
                        ),
                        color = c.textPrimary,
                    )
                    Text(
                        text = brainInfo ?: statusLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = c.textSecondary,
                        maxLines = 1,
                    )
                }
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                IconButton(
                    onClick = onOpenSettings,
                    modifier = Modifier.size(36.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Settings,
                        contentDescription = "Settings",
                        tint = c.textSecondary,
                        modifier = Modifier.size(19.dp),
                    )
                }
                Button(
                    onClick = onEmergencyStop,
                    shape = RoundedCornerShape(Arq0nRadii.sm),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = c.dangerMuted,
                        contentColor = c.danger,
                    ),
                    border = BorderStroke(1.dp, c.danger.copy(alpha = 0.65f)),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp),
                    modifier = Modifier.height(34.dp),
                ) {
                    Icon(Icons.Rounded.Stop, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("STOP", style = MaterialTheme.typography.labelMedium, color = c.danger)
                }
            }
        }

        Spacer(Modifier.height(Arq0nSpacing.md))

        // Control Centre Live Telemetry Card
        Arq0nPanel(
            borderColor = if (effectiveState == AgentVisualState.FAILED) c.danger.copy(alpha = 0.6f) else c.border,
            contentPadding = PaddingValues(Arq0nSpacing.md),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                    Arq0nStatusPill(label = effectiveState.displayLabel, dotColor = stateDotColor)
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = currentTaskLabel,
                        style = MaterialTheme.typography.bodyMedium,
                        color = c.textPrimary,
                        maxLines = 2,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "VISION: $visionStatusLabel • MODE: ${settings.mode.label.uppercase()}",
                        style = MaterialTheme.typography.labelSmall,
                        color = c.textMuted,
                    )
                }
                Arq0nAgentStateOrb(
                    state = effectiveState,
                    size = 56.dp,
                    modifier = Modifier.pointerInput(Unit) {
                        detectTapGestures(
                            onPress = {
                                onStartVoice()
                                tryAwaitRelease()
                                onStopVoice()
                            },
                        )
                    },
                )
            }
            Spacer(Modifier.height(10.dp))
            HorizontalDivider(thickness = 1.dp, color = c.divider)
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ControlPill(
                    modifier = Modifier.weight(1f),
                    active = connectionStatus == ConnectionStatus.CONNECTED || connectionStatus == ConnectionStatus.DEMO,
                    icon = Icons.Rounded.Memory,
                    label = if (settings.offlineDemo) "Engine" else if (connectionStatus == ConnectionStatus.CONNECTED) "Linked" else "Connect",
                    onClick = onConnectToggle,
                )
                ControlPill(
                    modifier = Modifier.weight(1f),
                    active = captureRunning,
                    icon = if (captureRunning) Icons.Rounded.Videocam else Icons.Rounded.VideocamOff,
                    label = if (captureRunning) "Capture On" else "Capture",
                    onClick = onToggleCapture,
                )
                ControlPill(
                    modifier = Modifier.weight(1f),
                    active = overlayEnabled,
                    icon = Icons.Rounded.Layers,
                    label = "Overlay",
                    onClick = onToggleOverlay,
                )
            }
        }

        Spacer(Modifier.height(Arq0nSpacing.sm))

        // Execution Mode Strip
        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            items(SessionMode.entries) { mode ->
                val selected = settings.mode == mode
                Surface(
                    onClick = { onSelectMode(mode) },
                    shape = RoundedCornerShape(Arq0nRadii.sm),
                    color = if (selected) c.accentMuted else c.surface,
                    border = BorderStroke(1.dp, if (selected) c.accent else c.border),
                ) {
                    Text(
                        text = mode.label.uppercase(),
                        style = MaterialTheme.typography.labelSmall,
                        color = if (selected) c.accent else c.textSecondary,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    )
                }
            }
        }

        // Protected / Unavailable Screen Banner
        if (pausedForSecureScreen || captureState == ScreenCaptureState.SECURE_OR_UNAVAILABLE) {
            Spacer(Modifier.height(Arq0nSpacing.sm))
            Arq0nPanel(
                borderColor = c.warning,
                backgroundColor = c.warningMuted,
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                        Text(
                            "PROTECTED / UNAVAILABLE SCREEN",
                            style = MaterialTheme.typography.labelSmall,
                            color = c.warning,
                        )
                        Text(
                            "Visual capture paused — Accessibility-only active. Finish your manual step, then resume.",
                            style = MaterialTheme.typography.bodySmall,
                            color = c.textPrimary,
                        )
                    }
                    Button(
                        onClick = onResumeFromSecure,
                        shape = RoundedCornerShape(Arq0nRadii.sm),
                        colors = ButtonDefaults.buttonColors(containerColor = c.warning, contentColor = c.onAccent),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    ) {
                        Text("Resume", style = MaterialTheme.typography.labelMedium, color = c.onAccent)
                    }
                }
            }
        } else if (captureState == ScreenCaptureState.CONSENT_REQUIRED && !captureRunning) {
            Spacer(Modifier.height(Arq0nSpacing.sm))
            Arq0nPanel(
                borderColor = c.accent,
                backgroundColor = c.accentMuted,
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        "Android 8–10 requires one-time Capture consent for local OCR & UI detection.",
                        style = MaterialTheme.typography.bodySmall,
                        color = c.textPrimary,
                        modifier = Modifier.weight(1f).padding(end = 8.dp),
                    )
                    Button(
                        onClick = onToggleCapture,
                        shape = RoundedCornerShape(Arq0nRadii.sm),
                        colors = ButtonDefaults.buttonColors(containerColor = c.accent, contentColor = c.onAccent),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    ) {
                        Text("Grant", style = MaterialTheme.typography.labelMedium, color = c.onAccent)
                    }
                }
            }
        }

        if (settings.privateMode && !settings.targetPackage.isNullOrBlank()) {
            Spacer(Modifier.height(6.dp))
            Text(
                text = "BOUND APP: ${settings.targetLabel ?: settings.targetPackage}",
                style = MaterialTheme.typography.labelSmall,
                color = c.accent,
            )
        }

        Spacer(Modifier.height(Arq0nSpacing.md))
        Arq0nSectionLabel(title = "Activity Log", trailing = "${feed.size} EVENTS")
        Spacer(Modifier.height(Arq0nSpacing.sm))

        // Activity & Execution Feed
        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            reverseLayout = true,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(feed, key = { it.id }) { entry ->
                FeedRow(entry)
            }
            if (feed.isEmpty()) {
                item {
                    Arq0nEmptyState(
                        title = "Awaiting directive",
                        subtitle = "Hold the control orb to speak or enter a command below. Examples: \"open settings\", \"tap Wi-Fi\", \"scroll down\", \"what's on screen\".",
                    )
                }
            }
        }

        Spacer(Modifier.height(Arq0nSpacing.md))

        // Precision Command Input Dock
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedTextField(
                value = draft,
                onValueChange = { draft = it },
                placeholder = { Text("Enter command for ARQ0N…", color = c.textMuted) },
                singleLine = true,
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(Arq0nRadii.sm),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = c.accent,
                    unfocusedBorderColor = c.border,
                    focusedContainerColor = c.surface,
                    unfocusedContainerColor = c.surface,
                    focusedTextColor = c.textPrimary,
                    unfocusedTextColor = c.textPrimary,
                    cursorColor = c.accent,
                ),
            )
            IconButton(
                onClick = {
                    if (draft.isNotBlank()) {
                        onSendText(draft)
                        draft = ""
                    }
                },
                modifier = Modifier
                    .size(50.dp)
                    .clip(RoundedCornerShape(Arq0nRadii.sm))
                    .background(if (draft.isNotBlank()) c.accent else c.surfaceElevated),
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.Send,
                    contentDescription = "Send command",
                    tint = if (draft.isNotBlank()) c.onAccent else c.textMuted,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }
}

@Composable
private fun ControlPill(
    modifier: Modifier = Modifier,
    active: Boolean,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    onClick: () -> Unit,
) {
    val c = Arq0nTokens.colors
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(Arq0nRadii.sm),
        color = if (active) c.accentMuted else c.surfaceElevated,
        border = BorderStroke(1.dp, if (active) c.accent.copy(alpha = 0.7f) else c.border),
        modifier = modifier.height(34.dp),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            Icon(
                icon,
                contentDescription = null,
                tint = if (active) c.accent else c.textSecondary,
                modifier = Modifier.size(14.dp),
            )
            Spacer(Modifier.width(5.dp))
            Text(
                text = label.uppercase(),
                style = MaterialTheme.typography.labelSmall,
                color = if (active) c.accent else c.textSecondary,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun FeedRow(entry: FeedEntry) {
    val c = Arq0nTokens.colors
    val stripeColor = when (entry.kind) {
        FeedKind.USER -> c.accent
        FeedKind.AGENT -> c.success
        FeedKind.COMMAND -> c.textPrimary
        FeedKind.OVERLAY -> c.accent
        FeedKind.SAFETY -> c.warning
        FeedKind.ERROR -> c.danger
        FeedKind.SYSTEM -> c.textMuted
    }
    Arq0nPanel(
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
    ) {
        Row(verticalAlignment = Alignment.Top) {
            Box(
                modifier = Modifier
                    .width(2.5.dp)
                    .height(32.dp)
                    .background(stripeColor, RoundedCornerShape(1.dp)),
            )
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(entry.kind.name, style = MaterialTheme.typography.labelSmall, color = stripeColor)
                    Text(entry.timestamp, style = MaterialTheme.typography.labelSmall, color = c.textMuted)
                }
                Spacer(Modifier.height(3.dp))
                Text(entry.title, style = MaterialTheme.typography.bodyMedium, color = c.textPrimary)
                if (entry.detail.isNotBlank()) {
                    Text(entry.detail, style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
                }
            }
        }
    }
}
