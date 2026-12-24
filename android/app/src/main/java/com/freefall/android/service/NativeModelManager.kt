package com.freefall.android.service

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.File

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

data class RecommendedModel(
    val name: String,
    val sizeHint: String,
    val ramHint: String,
    val description: String,
    val downloadPageUrl: String,
)

/**
 * Manages small `.litertlm` models stored privately inside `filesDir/models/`.
 * Zero Termux, zero localhost server, zero external storage permission needed.
 */
class NativeModelManager(private val context: Context) {
    private val modelsDir = File(context.filesDir, "models").apply { mkdirs() }

    private val _models = MutableStateFlow(scanModels())
    val models: StateFlow<List<InstalledModel>> = _models.asStateFlow()

    val recommendedModels = listOf(
        RecommendedModel(
            name = "FunctionGemma 270M",
            sizeHint = "~280 MB",
            ramHint = "~1 GB RAM",
            description = "Purpose-built for structured @Tool calls — best tiny model for Android actions.",
            downloadPageUrl = "https://huggingface.co/google/functiongemma-270m-it",
        ),
        RecommendedModel(
            name = "LFM2.5-350M",
            sizeHint = "~350 MB",
            ramHint = "~1–1.5 GB RAM",
            description = "Lightweight model suited for structured outputs and fast command routing.",
            downloadPageUrl = "https://huggingface.co/litert-community",
        ),
        RecommendedModel(
            name = "SmolLM2 135M",
            sizeHint = "~140 MB",
            ramHint = "<1 GB RAM",
            description = "Extremely small & fast on low-end phones; best paired with Instant Rules fallback.",
            downloadPageUrl = "https://huggingface.co/litert-community",
        ),
        RecommendedModel(
            name = "Gemma 3 1B IT",
            sizeHint = "~530 MB",
            ramHint = "2–3 GB RAM",
            description = "Stronger general reasoning if you want both actions and normal answers.",
            downloadPageUrl = "https://huggingface.co/litert-community/Gemma3-1B-IT",
        ),
    )

    fun refresh() {
        _models.value = scanModels()
    }

    private fun scanModels(): List<InstalledModel> {
        return (modelsDir.listFiles() ?: emptyArray())
            .filter { it.isFile && it.length() > 0L && (it.name.endsWith(".litertlm", true) || it.name.endsWith(".task", true)) }
            .sortedBy { it.name.lowercase() }
            .map { InstalledModel(fileName = it.name, path = it.absolutePath, sizeBytes = it.length()) }
    }

    suspend fun importFromUri(uri: Uri): Result<InstalledModel> = withContext(Dispatchers.IO) {
        runCatching {
            val rawName = resolveFileName(uri) ?: "model-${System.currentTimeMillis()}.litertlm"
            val safeName = rawName.replace(Regex("""[^A-Za-z0-9._-]"""), "_")
                .let { if (it.endsWith(".litertlm", true) || it.endsWith(".task", true)) it else "$it.litertlm" }
            val dest = File(modelsDir, safeName)
            val tmp = File(modelsDir, "$safeName.part")

            context.contentResolver.openInputStream(uri)?.use { input ->
                tmp.outputStream().use { output ->
                    input.copyTo(output, bufferSize = 64 * 1024)
                }
            } ?: error("Could not read selected model file.")

            if (tmp.length() == 0L) {
                tmp.delete()
                error("Selected model file is empty.")
            }
            if (dest.exists()) dest.delete()
            check(tmp.renameTo(dest)) { "Failed to finalize imported model file." }

            refresh()
            InstalledModel(dest.name, dest.absolutePath, dest.length())
        }
    }

    fun deleteModel(model: InstalledModel) {
        runCatching { File(model.path).delete() }
        refresh()
    }

    private fun resolveFileName(uri: Uri): String? = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    }.getOrNull()
}
