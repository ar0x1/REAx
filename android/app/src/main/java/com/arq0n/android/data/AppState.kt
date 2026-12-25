package com.arq0n.android.data

import android.app.Application
import android.content.Context
import android.content.pm.PackageManager
import android.provider.Settings
import com.arq0n.android.protocol.ConfirmRequest
import com.arq0n.android.protocol.DisplayInfo
import com.arq0n.android.protocol.ParsedCommand
import com.arq0n.android.protocol.RoutinePlan
import com.arq0n.android.protocol.SafetyGate
import com.arq0n.android.protocol.SessionMode
import com.arq0n.android.service.Arq0nModelId
import com.arq0n.android.service.Arq0nAccessibilityService
import com.arq0n.android.service.Arq0nSessionClient
import com.arq0n.android.service.InstalledModel
import com.arq0n.android.service.QwenChatEngine
import com.arq0n.android.service.NativeModelManager
import com.arq0n.android.service.Needle3Engine
import com.arq0n.android.service.OnDeviceBrainEngine
import com.arq0n.android.service.OverlayCompanionService
import com.arq0n.android.service.ScreenCaptureService
import com.arq0n.android.service.VoiceAudioManager
import com.arq0n.android.vision.ScreenCaptureState
import com.arq0n.android.vision.VisionAutomationCoordinator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class InstalledAppItem(
    val packageName: String,
    val label: String,
)

enum class ConnectionStatus {
    DISCONNECTED,
    CONNECTING,
    CONNECTED,
    DEMO,
    ERROR,
}

/**
 * Distinct ARQ0N voice & automation visual states for the control centre.
 */
enum class AgentVisualState(val displayLabel: String) {
    IDLE("Idle"),
    LISTENING("Listening"),
    PROCESSING("Processing"),
    THINKING("Thinking"),
    EXECUTING("Executing"),
    AWAITING_CONFIRM("Awaiting Confirmation"),
    COMPLETED("Completed"),
    FAILED("Failed"),
}

data class OverlayShape(
    val id: String,
    val command: ParsedCommand.Draw,
    val frameWidth: Int,
    val frameHeight: Int,
    val createdAtMs: Long = System.currentTimeMillis(),
)

/**
 * Central runtime state shared across Compose UI and Android system services.
 */
class Arq0nRuntime(private val app: Application) {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    val settingsStore = SettingsStore(app)
    val routinesStore = RoutinesStore(app)
    val eventLog = SessionEventLog()

    private val _connectionStatus = MutableStateFlow(ConnectionStatus.DISCONNECTED)
    val connectionStatus: StateFlow<ConnectionStatus> = _connectionStatus.asStateFlow()

    private val _statusLabel = MutableStateFlow("Ready")
    val statusLabel: StateFlow<String> = _statusLabel.asStateFlow()

    private val _emergencyStopped = MutableStateFlow(false)
    val emergencyStopped: StateFlow<Boolean> = _emergencyStopped.asStateFlow()

    private val _accessibilityEnabled = MutableStateFlow(false)
    val accessibilityEnabled: StateFlow<Boolean> = _accessibilityEnabled.asStateFlow()

    private val _overlayEnabled = MutableStateFlow(false)
    val overlayEnabled: StateFlow<Boolean> = _overlayEnabled.asStateFlow()

    private val _captureRunning = MutableStateFlow(false)
    val captureRunning: StateFlow<Boolean> = _captureRunning.asStateFlow()

    private val _recordingVoice = MutableStateFlow(false)
    val recordingVoice: StateFlow<Boolean> = _recordingVoice.asStateFlow()

    private val _activeConfirm = MutableStateFlow<ConfirmRequest?>(null)
    val activeConfirm: StateFlow<ConfirmRequest?> = _activeConfirm.asStateFlow()

    private val _overlayShapes = MutableStateFlow<List<OverlayShape>>(emptyList())
    val overlayShapes: StateFlow<List<OverlayShape>> = _overlayShapes.asStateFlow()

    private val _answerCard = MutableStateFlow<String?>(null)
    val answerCard: StateFlow<String?> = _answerCard.asStateFlow()

    private val _brainInfo = MutableStateFlow<String?>("Fully Offline (On-Device)")
    val brainInfo: StateFlow<String?> = _brainInfo.asStateFlow()

    private val _lastFrameSize = MutableStateFlow(Pair(1080, 2400))
    val lastFrameSize: StateFlow<Pair<Int, Int>> = _lastFrameSize.asStateFlow()

    private val _lastPasswordBounds = MutableStateFlow<List<SafetyGate.Bounds>>(emptyList())
    val lastPasswordBounds: StateFlow<List<SafetyGate.Bounds>> = _lastPasswordBounds.asStateFlow()

    private val _lastCaptureState = MutableStateFlow(ScreenCaptureState.OK)
    val lastCaptureState: StateFlow<ScreenCaptureState> = _lastCaptureState.asStateFlow()

    private val _lastCaptureReason = MutableStateFlow("")
    val lastCaptureReason: StateFlow<String> = _lastCaptureReason.asStateFlow()

    private val _pausedForSecureScreen = MutableStateFlow(false)
    val pausedForSecureScreen: StateFlow<Boolean> = _pausedForSecureScreen.asStateFlow()

    private val _agentState = MutableStateFlow(AgentVisualState.IDLE)
    val agentState: StateFlow<AgentVisualState> = _agentState.asStateFlow()

    private val _currentTaskLabel = MutableStateFlow("Ready for command")
    val currentTaskLabel: StateFlow<String> = _currentTaskLabel.asStateFlow()

    private var pendingResumeCommand: String? = null
    private var activeInputJob: Job? = null
    private var autoSetupTriggered = false

    val sessionClient = Arq0nSessionClient(app, this)
    val modelManager = NativeModelManager(app)
    val needleEngine = Needle3Engine()
    val qwenChat = QwenChatEngine()
    val visionCoordinator = VisionAutomationCoordinator(app)
    val offlineBrain = OnDeviceBrainEngine(this)
    val voiceManager = VoiceAudioManager(app, this)

    fun setLastPasswordBounds(bounds: List<SafetyGate.Bounds>) {
        _lastPasswordBounds.value = bounds
    }

    fun setAgentState(state: AgentVisualState, taskLabel: String? = null) {
        _agentState.value = state
        if (taskLabel != null) _currentTaskLabel.value = taskLabel
        OverlayCompanionService.instance?.updateState(state, taskLabel ?: _currentTaskLabel.value, _emergencyStopped.value)
    }

    fun updateCaptureState(state: ScreenCaptureState, reason: String) {
        _lastCaptureState.value = state
        _lastCaptureReason.value = reason
    }

    fun markPausedForSecureScreen(resumeCommand: String?, reason: String) {
        pendingResumeCommand = resumeCommand
        _pausedForSecureScreen.value = true
        _lastCaptureState.value = ScreenCaptureState.SECURE_OR_UNAVAILABLE
        _lastCaptureReason.value = reason
        setStatusLabel("Protected screen (Accessibility-only)")
    }

    fun resumeAfterManualAction() {
        val next = pendingResumeCommand
        pendingResumeCommand = null
        _pausedForSecureScreen.value = false
        setStatusLabel("Resuming…")
        eventLog.add(FeedKind.SYSTEM, "Resumed after manual action", next ?: "Ready for next command.")
        if (!next.isNullOrBlank()) {
            sendTextCommand(next)
        }
    }

    fun resetVisionDetectorToBundled() {
        scope.launch {
            visionCoordinator.detectionManager.resetToBundled(
                preferGpu = settingsStore.state.value.useGpuBackend
            )
            eventLog.add(
                FeedKind.SYSTEM,
                "UI detector reset",
                visionCoordinator.detectionManager.statusDetail.value,
            )
        }
    }

    fun importVisionDetector(uri: android.net.Uri) {
        scope.launch {
            eventLog.add(FeedKind.SYSTEM, "Importing UI detector…", "Storing .tflite model locally.")
            visionCoordinator.detectionManager
                .importModelFromUri(uri, preferGpu = settingsStore.state.value.useGpuBackend)
                .onSuccess { name ->
                    eventLog.add(FeedKind.SYSTEM, "UI detector ready", name)
                }
                .onFailure { err ->
                    eventLog.add(FeedKind.ERROR, "UI detector import failed", err.message ?: "invalid .tflite file")
                }
        }
    }

    fun downloadAndSetupModel(spec: Arq0nModelId) {
        scope.launch {
            setStatusLabel("Downloading ${spec.displayName}…")
            eventLog.add(FeedKind.SYSTEM, "Downloading ${spec.displayName}…", spec.sizeLabel)
            modelManager.downloadModel(spec)
                .onSuccess { model ->
                    eventLog.add(FeedKind.SYSTEM, "${spec.displayName} ready", model.sizeLabel)
                    loadNativeModel(model)
                }
                .onFailure { err ->
                    updateActiveBrainLabel()
                    eventLog.add(FeedKind.ERROR, "${spec.displayName} download failed", err.message ?: "Check internet connection")
                }
        }
    }

    fun cancelModelDownload(spec: Arq0nModelId) {
        modelManager.cancelDownload(spec)
        updateActiveBrainLabel()
    }

    fun loadNativeModel(model: InstalledModel) {
        when (model.id) {
            Arq0nModelId.NEEDLE_3 -> {
                scope.launch {
                    setStatusLabel("Loading Needle 3…")
                    needleEngine.loadModel(model.path)
                        .onSuccess {
                            updateActiveBrainLabel()
                            eventLog.add(FeedKind.SYSTEM, "Needle 3 ready", "Fast tool calling active")
                        }
                        .onFailure { err ->
                            updateActiveBrainLabel()
                            eventLog.add(FeedKind.ERROR, "Needle 3 load failed", err.message ?: "Try again")
                        }
                }
            }
            Arq0nModelId.QWEN3_CHAT -> {
                settingsStore.update {
                    it.copy(
                        engineMode = BrainEngineMode.NATIVE_LLM,
                        selectedModelPath = model.path,
                        selectedModelName = model.id.displayName,
                    )
                }
                scope.launch {
                    val ctxSize = settingsStore.state.value.chatContextSize
                    setStatusLabel("Loading Qwen3-0.6B…")
                    qwenChat.loadModel(model.path, contextSize = ctxSize)
                        .onSuccess {
                            updateActiveBrainLabel()
                            eventLog.add(
                                FeedKind.SYSTEM,
                                "Qwen3-0.6B ready",
                                "Chat mode (${ctxSize / 1024}K context • non-thinking)",
                            )
                        }
                        .onFailure { err ->
                            updateActiveBrainLabel()
                            eventLog.add(FeedKind.ERROR, "Qwen3-0.6B load failed", err.message ?: "Try again")
                        }
                }
            }
        }
    }

    fun deleteNativeModel(model: InstalledModel) {
        scope.launch {
            when (model.id) {
                Arq0nModelId.NEEDLE_3 -> needleEngine.unload()
                Arq0nModelId.QWEN3_CHAT -> {
                    if (settingsStore.state.value.selectedModelPath == model.path) {
                        qwenChat.unload()
                        settingsStore.update {
                            it.copy(
                                selectedModelPath = null,
                                selectedModelName = null,
                                engineMode = BrainEngineMode.NATIVE_LLM,
                            )
                        }
                    }
                }
            }
            modelManager.deleteModel(model)
            updateActiveBrainLabel()
            eventLog.add(FeedKind.SYSTEM, "Deleted ${model.id.displayName}")
        }
    }

    private fun updateActiveBrainLabel() {
        val needleReady = needleEngine.status.value == com.arq0n.android.service.NativeModelStatus.READY
        val qwenReady = qwenChat.status.value == com.arq0n.android.service.NativeModelStatus.READY
        when {
            needleReady && qwenReady -> {
                setConnectionState(ConnectionStatus.DEMO, "Needle 3 + Qwen3-0.6B")
                setStatusLabel("Ready")
            }
            needleReady -> {
                setConnectionState(ConnectionStatus.DEMO, "Needle 3 (actions)")
                setStatusLabel("Ready")
            }
            qwenReady -> {
                setConnectionState(ConnectionStatus.DEMO, "Qwen3-0.6B (chat)")
                setStatusLabel("Ready")
            }
            else -> {
                setConnectionState(ConnectionStatus.DISCONNECTED, "No AI model")
                setStatusLabel("Download AI model")
            }
        }
    }

    fun refreshPermissions() {
        _accessibilityEnabled.value = Arq0nAccessibilityService.instance != null
        _overlayEnabled.value = Settings.canDrawOverlays(app)
        _captureRunning.value = ScreenCaptureService.isRunning
    }

    fun setConnectionState(status: ConnectionStatus, info: String? = null) {
        _connectionStatus.value = status
        if (info != null) _brainInfo.value = info
    }

    fun setStatusLabel(label: String) {
        _statusLabel.value = label
        OverlayCompanionService.instance?.updatePill(label, _emergencyStopped.value)
    }

    fun setCaptureRunning(running: Boolean) {
        _captureRunning.value = running
    }

    fun setRecordingVoice(recording: Boolean) {
        _recordingVoice.value = recording
        if (recording) {
            setAgentState(AgentVisualState.LISTENING, "Listening for voice command…")
        } else if (_agentState.value == AgentVisualState.LISTENING) {
            setAgentState(AgentVisualState.PROCESSING, "Transcribing audio…")
        }
    }

    fun setLastFrameSize(w: Int, h: Int) {
        _lastFrameSize.value = Pair(w, h)
    }

    fun setActiveConfirm(req: ConfirmRequest?) {
        _activeConfirm.value = req
        if (req != null) {
            setAgentState(AgentVisualState.AWAITING_CONFIRM, req.summary)
        } else if (_agentState.value == AgentVisualState.AWAITING_CONFIRM) {
            setAgentState(AgentVisualState.IDLE, "Ready for command")
        }
        OverlayCompanionService.instance?.showConfirm(req)
    }

    fun addOverlayShape(shape: OverlayShape) {
        val current = _overlayShapes.value.filterNot {
            shape.command.id != null && it.command.id == shape.command.id
        }
        _overlayShapes.value = (current + shape).takeLast(24)
        OverlayCompanionService.instance?.invalidateDrawings()
    }

    fun eraseOverlay(id: String?) {
        _overlayShapes.value = if (id == null) emptyList() else _overlayShapes.value.filterNot { it.command.id == id }
        if (id == null) _answerCard.value = null
        OverlayCompanionService.instance?.invalidateDrawings()
    }

    fun showAnswerCard(text: String?) {
        _answerCard.value = text
        OverlayCompanionService.instance?.invalidateDrawings()
    }

    fun displayMetrics(): Pair<Double, Double> {
        val dm = app.resources.displayMetrics
        return Pair(dm.widthPixels.toDouble(), dm.heightPixels.toDouble())
    }

    fun currentDisplayInfo(): DisplayInfo {
        val dm = app.resources.displayMetrics
        return DisplayInfo(
            id = 0,
            widthPt = dm.widthPixels.toDouble(),
            heightPt = dm.heightPixels.toDouble(),
            scale = dm.density.toDouble(),
            origin = listOf(0.0, 0.0),
        )
    }

    fun connectOrStartDemo() {
        _emergencyStopped.value = false
        sessionClient.disconnect()
        val settings = settingsStore.state.value
        val needleInstalled = modelManager.getInstalled(Arq0nModelId.NEEDLE_3)
        val qwenInstalled = modelManager.getInstalled(Arq0nModelId.QWEN3_CHAT)
        val shouldAutoDownload = !autoSetupTriggered
        autoSetupTriggered = true

        scope.launch {
            // 1. Auto-load or auto-download Needle 3 (actions, 35 MB)
            if (needleInstalled != null) {
                needleEngine.loadModel(needleInstalled.path)
            } else if (shouldAutoDownload) {
                setStatusLabel("Setting up Needle 3…")
                setAgentState(AgentVisualState.PROCESSING, "Setting up Needle 3 (35 MB)…")
                modelManager.downloadModel(Arq0nModelId.NEEDLE_3)
                    .onSuccess { model ->
                        needleEngine.loadModel(model.path)
                        updateActiveBrainLabel()
                    }
            }
            updateActiveBrainLabel()

            // 2. Auto-load or auto-download Qwen3-0.6B Q4_K_M (chat, 397 MB) sequentially
            if (qwenInstalled != null) {
                settingsStore.update {
                    it.copy(
                        engineMode = BrainEngineMode.NATIVE_LLM,
                        selectedModelPath = qwenInstalled.path,
                        selectedModelName = qwenInstalled.id.displayName,
                    )
                }
                qwenChat.loadModel(qwenInstalled.path, contextSize = settings.chatContextSize)
            } else if (shouldAutoDownload) {
                val needleReady = needleEngine.status.value == com.arq0n.android.service.NativeModelStatus.READY
                setStatusLabel(if (needleReady) "Ready • downloading Qwen3…" else "Setting up Qwen3-0.6B…")
                if (!needleReady) {
                    setAgentState(AgentVisualState.PROCESSING, "Setting up Qwen3-0.6B (397 MB)…")
                }
                modelManager.downloadModel(Arq0nModelId.QWEN3_CHAT)
                    .onSuccess { model ->
                        settingsStore.update {
                            it.copy(
                                engineMode = BrainEngineMode.NATIVE_LLM,
                                selectedModelPath = model.path,
                                selectedModelName = model.id.displayName,
                            )
                        }
                        qwenChat.loadModel(model.path, contextSize = settings.chatContextSize)
                    }
            }
            updateActiveBrainLabel()
            if (agentState.value == AgentVisualState.PROCESSING) {
                val anyReady = needleEngine.status.value == com.arq0n.android.service.NativeModelStatus.READY ||
                    qwenChat.status.value == com.arq0n.android.service.NativeModelStatus.READY
                setAgentState(
                    if (anyReady) AgentVisualState.IDLE else AgentVisualState.FAILED,
                    if (anyReady) "Tap the orb to speak" else "Check internet to finish setup",
                )
            }
        }
    }

    fun disconnect() {
        sessionClient.disconnect()
        setConnectionState(ConnectionStatus.DISCONNECTED, "Disconnected")
        setStatusLabel("Disconnected")
    }

    fun sendTextCommand(text: String, routineOnly: Boolean = false, spoken: Boolean = false) {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return
        _emergencyStopped.value = false
        eventLog.add(FeedKind.USER, trimmed, if (spoken) "spoken" else if (routineOnly) "routine" else "typed")

        val settings = settingsStore.state.value
        if (settings.offlineDemo) {
            activeInputJob?.cancel()
            visionCoordinator.changeDetector.bumpGeneration()
            activeInputJob = scope.launch {
                offlineBrain.handleInput(trimmed, settings.mode, routineOnly)
            }
        } else {
            if (_connectionStatus.value != ConnectionStatus.CONNECTED) {
                sessionClient.connect(settings.brainUrl)
            }
            sessionClient.sendInputText(trimmed, routineOnly = routineOnly, spoken = spoken)
        }
    }

    fun replyConfirm(confirmId: String, approved: Boolean) {
        _activeConfirm.value = null
        OverlayCompanionService.instance?.showConfirm(null)
        eventLog.add(FeedKind.SAFETY, if (approved) "Confirmed action" else "Denied action", confirmId)
        if (!settingsStore.state.value.offlineDemo) {
            sessionClient.sendConfirmReply(confirmId, approved)
        }
    }

    fun triggerEmergencyStop(scopeName: String = "escape") {
        _emergencyStopped.value = true
        eraseOverlay(null)
        setActiveConfirm(null)
        voiceManager.stopRecording(emitEnd = false)
        setAgentState(AgentVisualState.FAILED, "Emergency STOP active")
        setStatusLabel("STOPPED")
        eventLog.add(FeedKind.SAFETY, "Emergency STOP ($scopeName)", "All overlays cleared and actions halted.")
        if (!settingsStore.state.value.offlineDemo) {
            sessionClient.sendInputNack(scopeName)
            sessionClient.sendDrawEvent(kind = "cleared", by = "user")
        }
    }

    fun clearEmergencyStop() {
        _emergencyStopped.value = false
        setStatusLabel("Ready")
    }

    fun selectMode(mode: SessionMode) {
        settingsStore.update { it.copy(mode = mode) }
        eventLog.add(FeedKind.SYSTEM, "Mode: ${mode.label}", mode.description)
        if (_connectionStatus.value == ConnectionStatus.CONNECTED) {
            sessionClient.reconnectWithCurrentSettings()
        }
    }

    fun loadLaunchableApps(): List<InstalledAppItem> {
        val pm = app.packageManager
        val intent = android.content.Intent(android.content.Intent.ACTION_MAIN).apply {
            addCategory(android.content.Intent.CATEGORY_LAUNCHER)
        }
        return runCatching {
            pm.queryIntentActivities(intent, PackageManager.MATCH_ALL)
                .map {
                    InstalledAppItem(
                        packageName = it.activityInfo.packageName,
                        label = it.loadLabel(pm).toString(),
                    )
                }
                .filterNot { it.packageName == app.packageName }
                .distinctBy { it.packageName }
                .sortedBy { it.label.lowercase() }
        }.getOrDefault(emptyList())
    }
}
