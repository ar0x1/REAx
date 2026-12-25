package com.arq0n.android

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountTree
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import com.arq0n.android.data.ConnectionStatus
import com.arq0n.android.data.FeedKind
import com.arq0n.android.data.ThemeMode
import com.arq0n.android.service.OverlayCompanionService
import com.arq0n.android.service.ScreenCaptureService
import com.arq0n.android.service.WakeWordForegroundService
import com.arq0n.android.ui.components.Arq0nSplashOverlay
import com.arq0n.android.ui.screens.RoutinesScreen
import com.arq0n.android.ui.screens.SettingsScreen
import com.arq0n.android.ui.screens.SetupScreen
import com.arq0n.android.ui.screens.TalkScreen
import com.arq0n.android.ui.theme.Arq0nTheme
import com.arq0n.android.ui.theme.Arq0nTokens
import com.arq0n.android.vision.VisionDetectorStatus
import com.arq0n.android.vision.WindowSecurityHelper
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    private val runtime get() = (application as Arq0nApplication).runtime

    private val projectionLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK && result.data != null) {
            val intent = ScreenCaptureService.startIntent(this, result.resultCode, result.data!!)
            ContextCompat.startForegroundService(this, intent)
        } else {
            runtime.eventLog.add(
                FeedKind.SYSTEM,
                "Screen capture permission denied",
                "Continuing in Accessibility-only mode.",
            )
        }
    }

    private val micPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) runtime.refreshPermissions()
    }

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { }

    private val visionDetectorPickerLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            runtime.importVisionDetector(uri)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
        runtime.connectOrStartDemo()

        setContent {
            val settings by runtime.settingsStore.state.collectAsState()
            val systemDark = isSystemInDarkTheme()
            val isDark = when (settings.themeMode) {
                ThemeMode.DARK -> true
                ThemeMode.LIGHT -> false
                ThemeMode.SYSTEM -> systemDark
            }

            Arq0nTheme(darkTheme = isDark) {
                val c = Arq0nTokens.colors
                LaunchedEffect(isDark) {
                    @Suppress("DEPRECATION")
                    window.statusBarColor = c.canvas.toArgb()
                    @Suppress("DEPRECATION")
                    window.navigationBarColor = c.surface.toArgb()
                    val controller = WindowCompat.getInsetsController(window, window.decorView)
                    controller.isAppearanceLightStatusBars = !isDark
                    controller.isAppearanceLightNavigationBars = !isDark
                }

                var showSplash by remember { mutableStateOf(true) }
                val splashAlpha by animateFloatAsState(
                    targetValue = if (showSplash) 1f else 0f,
                    animationSpec = tween(durationMillis = 360),
                    label = "arq0n_splash_alpha",
                )
                LaunchedEffect(Unit) {
                    delay(750L)
                    showSplash = false
                }

                var selectedTab by remember { mutableIntStateOf(0) }
                val connectionStatus by runtime.connectionStatus.collectAsState()
                val statusLabel by runtime.statusLabel.collectAsState()
                val brainInfo by runtime.brainInfo.collectAsState()
                val agentState by runtime.agentState.collectAsState()
                val currentTaskLabel by runtime.currentTaskLabel.collectAsState()
                val recordingVoice by runtime.recordingVoice.collectAsState()
                val captureRunning by runtime.captureRunning.collectAsState()
                val accessibilityEnabled by runtime.accessibilityEnabled.collectAsState()
                val overlayEnabled by runtime.overlayEnabled.collectAsState()
                val emergencyStopped by runtime.emergencyStopped.collectAsState()
                val feed by runtime.eventLog.entries.collectAsState()
                val routines by runtime.routinesStore.routines.collectAsState()
                val pendingCandidate by runtime.routinesStore.pendingCandidate.collectAsState()
                val installedModels by runtime.modelManager.models.collectAsState()
                val downloadStates by runtime.modelManager.downloadStates.collectAsState()
                val needleStatus by runtime.needleEngine.status.collectAsState()
                val needleStatusMessage by runtime.needleEngine.statusMessage.collectAsState()
                val modelStatus by runtime.qwenChat.status.collectAsState()
                val modelStatusMessage by runtime.qwenChat.statusMessage.collectAsState()
                val visionDetectorStatus by runtime.visionCoordinator.detectionManager.status.collectAsState()
                val visionDetectorDetail by runtime.visionCoordinator.detectionManager.statusDetail.collectAsState()
                val visionDetectorSource by runtime.visionCoordinator.detectionManager.activeSource.collectAsState()
                val lastCaptureState by runtime.lastCaptureState.collectAsState()
                val pausedForSecureScreen by runtime.pausedForSecureScreen.collectAsState()
                val installedApps = remember { runtime.loadLaunchableApps() }

                val visionStatusSummary = buildString {
                    append(if (settings.visionOcrEnabled) "OCR" else "AX")
                    if (visionDetectorStatus == VisionDetectorStatus.READY) append("+YOLO")
                }

                LaunchedEffect(settings.protectOwnWindowSecure) {
                    WindowSecurityHelper.applyOwnWindowSecureFlag(
                        this@MainActivity,
                        settings.protectOwnWindowSecure,
                    )
                }

                val micGranted = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

                Box(modifier = Modifier.fillMaxSize()) {
                    Scaffold(
                        containerColor = c.canvas,
                        bottomBar = {
                            Column {
                                HorizontalDivider(thickness = 1.dp, color = c.border)
                                NavigationBar(
                                    containerColor = c.surface,
                                    tonalElevation = 0.dp,
                                ) {
                                    val navColors = NavigationBarItemDefaults.colors(
                                        selectedIconColor = c.accent,
                                        selectedTextColor = c.accent,
                                        unselectedIconColor = c.textMuted,
                                        unselectedTextColor = c.textMuted,
                                        indicatorColor = c.accentMuted,
                                    )
                                    NavigationBarItem(
                                        selected = selectedTab == 0,
                                        onClick = { selectedTab = 0 },
                                        colors = navColors,
                                        icon = { Icon(Icons.Rounded.GraphicEq, contentDescription = null) },
                                        label = { Text("Home", style = MaterialTheme.typography.labelSmall) },
                                    )
                                    NavigationBarItem(
                                        selected = selectedTab == 1,
                                        onClick = { selectedTab = 1 },
                                        colors = navColors,
                                        icon = { Icon(Icons.Rounded.AccountTree, contentDescription = null) },
                                        label = { Text("Saved", style = MaterialTheme.typography.labelSmall) },
                                    )
                                    NavigationBarItem(
                                        selected = selectedTab == 2,
                                        onClick = { selectedTab = 2 },
                                        colors = navColors,
                                        icon = { Icon(Icons.Rounded.Security, contentDescription = null) },
                                        label = { Text("Setup", style = MaterialTheme.typography.labelSmall) },
                                    )
                                    NavigationBarItem(
                                        selected = selectedTab == 3,
                                        onClick = { selectedTab = 3 },
                                        colors = navColors,
                                        icon = { Icon(Icons.Rounded.Tune, contentDescription = null) },
                                        label = { Text("Settings", style = MaterialTheme.typography.labelSmall) },
                                    )
                                }
                            }
                        },
                    ) { innerPadding ->
                        Box(modifier = Modifier.padding(innerPadding)) {
                            when (selectedTab) {
                                0 -> TalkScreen(
                                    settings = settings,
                                    connectionStatus = connectionStatus,
                                    statusLabel = statusLabel,
                                    brainInfo = brainInfo,
                                    agentState = agentState,
                                    currentTaskLabel = currentTaskLabel,
                                    visionStatusLabel = visionStatusSummary,
                                    recordingVoice = recordingVoice,
                                    captureRunning = captureRunning,
                                    overlayEnabled = overlayEnabled,
                                    emergencyStopped = emergencyStopped,
                                    captureState = lastCaptureState,
                                    pausedForSecureScreen = pausedForSecureScreen,
                                    feed = feed,
                                    onSelectMode = { runtime.selectMode(it) },
                                    onSendText = { runtime.sendTextCommand(it) },
                                    onStartVoice = {
                                        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                                            micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                        } else {
                                            runtime.voiceManager.startRecording()
                                        }
                                    },
                                    onStopVoice = { runtime.voiceManager.stopRecording() },
                                    onConnectToggle = {
                                        if (connectionStatus == ConnectionStatus.CONNECTED || connectionStatus == ConnectionStatus.DEMO) {
                                            runtime.disconnect()
                                        } else {
                                            runtime.connectOrStartDemo()
                                        }
                                    },
                                    onToggleCapture = {
                                        if (captureRunning) {
                                            startService(ScreenCaptureService.stopIntent(this@MainActivity))
                                        } else {
                                            requestMediaProjection()
                                        }
                                    },
                                    onToggleOverlay = {
                                        if (!Settings.canDrawOverlays(this@MainActivity)) {
                                            openOverlaySettings()
                                        } else if (OverlayCompanionService.instance == null) {
                                            OverlayCompanionService.start(this@MainActivity, summonNow = true)
                                        } else {
                                            OverlayCompanionService.stop(this@MainActivity)
                                        }
                                    },
                                    onResumeFromSecure = { runtime.resumeAfterManualAction() },
                                    onOpenSettings = { selectedTab = 3 },
                                    onEmergencyStop = { runtime.triggerEmergencyStop("escape") },
                                )

                                1 -> RoutinesScreen(
                                    routines = routines,
                                    pendingCandidate = pendingCandidate,
                                    onApproveCandidate = {
                                        runtime.routinesStore.approveCandidate()
                                        runtime.sessionClient.syncRoutines()
                                    },
                                    onDismissCandidate = { runtime.routinesStore.dismissCandidate() },
                                    onRunRoutine = { plan ->
                                        selectedTab = 0
                                        runtime.sendTextCommand("run ${plan.request}", routineOnly = true)
                                    },
                                    onDeleteRoutine = { plan ->
                                        runtime.routinesStore.delete(plan)
                                        runtime.sessionClient.syncRoutines()
                                    },
                                )

                                2 -> SetupScreen(
                                    settings = settings,
                                    accessibilityEnabled = accessibilityEnabled,
                                    overlayEnabled = overlayEnabled,
                                    captureRunning = captureRunning,
                                    micGranted = micGranted,
                                    onOpenAccessibility = {
                                        startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                                    },
                                    onOpenOverlay = { openOverlaySettings() },
                                    onStartCapture = { requestMediaProjection() },
                                    onRequestMic = { micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO) },
                                    onAcceptConsent = { accepted ->
                                        runtime.settingsStore.update { it.copy(consentAccepted = accepted) }
                                    },
                                    onRefresh = { runtime.refreshPermissions() },
                                )

                                3 -> SettingsScreen(
                                    settings = settings,
                                    installedApps = installedApps,
                                    installedModels = installedModels,
                                    downloadStates = downloadStates,
                                    needleStatus = needleStatus,
                                    needleStatusMessage = needleStatusMessage,
                                    modelStatus = modelStatus,
                                    modelStatusMessage = modelStatusMessage,
                                    visionDetectorStatus = visionDetectorStatus,
                                    visionDetectorDetail = visionDetectorDetail,
                                    visionDetectorSource = visionDetectorSource,
                                    onUpdateSettings = { transform ->
                                        val before = runtime.settingsStore.state.value
                                        runtime.settingsStore.update(transform)
                                        val after = runtime.settingsStore.state.value
                                        if (before.avatarCorner != after.avatarCorner ||
                                            before.avatarSizeDp != after.avatarSizeDp ||
                                            before.avatarAutoTuckSec != after.avatarAutoTuckSec
                                        ) {
                                            OverlayCompanionService.instance?.applySettings()
                                        }
                                        if (before.wakeWordEnabled != after.wakeWordEnabled) {
                                            if (after.wakeWordEnabled) {
                                                if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                                                    micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                                } else {
                                                    WakeWordForegroundService.start(this@MainActivity)
                                                    if (Settings.canDrawOverlays(this@MainActivity) && OverlayCompanionService.instance == null) {
                                                        OverlayCompanionService.start(this@MainActivity, summonNow = true)
                                                    }
                                                }
                                            } else {
                                                WakeWordForegroundService.stop(this@MainActivity)
                                            }
                                        }
                                    },
                                    onDownloadModel = { spec -> runtime.downloadAndSetupModel(spec) },
                                    onCancelDownload = { spec -> runtime.cancelModelDownload(spec) },
                                    onImportVisionDetector = { visionDetectorPickerLauncher.launch(arrayOf("*/*")) },
                                    onResetVisionDetector = { runtime.resetVisionDetectorToBundled() },
                                    onLoadModel = { model -> runtime.loadNativeModel(model) },
                                    onDeleteModel = { model -> runtime.deleteNativeModel(model) },
                                    onOpenUrl = { url ->
                                        startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                                    },
                                )
                            }
                        }
                    }

                    if (splashAlpha > 0.01f) {
                        Arq0nSplashOverlay(alpha = splashAlpha)
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        runtime.refreshPermissions()
    }

    override fun onDestroy() {
        runtime.voiceManager.release()
        if (!isChangingConfigurations) {
            runtime.visionCoordinator.release()
            runtime.scope.launch {
                runtime.needleEngine.unload()
                runtime.qwenChat.unload()
            }
        }
        super.onDestroy()
    }

    private fun requestMediaProjection() {
        if (ScreenCaptureService.isRunning) {
            runtime.eventLog.add(
                FeedKind.SYSTEM,
                "Screen capture already active",
                "Reusing existing MediaProjection session.",
            )
            return
        }
        val mgr = getSystemService(MediaProjectionManager::class.java)
        projectionLauncher.launch(mgr.createScreenCaptureIntent())
    }

    private fun openOverlaySettings() {
        val intent = Intent(
            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
            Uri.parse("package:$packageName"),
        )
        startActivity(intent)
    }
}
