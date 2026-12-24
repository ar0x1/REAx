package com.freefall.android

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
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ListAlt
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.core.content.ContextCompat
import com.freefall.android.data.ConnectionStatus
import kotlinx.coroutines.launch
import com.freefall.android.service.OverlayCompanionService
import com.freefall.android.service.ScreenCaptureService
import com.freefall.android.ui.screens.RoutinesScreen
import com.freefall.android.ui.screens.SettingsScreen
import com.freefall.android.ui.screens.SetupScreen
import com.freefall.android.ui.screens.TalkScreen
import com.freefall.android.ui.theme.FreefallTheme
import com.freefall.android.vision.WindowSecurityHelper

class MainActivity : ComponentActivity() {

    private val runtime get() = (application as FreefallApplication).runtime

    private val projectionLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK && result.data != null) {
            val intent = ScreenCaptureService.startIntent(this, result.resultCode, result.data!!)
            ContextCompat.startForegroundService(this, intent)
        } else {
            runtime.eventLog.add(
                com.freefall.android.data.FeedKind.SYSTEM,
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

    private val modelPickerLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            runtime.importAndLoadModel(uri)
        }
    }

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
            FreefallTheme {
                var selectedTab by remember { mutableIntStateOf(0) }
                val settings by runtime.settingsStore.state.collectAsState()
                val connectionStatus by runtime.connectionStatus.collectAsState()
                val statusLabel by runtime.statusLabel.collectAsState()
                val brainInfo by runtime.brainInfo.collectAsState()
                val recordingVoice by runtime.recordingVoice.collectAsState()
                val captureRunning by runtime.captureRunning.collectAsState()
                val accessibilityEnabled by runtime.accessibilityEnabled.collectAsState()
                val overlayEnabled by runtime.overlayEnabled.collectAsState()
                val emergencyStopped by runtime.emergencyStopped.collectAsState()
                val feed by runtime.eventLog.entries.collectAsState()
                val routines by runtime.routinesStore.routines.collectAsState()
                val pendingCandidate by runtime.routinesStore.pendingCandidate.collectAsState()
                val installedModels by runtime.modelManager.models.collectAsState()
                val modelStatus by runtime.nativeLlm.status.collectAsState()
                val modelStatusMessage by runtime.nativeLlm.statusMessage.collectAsState()
                val visionDetectorStatus by runtime.visionCoordinator.detectionManager.status.collectAsState()
                val visionDetectorDetail by runtime.visionCoordinator.detectionManager.statusDetail.collectAsState()
                val visionDetectorSource by runtime.visionCoordinator.detectionManager.activeSource.collectAsState()
                val lastCaptureState by runtime.lastCaptureState.collectAsState()
                val pausedForSecureScreen by runtime.pausedForSecureScreen.collectAsState()
                val installedApps = remember { runtime.loadLaunchableApps() }

                LaunchedEffect(settings.protectOwnWindowSecure) {
                    WindowSecurityHelper.applyOwnWindowSecureFlag(
                        this@MainActivity,
                        settings.protectOwnWindowSecure,
                    )
                }

                val micGranted = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

                Scaffold(
                    bottomBar = {
                        NavigationBar {
                            NavigationBarItem(
                                selected = selectedTab == 0,
                                onClick = { selectedTab = 0 },
                                icon = { Icon(Icons.Rounded.Mic, contentDescription = null) },
                                label = { Text("Talk") },
                            )
                            NavigationBarItem(
                                selected = selectedTab == 1,
                                onClick = { selectedTab = 1 },
                                icon = { Icon(Icons.Rounded.ListAlt, contentDescription = null) },
                                label = { Text("Routines") },
                            )
                            NavigationBarItem(
                                selected = selectedTab == 2,
                                onClick = { selectedTab = 2 },
                                icon = { Icon(Icons.Rounded.Security, contentDescription = null) },
                                label = { Text("Setup") },
                            )
                            NavigationBarItem(
                                selected = selectedTab == 3,
                                onClick = { selectedTab = 3 },
                                icon = { Icon(Icons.Rounded.Settings, contentDescription = null) },
                                label = { Text("Settings") },
                            )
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
                                        OverlayCompanionService.start(this@MainActivity)
                                    } else {
                                        OverlayCompanionService.stop(this@MainActivity)
                                    }
                                },
                                onResumeFromSecure = { runtime.resumeAfterManualAction() },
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
                                recommendedModels = runtime.modelManager.recommendedModels,
                                modelStatus = modelStatus,
                                modelStatusMessage = modelStatusMessage,
                                visionDetectorStatus = visionDetectorStatus,
                                visionDetectorDetail = visionDetectorDetail,
                                visionDetectorSource = visionDetectorSource,
                                onUpdateSettings = { transform -> runtime.settingsStore.update(transform) },
                                onImportModel = { modelPickerLauncher.launch(arrayOf("*/*")) },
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
            runtime.scope.launch { runtime.nativeLlm.unload() }
        }
        super.onDestroy()
    }

    private fun requestMediaProjection() {
        if (ScreenCaptureService.isRunning) {
            runtime.eventLog.add(
                com.freefall.android.data.FeedKind.SYSTEM,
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
