package com.arq0n.android.service

import com.arq0n.android.data.AgentVisualState
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
enum class AvatarCorner(val wire: String, val label: String) {
    BOTTOM_RIGHT("bottom_right", "Bottom right"),
    BOTTOM_LEFT("bottom_left", "Bottom left"),
    TOP_RIGHT("top_right", "Top right"),
    TOP_LEFT("top_left", "Top left");

    val isRight: Boolean get() = this == BOTTOM_RIGHT || this == TOP_RIGHT
    val isBottom: Boolean get() = this == BOTTOM_RIGHT || this == BOTTOM_LEFT

    companion object {
        fun fromWire(value: String?): AvatarCorner =
            entries.firstOrNull { it.wire == value } ?: BOTTOM_RIGHT
    }
}

@Serializable
data class SpriteAnimationSpec(
    val row: Int,
    val frames: Int = 6,
    val fps: Int = 10,
    val loop: Boolean = true,
    val next: String? = null,
)

data class SpriteCell(
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int,
)

@Serializable
data class SpriteAvatarConfig(
    val version: Int = 1,
    val character: String = "ar0x-chibi",
    val spriteResource: String = "arq0n_avatar_sheet",
    val frameWidth: Int = 192,
    val frameHeight: Int = 192,
    val columns: Int = 6,
    val rows: Int = 10,
    val defaultCorner: String = "bottom_right",
    val accentColor: String = "#A78BFA",
    val confirmColor: String = "#E5A024",
    val states: Map<String, SpriteAnimationSpec> = defaultStates(),
) {
    fun specFor(stateName: String): SpriteAnimationSpec =
        states[stateName] ?: states[STATE_IDLE] ?: SpriteAnimationSpec(row = 1, frames = 6, fps = 7, loop = true)

    fun cellFor(spec: SpriteAnimationSpec, frameIndex: Int): SpriteCell {
        val safeCols = columns.coerceAtLeast(1)
        val safeRows = rows.coerceAtLeast(1)
        val safeFrames = spec.frames.coerceIn(1, safeCols)
        val safeRow = spec.row.coerceIn(0, safeRows - 1)
        val col = ((frameIndex % safeFrames) + safeFrames) % safeFrames
        val left = col * frameWidth
        val top = safeRow * frameHeight
        return SpriteCell(
            left = left,
            top = top,
            right = left + frameWidth,
            bottom = top + frameHeight,
        )
    }

    fun frameDelayMs(spec: SpriteAnimationSpec): Long =
        (1000L / spec.fps.coerceIn(1, 30))

    companion object {
        const val STATE_PEEK_IN = "PEEK_IN"
        const val STATE_IDLE = "IDLE"
        const val STATE_TAP_CUTE_1 = "TAP_CUTE_1"
        const val STATE_TAP_CUTE_2 = "TAP_CUTE_2"
        const val STATE_LISTENING = "LISTENING"
        const val STATE_PROCESSING = "PROCESSING"
        const val STATE_THINKING = "THINKING"
        const val STATE_EXECUTING = "EXECUTING"
        const val STATE_AWAITING_CONFIRM = "AWAITING_CONFIRM"
        const val STATE_COMPLETED = "COMPLETED"
        const val STATE_FAILED = "FAILED"
        const val STATE_TUCK_OUT = "TUCK_OUT"

        private val json = Json {
            ignoreUnknownKeys = true
            isLenient = true
        }

        fun stateNameFor(agentState: AgentVisualState, emergencyStopped: Boolean = false): String =
            if (emergencyStopped) {
                STATE_FAILED
            } else {
                when (agentState) {
                    AgentVisualState.IDLE -> STATE_IDLE
                    AgentVisualState.LISTENING -> STATE_LISTENING
                    AgentVisualState.PROCESSING -> STATE_PROCESSING
                    AgentVisualState.THINKING -> STATE_THINKING
                    AgentVisualState.EXECUTING -> STATE_EXECUTING
                    AgentVisualState.AWAITING_CONFIRM -> STATE_AWAITING_CONFIRM
                    AgentVisualState.COMPLETED -> STATE_COMPLETED
                    AgentVisualState.FAILED -> STATE_FAILED
                }
            }

        fun parse(rawJson: String): SpriteAvatarConfig =
            runCatching { json.decodeFromString<SpriteAvatarConfig>(rawJson) }
                .getOrElse { default() }

        fun default(): SpriteAvatarConfig = SpriteAvatarConfig(states = defaultStates())

        fun defaultStates(): Map<String, SpriteAnimationSpec> = mapOf(
            STATE_PEEK_IN to SpriteAnimationSpec(row = 0, frames = 6, fps = 12, loop = false, next = STATE_LISTENING),
            STATE_IDLE to SpriteAnimationSpec(row = 1, frames = 6, fps = 7, loop = true),
            STATE_TAP_CUTE_1 to SpriteAnimationSpec(row = 2, frames = 6, fps = 12, loop = false, next = STATE_IDLE),
            STATE_TAP_CUTE_2 to SpriteAnimationSpec(row = 3, frames = 6, fps = 12, loop = false, next = STATE_IDLE),
            STATE_LISTENING to SpriteAnimationSpec(row = 4, frames = 6, fps = 10, loop = true),
            STATE_PROCESSING to SpriteAnimationSpec(row = 5, frames = 6, fps = 10, loop = true),
            STATE_THINKING to SpriteAnimationSpec(row = 5, frames = 6, fps = 9, loop = true),
            STATE_EXECUTING to SpriteAnimationSpec(row = 6, frames = 6, fps = 12, loop = true),
            STATE_AWAITING_CONFIRM to SpriteAnimationSpec(row = 7, frames = 6, fps = 8, loop = true),
            STATE_COMPLETED to SpriteAnimationSpec(row = 8, frames = 6, fps = 12, loop = false, next = STATE_IDLE),
            STATE_FAILED to SpriteAnimationSpec(row = 9, frames = 6, fps = 6, loop = true),
            STATE_TUCK_OUT to SpriteAnimationSpec(row = 9, frames = 6, fps = 8, loop = false),
        )
    }
}
