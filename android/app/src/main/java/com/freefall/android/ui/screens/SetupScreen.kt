package com.freefall.android.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.freefall.android.data.FreefallSettings
import com.freefall.android.ui.theme.CardBg
import com.freefall.android.ui.theme.CardBorder
import com.freefall.android.ui.theme.SafeGreen
import com.freefall.android.ui.theme.SkyAccent
import com.freefall.android.ui.theme.TextSecondary

@Composable
fun SetupScreen(
    settings: FreefallSettings,
    accessibilityEnabled: Boolean,
    overlayEnabled: Boolean,
    captureRunning: Boolean,
    micGranted: Boolean,
    onOpenAccessibility: () -> Unit,
    onOpenOverlay: () -> Unit,
    onStartCapture: () -> Unit,
    onRequestMic: () -> Unit,
    onAcceptConsent: (Boolean) -> Unit,
    onRefresh: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Permissions & Privacy", style = MaterialTheme.typography.headlineSmall)
        Text(
            "Android requires explicit per-feature permissions. Nothing is captured or sent until you enable it.",
            style = MaterialTheme.typography.bodySmall,
        )

        PermissionCard(
            title = "Accessibility Service",
            description = "Reads UI elements (never password text), performs gestures in Background/Drive mode, and provides double-Volume-Down STOP.",
            granted = accessibilityEnabled,
            actionLabel = "Open Accessibility",
            onAction = onOpenAccessibility,
        )

        PermissionCard(
            title = "Display Over Other Apps",
            description = "Draws the floating Freefall companion pill, Guide highlights/arrows, and action confirmation cards.",
            granted = overlayEnabled,
            actionLabel = "Allow Overlay",
            onAction = onOpenOverlay,
        )

        PermissionCard(
            title = "Screen Capture (MediaProjection)",
            description = "Streams downscaled JPEG frames only while sharing is active. Password manager apps are blacked out automatically.",
            granted = captureRunning,
            actionLabel = if (captureRunning) "Active" else "Start Sharing",
            onAction = onStartCapture,
        )

        PermissionCard(
            title = "Microphone",
            description = "Enables push-to-talk PCM16 24 kHz audio streaming or on-device speech recognition in Demo mode.",
            granted = micGranted,
            actionLabel = "Grant Mic",
            onAction = onRequestMic,
        )

        Card(
            colors = CardDefaults.cardColors(containerColor = CardBg),
            border = BorderStroke(1.dp, SkyAccent.copy(alpha = 0.5f)),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text("What leaves your phone", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(6.dp))
                Text(
                    "• Instant Rules (default): zero data leaves your phone. Accessibility elements, voice recognition, and planning stay on-device.\n" +
                        "• Native Model: runs an imported `.litertlm` model right inside this app on CPU/GPU — zero Termux, zero server, zero internet.\n" +
                        "• PC Brain (optional): JPEG screen frames, non-password UI elements, and voice audio go only to the WebSocket URL configured in Settings.\n" +
                        "• Password fields (`isPassword`) are excluded, blocked without confirmation, and never drawn over.",
                    style = MaterialTheme.typography.bodySmall,
                )
                Spacer(Modifier.height(10.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(
                        checked = settings.consentAccepted,
                        onCheckedChange = onAcceptConsent,
                    )
                    Text("I understand and approve this data flow.", style = MaterialTheme.typography.bodyMedium)
                }
            }
        }

        OutlinedButton(onClick = onRefresh, modifier = Modifier.fillMaxWidth()) {
            Text("Refresh Permission Status")
        }
    }
}

@Composable
private fun PermissionCard(
    title: String,
    description: String,
    granted: Boolean,
    actionLabel: String,
    onAction: () -> Unit,
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = CardBg),
        border = BorderStroke(1.dp, if (granted) SafeGreen.copy(alpha = 0.5f) else CardBorder),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = if (granted) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
                    contentDescription = null,
                    tint = if (granted) SafeGreen else TextSecondary,
                )
                Text(title, style = MaterialTheme.typography.titleMedium)
            }
            Spacer(Modifier.height(6.dp))
            Text(description, style = MaterialTheme.typography.bodySmall)
            Spacer(Modifier.height(10.dp))
            if (granted) {
                OutlinedButton(onClick = onAction) { Text("Manage") }
            } else {
                Button(onClick = onAction) { Text(actionLabel) }
            }
        }
    }
}
