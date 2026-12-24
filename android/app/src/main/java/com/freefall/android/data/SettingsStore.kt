package com.freefall.android.data

import android.content.Context
import com.freefall.android.protocol.FreefallProtocol
import com.freefall.android.protocol.SessionMode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class ThemeMode(val wire: String, val label: String) {
    DARK("dark", "Dark"),
    LIGHT("light", "Light"),
    SYSTEM("system", "System");

    companion object {
        fun fromWire(value: String): ThemeMode =
            entries.firstOrNull { it.wire == value } ?: DARK
    }
}

enum class BrainEngineMode(val wire: String, val label: String, val description: String) {
    ON_DEVICE(
        "on-device",
        "Instant Rules",
        "Zero-model offline planner reading live UI elements. 0 MB download, instant.",
    ),
    NATIVE_LLM(
        "native-llm",
        "FunctionGemma",
        "Runs a small .litertlm model natively inside ARQ0N (CPU/GPU). Fully offline.",
    ),
    REMOTE_BRAIN(
        "remote-brain",
        "Remote Brain",
        "Optional WebSocket connection to an external protocol-v1 automation brain.",
    );

    companion object {
        fun fromWire(value: String): BrainEngineMode =
            entries.firstOrNull { it.wire == value } ?: ON_DEVICE
    }
}

data class FreefallSettings(
    val engineMode: BrainEngineMode = BrainEngineMode.ON_DEVICE,
    val themeMode: ThemeMode = ThemeMode.DARK,
    val brainUrl: String = FreefallProtocol.DEFAULT_ENDPOINT,
    val selectedModelPath: String? = null,
    val selectedModelName: String? = null,
    val useGpuBackend: Boolean = false,
    val mode: SessionMode = SessionMode.DRY_RUN,
    val privateMode: Boolean = false,
    val targetPackage: String? = null,
    val targetLabel: String? = null,
    val maxFrameWidth: Int = 1080,
    val hidePasswordManagers: Boolean = true,
    val visionOcrEnabled: Boolean = true,
    val protectOwnWindowSecure: Boolean = false,
    val speakReplies: Boolean = false,
    val consentAccepted: Boolean = false,
    val showFloatingCompanion: Boolean = true,
    val driveConsent: Boolean = false,
) {
    val captureMode: String get() = if (privateMode && !targetPackage.isNullOrBlank()) "app" else "screen"
    val offlineDemo: Boolean get() = engineMode != BrainEngineMode.REMOTE_BRAIN
}

class SettingsStore(context: Context) {
    private val prefs = context.getSharedPreferences("freefall_settings", Context.MODE_PRIVATE)

    private val _state = MutableStateFlow(load())
    val state: StateFlow<FreefallSettings> = _state.asStateFlow()

    private fun load(): FreefallSettings = FreefallSettings(
        engineMode = BrainEngineMode.fromWire(
            prefs.getString("engine_mode", BrainEngineMode.ON_DEVICE.wire) ?: BrainEngineMode.ON_DEVICE.wire
        ),
        themeMode = ThemeMode.fromWire(
            prefs.getString("theme_mode", ThemeMode.DARK.wire) ?: ThemeMode.DARK.wire
        ),
        brainUrl = prefs.getString("brain_url", FreefallProtocol.DEFAULT_ENDPOINT) ?: FreefallProtocol.DEFAULT_ENDPOINT,
        selectedModelPath = prefs.getString("selected_model_path", null),
        selectedModelName = prefs.getString("selected_model_name", null),
        useGpuBackend = prefs.getBoolean("use_gpu_backend", false),
        mode = SessionMode.fromWire(prefs.getString("mode", FreefallProtocol.DEFAULT_MODE) ?: FreefallProtocol.DEFAULT_MODE),
        privateMode = prefs.getBoolean("private_mode", false),
        targetPackage = prefs.getString("target_package", null),
        targetLabel = prefs.getString("target_label", null),
        maxFrameWidth = prefs.getInt("max_frame_width", 1080).coerceIn(480, 1920),
        hidePasswordManagers = prefs.getBoolean("hide_password_managers", true),
        visionOcrEnabled = prefs.getBoolean("vision_ocr_enabled", true),
        protectOwnWindowSecure = prefs.getBoolean("protect_own_window_secure", false),
        speakReplies = prefs.getBoolean("speak_replies", false),
        consentAccepted = prefs.getBoolean("consent_accepted", false),
        showFloatingCompanion = prefs.getBoolean("show_floating_companion", true),
        driveConsent = prefs.getBoolean("drive_consent", false),
    )

    fun update(transform: (FreefallSettings) -> FreefallSettings) {
        val transformed = transform(_state.value)
        val next = transformed.copy(
            maxFrameWidth = transformed.maxFrameWidth.coerceIn(480, 1920),
            brainUrl = transformed.brainUrl.trim(),
        )
        _state.value = next
        prefs.edit()
            .putString("engine_mode", next.engineMode.wire)
            .putString("theme_mode", next.themeMode.wire)
            .putString("brain_url", next.brainUrl)
            .putString("selected_model_path", next.selectedModelPath)
            .putString("selected_model_name", next.selectedModelName)
            .putBoolean("use_gpu_backend", next.useGpuBackend)
            .putString("mode", next.mode.wire)
            .putBoolean("private_mode", next.privateMode)
            .putString("target_package", next.targetPackage)
            .putString("target_label", next.targetLabel)
            .putInt("max_frame_width", next.maxFrameWidth)
            .putBoolean("hide_password_managers", next.hidePasswordManagers)
            .putBoolean("vision_ocr_enabled", next.visionOcrEnabled)
            .putBoolean("protect_own_window_secure", next.protectOwnWindowSecure)
            .putBoolean("speak_replies", next.speakReplies)
            .putBoolean("consent_accepted", next.consentAccepted)
            .putBoolean("show_floating_companion", next.showFloatingCompanion)
            .putBoolean("drive_consent", next.driveConsent)
            .apply()
    }
}
