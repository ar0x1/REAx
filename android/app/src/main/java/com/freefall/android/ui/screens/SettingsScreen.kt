package com.freefall.android.ui.screens

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.HighQuality
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.OpenInBrowser
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.RemoveRedEye
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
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
import androidx.compose.ui.text.style.TextAlign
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
import com.freefall.android.ui.components.Arq0nListRow
import com.freefall.android.ui.components.Arq0nMark
import com.freefall.android.ui.components.Arq0nPanel
import com.freefall.android.ui.components.Arq0nPrimaryButton
import com.freefall.android.ui.components.Arq0nSecondaryButton
import com.freefall.android.ui.components.Arq0nSectionLabel
import com.freefall.android.ui.components.Arq0nStatusPill
import com.freefall.android.ui.components.Arq0nToggleRow
import com.freefall.android.ui.theme.Arq0nRadii
import com.freefall.android.ui.theme.Arq0nSpacing
import com.freefall.android.ui.theme.Arq0nTokens
import com.freefall.android.vision.VisionDetectorStatus

@OptIn(ExperimentalMaterial3Api::class)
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
    var showBrainSheet by remember { mutableStateOf(false) }
    var showVisionSheet by remember { mutableStateOf(false) }
    var showQualitySheet by remember { mutableStateOf(false) }
    var showAppPicker by remember { mutableStateOf(false) }
    var showLicenses by remember { mutableStateOf(false) }

    val brainValue = when (settings.engineMode) {
        BrainEngineMode.ON_DEVICE -> "Offline"
        BrainEngineMode.NATIVE_LLM -> settings.selectedModelName?.substringBefore(".") ?: "Gemma"
        BrainEngineMode.REMOTE_BRAIN -> "Remote"
    }

    val visionValue = when {
        visionDetectorStatus == VisionDetectorStatus.READY && settings.visionOcrEnabled -> "OCR + UI"
        settings.visionOcrEnabled -> "OCR"
        else -> "Basic"
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(c.canvas)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = Arq0nSpacing.lg, vertical = Arq0nSpacing.lg),
        verticalArrangement = Arrangement.spacedBy(Arq0nSpacing.md),
    ) {
        Text("Settings", style = MaterialTheme.typography.headlineMedium)

        // Appearance Segmented Pill
        Arq0nSectionLabel("Theme")
        Surface(
            shape = RoundedCornerShape(Arq0nRadii.md),
            color = c.surface,
            border = BorderStroke(1.dp, c.border),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                modifier = Modifier.padding(4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                ThemeMode.entries.forEach { mode ->
                    val selected = settings.themeMode == mode
                    Surface(
                        onClick = { onUpdateSettings { it.copy(themeMode = mode) } },
                        shape = RoundedCornerShape(Arq0nRadii.sm),
                        color = if (selected) c.accentMuted else c.surface,
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(
                            text = mode.label,
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (selected) c.accent else c.textSecondary,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(vertical = 10.dp),
                        )
                    }
                }
            }
        }

        // Assistant Group (clean rows, deep config lives in bottom sheets!)
        Arq0nSectionLabel("Assistant")
        Arq0nPanel(contentPadding = PaddingValues(0.dp)) {
            Arq0nListRow(
                icon = Icons.Rounded.Memory,
                title = "AI Brain",
                value = brainValue,
                iconTint = c.accent,
                iconBg = c.accentMuted,
                onClick = { showBrainSheet = true },
            )
            HorizontalDivider(color = c.divider, modifier = Modifier.padding(start = 64.dp))
            Arq0nListRow(
                icon = Icons.Rounded.RemoveRedEye,
                title = "Screen Reading",
                value = visionValue,
                onClick = { showVisionSheet = true },
            )
            HorizontalDivider(color = c.divider, modifier = Modifier.padding(start = 64.dp))
            Arq0nToggleRow(
                icon = Icons.Rounded.RecordVoiceOver,
                title = "Voice replies",
                checked = settings.speakReplies,
                onCheckedChange = { checked -> onUpdateSettings { it.copy(speakReplies = checked) } },
            )
        }

        // Safety & Privacy Group
        Arq0nSectionLabel("Privacy")
        Arq0nPanel(contentPadding = PaddingValues(0.dp)) {
            Arq0nToggleRow(
                icon = Icons.Rounded.Lock,
                title = "Lock to one app",
                subtitle = settings.targetLabel,
                checked = settings.privateMode,
                onCheckedChange = { checked -> onUpdateSettings { it.copy(privateMode = checked) } },
            )
            HorizontalDivider(color = c.divider, modifier = Modifier.padding(start = 64.dp))
            Arq0nListRow(
                icon = Icons.Rounded.Apps,
                title = "Target app",
                value = settings.targetLabel ?: "Any",
                onClick = { showAppPicker = true },
            )
            HorizontalDivider(color = c.divider, modifier = Modifier.padding(start = 64.dp))
            Arq0nToggleRow(
                icon = Icons.Rounded.Shield,
                title = "Hide password apps",
                checked = settings.hidePasswordManagers,
                onCheckedChange = { checked -> onUpdateSettings { it.copy(hidePasswordManagers = checked) } },
            )
            HorizontalDivider(color = c.divider, modifier = Modifier.padding(start = 64.dp))
            Arq0nToggleRow(
                icon = Icons.Rounded.Security,
                title = "Block screenshots",
                checked = settings.protectOwnWindowSecure,
                onCheckedChange = { checked -> onUpdateSettings { it.copy(protectOwnWindowSecure = checked) } },
            )
            HorizontalDivider(color = c.divider, modifier = Modifier.padding(start = 64.dp))
            Arq0nToggleRow(
                icon = Icons.Rounded.TouchApp,
                title = "Full screen control",
                checked = settings.driveConsent,
                onCheckedChange = { checked -> onUpdateSettings { it.copy(driveConsent = checked) } },
            )
            HorizontalDivider(color = c.divider, modifier = Modifier.padding(start = 64.dp))
            Arq0nListRow(
                icon = Icons.Rounded.HighQuality,
                title = "Capture quality",
                value = "${settings.maxFrameWidth}px",
                onClick = { showQualitySheet = true },
            )
        }

        // About ARQ0N (Minimal & proud)
        Arq0nSectionLabel("About")
        Arq0nPanel(contentPadding = PaddingValues(0.dp)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = Arq0nSpacing.lg, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Arq0nMark(size = 44.dp, cornerRadius = 12.dp)
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "ARQ0N",
                        style = MaterialTheme.typography.titleMedium.copy(letterSpacing = 2.sp),
                    )
                    Text(
                        text = "Created and developed by ar0x",
                        style = MaterialTheme.typography.bodySmall,
                        color = c.accent,
                    )
                }
                Text(
                    text = "v${BuildConfig.VERSION_NAME}",
                    style = MaterialTheme.typography.bodySmall,
                    color = c.textMuted,
                )
            }
            HorizontalDivider(color = c.divider, modifier = Modifier.padding(start = 64.dp))
            Arq0nListRow(
                icon = Icons.Rounded.Description,
                title = "Open-source licenses",
                onClick = { showLicenses = true },
            )
        }
        Spacer(Modifier.height(Arq0nSpacing.sm))
    }

    // AI Brain Bottom Sheet
    if (showBrainSheet) {
        ModalBottomSheet(
            onDismissRequest = { showBrainSheet = false },
            containerColor = c.surface,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = Arq0nSpacing.lg)
                    .padding(bottom = Arq0nSpacing.xxl),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text("AI Brain", style = MaterialTheme.typography.titleMedium)

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    BrainEngineMode.entries.forEach { engine ->
                        val selected = settings.engineMode == engine
                        val shortName = when (engine) {
                            BrainEngineMode.ON_DEVICE -> "Offline"
                            BrainEngineMode.NATIVE_LLM -> "Gemma 270M"
                            BrainEngineMode.REMOTE_BRAIN -> "Remote"
                        }
                        Surface(
                            onClick = { onUpdateSettings { it.copy(engineMode = engine) } },
                            shape = RoundedCornerShape(Arq0nRadii.pill),
                            color = if (selected) c.accentMuted else c.surfaceElevated,
                            border = BorderStroke(1.dp, if (selected) c.accent else c.border),
                            modifier = Modifier.weight(1f),
                        ) {
                            Text(
                                text = shortName,
                                style = MaterialTheme.typography.bodySmall,
                                color = if (selected) c.accent else c.textSecondary,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.padding(vertical = 10.dp),
                            )
                        }
                    }
                }

                when (settings.engineMode) {
                    BrainEngineMode.ON_DEVICE -> {
                        Text(
                            "Runs 100% offline with zero downloads.",
                            style = MaterialTheme.typography.bodySmall,
                            color = c.textMuted,
                        )
                    }

                    BrainEngineMode.NATIVE_LLM -> {
                        Arq0nStatusPill(
                            label = modelStatusMessage,
                            dotColor = if (modelStatus == NativeModelStatus.READY) c.success else c.accent,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(false to "CPU", true to "GPU").forEach { (useGpu, label) ->
                                val selected = settings.useGpuBackend == useGpu
                                Surface(
                                    onClick = {
                                        onUpdateSettings { it.copy(useGpuBackend = useGpu) }
                                        installedModels.firstOrNull { it.path == settings.selectedModelPath }?.let(onLoadModel)
                                    },
                                    shape = RoundedCornerShape(Arq0nRadii.pill),
                                    color = if (selected) c.accentMuted else c.surfaceElevated,
                                    border = BorderStroke(1.dp, if (selected) c.accent else c.border),
                                ) {
                                    Text(
                                        label,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = if (selected) c.accent else c.textSecondary,
                                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                                    )
                                }
                            }
                        }
                        Arq0nPrimaryButton(
                            text = "Import .litertlm model",
                            onClick = onImportModel,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        if (installedModels.isNotEmpty()) {
                            installedModels.forEach { model ->
                                val active = settings.selectedModelPath == model.path
                                Surface(
                                    shape = RoundedCornerShape(Arq0nRadii.sm),
                                    color = if (active) c.accentMuted else c.surfaceElevated,
                                    border = BorderStroke(1.dp, if (active) c.accent else c.border),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { onLoadModel(model) },
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(model.fileName, style = MaterialTheme.typography.bodyMedium)
                                            Text(model.sizeLabel, style = MaterialTheme.typography.bodySmall, color = c.textMuted)
                                        }
                                        IconButton(onClick = { onDeleteModel(model) }) {
                                            Icon(Icons.Rounded.DeleteOutline, contentDescription = "Delete", tint = c.textMuted)
                                        }
                                    }
                                }
                            }
                        }
                        HorizontalDivider(color = c.divider)
                        Text("Recommended", style = MaterialTheme.typography.bodySmall, color = c.textMuted)
                        recommendedModels.forEach { rec ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(rec.name, style = MaterialTheme.typography.bodyMedium)
                                    Text("${rec.sizeHint} • ${rec.ramHint}", style = MaterialTheme.typography.bodySmall, color = c.textMuted)
                                }
                                IconButton(onClick = { onOpenUrl(rec.downloadPageUrl) }) {
                                    Icon(Icons.Rounded.OpenInBrowser, contentDescription = "Download page", tint = c.accent)
                                }
                            }
                        }
                    }

                    BrainEngineMode.REMOTE_BRAIN -> {
                        OutlinedTextField(
                            value = settings.brainUrl,
                            onValueChange = { url -> onUpdateSettings { it.copy(brainUrl = url) } },
                            label = { Text("Server URL") },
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
                    }
                }
            }
        }
    }

    // Screen Reading Bottom Sheet
    if (showVisionSheet) {
        ModalBottomSheet(
            onDismissRequest = { showVisionSheet = false },
            containerColor = c.surface,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = Arq0nSpacing.lg)
                    .padding(bottom = Arq0nSpacing.xxl),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text("Screen Reading", style = MaterialTheme.typography.titleMedium)
                Arq0nPanel(contentPadding = PaddingValues(0.dp)) {
                    Arq0nToggleRow(
                        icon = Icons.Rounded.RemoveRedEye,
                        title = "Read text (OCR)",
                        subtitle = "English + Hindi, offline",
                        checked = settings.visionOcrEnabled,
                        onCheckedChange = { checked -> onUpdateSettings { it.copy(visionOcrEnabled = checked) } },
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text("UI detector", style = MaterialTheme.typography.bodyMedium)
                    Arq0nStatusPill(
                        label = visionDetectorStatus.name.lowercase().replaceFirstChar { it.uppercase() },
                        dotColor = if (visionDetectorStatus == VisionDetectorStatus.READY) c.success else c.warning,
                    )
                }
                Text(visionDetectorDetail, style = MaterialTheme.typography.bodySmall, color = c.textMuted)
                Arq0nSecondaryButton(
                    text = "Import .tflite model",
                    onClick = onImportVisionDetector,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (visionDetectorSource == "imported") {
                    TextButton(onClick = onResetVisionDetector, modifier = Modifier.fillMaxWidth()) {
                        Text("Reset to default", color = c.accent)
                    }
                }
            }
        }
    }

    // Capture Quality Bottom Sheet
    if (showQualitySheet) {
        ModalBottomSheet(
            onDismissRequest = { showQualitySheet = false },
            containerColor = c.surface,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = Arq0nSpacing.lg)
                    .padding(bottom = Arq0nSpacing.xxl),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text("Capture quality", style = MaterialTheme.typography.titleMedium)
                Text("${settings.maxFrameWidth} px width", style = MaterialTheme.typography.bodyMedium, color = c.accent)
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
        }
    }

    if (showAppPicker) {
        AlertDialog(
            onDismissRequest = { showAppPicker = false },
            containerColor = c.surface,
            title = { Text("Choose app") },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    if (installedApps.isEmpty()) {
                        Text("No apps found.", style = MaterialTheme.typography.bodySmall)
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
                                    .padding(vertical = 10.dp),
                            ) {
                                Text(app.label, style = MaterialTheme.typography.bodyMedium)
                                Text(app.packageName, style = MaterialTheme.typography.bodySmall, color = c.textMuted)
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
            title = { Text("Open-source licenses") },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        "ARQ0N — An AI-powered Android automation application. Created and developed by ar0x.",
                        style = MaterialTheme.typography.bodySmall,
                        color = c.textPrimary,
                    )
                    Text(
                        "• Freefall Protocol & Reference Architecture (MIT License) — github.com/walidboulanouar/freefall",
                        style = MaterialTheme.typography.bodySmall,
                        color = c.textMuted,
                    )
                    Text(
                        "• Google LiteRT / LiteRT-LM (Apache-2.0) — github.com/google-ai-edge/LiteRT",
                        style = MaterialTheme.typography.bodySmall,
                        color = c.textMuted,
                    )
                    Text(
                        "• Google ML Kit Text Recognition v2 (Latin & Devanagari)",
                        style = MaterialTheme.typography.bodySmall,
                        color = c.textMuted,
                    )
                    Text(
                        "• Android UI Detection YOLOv8 (yasirfaizahmed/android_ui_detection_yolov8, Apache-2.0 card; based on Ultralytics YOLOv8).",
                        style = MaterialTheme.typography.bodySmall,
                        color = c.textMuted,
                    )
                    Text(
                        "• Jetpack Compose, Kotlin Coroutines, Kotlinx Serialization, OkHttp (Apache-2.0).",
                        style = MaterialTheme.typography.bodySmall,
                        color = c.textMuted,
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { showLicenses = false }) { Text("Close", color = c.accent) }
            },
        )
    }
}
