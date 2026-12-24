package com.freefall.android.protocol

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

/**
 * Exact constants from Freefall protocol/freefall-protocol.v1.json.
 */
object FreefallProtocol {
    const val VERSION = "1"
    const val DEFAULT_ENDPOINT = "ws://127.0.0.1:8765/v1/session"

    val MODES = listOf("dry-run", "background", "drive", "guide")
    const val DEFAULT_MODE = "dry-run"

    val CAPABILITIES = listOf(
        "ax.query",
        "ax.elements",
        "live",
        "voice.out",
        "draw",
        "draw.visible",
        "routines",
    )

    val CLIENT_ERRORS = setOf(
        "stale_target",
        "no_frame_mapping",
        "no_target_app",
        "off_target_window",
        "off_target_element",
        "element_disabled",
        "background_focus",
        "bad_command",
        "draw_limit",
        "draw_secure_field",
        "draw_paused",
        "secure_field",
    )

    val OBSERVED_VIA = setOf(
        "ax-press",
        "ax-focus",
        "ax-insert",
        "ax-value",
        "ax-confirm",
        "pid-events",
        "hid-events",
        "dry-run",
        "noop",
        "overlay",
    )

    /**
     * Unmodified Freefall brain v1 schema accepts only macos | windows | linux.
     * Android runs on a Linux kernel without macOS cmd shortcuts, so we send "linux"
     * and map desktop key chords / touch verbs client-side.
     */
    const val WIRE_PLATFORM_FOR_ANDROID = "linux"

    const val CLIENT_NAME = "freefall-android/0.1.0"

    val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = false
        explicitNulls = false
    }

    val strictEncoder = Json {
        encodeDefaults = true
        explicitNulls = false
    }
}

@Serializable
enum class SessionMode(val wire: String, val label: String, val description: String) {
    @SerialName("dry-run")
    DRY_RUN("dry-run", "Dry Run", "Plans and previews actions without touching your screen."),

    @SerialName("guide")
    GUIDE("guide", "Guide", "Draws highlights, arrows, and answers. Never acts."),

    @SerialName("background")
    BACKGROUND("background", "Background", "Acts only on the bound Private-mode app via Accessibility."),

    @SerialName("drive")
    DRIVE("drive", "Drive", "Full-screen touch control with explicit safety confirmations.");

    companion object {
        fun fromWire(value: String): SessionMode =
            entries.firstOrNull { it.wire == value } ?: DRY_RUN
    }
}

@Serializable
data class Envelope(
    val type: String,
    val id: String,
    val session: String,
    val ts: Double,
    val data: JsonObject = JsonObject(emptyMap()),
)

@Serializable
data class DisplayInfo(
    val id: Int = 0,
    @SerialName("width_pt") val widthPt: Double,
    @SerialName("height_pt") val heightPt: Double,
    val scale: Double,
    val origin: List<Double> = listOf(0.0, 0.0),
)

@Serializable
data class Size2D(
    val w: Int,
    val h: Int,
)

@Serializable
data class SessionCreate(
    val client: String = FreefallProtocol.CLIENT_NAME,
    val displays: List<DisplayInfo>,
    val modes: List<String> = FreefallProtocol.MODES,
    val mode: String = FreefallProtocol.DEFAULT_MODE,
    @SerialName("input_backend") val inputBackend: String = "android-accessibility",
    @SerialName("target_app") val targetApp: String? = null,
    val capabilities: List<String> = FreefallProtocol.CAPABILITIES,
    @SerialName("drive_consent") val driveConsent: Boolean = false,
    val capture: String = "screen",
    val confirmations: Boolean = true,
    val platform: String = FreefallProtocol.WIRE_PLATFORM_FOR_ANDROID,
    @SerialName("app_notes") val appNotes: Boolean = false,
)

@Serializable
data class SessionCreated(
    val session: String,
    val brain: String,
    val provider: String? = null,
    val decider: String? = null,
    val stt: String? = null,
    val routines: Boolean = false,
    @SerialName("voice_local") val voiceLocal: Boolean = false,
)

@Serializable
data class InputTextAppend(
    val text: String,
    @SerialName("routine_only") val routineOnly: Boolean? = null,
    val replay: Boolean? = null,
    val spoken: Boolean? = null,
)

@Serializable
data class CommandTarget(
    val x: Double,
    val y: Double,
    val display: Int? = null,
)

@Serializable
data class CommandElementRef(
    val table: String,
    val n: Int,
)

@Serializable
data class CommandImage(
    val png: String,
    val width: Int? = null,
    val height: Int? = null,
)

@Serializable
data class WireCommand(
    @SerialName("cmd_id") val cmdId: String,
    val line: String,
    val seq: Int? = null,
    @SerialName("frame_seq") val frameSeq: Int? = null,
    val mode: String? = null,
    val target: CommandTarget? = null,
    val element: CommandElementRef? = null,
    @SerialName("ax_only") val axOnly: Boolean? = null,
    val confirmed: Boolean? = null,
    val image: CommandImage? = null,
)

@Serializable
data class CommandsPayload(
    val cmds: List<WireCommand>,
    val turn: String? = null,
    @SerialName("frame_seq") val frameSeq: Int? = null,
)

@Serializable
data class CommandResult(
    @SerialName("cmd_id") val cmdId: String,
    val ok: Boolean,
    val at: Double,
    val error: String? = null,
    val observed: JsonObject? = null,
)

@Serializable
data class CommandResultsPayload(
    val results: List<CommandResult>,
)

@Serializable
data class InputNack(
    val scope: String,
    @SerialName("cmd_ids") val cmdIds: List<String> = emptyList(),
    val released: List<String> = emptyList(),
)

@Serializable
data class ConfirmRequest(
    @SerialName("confirm_id") val confirmId: String,
    @SerialName("cmd_id") val cmdId: String? = null,
    val summary: String,
    @SerialName("countdown_s") val countdownS: Double,
)

@Serializable
data class ConfirmReply(
    @SerialName("confirm_id") val confirmId: String,
    val approved: Boolean,
)

@Serializable
data class InkDraw(
    val shape: String,
    val params: JsonObject = JsonObject(emptyMap()),
    val color: String? = null,
    @SerialName("ttl_ms") val ttlMs: Int? = null,
)

@Serializable
data class SayPayload(
    val text: String,
)

@Serializable
data class LabelUpdated(
    val label: String,
)

@Serializable
data class RoutineStep(
    val action: String,
    val role: String? = null,
    val label: String? = null,
    val word: Int? = null,
)

@Serializable
data class RoutinePlan(
    val request: String,
    val target: String,
    val steps: List<RoutineStep>,
)

@Serializable
data class RoutinesSetPayload(
    val routines: List<RoutinePlan>,
)

@Serializable
data class TaskUpdated(
    @SerialName("task_id") val taskId: JsonElement,
    val state: String,
    val title: String,
    val notes: String? = null,
    val routine: RoutinePlan? = null,
    val origin: String? = null,
)

@Serializable
data class FrameMeta(
    val seq: Int,
    val width: Int? = null,
    val height: Int? = null,
    val display: Int? = null,
    val scale: Double? = null,
    @SerialName("changed_rect") val changedRect: List<Int>? = null,
    val region: List<Int>? = null,
    val windows: Int? = null,
    val captured: Double? = null,
)

@Serializable
data class AXElementInfo(
    val n: Int? = null,
    val role: String,
    val title: String? = null,
    val label: String? = null,
    val placeholder: String? = null,
    val id: String? = null,
    val value: String? = null,
    val enabled: Boolean? = null,
    val help: String? = null,
    val ancestor: String? = null,
    val dialog: String? = null,
    val layer: String? = null,
    val x: Int,
    val y: Int,
    val w: Int,
    val h: Int,
)

@Serializable
data class AXElementsPayload(
    val table: String,
    @SerialName("frame_seq") val frameSeq: Int,
    val frame: Size2D,
    val elements: List<AXElementInfo> = emptyList(),
    val truncated: Boolean? = null,
    val unchanged: Boolean? = null,
)

@Serializable
data class AXQuery(
    @SerialName("query_id") val queryId: String,
    val app: String? = null,
)

@Serializable
data class AXResult(
    @SerialName("query_id") val queryId: String,
    val app: String? = null,
    val elements: List<AXElementInfo> = emptyList(),
    val windows: List<JsonObject> = emptyList(),
    val frame: Size2D? = null,
)

@Serializable
data class PointerState(
    val x: Double = 0.0,
    val y: Double = 0.0,
)

@Serializable
data class ClientStatePayload(
    val held: List<String> = emptyList(),
    @SerialName("frontmost_app") val frontmostApp: String? = null,
    @SerialName("frontmost_bundle") val frontmostBundle: String? = null,
    val pointer: PointerState = PointerState(),
    @SerialName("drive_consent") val driveConsent: Boolean? = null,
    @SerialName("ax_focus") val axFocus: JsonObject? = null,
    @SerialName("frames_held") val framesHeld: String? = null,
    @SerialName("frames_held_since") val framesHeldSince: Double? = null,
)

@Serializable
data class DrawEventPayload(
    val kind: String,
    val ids: List<String>? = null,
    val by: String? = null,
)

@Serializable
data class LiveStartPayload(
    val provider: String? = null,
    val speak: Boolean? = null,
)

@Serializable
data class LiveStatePayload(
    val on: Boolean,
    val provider: String? = null,
    val fps: Double? = null,
    @SerialName("audio_rate") val audioRate: Int? = null,
    val error: String? = null,
)

@Serializable
data class LiveTranscriptPayload(
    val role: String,
    val text: String,
    val final: Boolean? = null,
)

@Serializable
data class LiveActivityPayload(
    val who: String,
    val active: Boolean,
    val interrupted: Boolean? = null,
)

@Serializable
data class BrainErrorPayload(
    val code: String,
    val message: String,
    @SerialName("speech_fallback") val speechFallback: Boolean? = null,
)
