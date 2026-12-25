package com.arq0n.android.service

import com.arq0n.android.protocol.SessionMode
import com.arq0n.android.vision.ScreenContext
import com.arq0n.android.vision.ScreenContextBuilder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File

data class NeedleDecision(
    val lines: List<String>,
    val suppressedLines: List<String>,
    val confidence: Double?,
)

/**
 * On-device Needle 3 engine (Cactus Compute, Apache-2.0, ~35 MB `.cact`).
 * Fast, grammar-constrained JSON tool calling with calibrated confidence gating:
 * - Needle 3 handles ALL tool calls and phone actions.
 * - Normal conversation / Q&A is handled separately by Qwen3-0.6B Q4_K_M (non-thinking mode).
 */
class Needle3Engine {
    companion object {
        const val HIGH_CONFIDENCE_THRESHOLD = 0.70
        const val LOW_CONFIDENCE_THRESHOLD = 0.40

        private val libLoaded: Boolean = runCatching {
            System.loadLibrary("arq0n_needle")
            true
        }.getOrDefault(false)

        private val json = Json { ignoreUnknownKeys = true }

        /**
         * Compact, plain-named tools following Needle 3 tool design guidance
         * (no shared prefixes, explicit types, regex triggers for grounding).
         */
        val TOOLS_JSON = """
            [
              {
                "name": "tap_element",
                "description": "Tap a visible UI element using its Accessibility index number (#N).",
                "parameters": {
                  "type": "object",
                  "properties": {
                    "index": { "type": "integer", "description": "Element number N from ax=#N" }
                  },
                  "required": ["index"]
                },
                "triggers": ["\\b(tap|press|click|select|hit|toggle|enable|disable|turn on|turn off|daba|dabao|daba de)\\b"]
              },
              {
                "name": "tap_screen",
                "description": "Tap a visible OCR or visual target at screen pixel coordinates (x, y).",
                "parameters": {
                  "type": "object",
                  "properties": {
                    "x": { "type": "integer", "description": "Screen X coordinate" },
                    "y": { "type": "integer", "description": "Screen Y coordinate" },
                    "label": { "type": "string", "description": "Short label of the target" }
                  },
                  "required": ["x", "y"]
                }
              },
              {
                "name": "type_text",
                "description": "Type text into an editable field by its element number (#N).",
                "parameters": {
                  "type": "object",
                  "properties": {
                    "index": { "type": "integer", "description": "Element number of the text field" },
                    "text": { "type": "string", "description": "Text to type" }
                  },
                  "required": ["index", "text"]
                },
                "triggers": ["\\b(type|write|enter|input|search for|likh|likho|likh de)\\b"]
              },
              {
                "name": "open_app",
                "description": "Open an installed Android app by name.",
                "parameters": {
                  "type": "object",
                  "properties": {
                    "name": { "type": "string", "description": "App name like Settings, Chrome, Camera, WhatsApp" }
                  },
                  "required": ["name"]
                },
                "triggers": ["\\b(open|launch|start|khol|kholo|chala|chalao|nikal|nikalo)\\b"]
              },
              {
                "name": "scroll",
                "description": "Scroll the current screen in a direction.",
                "parameters": {
                  "type": "object",
                  "properties": {
                    "direction": { "type": "string", "enum": ["down", "up", "left", "right"] }
                  },
                  "required": ["direction"]
                },
                "triggers": ["\\b(scroll|swipe|neeche|niche|upar|down|up)\\b"]
              },
              {
                "name": "navigate",
                "description": "Trigger an Android system navigation action.",
                "parameters": {
                  "type": "object",
                  "properties": {
                    "action": { "type": "string", "enum": ["back", "home", "recents", "notifications"] }
                  },
                  "required": ["action"]
                },
                "triggers": ["\\b(go back|back|home|recents|notifications|recent apps|piche|peeche|wapas|vapas)\\b"]
              },
              {
                "name": "highlight",
                "description": "Draw a guide box around an element without tapping it.",
                "parameters": {
                  "type": "object",
                  "properties": {
                    "x": { "type": "integer" },
                    "y": { "type": "integer" },
                    "w": { "type": "integer" },
                    "h": { "type": "integer" },
                    "label": { "type": "string" }
                  },
                  "required": ["x", "y", "w", "h"]
                }
              },
              {
                "name": "reply",
                "description": "Speak or show a brief answer about what is on screen.",
                "parameters": {
                  "type": "object",
                  "properties": {
                    "message": { "type": "string", "description": "Short helpful reply" }
                  },
                  "required": ["message"]
                }
              }
            ]
        """.trimIndent()
    }

    private external fun nativeHasEngine(): Boolean
    private external fun nativeLoad(modelPath: String, threads: Int): String
    private external fun nativeInit(systemPrompt: String, toolsJson: String): String
    private external fun nativeComplete(prompt: String, maxNewTokens: Int): String

    private val mutex = Mutex()
    private var initializedMode: String? = null
    private var initializedSize: String? = null

    private val _status = MutableStateFlow(NativeModelStatus.UNLOADED)
    val status: StateFlow<NativeModelStatus> = _status.asStateFlow()

    private val _statusMessage = MutableStateFlow("Not downloaded")
    val statusMessage: StateFlow<String> = _statusMessage.asStateFlow()

    fun isEngineAvailable(): Boolean = libLoaded && runCatching { nativeHasEngine() }.getOrDefault(false)

    suspend fun loadModel(modelPath: String, threads: Int = 4): Result<Unit> = withContext(Dispatchers.IO) {
        mutex.withLock {
            if (!libLoaded) {
                _status.value = NativeModelStatus.ERROR
                _statusMessage.value = "Native engine unavailable"
                return@withContext Result.failure(IllegalStateException("libarq0n_needle not loaded"))
            }
            if (!nativeHasEngine()) {
                _status.value = NativeModelStatus.ERROR
                _statusMessage.value = "Engine not bundled in this build"
                return@withContext Result.failure(IllegalStateException("libcactus.a not bundled"))
            }
            val file = File(modelPath)
            if (!file.exists() || file.length() == 0L) {
                _status.value = NativeModelStatus.ERROR
                _statusMessage.value = "File missing"
                return@withContext Result.failure(IllegalArgumentException("Missing $modelPath"))
            }

            _status.value = NativeModelStatus.LOADING
            _statusMessage.value = "Loading Needle 3…"
            val res = nativeLoad(modelPath, threads)
            if (res == "OK") {
                initializedMode = null
                initializedSize = null
                _status.value = NativeModelStatus.READY
                _statusMessage.value = "Ready"
                Result.success(Unit)
            } else {
                _status.value = NativeModelStatus.ERROR
                _statusMessage.value = res.removePrefix("ERROR: ").trim()
                Result.failure(IllegalStateException(res))
            }
        }
    }

    suspend fun unload() = withContext(Dispatchers.IO) {
        mutex.withLock {
            initializedMode = null
            initializedSize = null
            _status.value = NativeModelStatus.UNLOADED
            _statusMessage.value = "Not loaded"
        }
    }

    /**
     * Runs Needle 3 over structured screen elements (NEVER raw screenshots).
     * Returns structured command lines plus calibrated confidence score.
     */
    suspend fun planCommandsFromVision(
        request: String,
        mode: SessionMode,
        screenContext: ScreenContext,
    ): NeedleDecision? = withContext(Dispatchers.IO) {
        mutex.withLock {
            if (_status.value != NativeModelStatus.READY || !isEngineAvailable()) return@withContext null

            val w = screenContext.screen.width
            val h = screenContext.screen.height
            val sizeKey = "${w}x${h}"
            if (initializedMode != mode.wire || initializedSize != sizeKey) {
                val sys = "ARQ0N Android automation. Screen: ${w}x${h}. Mode: ${mode.wire}. " +
                    "Prefer tap_element(index) for ax=#N items. Use tap_screen(x,y) for ocr/visual-only items. " +
                    "Never touch [PASSWORD HIDDEN] elements."
                val initRes = nativeInit(sys, TOOLS_JSON)
                if (initRes != "OK") return@withContext null
                initializedMode = mode.wire
                initializedSize = sizeKey
            }

            val prompt = if (screenContext.elements.isNotEmpty()) {
                val summary = ScreenContextBuilder.toCompactPrompt(screenContext, maxItems = 24)
                "$request\nScreen elements:\n$summary"
            } else {
                request
            }
            val raw = runCatching { nativeComplete(prompt, 192) }.getOrNull() ?: return@withContext null
            android.util.Log.d("Arq0nNeedle", "raw=${raw.take(400)}")

            val parsed = parseDecision(raw, w, h)
            if (parsed == null) {
                android.util.Log.w("Arq0nNeedle", "Needle 3 parse failed or returned error: ${raw.take(240)}")
            }
            parsed
        }
    }

    internal fun parseDecision(rawJson: String, frameW: Int, frameH: Int): NeedleDecision? {
        val obj = runCatching { json.parseToJsonElement(rawJson).jsonObject }.getOrNull() ?: return null
        if (obj.containsKey("error")) return null

        val confidence = obj["confidence"]?.let { el ->
            if (el is JsonPrimitive && !el.isString) el.doubleOrNull else null
        }

        val calls = mapCalls(obj["function_calls"], frameW, frameH)
        val suppressed = mapCalls(obj["suppressed_calls"], frameW, frameH)
        return NeedleDecision(lines = calls, suppressedLines = suppressed, confidence = confidence)
    }

    private fun mapCalls(element: JsonElement?, frameW: Int, frameH: Int): List<String> {
        val arr: JsonArray = runCatching { element?.jsonArray }.getOrNull() ?: return emptyList()
        val out = mutableListOf<String>()
        for (item in arr) {
            val call = runCatching { item.jsonObject }.getOrNull() ?: continue
            val name = call["name"]?.jsonPrimitive?.contentOrNull ?: continue
            val args: JsonObject = runCatching { call["arguments"]?.jsonObject }.getOrNull() ?: JsonObject(emptyMap())
            val cmd = toolCallToCommand(name, args, frameW, frameH)
            if (cmd != null) out.add(cmd)
        }
        return out.take(8)
    }

    private fun toolCallToCommand(name: String, args: JsonObject, frameW: Int, frameH: Int): String? {
        return when (name) {
            "tap_element" -> {
                val idx = args["index"]?.jsonPrimitive?.intOrNull ?: return null
                "press #$idx"
            }
            "tap_screen" -> {
                val x = args["x"]?.jsonPrimitive?.intOrNull ?: return null
                val y = args["y"]?.jsonPrimitive?.intOrNull ?: return null
                "click $x $y"
            }
            "type_text" -> {
                val idx = args["index"]?.jsonPrimitive?.intOrNull ?: return null
                val text = args["text"]?.jsonPrimitive?.contentOrNull ?: return null
                val escaped = escapeQuoted(text)
                "type #$idx \"$escaped\""
            }
            "open_app" -> {
                val appName = args["name"]?.jsonPrimitive?.contentOrNull ?: return null
                "open \"${escapeQuoted(appName)}\""
            }
            "scroll" -> {
                val dir = args["direction"]?.jsonPrimitive?.contentOrNull?.lowercase() ?: "down"
                val cx = frameW / 2
                val cy = frameH / 2
                val dy = (frameH * 0.42).toInt().coerceAtLeast(240)
                val dx = (frameW * 0.55).toInt().coerceAtLeast(240)
                when (dir) {
                    "up" -> "scroll $cx $cy 0 -$dy"
                    "left" -> "scroll $cx $cy -$dx 0"
                    "right" -> "scroll $cx $cy $dx 0"
                    else -> "scroll $cx $cy 0 $dy"
                }
            }
            "navigate" -> {
                val action = args["action"]?.jsonPrimitive?.contentOrNull?.lowercase() ?: "back"
                when (action) {
                    "home", "recents", "notifications" -> "press $action"
                    else -> "press back"
                }
            }
            "highlight" -> {
                val x = args["x"]?.jsonPrimitive?.intOrNull ?: return null
                val y = args["y"]?.jsonPrimitive?.intOrNull ?: return null
                val w = (args["w"]?.jsonPrimitive?.intOrNull ?: 80).coerceAtLeast(36)
                val h = (args["h"]?.jsonPrimitive?.intOrNull ?: 80).coerceAtLeast(36)
                val label = escapeQuoted((args["label"]?.jsonPrimitive?.contentOrNull ?: "Target").take(40))
                "box $x $y $w $h \"$label\" color=cyan keep"
            }
            "reply" -> {
                val msg = args["message"]?.jsonPrimitive?.contentOrNull ?: return null
                "say \"${escapeQuoted(msg.take(200))}\""
            }
            else -> null
        }
    }

    private fun escapeQuoted(value: String): String =
        value.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n")
}
