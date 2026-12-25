package com.arq0n.android.data

import android.content.Context
import com.arq0n.android.protocol.Arq0nProtocol
import com.arq0n.android.protocol.SessionMode
import com.arq0n.android.service.AvatarCorner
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
        "Needle 3 + Qwen3-0.6B",
        "Needle 3 for actions, Qwen3-0.6B for chat.",
    ),
    NATIVE_LLM(
        "native-llm",
        "Needle 3 + Qwen3-0.6B",
        "Runs Needle 3 (actions) and Qwen3-0.6B Q4_K_M (chat) offline on-device.",
    ),
    REMOTE_BRAIN(
        "remote-brain",
        "Needle 3 + Qwen3-0.6B",
        "Legacy compatibility alias.",
    );

    companion object {
        fun fromWire(value: String): BrainEngineMode = NATIVE_LLM
    }
}

data class Arq0nSettings(
    val engineMode: BrainEngineMode = BrainEngineMode.NATIVE_LLM,
    val themeMode: ThemeMode = ThemeMode.DARK,
    val brainUrl: String = Arq0nProtocol.DEFAULT_ENDPOINT,
    val selectedModelPath: String? = null,
    val selectedModelName: String? = null,
    val useGpuBackend: Boolean = false,
    val chatContextSize: Int = 2048,
    val mode: SessionMode = SessionMode.DRY_RUN,
    val privateMode: Boolean = false,
    val targetPackage: String? = null,
    val targetLabel: String? = null,
    val maxFrameWidth: Int = 1080,
    val hidePasswordManagers: Boolean = true,
    val visionOcrEnabled: Boolean = true,
    val protectOwnWindowSecure: Boolean = false,
    val speakReplies: Boolean = true,
    val consentAccepted: Boolean = false,
    val showFloatingCompanion: Boolean = true,
    val driveConsent: Boolean = false,
    val wakeWordEnabled: Boolean = false,
    val avatarCorner: AvatarCorner = AvatarCorner.BOTTOM_RIGHT,
    val avatarSizeDp: Int = 84,
    val avatarAutoTuckSec: Int = 15,
) {
    val captureMode: String get() = if (privateMode && !targetPackage.isNullOrBlank()) "app" else "screen"
    val offlineDemo: Boolean get() = true
}

class SettingsStore(context: Context) {
    private val prefs = context.getSharedPreferences("arq0n_settings", Context.MODE_PRIVATE)

    private val _state = MutableStateFlow(load())
    val state: StateFlow<Arq0nSettings> = _state.asStateFlow()

    private fun load(): Arq0nSettings = Arq0nSettings(
        engineMode = BrainEngineMode.fromWire(
            prefs.getString("engine_mode", BrainEngineMode.ON_DEVICE.wire) ?: BrainEngineMode.ON_DEVICE.wire
        ),
        themeMode = ThemeMode.fromWire(
            prefs.getString("theme_mode", ThemeMode.DARK.wire) ?: ThemeMode.DARK.wire
        ),
        brainUrl = prefs.getString("brain_url", Arq0nProtocol.DEFAULT_ENDPOINT) ?: Arq0nProtocol.DEFAULT_ENDPOINT,
        selectedModelPath = prefs.getString("selected_model_path", null),
        selectedModelName = prefs.getString("selected_model_name", null),
        useGpuBackend = prefs.getBoolean("use_gpu_backend", false),
        chatContextSize = prefs.getInt("chat_context_size", 2048).let { if (it >= 4096) 4096 else 2048 },
        mode = SessionMode.fromWire(prefs.getString("mode", Arq0nProtocol.DEFAULT_MODE) ?: Arq0nProtocol.DEFAULT_MODE),
        privateMode = prefs.getBoolean("private_mode", false),
        targetPackage = prefs.getString("target_package", null),
        targetLabel = prefs.getString("target_label", null),
        maxFrameWidth = prefs.getInt("max_frame_width", 1080).coerceIn(480, 1920),
        hidePasswordManagers = prefs.getBoolean("hide_password_managers", true),
        visionOcrEnabled = prefs.getBoolean("vision_ocr_enabled", true),
        protectOwnWindowSecure = prefs.getBoolean("protect_own_window_secure", false),
        speakReplies = prefs.getBoolean("speak_replies", true),
        consentAccepted = prefs.getBoolean("consent_accepted", false),
        showFloatingCompanion = prefs.getBoolean("show_floating_companion", true),
        driveConsent = prefs.getBoolean("drive_consent", false),
        wakeWordEnabled = prefs.getBoolean("wake_word_enabled", false),
        avatarCorner = AvatarCorner.fromWire(prefs.getString("avatar_corner", AvatarCorner.BOTTOM_RIGHT.wire)),
        avatarSizeDp = prefs.getInt("avatar_size_dp", 84).coerceIn(64, 128),
        avatarAutoTuckSec = prefs.getInt("avatar_auto_tuck_sec", 15).coerceIn(0, 60),
    )

    fun update(transform: (Arq0nSettings) -> Arq0nSettings) {
        val transformed = transform(_state.value)
        val next = transformed.copy(
            maxFrameWidth = transformed.maxFrameWidth.coerceIn(480, 1920),
            chatContextSize = if (transformed.chatContextSize >= 4096) 4096 else 2048,
            brainUrl = transformed.brainUrl.trim(),
            avatarSizeDp = transformed.avatarSizeDp.coerceIn(64, 128),
            avatarAutoTuckSec = transformed.avatarAutoTuckSec.coerceIn(0, 60),
        )
        _state.value = next
        prefs.edit()
            .putString("engine_mode", next.engineMode.wire)
            .putString("theme_mode", next.themeMode.wire)
            .putString("brain_url", next.brainUrl)
            .putString("selected_model_path", next.selectedModelPath)
            .putString("selected_model_name", next.selectedModelName)
            .putBoolean("use_gpu_backend", next.useGpuBackend)
            .putInt("chat_context_size", next.chatContextSize)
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
            .putBoolean("wake_word_enabled", next.wakeWordEnabled)
            .putString("avatar_corner", next.avatarCorner.wire)
            .putInt("avatar_size_dp", next.avatarSizeDp)
            .putInt("avatar_auto_tuck_sec", next.avatarAutoTuckSec)
            .apply()
    }
}
