package com.freefall.android.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.freefall.android.data.FreefallSettings
import com.freefall.android.ui.components.Arq0nPanel
import com.freefall.android.ui.components.Arq0nPrimaryButton
import com.freefall.android.ui.components.Arq0nSecondaryButton
import com.freefall.android.ui.components.Arq0nSectionLabel
import com.freefall.android.ui.components.Arq0nStatusPill
import com.freefall.android.ui.theme.Arq0nSpacing
import com.freefall.android.ui.theme.Arq0nTokens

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
    val c = Arq0nTokens.colors
    val readyCount = listOf(accessibilityEnabled, overlayEnabled, captureRunning, micGranted).count { it }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(c.canvas)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = Arq0nSpacing.lg, vertical = Arq0nSpacing.md),
        verticalArrangement = Arrangement.spacedBy(Arq0nSpacing.md),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Permissions & Privacy", style = MaterialTheme.typography.headlineSmall)
                Spacer(Modifier.height(2.dp))
                Text(
                    "Explicit per-feature permissions required by Android.",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            Arq0nStatusPill(
                label = "$readyCount/4 READY",
                dotColor = if (readyCount == 4) c.success else c.accent,
            )
        }

        Arq0nSectionLabel(title = "System Capabilities")

        PermissionCard(
            title = "Accessibility Service",
            description = "Reads UI elements (never password values), performs permitted gestures in Background/Drive modes, and provides double-Volume-Down STOP.",
            granted = accessibilityEnabled,
            actionLabel = "Enable Accessibility",
            onAction = onOpenAccessibility,
        )

        PermissionCard(
            title = "Display Over Other Apps",
            description = "Displays the compact ARQ0N companion pill, visual Guide markers, and fail-closed confirmation prompts.",
            granted = overlayEnabled,
            actionLabel = "Allow Overlay",
            onAction = onOpenOverlay,
        )

        PermissionCard(
            title = "Screen Capture (MediaProjection)",
            description = "Enables local OCR & YOLOv8 vision on Android 8–10 (API 26–29) and optional remote streaming. Android 11+ uses Accessibility screenshots directly.",
            granted = captureRunning,
            actionLabel = if (captureRunning) "Active" else "Grant Capture",
            onAction = onStartCapture,
        )

        PermissionCard(
            title = "Microphone",
            description = "Enables push-to-talk offline speech recognition or remote 24 kHz PCM voice input.",
            granted = micGranted,
            actionLabel = "Grant Microphone",
            onAction = onRequestMic,
        )

        Arq0nSectionLabel(title = "Data Flow Disclosure")

        Arq0nPanel(borderColor = c.accent.copy(alpha = 0.55f)) {
            Text("What stays on your device", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(8.dp))
            Text(
                "• Instant Rules & FunctionGemma 270M: fully offline on-device. No internet, no cloud uploads.\n" +
                    "• Screen Vision: ML Kit OCR (English + Hindi) and YOLOv8 UI detection run locally in memory only — screenshots are never saved to disk.\n" +
                    "• Protected Screens: FLAG_SECURE apps degrade cleanly to Accessibility-only mode with Pause/Resume.\n" +
                    "• Passwords: `isPassword` fields are excluded, blocked without confirmation, and never drawn over.",
                style = MaterialTheme.typography.bodySmall,
            )
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(
                    checked = settings.consentAccepted,
                    onCheckedChange = onAcceptConsent,
                    colors = CheckboxDefaults.colors(
                        checkedColor = c.accent,
                        checkmarkColor = c.onAccent,
                        uncheckedColor = c.border,
                    ),
                )
                Text(
                    "I understand and approve ARQ0N's local-first data flow.",
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }

        Arq0nSecondaryButton(
            text = "Refresh Permission Status",
            onClick = onRefresh,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(8.dp))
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
    val c = Arq0nTokens.colors
    Arq0nPanel(
        borderColor = if (granted) c.success.copy(alpha = 0.55f) else c.border,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                imageVector = if (granted) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
                contentDescription = null,
                tint = if (granted) c.success else c.textMuted,
                modifier = Modifier.size(18.dp),
            )
            Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            Arq0nStatusPill(
                label = if (granted) "GRANTED" else "NEEDED",
                dotColor = if (granted) c.success else c.warning,
            )
        }
        Spacer(Modifier.height(6.dp))
        Text(description, style = MaterialTheme.typography.bodySmall)
        Spacer(Modifier.height(10.dp))
        if (granted) {
            Arq0nSecondaryButton(text = "Manage", onClick = onAction)
        } else {
            Arq0nPrimaryButton(text = actionLabel, onClick = onAction)
        }
    }
}
