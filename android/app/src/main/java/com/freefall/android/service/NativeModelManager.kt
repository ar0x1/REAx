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
import java.util.concurrent.TimeUnit

data class InstalledModel(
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
 * Manages the single on-device AI model (`FunctionGemma 270M` in `.litertlm` format)
 * stored privately inside `filesDir/models/`. Supports direct one-click HTTPS download
 * with live progress, atomic `.part` rename, and automatic selection.
 */
class NativeModelManager(context: Context) {
    companion object {
        const val MODEL_DISPLAY_NAME = "FunctionGemma 270M"
        const val MODEL_FILE_NAME = "mobile-actions_q8_ekv1024.litertlm"
        const val MODEL_EXPECTED_BYTES = 284_426_240L
        const val MODEL_SIZE_LABEL = "271 MB"
        const val MODEL_DOWNLOAD_URL =
            "https://huggingface.co/litert-community/functiongemma-mobile-actions_q8_ekv1024.litertlm/resolve/main/mobile-actions_q8_ekv1024.litertlm?download=true"
    }

    private val modelsDir = File(context.filesDir, "models").apply { mkdirs() }
    private val httpClient = OkHttpClient.Builder()
        .followRedirects(true)
        .followSslRedirects(true)
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .build()

    @Volatile
    private var activeCall: Call? = null

    private val _models = MutableStateFlow(scanModels())
    val models: StateFlow<List<InstalledModel>> = _models.asStateFlow()

    private val _downloadState = MutableStateFlow<ModelDownloadState>(ModelDownloadState.Idle)
    val downloadState: StateFlow<ModelDownloadState> = _downloadState.asStateFlow()

    fun refresh() {
        _models.value = scanModels()
    }

    fun installedFunctionGemma(): InstalledModel? =
        _models.value.firstOrNull { it.fileName == MODEL_FILE_NAME }
            ?: _models.value.firstOrNull()

    private fun scanModels(): List<InstalledModel> {
        return (modelsDir.listFiles() ?: emptyArray())
            .filter { it.isFile && it.length() > 0L && (it.name.endsWith(".litertlm", true) || it.name.endsWith(".task", true)) }
            .sortedBy { it.name.lowercase() }
            .map { InstalledModel(fileName = it.name, path = it.absolutePath, sizeBytes = it.length()) }
    }

    suspend fun downloadFunctionGemma(): Result<InstalledModel> = withContext(Dispatchers.IO) {
        val dest = File(modelsDir, MODEL_FILE_NAME)
        val tmp = File(modelsDir, "$MODEL_FILE_NAME.part")

        if (dest.exists() && dest.length() > 0L) {
            refresh()
            _downloadState.value = ModelDownloadState.Idle
            return@withContext Result.success(InstalledModel(dest.name, dest.absolutePath, dest.length()))
        }

        _downloadState.value = ModelDownloadState.Downloading(
            progress = 0f,
            downloadedMb = 0,
            totalMb = (MODEL_EXPECTED_BYTES / (1024L * 1024L)).toInt(),
        )

        runCatching {
            val request = Request.Builder()
                .url(MODEL_DOWNLOAD_URL)
                .header("User-Agent", "ARQ0N-Android/0.1")
                .build()
            val call = httpClient.newCall(request)
            activeCall = call

            call.execute().use { response ->
                if (!response.isSuccessful) {
                    error("Download failed (HTTP ${response.code})")
                }
                val body = response.body ?: error("Empty download response")
                val totalBytes = body.contentLength().takeIf { it > 0L } ?: MODEL_EXPECTED_BYTES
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
                            downloaded += read

                            val now = System.currentTimeMillis()
                            if (now - lastEmitMs >= 150L) {
                                lastEmitMs = now
                                _downloadState.value = ModelDownloadState.Downloading(
                                    progress = (downloaded.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f),
                                    downloadedMb = (downloaded / (1024L * 1024L)).toInt(),
                                    totalMb = totalMb,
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
            if (dest.exists()) dest.delete()
            check(tmp.renameTo(dest)) { "Could not save model file" }

            activeCall = null
            refresh()
            _downloadState.value = ModelDownloadState.Idle
            InstalledModel(dest.name, dest.absolutePath, dest.length())
        }.onFailure { err ->
            activeCall = null
            runCatching { tmp.delete() }
            val msg = if (err.message?.contains("Canceled", ignoreCase = true) == true) {
                "Download canceled"
            } else {
                err.message ?: "Download failed"
            }
            _downloadState.value = if (msg == "Download canceled") {
                ModelDownloadState.Idle
            } else {
                ModelDownloadState.Error(msg)
            }
        }
    }

    fun cancelDownload() {
        activeCall?.cancel()
        activeCall = null
        _downloadState.value = ModelDownloadState.Idle
    }

    fun deleteModel(model: InstalledModel) {
        runCatching { File(model.path).delete() }
        _downloadState.value = ModelDownloadState.Idle
        refresh()
    }
}
