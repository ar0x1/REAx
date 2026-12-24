package com.freefall.android.service

import com.freefall.android.vision.ScreenContext
import com.freefall.android.vision.ScreenContextBuilder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

/**
 * On-device conversational brain powered by Qwen3-0.6B Q4_K_M (GGUF) via llama.cpp JNI.
 *
 * Separation of concerns:
 * - Needle 3 handles ALL tool calls and Android actions.
 * - Qwen3-0.6B handles normal conversation, Q&A, Hinglish/English chat, and screen explanations.
 *
 * Always runs in non-thinking mode (`<think>\n\n</think>\n\n` assistant prefill) with
 * compact 2K–4K context (default 2048 tokens) for fast, low-memory offline replies.
 */
class QwenChatEngine {
    companion object {
        const val DEFAULT_CONTEXT_SIZE = 2048
        const val EXTENDED_CONTEXT_SIZE = 4096
        private const val MAX_HISTORY_TURNS = 6
        private const val DEFAULT_MAX_NEW_TOKENS = 256
        private const val DEFAULT_TEMPERATURE = 0.6f

        private val libLoaded: Boolean = runCatching {
            System.loadLibrary("arq0n_qwen")
            true
        }.getOrDefault(false)

        private val thinkBlockRegex = Regex("""<think>.*?</think>""", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
        private val strayThinkOpenRegex = Regex("""<think>.*$""", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
    }

    private data class ChatTurn(val role: String, val content: String)

    private external fun nativeHasEngine(): Boolean
    private external fun nativeLoad(modelPath: String, contextSize: Int, threads: Int): String
    private external fun nativeGenerate(prompt: String, maxNewTokens: Int, temperature: Float): String
    private external fun nativeUnload()

    private val mutex = Mutex()
    private val history = ArrayDeque<ChatTurn>()
    private var loadedPath: String? = null
    private var loadedContextSize: Int = 0

    private val _status = MutableStateFlow(NativeModelStatus.UNLOADED)
    val status: StateFlow<NativeModelStatus> = _status.asStateFlow()

    private val _statusMessage = MutableStateFlow("Not downloaded")
    val statusMessage: StateFlow<String> = _statusMessage.asStateFlow()

    fun isEngineAvailable(): Boolean = libLoaded && runCatching { nativeHasEngine() }.getOrDefault(false)

    suspend fun loadModel(
        modelPath: String,
        contextSize: Int = DEFAULT_CONTEXT_SIZE,
        threads: Int = 4,
    ): Result<Unit> = withContext(Dispatchers.IO) {
        mutex.withLock {
            if (!libLoaded) {
                _status.value = NativeModelStatus.ERROR
                _statusMessage.value = "Chat engine unavailable"
                return@withContext Result.failure(IllegalStateException("libarq0n_qwen not loaded"))
            }
            if (!nativeHasEngine()) {
                _status.value = NativeModelStatus.ERROR
                _statusMessage.value = "Chat engine not bundled in this build"
                return@withContext Result.failure(IllegalStateException("llama.cpp not bundled"))
            }
            val file = File(modelPath)
            if (!file.exists() || file.length() == 0L) {
                _status.value = NativeModelStatus.ERROR
                _statusMessage.value = "File missing"
                return@withContext Result.failure(IllegalArgumentException("Missing $modelPath"))
            }
            val safeCtx = contextSize.coerceIn(DEFAULT_CONTEXT_SIZE, EXTENDED_CONTEXT_SIZE)
            if (loadedPath == modelPath && loadedContextSize == safeCtx && _status.value == NativeModelStatus.READY) {
                return@withContext Result.success(Unit)
            }

            _status.value = NativeModelStatus.LOADING
            _statusMessage.value = "Loading Qwen3-0.6B (${safeCtx / 1024}K ctx)…"
            val res = nativeLoad(modelPath, safeCtx, threads)
            if (res == "OK") {
                loadedPath = modelPath
                loadedContextSize = safeCtx
                _status.value = NativeModelStatus.READY
                _statusMessage.value = "Ready • ${safeCtx / 1024}K context"
                Result.success(Unit)
            } else {
                _status.value = NativeModelStatus.ERROR
                _statusMessage.value = res.removePrefix("ERROR: ").trim()
                Result.failure(IllegalStateException(res))
            }
        }
    }

    /**
     * Generates a concise, natural non-thinking reply using Qwen3-0.6B Q4_K_M.
     * Optional compact text-only [screenContext] lets the user ask questions about the screen
     * without ever sending raw screenshots to the model.
     */
    suspend fun chat(
        userMessage: String,
        screenContext: ScreenContext? = null,
        maxNewTokens: Int = DEFAULT_MAX_NEW_TOKENS,
    ): String? = withContext(Dispatchers.IO) {
        mutex.withLock {
            if (_status.value != NativeModelStatus.READY) return@withContext null
            val cleanedInput = userMessage.trim()
            if (cleanedInput.isEmpty()) return@withContext null

            val prompt = buildNonThinkingPrompt(cleanedInput, screenContext)
            val raw = runCatching {
                nativeGenerate(prompt, maxNewTokens, DEFAULT_TEMPERATURE)
            }.getOrNull() ?: return@withContext null

            if (raw.startsWith("ERROR:")) return@withContext null

            val cleaned = cleanReply(raw)
            if (cleaned.isEmpty()) return@withContext null

            history.addLast(ChatTurn("user", cleanedInput))
            history.addLast(ChatTurn("assistant", cleaned))
            while (history.size > MAX_HISTORY_TURNS * 2) {
                history.removeFirst()
            }
            cleaned
        }
    }

    fun clearHistory() {
        history.clear()
    }

    suspend fun unload() = withContext(Dispatchers.IO) {
        mutex.withLock {
            if (libLoaded) {
                runCatching { nativeUnload() }
            }
            loadedPath = null
            loadedContextSize = 0
            history.clear()
            _status.value = NativeModelStatus.UNLOADED
            _statusMessage.value = "Unloaded"
        }
    }

    private fun buildNonThinkingPrompt(userMessage: String, screenContext: ScreenContext?): String {
        val systemText = buildString {
            append("You are ARQ0N, a helpful, concise offline voice and chat assistant on Android created by ar0x. ")
            append("Answer clearly in the user's language (English, Hindi, or Hinglish). ")
            append("Keep replies short and natural for speaking aloud. ")
            append("You are in normal chat mode; phone tap/scroll actions are handled separately by Needle 3.")
            if (screenContext != null && screenContext.elements.isNotEmpty()) {
                val summary = ScreenContextBuilder.toCompactPrompt(screenContext, maxItems = 18)
                append("\nVisible screen text (for context only):\n")
                append(summary.take(700))
            }
        }

        return buildString {
            append("<|im_start|>system\n")
            append(systemText)
            append("<|im_end|>\n")
            for (turn in history) {
                append("<|im_start|>")
                append(turn.role)
                append('\n')
                append(turn.content)
                append("<|im_end|>\n")
            }
            append("<|im_start|>user\n")
            append(userMessage)
            append("<|im_end|>\n")
            // Official Qwen3 non-thinking mode prefill: skips reasoning tokens completely.
            append("<|im_start|>assistant\n<think>\n\n</think>\n\n")
        }
    }

    private fun cleanReply(raw: String): String =
        raw.replace(thinkBlockRegex, "")
            .replace(strayThinkOpenRegex, "")
            .replace("<|im_end|>", "")
            .replace("<|endoftext|>", "")
            .trim()
}
