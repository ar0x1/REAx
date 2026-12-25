package com.arq0n.android.ui.screens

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
import com.arq0n.android.BuildConfig
import com.arq0n.android.data.Arq0nSettings
import com.arq0n.android.data.InstalledAppItem
import com.arq0n.android.data.ThemeMode
import com.arq0n.android.service.Arq0nModelId
import com.arq0n.android.service.AvatarCorner
import com.arq0n.android.service.InstalledModel
import com.arq0n.android.service.ModelDownloadState
import com.arq0n.android.service.NativeModelStatus
import com.arq0n.android.ui.components.Arq0nListRow
import com.arq0n.android.ui.components.Arq0nMark
import com.arq0n.android.ui.components.Arq0nPanel
import com.arq0n.android.ui.components.Arq0nPrimaryButton
import com.arq0n.android.ui.components.Arq0nSecondaryButton
import com.arq0n.android.ui.components.Arq0nSectionLabel
import com.arq0n.android.ui.components.Arq0nStatusPill
import com.arq0n.android.ui.components.Arq0nToggleRow
import com.arq0n.android.ui.theme.Arq0nRadii
import com.arq0n.android.ui.theme.Arq0nSpacing
import com.arq0n.android.ui.theme.Arq0nTokens
import com.arq0n.android.vision.VisionDetectorStatus

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    settings: Arq0nSettings,
    installedApps: List<InstalledAppItem>,
    installedModels: List<InstalledModel>,
    downloadStates: Map<Arq0nModelId, ModelDownloadState>,
    needleStatus: NativeModelStatus,
    needleStatusMessage: String,
    modelStatus: NativeModelStatus,
    modelStatusMessage: String,
    visionDetectorStatus: VisionDetectorStatus,
    @Suppress("UNUSED_PARAMETER") visionDetectorDetail: String,
    @Suppress("UNUSED_PARAMETER") visionDetectorSource: String,
    onUpdateSettings: ((Arq0nSettings) -> Arq0nSettings) -> Unit,
    onDownloadModel: (Arq0nModelId) -> Unit,
    onCancelDownload: (Arq0nModelId) -> Unit,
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

    val needleReady = needleStatus == NativeModelStatus.READY
    val gemmaReady = modelStatus == NativeModelStatus.READY
    val anyDownloading = downloadStates.values.any { it is ModelDownloadState.Downloading }

    val modelRowValue = when {
        anyDownloading -> "Downloading"
        needleReady && gemmaReady -> "Both ready"
        needleReady -> "Needle 3"
        gemmaReady -> "Gemma"
        installedModels.isNotEmpty() -> "Installed"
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
                title = "AI Models",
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
            HorizontalDivider(color = c.divider, modifier = Modifier.padding(start = 64.dp))
            Arq0nToggleRow(
                icon = Icons.Rounded.RecordVoiceOver,
                title = "Wake word (\"Aar Kon\")",
                subtitle = "Uses mic notification · tap avatar for cute reaction",
                checked = settings.wakeWordEnabled,
                onCheckedChange = { checked -> onUpdateSettings { it.copy(wakeWordEnabled = checked) } },
            )
        }

        // Companion Avatar Group
        Arq0nSectionLabel("Floating Avatar")
        Arq0nPanel(contentPadding = PaddingValues(Arq0nSpacing.md)) {
            Text(
                text = "Dock corner",
                style = MaterialTheme.typography.titleSmall,
                color = c.textPrimary,
            )
            Spacer(Modifier.height(Arq0nSpacing.xs))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(Arq0nSpacing.xs),
            ) {
                AvatarCorner.entries.forEach { corner ->
                    val selected = settings.avatarCorner == corner
                    Surface(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { onUpdateSettings { it.copy(avatarCorner = corner) } },
                        color = if (selected) c.accentMuted else c.surface,
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, if (selected) c.accent else c.divider),
                    ) {
                        Text(
                            text = when (corner) {
                                AvatarCorner.TOP_LEFT -> "Top L"
                                AvatarCorner.TOP_RIGHT -> "Top R"
                                AvatarCorner.BOTTOM_LEFT -> "Bot L"
                                AvatarCorner.BOTTOM_RIGHT -> "Bot R"
                            },
                            style = MaterialTheme.typography.labelMedium,
                            color = if (selected) c.accent else c.textSecondary,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(vertical = 8.dp),
                        )
                    }
                }
            }
            Spacer(Modifier.height(Arq0nSpacing.md))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Avatar size", style = MaterialTheme.typography.titleSmall, color = c.textPrimary)
                Text("${settings.avatarSizeDp} dp", style = MaterialTheme.typography.labelMedium, color = c.accent)
            }
            Slider(
                value = settings.avatarSizeDp.toFloat(),
                onValueChange = { v -> onUpdateSettings { it.copy(avatarSizeDp = v.toInt().coerceIn(64, 128)) } },
                valueRange = 64f..128f,
                colors = SliderDefaults.colors(thumbColor = c.accent, activeTrackColor = c.accent),
            )
            HorizontalDivider(color = c.divider)
            Spacer(Modifier.height(Arq0nSpacing.sm))
            Arq0nToggleRow(
                icon = Icons.Rounded.TouchApp,
                title = "Auto-tuck to edge when idle",
                subtitle = "Tucks after 15s · double-tap or hold for quick menu",
                checked = settings.avatarAutoTuckSec > 0,
                onCheckedChange = { enabled ->
                    onUpdateSettings { it.copy(avatarAutoTuckSec = if (enabled) 15 else 0) }
                },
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
                    .padding(horizontal = Arq0nSpacing.lg, vertical = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Arq0nMark(size = 48.dp, cornerRadius = 14.dp)
                Spacer(Modifier.width(14.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "ARQ0N",
                        style = MaterialTheme.typography.titleMedium.copy(letterSpacing = 2.5.sp),
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = "Offline AI automation & voice assistant",
                        style = MaterialTheme.typography.bodySmall,
                        color = c.textMuted,
                    )
                }
                Arq0nStatusPill(
                    label = "v${BuildConfig.VERSION_NAME}",
                    dotColor = c.accent,
                )
            }
            HorizontalDivider(color = c.divider, modifier = Modifier.padding(horizontal = Arq0nSpacing.lg))
            AboutInfoRow(label = "Creator & Developer", value = "ar0x", valueColor = c.accent)
            HorizontalDivider(color = c.divider, modifier = Modifier.padding(horizontal = Arq0nSpacing.lg))
            AboutInfoRow(label = "AI Stack", value = "Qwen3-0.6B • Needle 3")
            HorizontalDivider(color = c.divider, modifier = Modifier.padding(horizontal = Arq0nSpacing.lg))
            AboutInfoRow(label = "Privacy", value = "100% offline • on-device")
            HorizontalDivider(color = c.divider, modifier = Modifier.padding(start = 64.dp))
            Arq0nListRow(
                icon = Icons.Rounded.Description,
                title = "Open-source licenses",
                onClick = { showLicenses = true },
            )
        }
        Spacer(Modifier.height(Arq0nSpacing.sm))
    }

    // Dual AI Models Sheet (Needle 3 for actions + Qwen3-0.6B Q4_K_M for chat)
    if (showModelSheet) {
        ModalBottomSheet(
            onDismissRequest = { showModelSheet = false },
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
                Column {
                    Text("AI Models", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Qwen3-0.6B thinks & replies. Needle 3 acts.",
                        style = MaterialTheme.typography.bodySmall,
                        color = c.textMuted,
                    )
                }

                ModelDownloadCard(
                    spec = Arq0nModelId.NEEDLE_3,
                    installed = installedModels.firstOrNull { it.id == Arq0nModelId.NEEDLE_3 },
                    downloadState = downloadStates[Arq0nModelId.NEEDLE_3] ?: ModelDownloadState.Idle,
                    engineStatus = needleStatus,
                    statusMessage = needleStatusMessage,
                    showContextToggle = false,
                    contextSize = 2048,
                    onSelectContextSize = {},
                    onDownload = { onDownloadModel(Arq0nModelId.NEEDLE_3) },
                    onCancel = { onCancelDownload(Arq0nModelId.NEEDLE_3) },
                    onActivate = { onLoadModel(it) },
                    onDelete = { onDeleteModel(it) },
                )

                ModelDownloadCard(
                    spec = Arq0nModelId.QWEN3_CHAT,
                    installed = installedModels.firstOrNull { it.id == Arq0nModelId.QWEN3_CHAT },
                    downloadState = downloadStates[Arq0nModelId.QWEN3_CHAT] ?: ModelDownloadState.Idle,
                    engineStatus = modelStatus,
                    statusMessage = modelStatusMessage,
                    showContextToggle = true,
                    contextSize = settings.chatContextSize,
                    onSelectContextSize = { ctx ->
                        onUpdateSettings { it.copy(chatContextSize = ctx) }
                        installedModels.firstOrNull { it.id == Arq0nModelId.QWEN3_CHAT }?.let(onLoadModel)
                    },
                    onDownload = { onDownloadModel(Arq0nModelId.QWEN3_CHAT) },
                    onCancel = { onCancelDownload(Arq0nModelId.QWEN3_CHAT) },
                    onActivate = { onLoadModel(it) },
                    onDelete = { onDeleteModel(it) },
                )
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
                        "• Cactus Compute / Needle 3 (Apache-2.0) — github.com/cactus-compute/cactus · huggingface.co/Cactus-Compute/needle3",
                        style = MaterialTheme.typography.bodySmall,
                        color = c.textMuted,
                    )
                    Text(
                        "• Qwen3-0.6B (Apache-2.0) — Alibaba Cloud Qwen Team · GGUF quant by Unsloth (unsloth/Qwen3-0.6B-GGUF)",
                        style = MaterialTheme.typography.bodySmall,
                        color = c.textMuted,
                    )
                    Text(
                        "• llama.cpp (MIT License) — github.com/ggml-org/llama.cpp",
                        style = MaterialTheme.typography.bodySmall,
                        color = c.textMuted,
                    )
                    Text(
                        "• Freefall Protocol & Reference Architecture (MIT License) — github.com/walidboulanouar/freefall",
                        style = MaterialTheme.typography.bodySmall,
                        color = c.textMuted,
                    )
                    Text(
                        "• Google LiteRT (Apache-2.0) — github.com/google-ai-edge/LiteRT",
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

@Composable
private fun AboutInfoRow(
    label: String,
    value: String,
    valueColor: androidx.compose.ui.graphics.Color? = null,
) {
    val c = Arq0nTokens.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = Arq0nSpacing.lg, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = c.textMuted,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            color = valueColor ?: c.textPrimary,
        )
    }
}

@Composable
private fun ModelDownloadCard(
    spec: Arq0nModelId,
    installed: InstalledModel?,
    downloadState: ModelDownloadState,
    engineStatus: NativeModelStatus,
    statusMessage: String,
    showContextToggle: Boolean,
    contextSize: Int,
    onSelectContextSize: (Int) -> Unit,
    onDownload: () -> Unit,
    onCancel: () -> Unit,
    onActivate: (InstalledModel) -> Unit,
    onDelete: (InstalledModel) -> Unit,
) {
    val c = Arq0nTokens.colors
    Arq0nPanel(
        borderColor = if (engineStatus == NativeModelStatus.READY) c.success.copy(alpha = 0.45f) else c.border,
        contentPadding = PaddingValues(14.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                Text(spec.displayName, style = MaterialTheme.typography.titleMedium)
                Text(
                    "${spec.roleLabel} • ${spec.sizeLabel}",
                    style = MaterialTheme.typography.bodySmall,
                    color = c.textMuted,
                )
            }
            when {
                downloadState is ModelDownloadState.Downloading -> {
                    Arq0nStatusPill(label = "${(downloadState.progress * 100).toInt()}%", dotColor = c.accent)
                }
                engineStatus == NativeModelStatus.READY -> {
                    Arq0nStatusPill(label = "Ready", dotColor = c.success)
                }
                engineStatus == NativeModelStatus.LOADING -> {
                    Arq0nStatusPill(label = "Loading", dotColor = c.accent)
                }
            }
        }

        Spacer(Modifier.height(12.dp))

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
                Spacer(Modifier.height(6.dp))
                Text(
                    "${downloadState.downloadedMb} / ${downloadState.totalMb} MB",
                    style = MaterialTheme.typography.bodySmall,
                    color = c.textMuted,
                )
                Spacer(Modifier.height(10.dp))
                Arq0nSecondaryButton(text = "Cancel", onClick = onCancel, modifier = Modifier.fillMaxWidth())
            }

            is ModelDownloadState.Error -> {
                Text(downloadState.message, style = MaterialTheme.typography.bodySmall, color = c.danger)
                Spacer(Modifier.height(8.dp))
                Arq0nPrimaryButton(text = "Retry", onClick = onDownload, modifier = Modifier.fillMaxWidth())
            }

            ModelDownloadState.Idle -> {
                if (installed == null) {
                    Arq0nPrimaryButton(
                        text = "Download (${spec.sizeLabel})",
                        onClick = onDownload,
                        modifier = Modifier.fillMaxWidth(),
                    )
                } else {
                    if (engineStatus != NativeModelStatus.READY && statusMessage.isNotBlank()) {
                        Text(statusMessage, style = MaterialTheme.typography.bodySmall, color = c.textMuted)
                        Spacer(Modifier.height(8.dp))
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (showContextToggle) {
                            listOf(2048 to "2K ctx", 4096 to "4K ctx").forEach { (ctx, label) ->
                                val selected = contextSize == ctx
                                Surface(
                                    onClick = { onSelectContextSize(ctx) },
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
                        } else if (engineStatus != NativeModelStatus.READY && engineStatus != NativeModelStatus.LOADING) {
                            Arq0nPrimaryButton(
                                text = "Activate",
                                onClick = { onActivate(installed) },
                                modifier = Modifier.weight(1f),
                            )
                        } else {
                            Spacer(Modifier.weight(1f))
                        }
                        IconButton(onClick = { onDelete(installed) }) {
                            Icon(Icons.Rounded.DeleteOutline, contentDescription = "Delete", tint = c.danger)
                        }
                    }
                }
            }
        }
    }
}
