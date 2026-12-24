package com.freefall.android.service

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

enum class NativeModelStatus {
    UNLOADED,
    LOADING,
    READY,
    ERROR,
}

enum class Arq0nModelId(
    val displayName: String,
    val fileName: String,
    val expectedBytes: Long,
    val sizeLabel: String,
    val roleLabel: String,
    val downloadUrl: String,
    val sha256: String? = null,
) {
    NEEDLE_3(
        displayName = "Needle 3",
        fileName = "needle3.cact",
        expectedBytes = 35_300_000L,
        sizeLabel = "35 MB",
        roleLabel = "Actions • Tool calling",
        downloadUrl = "https://huggingface.co/Cactus-Compute/needle3/resolve/d6c7d6a2e9655505e0f8e23339356dd1705900eb/needle3.cact?download=true",
        sha256 = "c9d915eca282ed42d1a09b143b592adb4cc6744ffe2d294adf5cfc5548170c38",
    ),
    QWEN3_CHAT(
        displayName = "Qwen3-0.6B Q4_K_M",
        fileName = "Qwen3-0.6B-Q4_K_M.gguf",
        expectedBytes = 397_000_000L,
        sizeLabel = "397 MB",
        roleLabel = "Chat • Non-thinking mode",
        downloadUrl = "https://huggingface.co/unsloth/Qwen3-0.6B-GGUF/resolve/f2d6f9ca53a254cc379437c49e4b2eb447f779df/Qwen3-0.6B-Q4_K_M.gguf?download=true",
        sha256 = "ac2d97712095a558e31573f62f466a3f9d93990898b0ec79d7c974c1780d524a",
    ),
}

data class InstalledModel(
    val id: Arq0nModelId,
    val fileName: String,
    val path: String,
    val sizeBytes: Long,
) {
    val sizeLabel: String
        get() {
            val mb = sizeBytes / (1024.0 * 1024.0)
            return if (mb >= 1024.0) String.format("%.2f GB", mb / 1024.0) else String.format("%.0f MB", mb)
        }
}

sealed interface ModelDownloadState {
    data object Idle : ModelDownloadState
    data class Downloading(
        val progress: Float,
        val downloadedMb: Int,
        val totalMb: Int,
    ) : ModelDownloadState
    data class Error(val message: String) : ModelDownloadState
}

/**
 * Manages ARQ0N's two dedicated on-device AI models stored privately in `filesDir/models/`:
 * 1. Needle 3 (`needle3.cact`, 35 MB) — handles ALL tool calling and phone actions
 * 2. Qwen3-0.6B Q4_K_M (`Qwen3-0.6B-Q4_K_M.gguf`, 397 MB) — handles normal non-thinking chat
 */
class NativeModelManager(context: Context) {
    companion object {
        const val MODEL_DISPLAY_NAME = "Qwen3-0.6B Q4_K_M"
        const val MODEL_FILE_NAME = "Qwen3-0.6B-Q4_K_M.gguf"
        const val MODEL_SIZE_LABEL = "397 MB"
    }

    private val modelsDir = File(context.filesDir, "models").apply { mkdirs() }
    private val httpClient = OkHttpClient.Builder()
        .followRedirects(true)
        .followSslRedirects(true)
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .build()

    private val activeCalls = mutableMapOf<Arq0nModelId, Call>()

    private val _models = MutableStateFlow(scanModels())
    val models: StateFlow<List<InstalledModel>> = _models.asStateFlow()

    private val _downloadStates = MutableStateFlow<Map<Arq0nModelId, ModelDownloadState>>(emptyMap())
    val downloadStates: StateFlow<Map<Arq0nModelId, ModelDownloadState>> = _downloadStates.asStateFlow()

    fun refresh() {
        _models.value = scanModels()
    }

    fun getInstalled(id: Arq0nModelId): InstalledModel? =
        _models.value.firstOrNull { it.id == id }

    private fun scanModels(): List<InstalledModel> {
        return Arq0nModelId.entries.mapNotNull { spec ->
            val f = File(modelsDir, spec.fileName)
            if (f.isFile && f.length() > 0L) {
                InstalledModel(id = spec, fileName = f.name, path = f.absolutePath, sizeBytes = f.length())
            } else {
                null
            }
        }
    }

    private fun updateDownloadState(id: Arq0nModelId, state: ModelDownloadState) {
        _downloadStates.value = _downloadStates.value.toMutableMap().apply { put(id, state) }
    }

    suspend fun downloadModel(spec: Arq0nModelId): Result<InstalledModel> = withContext(Dispatchers.IO) {
        val dest = File(modelsDir, spec.fileName)
        val tmp = File(modelsDir, "${spec.fileName}.part")

        if (dest.exists() && dest.length() > 0L) {
            refresh()
            updateDownloadState(spec, ModelDownloadState.Idle)
            return@withContext Result.success(InstalledModel(spec, dest.name, dest.absolutePath, dest.length()))
        }

        val initialTotalMb = (spec.expectedBytes / (1024L * 1024L)).toInt().coerceAtLeast(1)
        updateDownloadState(spec, ModelDownloadState.Downloading(0f, 0, initialTotalMb))

        runCatching {
            val request = Request.Builder()
                .url(spec.downloadUrl)
                .header("User-Agent", "ARQ0N-Android/0.1")
                .build()
            val call = httpClient.newCall(request)
            synchronized(activeCalls) { activeCalls[spec] = call }

            val digest = MessageDigest.getInstance("SHA-256")
            call.execute().use { response ->
                if (!response.isSuccessful) {
                    error("Download failed (HTTP ${response.code})")
                }
                val body = response.body ?: error("Empty download response")
                val totalBytes = body.contentLength().takeIf { it > 0L } ?: spec.expectedBytes
                val totalMb = (totalBytes / (1024L * 1024L)).toInt().coerceAtLeast(1)

                var downloaded = 0L
                var lastEmitMs = 0L

                body.byteStream().use { input ->
                    tmp.outputStream().use { output ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            val read = input.read(buffer)
                            if (read == -1) break
                            output.write(buffer, 0, read)
                            if (spec.sha256 != null) digest.update(buffer, 0, read)
                            downloaded += read

                            val now = System.currentTimeMillis()
                            if (now - lastEmitMs >= 150L) {
                                lastEmitMs = now
                                updateDownloadState(
                                    spec,
                                    ModelDownloadState.Downloading(
                                        progress = (downloaded.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f),
                                        downloadedMb = (downloaded / (1024L * 1024L)).toInt(),
                                        totalMb = totalMb,
                                    ),
                                )
                            }
                        }
                        output.flush()
                    }
                }
            }

            if (tmp.length() == 0L) {
                tmp.delete()
                error("Downloaded file is empty")
            }

            if (spec.sha256 != null) {
                val actual = digest.digest().joinToString("") { "%02x".format(it) }
                if (!actual.equals(spec.sha256, ignoreCase = true)) {
                    tmp.delete()
                    error("Checksum mismatch — please retry")
                }
            }

            if (dest.exists()) dest.delete()
            check(tmp.renameTo(dest)) { "Could not save model file" }

            synchronized(activeCalls) { activeCalls.remove(spec) }
            refresh()
            updateDownloadState(spec, ModelDownloadState.Idle)
            InstalledModel(spec, dest.name, dest.absolutePath, dest.length())
        }.onFailure { err ->
            synchronized(activeCalls) { activeCalls.remove(spec) }
            runCatching { tmp.delete() }
            val canceled = err.message?.contains("Canceled", ignoreCase = true) == true
            updateDownloadState(
                spec,
                if (canceled) ModelDownloadState.Idle else ModelDownloadState.Error(err.message ?: "Download failed"),
            )
        }
    }

    fun cancelDownload(spec: Arq0nModelId) {
        synchronized(activeCalls) {
            activeCalls.remove(spec)?.cancel()
        }
        updateDownloadState(spec, ModelDownloadState.Idle)
    }

    fun deleteModel(model: InstalledModel) {
        runCatching { File(model.path).delete() }
        updateDownloadState(model.id, ModelDownloadState.Idle)
        refresh()
    }
}
