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
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.freefall.android.BuildConfig
import com.freefall.android.data.FreefallSettings
import com.freefall.android.data.InstalledAppItem
import com.freefall.android.data.ThemeMode
import com.freefall.android.service.InstalledModel
import com.freefall.android.service.ModelDownloadState
import com.freefall.android.service.NativeModelManager
import com.freefall.android.service.NativeModelStatus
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
    downloadState: ModelDownloadState,
    modelStatus: NativeModelStatus,
    modelStatusMessage: String,
    visionDetectorStatus: VisionDetectorStatus,
    @Suppress("UNUSED_PARAMETER") visionDetectorDetail: String,
    @Suppress("UNUSED_PARAMETER") visionDetectorSource: String,
    onUpdateSettings: ((FreefallSettings) -> FreefallSettings) -> Unit,
    onDownloadModel: () -> Unit,
    onCancelDownload: () -> Unit,
    @Suppress("UNUSED_PARAMETER") onImportVisionDetector: () -> Unit,
    @Suppress("UNUSED_PARAMETER") onResetVisionDetector: () -> Unit,
    onLoadModel: (InstalledModel) -> Unit,
    onDeleteModel: (InstalledModel) -> Unit,
    @Suppress("UNUSED_PARAMETER") onOpenUrl: (String) -> Unit,
) {
    val c = Arq0nTokens.colors
    var showModelSheet by remember { mutableStateOf(false) }
    var showVisionSheet by remember { mutableStateOf(false) }
    var showQualitySheet by remember { mutableStateOf(false) }
    var showAppPicker by remember { mutableStateOf(false) }
    var showLicenses by remember { mutableStateOf(false) }

    val installedModel = installedModels.firstOrNull { it.fileName == NativeModelManager.MODEL_FILE_NAME }
        ?: installedModels.firstOrNull()

    val modelRowValue = when {
        downloadState is ModelDownloadState.Downloading -> "${(downloadState.progress * 100).toInt()}%"
        modelStatus == NativeModelStatus.READY -> "Ready"
        modelStatus == NativeModelStatus.LOADING -> "Loading…"
        installedModel != null -> "Installed"
        else -> "Download"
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

        // Theme Segmented Pill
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

        // Assistant Group
        Arq0nSectionLabel("Assistant")
        Arq0nPanel(contentPadding = PaddingValues(0.dp)) {
            Arq0nListRow(
                icon = Icons.Rounded.Memory,
                title = "AI Model",
                value = modelRowValue,
                iconTint = c.accent,
                iconBg = c.accentMuted,
                onClick = { showModelSheet = true },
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

        // Privacy Group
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

        // About ARQ0N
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

    // FunctionGemma 270M One-Click Download & Setup Sheet
    if (showModelSheet) {
        ModalBottomSheet(
            onDismissRequest = { showModelSheet = false },
            containerColor = c.surface,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = Arq0nSpacing.lg)
                    .padding(bottom = Arq0nSpacing.xxl),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(NativeModelManager.MODEL_DISPLAY_NAME, style = MaterialTheme.typography.titleMedium)
                        Text(
                            "${NativeModelManager.MODEL_SIZE_LABEL} • Runs offline on device",
                            style = MaterialTheme.typography.bodySmall,
                            color = c.textMuted,
                        )
                    }
                    when {
                        downloadState is ModelDownloadState.Downloading -> {
                            Arq0nStatusPill(
                                label = "${(downloadState.progress * 100).toInt()}%",
                                dotColor = c.accent,
                            )
                        }
                        modelStatus == NativeModelStatus.READY -> {
                            Arq0nStatusPill(label = "Ready", dotColor = c.success)
                        }
                        modelStatus == NativeModelStatus.LOADING -> {
                            Arq0nStatusPill(label = "Loading", dotColor = c.accent)
                        }
                        installedModel != null -> {
                            Arq0nStatusPill(label = "Installed", dotColor = c.accent)
                        }
                    }
                }

                when (downloadState) {
                    is ModelDownloadState.Downloading -> {
                        LinearProgressIndicator(
                            progress = { downloadState.progress },
                            color = c.accent,
                            trackColor = c.surfaceElevated,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(RoundedCornerShape(Arq0nRadii.pill)),
                        )
                        Text(
                            "Downloading… ${downloadState.downloadedMb} / ${downloadState.totalMb} MB",
                            style = MaterialTheme.typography.bodySmall,
                            color = c.textMuted,
                        )
                        Arq0nSecondaryButton(
                            text = "Cancel",
                            onClick = onCancelDownload,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }

                    is ModelDownloadState.Error -> {
                        Text(
                            downloadState.message,
                            style = MaterialTheme.typography.bodySmall,
                            color = c.danger,
                        )
                        Arq0nPrimaryButton(
                            text = "Retry Download",
                            onClick = onDownloadModel,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }

                    ModelDownloadState.Idle -> {
                        if (installedModel == null) {
                            Arq0nPrimaryButton(
                                text = "Download (${NativeModelManager.MODEL_SIZE_LABEL})",
                                onClick = onDownloadModel,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        } else {
                            if (modelStatus != NativeModelStatus.READY) {
                                Text(
                                    modelStatusMessage,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = c.textMuted,
                                )
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                listOf(false to "CPU", true to "GPU").forEach { (useGpu, label) ->
                                    val selected = settings.useGpuBackend == useGpu
                                    Surface(
                                        onClick = {
                                            onUpdateSettings { it.copy(useGpuBackend = useGpu) }
                                            onLoadModel(installedModel)
                                        },
                                        shape = RoundedCornerShape(Arq0nRadii.pill),
                                        color = if (selected) c.accentMuted else c.surfaceElevated,
                                        border = BorderStroke(1.dp, if (selected) c.accent else c.border),
                                        modifier = Modifier.weight(1f),
                                    ) {
                                        Text(
                                            label,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = if (selected) c.accent else c.textSecondary,
                                            textAlign = TextAlign.Center,
                                            modifier = Modifier.padding(vertical = 10.dp),
                                        )
                                    }
                                }
                                IconButton(onClick = { onDeleteModel(installedModel) }) {
                                    Icon(Icons.Rounded.DeleteOutline, contentDescription = "Delete model", tint = c.danger)
                                }
                            }
                            if (modelStatus != NativeModelStatus.READY && modelStatus != NativeModelStatus.LOADING) {
                                Arq0nPrimaryButton(
                                    text = "Activate",
                                    onClick = { onLoadModel(installedModel) },
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    // Screen Reading Sheet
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
                    Column(modifier = Modifier.weight(1f)) {
                        Text("UI detector", style = MaterialTheme.typography.bodyMedium)
                        Text(
                            if (visionDetectorStatus == VisionDetectorStatus.READY) "Built in & ready" else "Not bundled in this build",
                            style = MaterialTheme.typography.bodySmall,
                            color = c.textMuted,
                        )
                    }
                    Arq0nStatusPill(
                        label = if (visionDetectorStatus == VisionDetectorStatus.READY) "Ready" else "Off",
                        dotColor = if (visionDetectorStatus == VisionDetectorStatus.READY) c.success else c.textMuted,
                    )
                }
            }
        }
    }

    // Capture Quality Sheet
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
                        "• Gemma is provided under and subject to the Gemma Terms of Use found at ai.google.dev/gemma/terms (FunctionGemma 270M fine-tune via litert-community/functiongemma-mobile-actions_q8_ekv1024.litertlm).",
                        style = MaterialTheme.typography.bodySmall,
                        color = c.textMuted,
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
