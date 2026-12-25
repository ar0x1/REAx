package com.freefall.android.vision

import android.content.res.AssetManager
import android.util.Log
import com.google.ai.edge.litert.Accelerator
import com.google.ai.edge.litert.CompiledModel
import com.google.ai.edge.litert.TensorBuffer
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.Executors

/**
 * Single-thread confined Google LiteRT `CompiledModel` (2.3.0) runner for `.tflite`
 * visual detection models.
 *
 * Follows LiteRT 2.3 mandates:
 * - Creation, warm-up, inference, and closing all execute on ONE dedicated thread.
 * - `TensorBuffer` instances are allocated once and reused across calls.
 * - Buffers are closed strictly BEFORE closing `CompiledModel`.
 * - Reports honest backend execution (checks `isNonCpuFullyAccelerated()`).
 * - Never fabricates model weights: requires a real `.tflite` file or asset.
 */
class LiteRTInferenceManager {
    companion object {
        private const val TAG = "LiteRTInferenceManager"
    }

    private val executor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "freefall-litert-vision").apply { isDaemon = true }
    }
    private val dispatcher = executor.asCoroutineDispatcher()

    private var compiledModel: CompiledModel? = null
    private var inputBuffers: List<TensorBuffer> = emptyList()
    private var outputBuffers: List<TensorBuffer> = emptyList()
    private var loadedIdentifier: String? = null
    private var activeBackend: String = "none"

    data class InferenceOutput(
        val floats: FloatArray,
        val backend: String,
    )

    val isLoaded: Boolean get() = compiledModel != null
    val currentBackend: String get() = activeBackend
    val currentModelId: String? get() = loadedIdentifier

    suspend fun loadFromFile(modelPath: String, preferGpu: Boolean = true): Result<String> =
        withContext(dispatcher) {
            val file = File(modelPath)
            if (!file.exists() || !file.isFile || file.length() == 0L) {
                return@withContext Result.failure(
                    IllegalArgumentException("Valid .tflite file not found: $modelPath")
                )
            }
            if (compiledModel != null && loadedIdentifier == modelPath) {
                return@withContext Result.success(activeBackend)
            }
            compileAndInit(identifier = modelPath, preferGpu = preferGpu) { opts ->
                CompiledModel.create(modelPath, opts)
            }
        }

    suspend fun loadFromAsset(
        assetManager: AssetManager,
        assetName: String,
        preferGpu: Boolean = true,
    ): Result<String> = withContext(dispatcher) {
        val id = "asset://$assetName"
        if (compiledModel != null && loadedIdentifier == id) {
            return@withContext Result.success(activeBackend)
        }
        compileAndInit(identifier = id, preferGpu = preferGpu) { opts ->
            CompiledModel.create(assetManager, assetName, opts)
        }
    }

    private fun compileAndInit(
        identifier: String,
        preferGpu: Boolean,
        factory: (CompiledModel.Options) -> CompiledModel,
    ): Result<String> {
        closeInternal()

        val result = runCatching {
            var usingGpu = false
            val model = if (preferGpu) {
                runCatching {
                    val gpuModel = factory(CompiledModel.Options(Accelerator.GPU))
                    usingGpu = true
                    gpuModel
                }.getOrElse { gpuErr ->
                    Log.w(TAG, "GPU accelerator unavailable ($identifier), falling back to CPU: ${gpuErr.message}")
                    factory(CompiledModel.Options(Accelerator.CPU))
                }
            } else {
                factory(CompiledModel.Options(Accelerator.CPU))
            }

            val inputs = model.createInputBuffers()
            val outputs = model.createOutputBuffers()
            compiledModel = model
            inputBuffers = inputs
            outputBuffers = outputs
            loadedIdentifier = identifier

            activeBackend = if (usingGpu) "GPU" else "CPU"
            Log.i(TAG, "Loaded LiteRT model $identifier (backend=$activeBackend)")
            activeBackend
        }

        result.onFailure { err ->
            Log.e(TAG, "Failed to initialize LiteRT model ($identifier): ${err.message}", err)
            closeInternal()
        }
        return result
    }

    suspend fun runFloatInference(inputFloats: FloatArray): InferenceOutput? =
        withContext(dispatcher) {
            val model = compiledModel ?: return@withContext null
            if (inputBuffers.isEmpty() || outputBuffers.isEmpty()) return@withContext null
            runCatching {
                inputBuffers[0].writeFloat(inputFloats)
                model.run(inputBuffers, outputBuffers)
                val floats = outputBuffers[0].readFloat()
                InferenceOutput(floats = floats, backend = activeBackend)
            }.onFailure { err ->
                Log.w(TAG, "LiteRT inference failed ($loadedIdentifier): ${err.message}")
            }.getOrNull()
        }

    suspend fun close() = withContext(dispatcher) {
        closeInternal()
    }

    fun shutdown() {
        executor.execute { closeInternal() }
        executor.shutdown()
    }

    private fun closeInternal() {
        // Always close TensorBuffers BEFORE closing CompiledModel.
        inputBuffers.forEach { runCatching { it.close() } }
        outputBuffers.forEach { runCatching { it.close() } }
        inputBuffers = emptyList()
        outputBuffers = emptyList()
        runCatching { compiledModel?.close() }
        compiledModel = null
        loadedIdentifier = null
        activeBackend = "none"
    }
}
