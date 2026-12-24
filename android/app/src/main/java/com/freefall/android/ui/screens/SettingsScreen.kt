package com.freefall.android.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.OpenInBrowser
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.freefall.android.BuildConfig
import com.freefall.android.data.BrainEngineMode
import com.freefall.android.data.FreefallSettings
import com.freefall.android.data.InstalledAppItem
import com.freefall.android.data.ThemeMode
import com.freefall.android.service.InstalledModel
import com.freefall.android.service.NativeModelStatus
import com.freefall.android.service.RecommendedModel
import com.freefall.android.ui.components.Arq0nMark
import com.freefall.android.ui.components.Arq0nPanel
import com.freefall.android.ui.components.Arq0nPrimaryButton
import com.freefall.android.ui.components.Arq0nSecondaryButton
import com.freefall.android.ui.components.Arq0nSectionLabel
import com.freefall.android.ui.components.Arq0nSettingToggle
import com.freefall.android.ui.components.Arq0nStatusPill
import com.freefall.android.ui.theme.Arq0nRadii
import com.freefall.android.ui.theme.Arq0nSpacing
import com.freefall.android.ui.theme.Arq0nTokens
import com.freefall.android.vision.VisionDetectorStatus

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
    val c = Arq0nTokens.colors
    var showAppPicker by remember { mutableStateOf(false) }
    var showLicenses by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(c.canvas)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = Arq0nSpacing.lg, vertical = Arq0nSpacing.md),
        verticalArrangement = Arrangement.spacedBy(Arq0nSpacing.md),
    ) {
        Text("Settings", style = MaterialTheme.typography.headlineSmall)

        // Appearance
        Arq0nSectionLabel(title = "Appearance")
        Arq0nPanel {
            Text("Theme Mode", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ThemeMode.entries.forEach { mode ->
                    val selected = settings.themeMode == mode
                    Surface(
                        onClick = { onUpdateSettings { it.copy(themeMode = mode) } },
                        shape = RoundedCornerShape(Arq0nRadii.sm),
                        color = if (selected) c.accentMuted else c.surfaceElevated,
                        border = BorderStroke(1.dp, if (selected) c.accent else c.border),
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(
                            text = mode.label.uppercase(),
                            style = MaterialTheme.typography.labelSmall,
                            color = if (selected) c.accent else c.textSecondary,
                            modifier = Modifier.padding(vertical = 9.dp, horizontal = 8.dp),
                        )
                    }
                }
            }
        }

        // AI Brain & FunctionGemma 270M
        Arq0nSectionLabel(title = "AI Engine & FunctionGemma 270M")
        Arq0nPanel {
            LazyRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(BrainEngineMode.entries) { engine ->
                    val selected = settings.engineMode == engine
                    Surface(
                        onClick = { onUpdateSettings { it.copy(engineMode = engine) } },
                        shape = RoundedCornerShape(Arq0nRadii.sm),
                        color = if (selected) c.accentMuted else c.surfaceElevated,
                        border = BorderStroke(1.dp, if (selected) c.accent else c.border),
                    ) {
                        Text(
                            text = engine.label.uppercase(),
                            style = MaterialTheme.typography.labelSmall,
                            color = if (selected) c.accent else c.textSecondary,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        )
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            Text(settings.engineMode.description, style = MaterialTheme.typography.bodySmall)
            Spacer(Modifier.height(10.dp))

            when (settings.engineMode) {
                BrainEngineMode.ON_DEVICE -> {
                    Text(
                        "Zero network sockets opened. Uses Accessibility elements, fused screen vision, and offline speech/TTS.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }

                BrainEngineMode.NATIVE_LLM -> {
                    Arq0nStatusPill(
                        label = modelStatusMessage,
                        dotColor = if (modelStatus == NativeModelStatus.READY) c.success else c.accent,
                    )
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(false to "CPU", true to "GPU").forEach { (useGpu, label) ->
                            val selected = settings.useGpuBackend == useGpu
                            Surface(
                                onClick = {
                                    onUpdateSettings { it.copy(useGpuBackend = useGpu) }
                                    installedModels.firstOrNull { it.path == settings.selectedModelPath }?.let(onLoadModel)
                                },
                                shape = RoundedCornerShape(Arq0nRadii.sm),
                                color = if (selected) c.accentMuted else c.surfaceElevated,
                                border = BorderStroke(1.dp, if (selected) c.accent else c.border),
                            ) {
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (selected) c.accent else c.textSecondary,
                                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 7.dp),
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    Arq0nPrimaryButton(
                        text = "Import .litertlm Model",
                        onClick = onImportModel,
                        modifier = Modifier.fillMaxWidth(),
                    )

                    if (installedModels.isNotEmpty()) {
                        Spacer(Modifier.height(12.dp))
                        Text("INSTALLED MODELS", style = MaterialTheme.typography.labelSmall, color = c.textMuted)
                        Spacer(Modifier.height(6.dp))
                        installedModels.forEach { model ->
                            val isSelected = settings.selectedModelPath == model.path
                            Surface(
                                shape = RoundedCornerShape(Arq0nRadii.sm),
                                color = if (isSelected) c.accentMuted else c.surfaceElevated,
                                border = BorderStroke(1.dp, if (isSelected) c.accent else c.border),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 3.dp)
                                    .clickable { onLoadModel(model) },
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(model.fileName, style = MaterialTheme.typography.bodyMedium)
                                        Text(
                                            "${model.sizeLabel}${if (isSelected) " • ACTIVE" else ""}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (isSelected) c.accent else c.textMuted,
                                        )
                                    }
                                    IconButton(onClick = { onDeleteModel(model) }) {
                                        Icon(Icons.Rounded.Delete, contentDescription = "Delete model", tint = c.textSecondary)
                                    }
                                }
                            }
                        }
                    }

                    Spacer(Modifier.height(12.dp))
                    HorizontalDivider(thickness = 1.dp, color = c.divider)
                    Spacer(Modifier.height(10.dp))
                    Text("RECOMMENDED MODELS", style = MaterialTheme.typography.labelSmall, color = c.accent)
                    Spacer(Modifier.height(4.dp))
                    recommendedModels.forEachIndexed { idx, rec ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    "${if (idx == 0) "PRIMARY · " else ""}${rec.name} (${rec.sizeHint})",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = if (idx == 0) c.accent else c.textPrimary,
                                )
                                Text("${rec.ramHint} • ${rec.description}", style = MaterialTheme.typography.bodySmall)
                            }
                            IconButton(onClick = { onOpenUrl(rec.downloadPageUrl) }) {
                                Icon(Icons.Rounded.OpenInBrowser, contentDescription = "Open model source", tint = c.accent)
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
                        shape = RoundedCornerShape(Arq0nRadii.sm),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = c.accent,
                            unfocusedBorderColor = c.border,
                            focusedTextColor = c.textPrimary,
                            unfocusedTextColor = c.textPrimary,
                        ),
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "USB tip: run `adb reverse tcp:8765 tcp:8765` on your computer and keep `ws://127.0.0.1:8765/v1/session`.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        }

        // On-Device Screen Vision
        Arq0nSectionLabel(title = "On-Device Screen Vision")
        Arq0nPanel {
            Arq0nSettingToggle(
                title = "OCR Text Reading (English + Hindi)",
                subtitle = "Local Google ML Kit v2 (Latin & Devanagari). Never leaves device.",
                checked = settings.visionOcrEnabled,
                onCheckedChange = { checked -> onUpdateSettings { it.copy(visionOcrEnabled = checked) } },
            )
            Spacer(Modifier.height(8.dp))
            HorizontalDivider(thickness = 1.dp, color = c.divider)
            Spacer(Modifier.height(8.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text("UI Detection Model", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                Arq0nStatusPill(
                    label = visionDetectorStatus.name,
                    dotColor = if (visionDetectorStatus == VisionDetectorStatus.READY) c.success else c.warning,
                )
            }
            Spacer(Modifier.height(4.dp))
            Text(visionDetectorDetail, style = MaterialTheme.typography.bodySmall)
            Spacer(Modifier.height(10.dp))
            Arq0nSecondaryButton(
                text = "Import / Replace .tflite UI Detector",
                onClick = onImportVisionDetector,
                modifier = Modifier.fillMaxWidth(),
            )
            if (visionDetectorSource == "imported") {
                TextButton(
                    onClick = onResetVisionDetector,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("Reset to Bundled YOLOv8 Default", color = c.accent)
                }
            }
        }

        // Safety, Privacy & Voice
        Arq0nSectionLabel(title = "Safety, Privacy & Voice")
        Arq0nPanel {
            Arq0nSettingToggle(
                title = "Private Mode (Bind One App)",
                subtitle = settings.targetLabel?.let { "Bound to: $it" } ?: "Fails closed outside the chosen app",
                checked = settings.privateMode,
                onCheckedChange = { checked -> onUpdateSettings { it.copy(privateMode = checked) } },
            )
            Spacer(Modifier.height(4.dp))
            Arq0nSecondaryButton(
                text = settings.targetLabel ?: "Choose Target App",
                onClick = { showAppPicker = true },
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(8.dp))
            Arq0nSettingToggle(
                title = "Hide Password Managers",
                subtitle = "Skips screenshots and redacts frames when a vault app is foreground",
                checked = settings.hidePasswordManagers,
                onCheckedChange = { checked -> onUpdateSettings { it.copy(hidePasswordManagers = checked) } },
            )
            Arq0nSettingToggle(
                title = "Protect ARQ0N Window (FLAG_SECURE)",
                subtitle = "Blocks screenshots of ARQ0N's own window only (never alters other apps)",
                checked = settings.protectOwnWindowSecure,
                onCheckedChange = { checked -> onUpdateSettings { it.copy(protectOwnWindowSecure = checked) } },
            )
            Arq0nSettingToggle(
                title = "Drive Mode Consent",
                subtitle = "Allow full-screen gestures outside Private Mode",
                checked = settings.driveConsent,
                onCheckedChange = { checked -> onUpdateSettings { it.copy(driveConsent = checked) } },
            )
            Arq0nSettingToggle(
                title = "Spoken Voice Replies",
                subtitle = "Offline TextToSpeech (or 24 kHz voice output in Remote mode)",
                checked = settings.speakReplies,
                onCheckedChange = { checked -> onUpdateSettings { it.copy(speakReplies = checked) } },
            )
        }

        // Stream Resolution
        Arq0nSectionLabel(title = "Capture Resolution")
        Arq0nPanel {
            Text("Max Frame Width: ${settings.maxFrameWidth} px", style = MaterialTheme.typography.titleMedium)
            Text(
                "Applies to MediaProjection frame capture and remote streaming.",
                style = MaterialTheme.typography.bodySmall,
            )
            Spacer(Modifier.height(6.dp))
            Slider(
                value = settings.maxFrameWidth.toFloat(),
                onValueChange = { w -> onUpdateSettings { it.copy(maxFrameWidth = w.toInt()) } },
                valueRange = 480f..1920f,
                steps = 5,
                colors = SliderDefaults.colors(
                    thumbColor = c.accent,
                    activeTrackColor = c.accent,
                    inactiveTrackColor = c.surfaceElevated,
                ),
            )
        }

        // About ARQ0N
        Arq0nSectionLabel(title = "About")
        Arq0nPanel {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Arq0nMark(size = 40.dp)
                Spacer(Modifier.width(12.dp))
                Column {
                    Text(
                        text = "ARQ0N",
                        style = MaterialTheme.typography.titleMedium.copy(
                            letterSpacing = 2.8.sp,
                            fontWeight = FontWeight.SemiBold,
                        ),
                    )
                    Text(
                        text = "VERSION ${BuildConfig.VERSION_NAME}",
                        style = MaterialTheme.typography.labelSmall,
                        color = c.textMuted,
                    )
                }
            }
            Spacer(Modifier.height(10.dp))
            Text(
                "An AI-powered Android automation application.",
                style = MaterialTheme.typography.bodyMedium,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                "Created and developed by ar0x.",
                style = MaterialTheme.typography.bodySmall,
                color = c.accent,
            )
            Spacer(Modifier.height(10.dp))
            Arq0nSecondaryButton(
                text = "Open-Source Notices & Licenses",
                onClick = { showLicenses = true },
                modifier = Modifier.fillMaxWidth(),
            )
        }
        Spacer(Modifier.height(8.dp))
    }

    if (showAppPicker) {
        AlertDialog(
            onDismissRequest = { showAppPicker = false },
            containerColor = c.surface,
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
                TextButton(onClick = { showAppPicker = false }) { Text("Close", color = c.accent) }
            },
        )
    }

    if (showLicenses) {
        AlertDialog(
            onDismissRequest = { showLicenses = false },
            containerColor = c.surface,
            title = { Text("Open-Source Notices") },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        "ARQ0N integrates upstream open-source software and protocol specifications. Required attributions are preserved below:",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Text(
                        "• Freefall Protocol & Reference Architecture (MIT License) — github.com/walidboulanouar/freefall",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Text(
                        "• Google LiteRT / LiteRT-LM (Apache-2.0) — github.com/google-ai-edge/LiteRT",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Text(
                        "• Google ML Kit Text Recognition v2 (Latin & Devanagari)",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Text(
                        "• Android UI Detection YOLOv8 (yasirfaizahmed/android_ui_detection_yolov8, Apache-2.0 card; based on Ultralytics YOLOv8 — review AGPL-3.0 / Enterprise terms for commercial redistribution).",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Text(
                        "• Jetpack Compose, Kotlin Coroutines, Kotlinx Serialization, OkHttp (Apache-2.0).",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { showLicenses = false }) { Text("Close", color = c.accent) }
            },
        )
    }
}
