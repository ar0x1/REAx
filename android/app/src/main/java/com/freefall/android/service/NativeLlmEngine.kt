package com.freefall.android.service

import android.content.Context
import com.freefall.android.protocol.AXElementInfo
import com.freefall.android.protocol.CommandParser
import com.freefall.android.protocol.OnDevicePlanner
import com.freefall.android.protocol.ParsedCommand
import com.freefall.android.protocol.SessionMode
import com.freefall.android.vision.ScreenContext
import com.freefall.android.vision.ScreenContextBuilder
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.SamplerConfig
import com.google.ai.edge.litertlm.Tool
import com.google.ai.edge.litertlm.ToolParam
import com.google.ai.edge.litertlm.ToolSet
import com.google.ai.edge.litertlm.tool
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

enum class NativeModelStatus {
    UNLOADED,
    LOADING,
    READY,
    ERROR,
}

/**
 * LiteRT-LM @Tool declarations for structured tool-calling models (e.g. FunctionGemma 270M).
 *
 * IMPORTANT: these methods only enqueue Freefall protocol command strings;
 * every action still passes through `CommandParser` -> `SafetyGate` -> Accessibility.
 */
class FreefallActionTools(
    private val queue: MutableList<String>,
    private val frameW: Int,
    private val frameH: Int,
) : ToolSet {

    @Tool(description = "Tap or press a visible UI element by its #N Accessibility index (preferred when ax=#N is shown).")
    fun tapElement(
        @ToolParam(description = "1-based Accessibility element number (ax=#N).") index: Int,
    ): Map<String, Any> {
        queue.add("press #$index")
        return mapOf("queued" to "press #$index")
    }

    @Tool(description = "Tap a visible OCR or visual element at screen center coordinates (x, y) when no Accessibility index is available.")
    fun tapAtCoordinates(
        @ToolParam(description = "Screen X coordinate in pixels.") x: Int,
        @ToolParam(description = "Screen Y coordinate in pixels.") y: Int,
        @ToolParam(description = "Short label describing the visual target.") label: String = "target",
    ): Map<String, Any> {
        val cmd = "click $x $y"
        queue.add(cmd)
        return mapOf("queued" to cmd, "label" to label)
    }

    @Tool(description = "Type text into an editable text field by its #N index.")
    fun typeIntoElement(
        @ToolParam(description = "1-based element number of the text_field.") index: Int,
        @ToolParam(description = "Text to enter into the field.") text: String,
    ): Map<String, Any> {
        val escaped = text.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n")
        val cmd = "type #$index \"$escaped\""
        queue.add(cmd)
        return mapOf("queued" to cmd)
    }

    @Tool(description = "Open an installed Android app by name.")
    fun openApp(
        @ToolParam(description = "App name, e.g. Settings, Chrome, Camera.") name: String,
    ): Map<String, Any> {
        val escaped = name.replace("\\", "\\\\").replace("\"", "\\\"")
        val cmd = "open \"$escaped\""
        queue.add(cmd)
        return mapOf("queued" to cmd)
    }

    @Tool(description = "Scroll the screen in a direction: down, up, left, or right.")
    fun scrollScreen(
        @ToolParam(description = "Direction: down, up, left, or right.") direction: String,
    ): Map<String, Any> {
        val cx = frameW / 2
        val cy = frameH / 2
        val dy = (frameH * 0.42).toInt().coerceAtLeast(240)
        val dx = (frameW * 0.55).toInt().coerceAtLeast(240)
        val cmd = when (direction.lowercase()) {
            "up" -> "scroll $cx $cy 0 -$dy"
            "left" -> "scroll $cx $cy -$dx 0"
            "right" -> "scroll $cx $cy $dx 0"
            else -> "scroll $cx $cy 0 $dy"
        }
        queue.add(cmd)
        return mapOf("queued" to cmd)
    }

    @Tool(description = "Trigger a system navigation key: back, home, recents, or notifications.")
    fun systemAction(
        @ToolParam(description = "One of: back, home, recents, notifications.") action: String,
    ): Map<String, Any> {
        val normalized = when (action.lowercase()) {
            "home", "recents", "notifications" -> action.lowercase()
            else -> "back"
        }
        val cmd = "press $normalized"
        queue.add(cmd)
        return mapOf("queued" to cmd)
    }

    @Tool(description = "Highlight an area on screen in Guide mode without tapping it.")
    fun highlightBox(
        @ToolParam(description = "Left X in frame pixels.") x: Int,
        @ToolParam(description = "Top Y in frame pixels.") y: Int,
        @ToolParam(description = "Width in frame pixels.") w: Int,
        @ToolParam(description = "Height in frame pixels.") h: Int,
        @ToolParam(description = "Short label to display.") label: String = "Target",
    ): Map<String, Any> {
        val escaped = label.take(40).replace("\\", "\\\\").replace("\"", "\\\"")
        val cmd = "box $x $y ${w.coerceAtLeast(36)} ${h.coerceAtLeast(36)} \"$escaped\" color=cyan keep"
        queue.add(cmd)
        return mapOf("queued" to cmd)
    }

    @Tool(description = "Reply briefly to the user.")
    fun reply(
        @ToolParam(description = "Short message for the user.") message: String,
    ): Map<String, Any> {
        val escaped = message.take(200).replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n")
        val cmd = "say \"$escaped\""
        queue.add(cmd)
        return mapOf("queued" to cmd)
    }
}

/**
 * Fully native in-process LLM runner powered by Google AI Edge LiteRT-LM.
 *
 * Supports:
 * - Structured `@Tool` calling (ideal for FunctionGemma 270M & LFM2.5-350M)
 * - Plain-text Freefall line-command parsing fallback (for small text models like SmolLM2 135M)
 * - CPU or GPU execution, zero Termux, zero server, zero internet.
 */
class NativeLlmEngine(private val context: Context) {
    private val mutex = Mutex()
    private var engine: Engine? = null
    private var loadedPath: String? = null
    private var loadedUseGpu: Boolean = false

    private val _status = MutableStateFlow(NativeModelStatus.UNLOADED)
    val status: StateFlow<NativeModelStatus> = _status.asStateFlow()

    private val _statusMessage = MutableStateFlow("No model loaded")
    val statusMessage: StateFlow<String> = _statusMessage.asStateFlow()

    suspend fun loadModel(modelPath: String, useGpu: Boolean): Result<Unit> = withContext(Dispatchers.IO) {
        mutex.withLock {
            val file = File(modelPath)
            if (!file.exists() || !file.isFile) {
                _status.value = NativeModelStatus.ERROR
                _statusMessage.value = "Model file missing"
                return@withContext Result.failure(IllegalArgumentException("Model file not found: $modelPath"))
            }

            if (engine != null && loadedPath == modelPath && loadedUseGpu == useGpu) {
                _status.value = NativeModelStatus.READY
                return@withContext Result.success(Unit)
            }

            closeInternal()
            _status.value = NativeModelStatus.LOADING
            _statusMessage.value = "Loading ${file.name}…"

            runCatching {
                val config = EngineConfig(
                    modelPath = modelPath,
                    backend = if (useGpu) Backend.GPU() else Backend.CPU(),
                    cacheDir = context.cacheDir.path,
                )
                val created = Engine(config)
                created.initialize()
                engine = created
                loadedPath = modelPath
                loadedUseGpu = useGpu
                _status.value = NativeModelStatus.READY
                _statusMessage.value = "Loaded ${file.name} (${if (useGpu) "GPU" else "CPU"})"
            }.onFailure { err ->
                closeInternal()
                _status.value = NativeModelStatus.ERROR
                _statusMessage.value = "Load failed: ${err.message ?: "unknown error"}"
            }
        }
    }

    suspend fun planCommands(
        request: String,
        mode: SessionMode,
        elements: List<AXElementInfo>,
        frameW: Int,
        frameH: Int,
    ): List<String>? = planInternal(
        request = request,
        mode = mode,
        screenSummary = OnDevicePlanner.formatElementPrompt(elements, maxItems = 35),
        frameW = frameW,
        frameH = frameH,
    )

    /**
     * Plans actions from the unified Accessibility + OCR + LiteRT visual [ScreenContext].
     * Sends compact structured element info only — NEVER raw screenshots.
     */
    suspend fun planCommandsFromVision(
        request: String,
        mode: SessionMode,
        screenContext: ScreenContext,
    ): List<String>? = planInternal(
        request = request,
        mode = mode,
        screenSummary = ScreenContextBuilder.toCompactPrompt(screenContext, maxItems = 40),
        frameW = screenContext.screen.width,
        frameH = screenContext.screen.height,
    )

    private suspend fun planInternal(
        request: String,
        mode: SessionMode,
        screenSummary: String,
        frameW: Int,
        frameH: Int,
    ): List<String>? = withContext(Dispatchers.IO) {
        mutex.withLock {
            val activeEngine = engine ?: return@withContext null
            val toolQueue = mutableListOf<String>()

            val systemInstruction = buildString {
                appendLine("You are Freefall running natively offline on Android (${frameW}x${frameH}, mode=${mode.wire}).")
                appendLine("Use the provided tools to act on the user's request, or output one Freefall command per line:")
                appendLine("press #N | click X Y | type #N \"text\" | scroll X Y DX DY | open \"App\" | press back|home|recents | say \"reply\"")
                appendLine("Prefer tapElement(index) when ax=#N is present; use tapAtCoordinates(x, y) for ocr/visual-only elements.")
                appendLine("Never interact with [PASSWORD HIDDEN] elements.")
            }

            val prompt = buildString {
                appendLine("Request: $request")
                appendLine("Unified screen elements:")
                appendLine(screenSummary)
            }

            // 1. Try native LiteRT-LM @Tool calling (best for FunctionGemma 270M).
            val toolConfig = ConversationConfig(
                systemInstruction = Contents.of(systemInstruction),
                tools = listOf(tool(FreefallActionTools(toolQueue, frameW, frameH))),
                samplerConfig = SamplerConfig(topK = 20, topP = 0.9, temperature = 0.15),
            )

            val toolAttemptText = runCatching {
                activeEngine.createConversation(toolConfig).use { conversation ->
                    conversation.sendMessage(prompt).toString()
                }
            }.getOrNull()

            if (toolQueue.isNotEmpty()) {
                return@withContext toolQueue.take(8)
            }

            // 2. If the model returned plain-text commands (e.g. SmolLM2 / Gemma / LFM), parse them.
            val rawText = toolAttemptText ?: runCatching {
                val plainConfig = ConversationConfig(
                    systemInstruction = Contents.of(systemInstruction),
                    samplerConfig = SamplerConfig(topK = 20, topP = 0.9, temperature = 0.2),
                )
                activeEngine.createConversation(plainConfig).use { conversation ->
                    conversation.sendMessage(prompt).toString()
                }
            }.getOrNull() ?: return@withContext null

            val parsedLines = rawText.lines()
                .map { it.trim().removePrefix("- ").trim('`') }
                .filter { line ->
                    line.isNotEmpty() &&
                        !line.startsWith("```") &&
                        CommandParser.parse(line).let { it !is ParsedCommand.Noop && it !is ParsedCommand.Invalid }
                }
                .take(8)

            parsedLines.ifEmpty { null }
        }
    }

    suspend fun unload() = withContext(Dispatchers.IO) {
        mutex.withLock {
            closeInternal()
            _status.value = NativeModelStatus.UNLOADED
            _statusMessage.value = "No model loaded"
        }
    }

    private fun closeInternal() {
        runCatching { engine?.close() }
        engine = null
        loadedPath = null
    }
}
