package com.freefall.android.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material.icons.rounded.VideocamOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.freefall.android.data.AgentVisualState
import com.freefall.android.data.ConnectionStatus
import com.freefall.android.data.FeedEntry
import com.freefall.android.data.FeedKind
import com.freefall.android.data.FreefallSettings
import com.freefall.android.protocol.SessionMode
import com.freefall.android.ui.components.Arq0nAgentStateOrb
import com.freefall.android.ui.components.Arq0nMark
import com.freefall.android.ui.components.Arq0nStatusPill
import com.freefall.android.ui.theme.Arq0nRadii
import com.freefall.android.ui.theme.Arq0nSpacing
import com.freefall.android.ui.theme.Arq0nTokens
import com.freefall.android.vision.ScreenCaptureState

@OptIn(ExperimentalMaterial3Api::class)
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
    var showModeSheet by remember { mutableStateOf(false) }

    val effectiveState = when {
        emergencyStopped -> AgentVisualState.FAILED
        recordingVoice -> AgentVisualState.LISTENING
        else -> agentState
    }

    val stateColor = when (effectiveState) {
        AgentVisualState.IDLE -> if (connectionStatus == ConnectionStatus.CONNECTED || connectionStatus == ConnectionStatus.DEMO) c.success else c.textMuted
        AgentVisualState.LISTENING, AgentVisualState.THINKING, AgentVisualState.AWAITING_CONFIRM -> c.accent
        AgentVisualState.PROCESSING -> c.textPrimary
        AgentVisualState.EXECUTING, AgentVisualState.COMPLETED -> c.success
        AgentVisualState.FAILED -> c.danger
    }

    val shortHeadline = when (effectiveState) {
        AgentVisualState.IDLE -> "Ready"
        AgentVisualState.LISTENING -> "Listening…"
        AgentVisualState.PROCESSING -> "Reading…"
        AgentVisualState.THINKING -> "Thinking…"
        AgentVisualState.EXECUTING -> "Working…"
        AgentVisualState.AWAITING_CONFIRM -> "Confirm action"
        AgentVisualState.COMPLETED -> "Done"
        AgentVisualState.FAILED -> if (emergencyStopped) "Stopped" else "Try again"
    }

    val shortSubtitle = when {
        emergencyStopped -> "Tap orb or send a command to continue"
        effectiveState == AgentVisualState.IDLE -> "Hold the orb to speak"
        else -> currentTaskLabel
    }

    val modeShortLabel = when (settings.mode) {
        SessionMode.DRY_RUN -> "Preview"
        SessionMode.GUIDE -> "Guide"
        SessionMode.BACKGROUND -> "Assist"
        SessionMode.DRIVE -> "Auto"
    }

    // Filter out noisy low-value system chatter so the chat stays calm and readable
    val visibleFeed = remember(feed) {
        feed.filter {
            it.kind == FeedKind.USER ||
                it.kind == FeedKind.AGENT ||
                it.kind == FeedKind.ERROR ||
                it.kind == FeedKind.SAFETY
        }.take(20)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(c.canvas)
            .padding(horizontal = Arq0nSpacing.lg),
    ) {
        Spacer(Modifier.height(Arq0nSpacing.md))

        // Minimal Top Header
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Arq0nMark(size = 32.dp, cornerRadius = 10.dp)
                Spacer(Modifier.width(10.dp))
                Text(
                    text = "ARQ0N",
                    style = MaterialTheme.typography.titleMedium.copy(letterSpacing = 2.sp),
                    color = c.textPrimary,
                )
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Surface(
                    onClick = { showModeSheet = true },
                    shape = RoundedCornerShape(Arq0nRadii.pill),
                    color = c.surface,
                    border = BorderStroke(1.dp, c.border),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Rounded.Tune, contentDescription = null, tint = c.accent, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(modeShortLabel, style = MaterialTheme.typography.bodySmall, color = c.textPrimary)
                    }
                }
                IconButton(
                    onClick = onOpenSettings,
                    modifier = Modifier.size(36.dp),
                ) {
                    Icon(Icons.Rounded.Settings, contentDescription = "Settings", tint = c.textSecondary, modifier = Modifier.size(20.dp))
                }
            }
        }

        // Alert Banner (only shown when action is needed)
        if (pausedForSecureScreen || captureState == ScreenCaptureState.SECURE_OR_UNAVAILABLE) {
            Spacer(Modifier.height(Arq0nSpacing.md))
            Surface(
                shape = RoundedCornerShape(Arq0nRadii.md),
                color = c.warningMuted,
                border = BorderStroke(1.dp, c.warning.copy(alpha = 0.45f)),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        "Protected screen — paused",
                        style = MaterialTheme.typography.bodyMedium,
                        color = c.warning,
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(8.dp))
                    Button(
                        onClick = onResumeFromSecure,
                        shape = RoundedCornerShape(Arq0nRadii.pill),
                        colors = ButtonDefaults.buttonColors(containerColor = c.warning, contentColor = c.onAccent),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                        modifier = Modifier.height(34.dp),
                    ) {
                        Text("Resume", style = MaterialTheme.typography.bodySmall, color = c.onAccent)
                    }
                }
            }
        } else if (captureState == ScreenCaptureState.CONSENT_REQUIRED && !captureRunning) {
            Spacer(Modifier.height(Arq0nSpacing.md))
            Surface(
                shape = RoundedCornerShape(Arq0nRadii.md),
                color = c.accentMuted,
                border = BorderStroke(1.dp, c.accent.copy(alpha = 0.45f)),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        "Allow screen view",
                        style = MaterialTheme.typography.bodyMedium,
                        color = c.textPrimary,
                        modifier = Modifier.weight(1f),
                    )
                    Button(
                        onClick = onToggleCapture,
                        shape = RoundedCornerShape(Arq0nRadii.pill),
                        colors = ButtonDefaults.buttonColors(containerColor = c.accent, contentColor = c.onAccent),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                        modifier = Modifier.height(34.dp),
                    ) {
                        Text("Allow", style = MaterialTheme.typography.bodySmall, color = c.onAccent)
                    }
                }
            }
        }

        // Calm, Spacious Hero Centerpiece (collapses slightly when messages appear)
        val hasFeed = visibleFeed.isNotEmpty()
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = if (hasFeed) Arq0nSpacing.md else Arq0nSpacing.xxl, bottom = Arq0nSpacing.md),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Arq0nAgentStateOrb(
                state = effectiveState,
                size = if (hasFeed) 88.dp else 136.dp,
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
            Spacer(Modifier.height(if (hasFeed) 10.dp else 16.dp))
            Text(
                text = shortHeadline,
                style = if (hasFeed) MaterialTheme.typography.titleMedium else MaterialTheme.typography.headlineMedium,
                color = if (effectiveState == AgentVisualState.FAILED) c.danger else c.textPrimary,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = shortSubtitle,
                style = MaterialTheme.typography.bodySmall,
                color = c.textMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
            )

            // Quick status dot pills
            Spacer(Modifier.height(Arq0nSpacing.md))
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                QuickActionChip(
                    active = connectionStatus == ConnectionStatus.CONNECTED || connectionStatus == ConnectionStatus.DEMO,
                    icon = Icons.Rounded.Memory,
                    label = "AI",
                    onClick = onConnectToggle,
                )
                QuickActionChip(
                    active = captureRunning,
                    icon = if (captureRunning) Icons.Rounded.Videocam else Icons.Rounded.VideocamOff,
                    label = "Screen",
                    onClick = onToggleCapture,
                )
                QuickActionChip(
                    active = overlayEnabled,
                    icon = Icons.Rounded.Layers,
                    label = "Float",
                    onClick = onToggleOverlay,
                )
                if (effectiveState == AgentVisualState.EXECUTING ||
                    effectiveState == AgentVisualState.THINKING ||
                    effectiveState == AgentVisualState.PROCESSING ||
                    effectiveState == AgentVisualState.LISTENING
                ) {
                    Surface(
                        onClick = onEmergencyStop,
                        shape = RoundedCornerShape(Arq0nRadii.pill),
                        color = c.dangerMuted,
                        border = BorderStroke(1.dp, c.danger.copy(alpha = 0.5f)),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(Icons.Rounded.Stop, contentDescription = "Stop", tint = c.danger, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Stop", style = MaterialTheme.typography.bodySmall, color = c.danger)
                        }
                    }
                }
            }
        }

        // Clean Chat Stream (or friendly starter suggestions when empty)
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
        ) {
            if (visibleFeed.isEmpty()) {
                Column(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .padding(bottom = Arq0nSpacing.md),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        text = "Try saying",
                        style = MaterialTheme.typography.bodySmall,
                        color = c.textMuted,
                    )
                    Spacer(Modifier.height(Arq0nSpacing.sm))
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        contentPadding = PaddingValues(horizontal = 4.dp),
                    ) {
                        val starters = listOf(
                            "Open Settings",
                            "What's on screen?",
                            "Scroll down",
                            "Turn on Wi-Fi",
                        )
                        items(starters) { prompt ->
                            Surface(
                                onClick = { onSendText(prompt) },
                                shape = RoundedCornerShape(Arq0nRadii.pill),
                                color = c.surface,
                                border = BorderStroke(1.dp, c.border),
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Icon(
                                        Icons.Rounded.AutoAwesome,
                                        contentDescription = null,
                                        tint = c.accent,
                                        modifier = Modifier.size(14.dp),
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text(prompt, style = MaterialTheme.typography.bodySmall, color = c.textPrimary)
                                }
                            }
                        }
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    reverseLayout = true,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(vertical = 8.dp),
                ) {
                    items(visibleFeed, key = { it.id }) { entry ->
                        ChatBubble(entry)
                    }
                }
            }
        }

        // Thumb-Zone Rounded Input Dock
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = Arq0nSpacing.md, top = Arq0nSpacing.sm),
            shape = RoundedCornerShape(Arq0nRadii.xl),
            color = c.surface,
            border = BorderStroke(1.dp, c.border),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 8.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedTextField(
                    value = draft,
                    onValueChange = { draft = it },
                    placeholder = { Text("Ask ARQ0N…", color = c.textMuted, style = MaterialTheme.typography.bodyMedium) },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = androidx.compose.ui.graphics.Color.Transparent,
                        unfocusedBorderColor = androidx.compose.ui.graphics.Color.Transparent,
                        focusedContainerColor = androidx.compose.ui.graphics.Color.Transparent,
                        unfocusedContainerColor = androidx.compose.ui.graphics.Color.Transparent,
                        focusedTextColor = c.textPrimary,
                        unfocusedTextColor = c.textPrimary,
                        cursorColor = c.accent,
                    ),
                )
                Spacer(Modifier.width(4.dp))
                val hasText = draft.isNotBlank()
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .background(if (hasText || recordingVoice) c.accent else c.surfaceElevated)
                        .then(
                            if (hasText) {
                                Modifier.clickable {
                                    onSendText(draft)
                                    draft = ""
                                }
                            } else {
                                Modifier.pointerInput(Unit) {
                                    detectTapGestures(
                                        onPress = {
                                            onStartVoice()
                                            tryAwaitRelease()
                                            onStopVoice()
                                        },
                                    )
                                }
                            },
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = if (hasText) Icons.AutoMirrored.Rounded.Send else Icons.Rounded.Mic,
                        contentDescription = if (hasText) "Send" else "Hold to talk",
                        tint = if (hasText || recordingVoice) c.onAccent else c.textPrimary,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        }
    }

    if (showModeSheet) {
        ModalBottomSheet(
            onDismissRequest = { showModeSheet = false },
            containerColor = c.surface,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = Arq0nSpacing.lg)
                    .padding(bottom = Arq0nSpacing.xxl),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text("Control mode", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(4.dp))
                val options = listOf(
                    Triple(SessionMode.DRY_RUN, "Preview", "Plans steps without tapping"),
                    Triple(SessionMode.GUIDE, "Guide", "Highlights where to tap"),
                    Triple(SessionMode.BACKGROUND, "Assist", "Acts inside one chosen app"),
                    Triple(SessionMode.DRIVE, "Auto", "Full control with confirms"),
                )
                options.forEach { (mode, title, desc) ->
                    val selected = settings.mode == mode
                    Surface(
                        onClick = {
                            onSelectMode(mode)
                            showModeSheet = false
                        },
                        shape = RoundedCornerShape(Arq0nRadii.md),
                        color = if (selected) c.accentMuted else c.surfaceElevated,
                        border = BorderStroke(1.dp, if (selected) c.accent else c.border),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 56.dp)
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(title, style = MaterialTheme.typography.bodyMedium, color = if (selected) c.accent else c.textPrimary)
                                Text(desc, style = MaterialTheme.typography.bodySmall, color = c.textMuted)
                            }
                            if (selected) {
                                Icon(Icons.Rounded.Check, contentDescription = null, tint = c.accent, modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }
                if (settings.privateMode && !settings.targetLabel.isNullOrBlank()) {
                    Spacer(Modifier.height(4.dp))
                    Arq0nStatusPill(label = "Bound: ${settings.targetLabel}", dotColor = c.accent)
                }
            }
        }
    }
}

@Composable
private fun QuickActionChip(
    active: Boolean,
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
) {
    val c = Arq0nTokens.colors
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(Arq0nRadii.pill),
        color = if (active) c.accentMuted else c.surface,
        border = BorderStroke(1.dp, if (active) c.accent.copy(alpha = 0.55f) else c.border),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (active) c.accent else c.textSecondary,
                modifier = Modifier.size(15.dp),
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.bodySmall,
                color = if (active) c.accent else c.textSecondary,
            )
        }
    }
}

@Composable
private fun ChatBubble(entry: FeedEntry) {
    val c = Arq0nTokens.colors
    val isUser = entry.kind == FeedKind.USER
    val isError = entry.kind == FeedKind.ERROR || entry.kind == FeedKind.SAFETY

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = if (isUser) Arrangement.End else Arrangement.Start,
    ) {
        Surface(
            shape = RoundedCornerShape(
                topStart = Arq0nRadii.md,
                topEnd = Arq0nRadii.md,
                bottomStart = if (isUser) Arq0nRadii.md else 4.dp,
                bottomEnd = if (isUser) 4.dp else Arq0nRadii.md,
            ),
            color = when {
                isUser -> c.accent
                isError -> c.dangerMuted
                else -> c.surface
            },
            border = if (isUser) null else BorderStroke(1.dp, if (isError) c.danger.copy(alpha = 0.45f) else c.border),
            modifier = Modifier.fillMaxWidth(0.84f),
        ) {
            Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                Text(
                    text = entry.title,
                    style = MaterialTheme.typography.bodyMedium,
                    color = when {
                        isUser -> c.onAccent
                        isError -> c.danger
                        else -> c.textPrimary
                    },
                )
                if (entry.detail.isNotBlank() && !isUser) {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = entry.detail,
                        style = MaterialTheme.typography.bodySmall,
                        color = c.textMuted,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}
