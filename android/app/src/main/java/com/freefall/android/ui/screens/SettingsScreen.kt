package com.freefall.android.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.OpenInBrowser
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.freefall.android.data.BrainEngineMode
import com.freefall.android.data.FreefallSettings
import com.freefall.android.data.InstalledAppItem
import com.freefall.android.service.InstalledModel
import com.freefall.android.service.NativeModelStatus
import com.freefall.android.service.RecommendedModel
import com.freefall.android.vision.VisionDetectorStatus
import com.freefall.android.ui.theme.CardBg
import com.freefall.android.ui.theme.CardBorder
import com.freefall.android.ui.theme.SafeGreen
import com.freefall.android.ui.theme.SkyAccent
import com.freefall.android.ui.theme.TextSecondary

@Composable
fun SettingsScreen(
    settings: FreefallSettings,
    installedApps: List<InstalledAppItem>,
    installedModels: List<InstalledModel>,
    recommendedModels: List<RecommendedModel>,
    modelStatus: NativeModelStatus,
    modelStatusMessage: String,
    visionDetectorStatus: VisionDetectorStatus,
    visionDetectorDetail: String,
    visionDetectorSource: String,
    onUpdateSettings: ((FreefallSettings) -> FreefallSettings) -> Unit,
    onImportModel: () -> Unit,
    onImportVisionDetector: () -> Unit,
    onResetVisionDetector: () -> Unit,
    onLoadModel: (InstalledModel) -> Unit,
    onDeleteModel: (InstalledModel) -> Unit,
    onOpenUrl: (String) -> Unit,
) {
    var showAppPicker by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Settings", style = MaterialTheme.typography.headlineSmall)

        Card(
            colors = CardDefaults.cardColors(containerColor = CardBg),
            border = BorderStroke(1.dp, CardBorder),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Brain Engine", style = MaterialTheme.typography.titleMedium)
                LazyRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(BrainEngineMode.entries) { engine ->
                        FilterChip(
                            selected = settings.engineMode == engine,
                            onClick = { onUpdateSettings { it.copy(engineMode = engine) } },
                            label = { Text(engine.label) },
                        )
                    }
                }
                Text(settings.engineMode.description, style = MaterialTheme.typography.bodySmall)

                when (settings.engineMode) {
                    BrainEngineMode.ON_DEVICE -> {
                        Text(
                            "Zero network sockets opened. Uses Android Accessibility elements, on-device speech recognition, and offline TextToSpeech.",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }

                    BrainEngineMode.NATIVE_LLM -> {
                        Text(
                            text = modelStatusMessage,
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (modelStatus == NativeModelStatus.READY) SafeGreen else SkyAccent,
                        )

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(
                                selected = !settings.useGpuBackend,
                                onClick = {
                                    onUpdateSettings { it.copy(useGpuBackend = false) }
                                    installedModels.firstOrNull { it.path == settings.selectedModelPath }?.let(onLoadModel)
                                },
                                label = { Text("CPU") },
                            )
                            FilterChip(
                                selected = settings.useGpuBackend,
                                onClick = {
                                    onUpdateSettings { it.copy(useGpuBackend = true) }
                                    installedModels.firstOrNull { it.path == settings.selectedModelPath }?.let(onLoadModel)
                                },
                                label = { Text("GPU") },
                            )
                        }

                        Button(onClick = onImportModel, modifier = Modifier.fillMaxWidth()) {
                            Icon(Icons.Rounded.UploadFile, contentDescription = null)
                            Text("  Import .litertlm Model")
                        }

                        if (installedModels.isNotEmpty()) {
                            Text("Installed Models", style = MaterialTheme.typography.labelMedium)
                            installedModels.forEach { model ->
                                val isSelected = settings.selectedModelPath == model.path
                                Card(
                                    colors = CardDefaults.cardColors(containerColor = CardBg),
                                    border = BorderStroke(1.dp, if (isSelected) SkyAccent else CardBorder),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { onLoadModel(model) },
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 12.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(model.fileName, style = MaterialTheme.typography.bodyMedium)
                                            Text(
                                                "${model.sizeLabel}${if (isSelected) " • Selected" else ""}",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = if (isSelected) SkyAccent else TextSecondary,
                                            )
                                        }
                                        IconButton(onClick = { onDeleteModel(model) }) {
                                            Icon(Icons.Rounded.Delete, contentDescription = "Delete model")
                                        }
                                    }
                                }
                            }
                        } else {
                            Text(
                                "No models imported yet. Download a small `.litertlm` file below, then tap Import.",
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }

                        Spacer(Modifier.height(4.dp))
                        Text("Selected Native Model", style = MaterialTheme.typography.labelMedium, color = SkyAccent)
                        recommendedModels.forEachIndexed { idx, rec ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        "${if (idx == 0) "★ " else ""}${rec.name} (${rec.sizeHint})",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = if (idx == 0) SkyAccent else MaterialTheme.colorScheme.onSurface,
                                    )
                                    Text("${rec.ramHint} • ${rec.description}", style = MaterialTheme.typography.bodySmall)
                                }
                                IconButton(onClick = { onOpenUrl(rec.downloadPageUrl) }) {
                                    Icon(Icons.Rounded.OpenInBrowser, contentDescription = "Open download page", tint = SkyAccent)
                                }
                            }
                        }
                    }

                    BrainEngineMode.REMOTE_BRAIN -> {
                        OutlinedTextField(
                            value = settings.brainUrl,
                            onValueChange = { url -> onUpdateSettings { it.copy(brainUrl = url) } },
                            label = { Text("WebSocket Brain URL") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Text(
                            "USB tip: run `adb reverse tcp:8765 tcp:8765` on your computer and keep `ws://127.0.0.1:8765/v1/session`.",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            }
        }

        Card(
            colors = CardDefaults.cardColors(containerColor = CardBg),
            border = BorderStroke(1.dp, CardBorder),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("On-Device Screen Vision", style = MaterialTheme.typography.titleMedium)
                ToggleRow(
                    title = "OCR Text Reading (English + Hindi)",
                    subtitle = "Local ML Kit v2 (Latin & Devanagari). Never leaves your phone.",
                    checked = settings.visionOcrEnabled,
                    onCheckedChange = { checked -> onUpdateSettings { it.copy(visionOcrEnabled = checked) } },
                )
                Text(
                    text = visionDetectorDetail,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (visionDetectorStatus == VisionDetectorStatus.READY) SafeGreen else TextSecondary,
                )
                OutlinedButton(
                    onClick = onImportVisionDetector,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(Icons.Rounded.UploadFile, contentDescription = null)
                    Text("  Import / Replace .tflite UI Detector")
                }
                if (visionDetectorSource == "imported") {
                    TextButton(
                        onClick = onResetVisionDetector,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Reset to Bundled YOLOv8 Default")
                    }
                }
            }
        }

        Card(
            colors = CardDefaults.cardColors(containerColor = CardBg),
            border = BorderStroke(1.dp, CardBorder),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Safety & Privacy", style = MaterialTheme.typography.titleMedium)
                ToggleRow(
                    title = "Private Mode (Bind One App)",
                    subtitle = settings.targetLabel?.let { "Bound to: $it" } ?: "Fails closed outside the chosen app",
                    checked = settings.privateMode,
                    onCheckedChange = { checked -> onUpdateSettings { it.copy(privateMode = checked) } },
                )
                OutlinedButton(
                    onClick = { showAppPicker = true },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(settings.targetLabel ?: "Choose Target App")
                }
                ToggleRow(
                    title = "Hide Password Managers",
                    subtitle = "Skips screenshots and sends black frames when a vault app is foreground",
                    checked = settings.hidePasswordManagers,
                    onCheckedChange = { checked -> onUpdateSettings { it.copy(hidePasswordManagers = checked) } },
                )
                ToggleRow(
                    title = "Protect Freefall Window (FLAG_SECURE)",
                    subtitle = "Blocks screenshots of Freefall's own window only (never alters other apps)",
                    checked = settings.protectOwnWindowSecure,
                    onCheckedChange = { checked -> onUpdateSettings { it.copy(protectOwnWindowSecure = checked) } },
                )
                ToggleRow(
                    title = "Drive Mode Consent",
                    subtitle = "Allow full-screen gestures outside Private mode",
                    checked = settings.driveConsent,
                    onCheckedChange = { checked -> onUpdateSettings { it.copy(driveConsent = checked) } },
                )
                ToggleRow(
                    title = "Spoken Voice Replies",
                    subtitle = "Offline TextToSpeech (or 24 kHz voice_out in Remote mode)",
                    checked = settings.speakReplies,
                    onCheckedChange = { checked -> onUpdateSettings { it.copy(speakReplies = checked) } },
                )
            }
        }

        Card(
            colors = CardDefaults.cardColors(containerColor = CardBg),
            border = BorderStroke(1.dp, CardBorder),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text("Max Frame Width: ${settings.maxFrameWidth} px", style = MaterialTheme.typography.titleMedium)
                Text(
                    "Used only for Remote Brain screen streaming (lower cuts latency).",
                    style = MaterialTheme.typography.bodySmall,
                )
                Spacer(Modifier.height(6.dp))
                Slider(
                    value = settings.maxFrameWidth.toFloat(),
                    onValueChange = { w -> onUpdateSettings { it.copy(maxFrameWidth = w.toInt()) } },
                    valueRange = 480f..1920f,
                    steps = 5,
                )
            }
        }
    }

    if (showAppPicker) {
        AlertDialog(
            onDismissRequest = { showAppPicker = false },
            title = { Text("Select Private-Mode Target") },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    if (installedApps.isEmpty()) {
                        Text("No launcher apps found.", style = MaterialTheme.typography.bodySmall)
                    } else {
                        installedApps.forEach { app ->
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        onUpdateSettings {
                                            it.copy(
                                                privateMode = true,
                                                targetPackage = app.packageName,
                                                targetLabel = app.label,
                                            )
                                        }
                                        showAppPicker = false
                                    }
                                    .padding(vertical = 8.dp),
                            ) {
                                Text(app.label, style = MaterialTheme.typography.bodyMedium)
                                Text(app.packageName, style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showAppPicker = false }) { Text("Close") }
            },
        )
    }
}

@Composable
private fun ToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, style = MaterialTheme.typography.bodyMedium)
            Text(subtitle, style = MaterialTheme.typography.bodySmall)
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
