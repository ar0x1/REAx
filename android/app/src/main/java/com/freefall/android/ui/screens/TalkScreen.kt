package com.freefall.android.ui.screens

import androidx.compose.animation.animateColorAsState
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Send
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material.icons.rounded.VideocamOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.freefall.android.data.ConnectionStatus
import com.freefall.android.data.FeedEntry
import com.freefall.android.data.FeedKind
import com.freefall.android.data.FreefallSettings
import com.freefall.android.protocol.SessionMode
import com.freefall.android.vision.ScreenCaptureState
import com.freefall.android.ui.theme.CardBg
import com.freefall.android.ui.theme.CardBorder
import com.freefall.android.ui.theme.DangerRed
import com.freefall.android.ui.theme.SafeGreen
import com.freefall.android.ui.theme.SkyAccent
import com.freefall.android.ui.theme.TextSecondary
import com.freefall.android.ui.theme.WarnAmber

@Composable
fun TalkScreen(
    settings: FreefallSettings,
    connectionStatus: ConnectionStatus,
    statusLabel: String,
    brainInfo: String?,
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
    onEmergencyStop: () -> Unit,
) {
    var draft by remember { mutableStateOf("") }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        // Header + connection status
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Freefall", style = MaterialTheme.typography.headlineSmall)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val dotColor = when (connectionStatus) {
                        ConnectionStatus.CONNECTED -> SafeGreen
                        ConnectionStatus.DEMO -> SkyAccent
                        ConnectionStatus.CONNECTING -> WarnAmber
                        ConnectionStatus.ERROR -> DangerRed
                        ConnectionStatus.DISCONNECTED -> TextSecondary
                    }
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(dotColor),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = brainInfo ?: statusLabel,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
            Button(
                onClick = onEmergencyStop,
                colors = ButtonDefaults.buttonColors(containerColor = DangerRed),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                shape = RoundedCornerShape(12.dp),
            ) {
                Icon(Icons.Rounded.Stop, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("STOP", fontWeight = FontWeight.Bold)
            }
        }

        Spacer(Modifier.height(12.dp))

        // Mode selector
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(SessionMode.entries) { mode ->
                FilterChip(
                    selected = settings.mode == mode,
                    onClick = { onSelectMode(mode) },
                    label = { Text(mode.label) },
                )
            }
        }

        Spacer(Modifier.height(8.dp))

        // Quick action pills
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            QuickChip(
                modifier = Modifier.weight(1f),
                active = connectionStatus == ConnectionStatus.CONNECTED || connectionStatus == ConnectionStatus.DEMO,
                icon = Icons.Rounded.AutoAwesome,
                label = if (settings.offlineDemo) "Offline" else if (connectionStatus == ConnectionStatus.CONNECTED) "Connected" else "Connect",
                onClick = onConnectToggle,
            )
            QuickChip(
                modifier = Modifier.weight(1f),
                active = captureRunning,
                icon = if (captureRunning) Icons.Rounded.Videocam else Icons.Rounded.VideocamOff,
                label = if (captureRunning) "Sharing" else "Share Screen",
                onClick = onToggleCapture,
            )
            QuickChip(
                modifier = Modifier.weight(1f),
                active = overlayEnabled,
                icon = Icons.Rounded.Layers,
                label = "Overlay",
                onClick = onToggleOverlay,
            )
        }

        if (pausedForSecureScreen || captureState == ScreenCaptureState.SECURE_OR_UNAVAILABLE) {
            Spacer(Modifier.height(8.dp))
            Card(
                colors = CardDefaults.cardColors(containerColor = WarnAmber.copy(alpha = 0.14f)),
                border = BorderStroke(1.dp, WarnAmber),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                        Text(
                            "Protected or unavailable screen",
                            style = MaterialTheme.typography.labelMedium,
                            color = WarnAmber,
                        )
                        Text(
                            "Visual capture disabled — Accessibility-only active. Finish manual action, then resume.",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    Button(
                        onClick = onResumeFromSecure,
                        colors = ButtonDefaults.buttonColors(containerColor = WarnAmber),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    ) {
                        Text("Resume", color = Color(0xFF1A1200), fontWeight = FontWeight.Bold)
                    }
                }
            }
        } else if (captureState == ScreenCaptureState.CONSENT_REQUIRED && !captureRunning) {
            Spacer(Modifier.height(8.dp))
            Card(
                colors = CardDefaults.cardColors(containerColor = SkyAccent.copy(alpha = 0.12f)),
                border = BorderStroke(1.dp, SkyAccent),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        "Android 8–10 needs one-time Share Screen consent for OCR & UI detection.",
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.weight(1f).padding(end = 8.dp),
                    )
                    Button(
                        onClick = onToggleCapture,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    ) {
                        Text("Grant")
                    }
                }
            }
        }

        if (settings.privateMode && !settings.targetPackage.isNullOrBlank()) {
            Spacer(Modifier.height(8.dp))
            Text(
                text = "Private target: ${settings.targetLabel ?: settings.targetPackage}",
                style = MaterialTheme.typography.bodySmall,
                color = SkyAccent,
            )
        }

        Spacer(Modifier.height(12.dp))

        // Live event / evidence feed
        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            reverseLayout = true,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(feed, key = { it.id }) { entry ->
                FeedCard(entry)
            }
            if (feed.isEmpty()) {
                item {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = CardBg),
                        border = BorderStroke(1.dp, CardBorder),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Text("Talk, it clicks.", style = MaterialTheme.typography.titleMedium)
                            Spacer(Modifier.height(6.dp))
                            Text(
                                "Mode: ${settings.mode.label} — ${settings.mode.description}\n" +
                                    "Try: 'open settings', 'tap Wi-Fi', 'search cats', 'scroll down', 'where is next', or 'what's on screen'.\n" +
                                    "Hardware emergency stop: double-press Volume Down.",
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(12.dp))

        // Push-to-talk orb
        Box(
            modifier = Modifier.fillMaxWidth(),
            contentAlignment = Alignment.Center,
        ) {
            val orbColor by animateColorAsState(
                targetValue = when {
                    emergencyStopped -> DangerRed
                    recordingVoice -> SafeGreen
                    else -> SkyAccent
                },
                label = "orb",
            )
            Surface(
                shape = CircleShape,
                color = orbColor.copy(alpha = 0.2f),
                border = BorderStroke(2.dp, orbColor),
                modifier = Modifier
                    .size(72.dp)
                    .pointerInput(Unit) {
                        detectTapGestures(
                            onPress = {
                                onStartVoice()
                                tryAwaitRelease()
                                onStopVoice()
                            },
                        )
                    },
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Rounded.Mic,
                        contentDescription = "Hold to talk",
                        tint = orbColor,
                        modifier = Modifier.size(32.dp),
                    )
                }
            }
        }
        Spacer(Modifier.height(4.dp))
        Text(
            text = if (recordingVoice) "Release to send" else "Hold to talk",
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.align(Alignment.CenterHorizontally),
        )

        Spacer(Modifier.height(10.dp))

        // Text command bar
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OutlinedTextField(
                value = draft,
                onValueChange = { draft = it },
                placeholder = { Text("Ask Freefall or type a command…") },
                singleLine = true,
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(14.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = SkyAccent,
                    unfocusedBorderColor = CardBorder,
                ),
            )
            Spacer(Modifier.width(8.dp))
            IconButton(
                onClick = {
                    if (draft.isNotBlank()) {
                        onSendText(draft)
                        draft = ""
                    }
                },
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .background(SkyAccent),
            ) {
                Icon(Icons.Rounded.Send, contentDescription = "Send", tint = Color(0xFF05131E))
            }
        }
    }
}

@Composable
private fun QuickChip(
    modifier: Modifier = Modifier,
    active: Boolean,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(12.dp),
        color = if (active) SkyAccent.copy(alpha = 0.16f) else CardBg,
        border = BorderStroke(1.dp, if (active) SkyAccent else CardBorder),
        modifier = modifier,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            Icon(icon, contentDescription = null, tint = if (active) SkyAccent else TextSecondary, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(5.dp))
            Text(label, style = MaterialTheme.typography.labelMedium, maxLines = 1)
        }
    }
}

@Composable
private fun FeedCard(entry: FeedEntry) {
    val accent = when (entry.kind) {
        FeedKind.USER -> SkyAccent
        FeedKind.AGENT -> SafeGreen
        FeedKind.COMMAND -> Color(0xFF818CF8)
        FeedKind.OVERLAY -> Color(0xFF06B6D4)
        FeedKind.SAFETY -> WarnAmber
        FeedKind.ERROR -> DangerRed
        FeedKind.SYSTEM -> TextSecondary
    }
    Card(
        colors = CardDefaults.cardColors(containerColor = CardBg),
        border = BorderStroke(1.dp, CardBorder),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(modifier = Modifier.padding(12.dp)) {
            Box(
                modifier = Modifier
                    .width(3.dp)
                    .height(34.dp)
                    .background(accent, RoundedCornerShape(2.dp)),
            )
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(entry.kind.name, style = MaterialTheme.typography.labelMedium, color = accent)
                    Text(entry.timestamp, style = MaterialTheme.typography.bodySmall)
                }
                Spacer(Modifier.height(2.dp))
                Text(entry.title, style = MaterialTheme.typography.bodyMedium)
                if (entry.detail.isNotBlank()) {
                    Text(entry.detail, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}
