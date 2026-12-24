package com.freefall.android.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccessibilityNew
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Screenshot
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.unit.dp
import com.freefall.android.data.FreefallSettings
import com.freefall.android.ui.components.Arq0nIconTile
import com.freefall.android.ui.components.Arq0nPanel
import com.freefall.android.ui.theme.Arq0nRadii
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
    var showPrivacyDetails by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(c.canvas)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = Arq0nSpacing.lg, vertical = Arq0nSpacing.lg),
        verticalArrangement = Arrangement.spacedBy(Arq0nSpacing.md),
    ) {
        // Header + Progress
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Setup", style = MaterialTheme.typography.headlineMedium)
                Spacer(Modifier.height(4.dp))
                Text(
                    if (readyCount == 4) "All set — ready to go" else "$readyCount of 4 enabled",
                    style = MaterialTheme.typography.bodySmall,
                    color = if (readyCount == 4) c.success else c.textMuted,
                )
            }
            IconButton(onClick = onRefresh) {
                Icon(Icons.Rounded.Refresh, contentDescription = "Refresh", tint = c.textSecondary)
            }
        }

        LinearProgressIndicator(
            progress = { readyCount / 4f },
            color = if (readyCount == 4) c.success else c.accent,
            trackColor = c.surfaceElevated,
            modifier = Modifier
                .fillMaxWidth()
                .height(6.dp)
                .clip(RoundedCornerShape(Arq0nRadii.pill)),
        )

        Spacer(Modifier.height(Arq0nSpacing.xs))

        // 4 Clean One-Line Permission Rows
        SetupStepRow(
            icon = Icons.Rounded.AccessibilityNew,
            title = "Accessibility",
            subtitle = "Tap and scroll apps",
            granted = accessibilityEnabled,
            onClick = onOpenAccessibility,
        )
        SetupStepRow(
            icon = Icons.Rounded.Layers,
            title = "Floating pill",
            subtitle = "Show quick overlay",
            granted = overlayEnabled,
            onClick = onOpenOverlay,
        )
        SetupStepRow(
            icon = Icons.Rounded.Screenshot,
            title = "Screen view",
            subtitle = "Read text on screen",
            granted = captureRunning,
            onClick = onStartCapture,
        )
        SetupStepRow(
            icon = Icons.Rounded.Mic,
            title = "Microphone",
            subtitle = "Use voice commands",
            granted = micGranted,
            onClick = onRequestMic,
        )

        Spacer(Modifier.height(Arq0nSpacing.sm))

        // Compact Privacy Consent + Expandable Details
        Arq0nPanel(contentPadding = PaddingValues(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Checkbox(
                    checked = settings.consentAccepted,
                    onCheckedChange = onAcceptConsent,
                    colors = CheckboxDefaults.colors(
                        checkedColor = c.accent,
                        checkmarkColor = c.onAccent,
                        uncheckedColor = c.border,
                    ),
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text("Local-first privacy", style = MaterialTheme.typography.bodyMedium)
                    Text("Data stays on this phone", style = MaterialTheme.typography.bodySmall, color = c.textMuted)
                }
                IconButton(onClick = { showPrivacyDetails = !showPrivacyDetails }) {
                    Icon(
                        imageVector = if (showPrivacyDetails) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                        contentDescription = "Details",
                        tint = c.textMuted,
                    )
                }
            }
            AnimatedVisibility(visible = showPrivacyDetails) {
                Column(modifier = Modifier.padding(start = 12.dp, end = 8.dp, top = 8.dp, bottom = 4.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.Shield, contentDescription = null, tint = c.accent, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("How ARQ0N protects you", style = MaterialTheme.typography.bodySmall, color = c.textPrimary)
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "• AI & OCR run offline on your phone.\n" +
                            "• Screenshots are never saved to disk.\n" +
                            "• Protected (FLAG_SECURE) screens pause automatically.\n" +
                            "• Password fields are always skipped.",
                        style = MaterialTheme.typography.bodySmall,
                        color = c.textMuted,
                    )
                }
            }
        }
    }
}

@Composable
private fun SetupStepRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    granted: Boolean,
    onClick: () -> Unit,
) {
    val c = Arq0nTokens.colors
    Arq0nPanel(
        borderColor = if (granted) c.success.copy(alpha = 0.4f) else c.border,
        contentPadding = PaddingValues(14.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onClick),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Arq0nIconTile(
                icon = icon,
                tint = if (granted) c.success else c.textPrimary,
                containerColor = if (granted) c.successMuted else c.surfaceElevated,
                size = 44.dp,
            )
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = c.textMuted)
            }
            if (granted) {
                Surface(
                    shape = CircleShape,
                    color = c.successMuted,
                    modifier = Modifier.size(32.dp),
                ) {
                    Icon(
                        Icons.Rounded.Check,
                        contentDescription = "Enabled",
                        tint = c.success,
                        modifier = Modifier.padding(6.dp),
                    )
                }
            } else {
                Surface(
                    onClick = onClick,
                    shape = RoundedCornerShape(Arq0nRadii.pill),
                    color = c.accent,
                ) {
                    Text(
                        "Enable",
                        style = MaterialTheme.typography.bodySmall,
                        color = c.onAccent,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                    )
                }
            }
        }
    }
}
