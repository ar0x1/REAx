package com.freefall.android.vision

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File

enum class VisionDetectorStatus {
    MODEL_MISSING,
    READY,
    ERROR,
}

enum class DetectionOutputLayout {
    AUTO,
    NMS_XYXY_SCORE_CLS,     // [1, N, 6] => [x1, y1, x2, y2, score, classId]
    YOLOV8_RAW_TRANSPOSED,  // [1, 4+C, N] => standard YOLOv8 export e.g. [1, 25, 8400]
    YOLOV8_RAW_ROW_MAJOR,   // [1, N, 4+C]
}

data class DetectorModelConfig(
    val inputWidth: Int = 640,
    val inputHeight: Int = 640,
    val useLetterbox: Boolean = true,
    val mean: Float = 0f,
    val std: Float = 255f,
    val outputLayout: DetectionOutputLayout = DetectionOutputLayout.AUTO,
    val labels: List<String> = DEFAULT_ANDROID_UI_LABELS,
) {
    companion object {
        /** Exact 21 class labels of `yasirfaizahmed/android_ui_detection_yolov8`. */
        val DEFAULT_ANDROID_UI_LABELS = listOf(
            "BackgroundImage",
            "Bottom_Navigation",
            "Card",
            "CheckBox",
            "Checkbox",
            "CheckedTextView",
            "Drawer",
            "EditText",
            "Icon",
            "Image",
            "Map",
            "Modal",
            "Multi_Tab",
            "PageIndicator",
            "Remember",
            "Spinner",
            "Switch",
            "Text",
            "TextButton",
            "Toolbar",
            "UpperTaskBar",
        )
    }
}

/**
 * Modular visual UI element detector backed by [LiteRTInferenceManager].
 *
 * Startup priority:
 * 1. Optional user-imported `.tflite` override in `filesDir/vision_models/`.
 * 2. Bundled asset `app/src/main/assets/android_ui_detection_yolov8.tflite` + `android_ui_labels.txt`.
 * 3. Honest `MODEL_MISSING` status (Accessibility + ML Kit OCR remain active; ZERO fake detections!).
 *
 * Supports YOLOv8 TFLite exports both with and without embedded NMS:
 * - `nms_xyxy_score_cls` (`[N, 6]`, normalized or input-pixel coords)
 * - `yolov8_raw_transposed` (`[1, 4+C, N]`, default Ultralytics YOLOv8 output e.g. `[1, 25, 8400]`)
 * - `yolov8_raw_row_major` (`[1, N, 4+C]`)
 */
class VisionDetectionManager(
    private val context: Context,
    private val inferenceManager: LiteRTInferenceManager,
    private val imageProcessor: ImageProcessingManager,
    private val confidenceThreshold: Float = 0.35f,
    private val nmsIouThreshold: Float = 0.45f,
) {
    companion object {
        private const val TAG = "VisionDetectionManager"
        const val BUNDLED_MODEL_ASSET = "android_ui_detection_yolov8.tflite"
        const val BUNDLED_LABELS_ASSET = "android_ui_labels.txt"
        const val BUNDLED_META_ASSET = "android_ui_model_info.json"
    }

    private val modelsDir = File(context.filesDir, "vision_models").apply { mkdirs() }

    @Volatile
    private var config: DetectorModelConfig = loadBundledConfig()

    private var tensorInputBuffer = FloatArray(config.inputWidth * config.inputHeight * 3)
    private var pixelScratch = IntArray(config.inputWidth * config.inputHeight)

    private val _status = MutableStateFlow(VisionDetectorStatus.MODEL_MISSING)
    val status: StateFlow<VisionDetectorStatus> = _status.asStateFlow()

    private val _statusDetail = MutableStateFlow(
        "UI detector not loaded yet (Accessibility + OCR active)"
    )
    val statusDetail: StateFlow<String> = _statusDetail.asStateFlow()

    private val _activeSource = MutableStateFlow("none")
    val activeSource: StateFlow<String> = _activeSource.asStateFlow()

    /**
     * Automatically loads user-imported override first, else bundled asset
     * (`android_ui_detection_yolov8.tflite`). Never fabricates weights.
     */
    suspend fun initializeDefault(preferGpu: Boolean = true) {
        config = loadBundledConfig()
        ensureBuffers()

        // 1. User override if present
        val importedFile = (modelsDir.listFiles() ?: emptyArray())
            .firstOrNull { it.isFile && it.name.endsWith(".tflite", ignoreCase = true) && it.length() > 0L }
        if (importedFile != null) {
            val importedRes = loadFileModel(importedFile.absolutePath, preferGpu, source = "imported")
            if (importedRes.isSuccess) return
        }

        // 2. Bundled default model asset (yasirfaizahmed/android_ui_detection_yolov8)
        if (hasBundledModelAsset()) {
            val bundledRes = loadBundledAsset(preferGpu)
            if (bundledRes.isSuccess) return
        } else {
            _status.value = VisionDetectorStatus.MODEL_MISSING
            _activeSource.value = "none"
            _statusDetail.value =
                "Bundled $BUNDLED_MODEL_ASSET not present (OCR + Accessibility active). Run tools/export_android_ui_detector.py or import a .tflite."
            Log.i(TAG, "Bundled asset $BUNDLED_MODEL_ASSET absent; running in OCR + Accessibility mode")
        }
    }

    suspend fun loadBundledAsset(preferGpu: Boolean = true): Result<String> {
        val res = inferenceManager.loadFromAsset(context.assets, BUNDLED_MODEL_ASSET, preferGpu)
        res.onSuccess { backend ->
            _status.value = VisionDetectorStatus.READY
            _activeSource.value = "bundled"
            _statusDetail.value = "Bundled YOLOv8 UI detector ($backend, ${config.labels.size} classes, ${config.inputWidth}px)"
        }.onFailure { err ->
            _status.value = VisionDetectorStatus.ERROR
            _activeSource.value = "error"
            _statusDetail.value = "Bundled model error: ${err.message ?: "incompatible .tflite"}"
        }
        return res
    }

    suspend fun importModelFromUri(uri: Uri, preferGpu: Boolean = true): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val rawName = resolveFileName(uri) ?: "ui_detector_${System.currentTimeMillis()}.tflite"
            val safeName = rawName.replace(Regex("""[^A-Za-z0-9._-]"""), "_")
                .let { if (it.endsWith(".tflite", ignoreCase = true)) it else "$it.tflite" }
            val dest = File(modelsDir, safeName)
            val tmp = File(modelsDir, "$safeName.part")

            context.contentResolver.openInputStream(uri)?.use { input ->
                tmp.outputStream().use { output -> input.copyTo(output, bufferSize = 64 * 1024) }
            } ?: error("Could not read selected .tflite file")

            if (tmp.length() == 0L) {
                tmp.delete()
                error("Selected .tflite file is empty")
            }
            if (dest.exists()) dest.delete()
            check(tmp.renameTo(dest)) { "Failed to store imported .tflite file" }

            loadFileModel(dest.absolutePath, preferGpu, source = "imported").getOrThrow()
            dest.name
        }
    }

    suspend fun resetToBundled(preferGpu: Boolean = true) {
        withContext(Dispatchers.IO) {
            (modelsDir.listFiles() ?: emptyArray())
                .filter { it.isFile && it.name.endsWith(".tflite", ignoreCase = true) }
                .forEach { it.delete() }
        }
        initializeDefault(preferGpu)
    }

    private suspend fun loadFileModel(modelPath: String, preferGpu: Boolean, source: String): Result<String> {
        val res = inferenceManager.loadFromFile(modelPath, preferGpu)
        res.onSuccess { backend ->
            _status.value = VisionDetectorStatus.READY
            _activeSource.value = source
            _statusDetail.value = "Loaded ${File(modelPath).name} ($backend, $source, ${config.labels.size} classes)"
        }.onFailure { err ->
            _status.value = VisionDetectorStatus.ERROR
            _activeSource.value = "error"
            _statusDetail.value = "Detector error: ${err.message ?: "incompatible model"}"
        }
        return res
    }

    suspend fun detect(
        bitmap: Bitmap,
        screenWidth: Int,
        screenHeight: Int,
    ): List<VisualDetection> {
        if (!inferenceManager.isLoaded || _status.value != VisionDetectorStatus.READY) {
            return emptyList()
        }
        return try {
            val cfg = config
            ensureBuffers()
            val transform = if (cfg.useLetterbox) {
                imageProcessor.packRgbLetterboxFloatTensor(
                    source = bitmap,
                    targetWidth = cfg.inputWidth,
                    targetHeight = cfg.inputHeight,
                    mean = cfg.mean,
                    std = cfg.std,
                    output = tensorInputBuffer,
                    pixelScratch = pixelScratch,
                )
            } else {
                imageProcessor.packRgbFloatTensor(
                    source = bitmap,
                    targetWidth = cfg.inputWidth,
                    targetHeight = cfg.inputHeight,
                    mean = cfg.mean,
                    std = cfg.std,
                    output = tensorInputBuffer,
                )
                null
            }

            val output = inferenceManager.runFloatInference(tensorInputBuffer) ?: return emptyList()
            val raw = decodeOutputTensor(
                floats = output.floats,
                labels = cfg.labels,
                inputWidth = cfg.inputWidth,
                inputHeight = cfg.inputHeight,
                screenWidth = screenWidth,
                screenHeight = screenHeight,
                letterbox = transform,
                layout = cfg.outputLayout,
                minConfidence = confidenceThreshold,
            )
            applyNms(raw, nmsIouThreshold)
        } catch (t: Throwable) {
            Log.w(TAG, "Visual detection failed: ${t.message}")
            emptyList()
        }
    }

    /**
     * Pure-Kotlin decoder supporting real YOLOv8 TFLite exports:
     * - `NMS_XYXY_SCORE_CLS`: `[N, 6]` = `[x1, y1, x2, y2, score, classId]`
     * - `YOLOV8_RAW_TRANSPOSED`: `[4+C, N]` (e.g. `[25, 8400]` for 640×640, 21 classes)
     * - `YOLOV8_RAW_ROW_MAJOR`: `[N, 4+C]`
     * - `AUTO`: infers layout cleanly from tensor length and `labels.size`.
     */
    fun decodeOutputTensor(
        floats: FloatArray,
        labels: List<String>,
        inputWidth: Int,
        inputHeight: Int,
        screenWidth: Int,
        screenHeight: Int,
        letterbox: LetterboxTransform?,
        layout: DetectionOutputLayout = DetectionOutputLayout.AUTO,
        minConfidence: Float = confidenceThreshold,
    ): List<VisualDetection> {
        if (floats.isEmpty() || labels.isEmpty()) return emptyList()
        val numClasses = labels.size
        val stride = 4 + numClasses

        val resolvedLayout = if (layout != DetectionOutputLayout.AUTO) {
            layout
        } else when {
            // Standard YOLOv8 raw anchor counts: 8400 (640), 2100 (320), 5376 (512), 4725 (480), 3549 (416)
            floats.size % stride == 0 && (floats.size / stride) in setOf(8400, 2100, 5376, 4725, 3549) ->
                DetectionOutputLayout.YOLOV8_RAW_TRANSPOSED
            floats.size % 6 == 0 && floats.size <= 6000 ->
                DetectionOutputLayout.NMS_XYXY_SCORE_CLS
            floats.size % stride == 0 && (floats.size / stride) >= 100 ->
                DetectionOutputLayout.YOLOV8_RAW_TRANSPOSED
            else -> {
                Log.w(TAG, "Unrecognized detector output length=${floats.size} for classes=$numClasses")
                return emptyList()
            }
        }

        return when (resolvedLayout) {
            DetectionOutputLayout.NMS_XYXY_SCORE_CLS -> decodeNmsXyxy(
                floats, labels, inputWidth, inputHeight, screenWidth, screenHeight, letterbox, minConfidence
            )
            DetectionOutputLayout.YOLOV8_RAW_TRANSPOSED -> decodeYoloV8Transposed(
                floats, labels, numClasses, inputWidth, inputHeight, screenWidth, screenHeight, letterbox, minConfidence
            )
            DetectionOutputLayout.YOLOV8_RAW_ROW_MAJOR -> decodeYoloV8RowMajor(
                floats, labels, numClasses, inputWidth, inputHeight, screenWidth, screenHeight, letterbox, minConfidence
            )
            DetectionOutputLayout.AUTO -> emptyList()
        }
    }

    private fun decodeNmsXyxy(
        floats: FloatArray,
        labels: List<String>,
        inputWidth: Int,
        inputHeight: Int,
        screenWidth: Int,
        screenHeight: Int,
        letterbox: LetterboxTransform?,
        minConfidence: Float,
    ): List<VisualDetection> {
        val rows = floats.size / 6
        val results = mutableListOf<VisualDetection>()
        for (i in 0 until rows) {
            val base = i * 6
            val score = floats[base + 4]
            if (score.isNaN() || score < minConfidence) continue

            var x1 = floats[base]
            var y1 = floats[base + 1]
            var x2 = floats[base + 2]
            var y2 = floats[base + 3]

            // Handle normalized [0..1] vs pixel [0..inputW/H] coordinates automatically.
            if (maxOf(x1, y1, x2, y2) <= 1.5f) {
                x1 *= inputWidth
                x2 *= inputWidth
                y1 *= inputHeight
                y2 *= inputHeight
            }

            val bounds = mapBoxToScreen(x1, y1, x2, y2, inputWidth, inputHeight, screenWidth, screenHeight, letterbox)
            if (bounds.width < 8 || bounds.height < 8) continue

            val clsIdx = floats[base + 5].toInt().coerceIn(0, labels.lastIndex)
            results.add(VisualDetection(labels[clsIdx], bounds, score.coerceIn(0f, 1f)))
        }
        return results
    }

    private fun decodeYoloV8Transposed(
        floats: FloatArray,
        labels: List<String>,
        numClasses: Int,
        inputWidth: Int,
        inputHeight: Int,
        screenWidth: Int,
        screenHeight: Int,
        letterbox: LetterboxTransform?,
        minConfidence: Float,
    ): List<VisualDetection> {
        val stride = 4 + numClasses
        val numAnchors = floats.size / stride
        if (numAnchors <= 0) return emptyList()

        val results = mutableListOf<VisualDetection>()
        for (a in 0 until numAnchors) {
            var bestScore = -1f
            var bestClass = 0
            for (c in 0 until numClasses) {
                val s = floats[(4 + c) * numAnchors + a]
                if (!s.isNaN() && s > bestScore) {
                    bestScore = s
                    bestClass = c
                }
            }
            if (bestScore < minConfidence) continue

            var cx = floats[a]
            var cy = floats[numAnchors + a]
            var w = floats[2 * numAnchors + a]
            var h = floats[3 * numAnchors + a]

            // Ultralytics TFLite exports often emit normalized [0..1] box coords.
            if (maxOf(cx, cy, w, h) <= 1.5f) {
                cx *= inputWidth
                cy *= inputHeight
                w *= inputWidth
                h *= inputHeight
            }

            val x1 = cx - w / 2f
            val y1 = cy - h / 2f
            val x2 = cx + w / 2f
            val y2 = cy + h / 2f

            val bounds = mapBoxToScreen(x1, y1, x2, y2, inputWidth, inputHeight, screenWidth, screenHeight, letterbox)
            if (bounds.width < 8 || bounds.height < 8) continue
            results.add(VisualDetection(labels[bestClass], bounds, bestScore.coerceIn(0f, 1f)))
        }
        return results
    }

    private fun decodeYoloV8RowMajor(
        floats: FloatArray,
        labels: List<String>,
        numClasses: Int,
        inputWidth: Int,
        inputHeight: Int,
        screenWidth: Int,
        screenHeight: Int,
        letterbox: LetterboxTransform?,
        minConfidence: Float,
    ): List<VisualDetection> {
        val stride = 4 + numClasses
        val numAnchors = floats.size / stride
        val results = mutableListOf<VisualDetection>()
        for (a in 0 until numAnchors) {
            val base = a * stride
            var bestScore = -1f
            var bestClass = 0
            for (c in 0 until numClasses) {
                val s = floats[base + 4 + c]
                if (!s.isNaN() && s > bestScore) {
                    bestScore = s
                    bestClass = c
                }
            }
            if (bestScore < minConfidence) continue

            var cx = floats[base]
            var cy = floats[base + 1]
            var w = floats[base + 2]
            var h = floats[base + 3]
            if (maxOf(cx, cy, w, h) <= 1.5f) {
                cx *= inputWidth
                cy *= inputHeight
                w *= inputWidth
                h *= inputHeight
            }

            val bounds = mapBoxToScreen(
                cx - w / 2f, cy - h / 2f, cx + w / 2f, cy + h / 2f,
                inputWidth, inputHeight, screenWidth, screenHeight, letterbox,
            )
            if (bounds.width < 8 || bounds.height < 8) continue
            results.add(VisualDetection(labels[bestClass], bounds, bestScore.coerceIn(0f, 1f)))
        }
        return results
    }

    private fun mapBoxToScreen(
        x1: Float,
        y1: Float,
        x2: Float,
        y2: Float,
        inputWidth: Int,
        inputHeight: Int,
        screenWidth: Int,
        screenHeight: Int,
        letterbox: LetterboxTransform?,
    ): PixelBounds {
        if (letterbox != null) {
            return letterbox.modelPixelsToScreen(x1, y1, x2, y2, screenWidth, screenHeight)
        }
        val mapper = ActionCoordinateMapper(screenWidth, screenHeight, inputWidth, inputHeight)
        return mapper.captureBoundsToScreen(PixelBounds(x1.toInt(), y1.toInt(), x2.toInt(), y2.toInt()))
    }

    /**
     * Class-agnostic Non-Maximum Suppression to remove duplicate overlapping boxes.
     */
    fun applyNms(
        detections: List<VisualDetection>,
        iouThreshold: Float = nmsIouThreshold,
    ): List<VisualDetection> {
        val sorted = detections.sortedByDescending { it.confidence }
        val kept = mutableListOf<VisualDetection>()
        for (candidate in sorted) {
            if (kept.none { it.bounds.iou(candidate.bounds) >= iouThreshold }) {
                kept.add(candidate)
            }
        }
        return kept
    }

    suspend fun unload() {
        inferenceManager.close()
        _status.value = VisionDetectorStatus.MODEL_MISSING
        _activeSource.value = "none"
        _statusDetail.value = "UI detector unloaded (Accessibility + OCR active)"
    }

    private fun ensureBuffers() {
        val needed = config.inputWidth * config.inputHeight * 3
        if (tensorInputBuffer.size != needed) {
            tensorInputBuffer = FloatArray(needed)
        }
        val pixelsNeeded = config.inputWidth * config.inputHeight
        if (pixelScratch.size != pixelsNeeded) {
            pixelScratch = IntArray(pixelsNeeded)
        }
    }

    private fun hasBundledModelAsset(): Boolean = runCatching {
        context.assets.open(BUNDLED_MODEL_ASSET).use { it.available() > 0 }
    }.getOrDefault(false)

    private fun loadBundledConfig(): DetectorModelConfig {
        val labels = runCatching {
            context.assets.open(BUNDLED_LABELS_ASSET).bufferedReader().useLines { lines ->
                lines.map { it.trim() }.filter { it.isNotEmpty() }.toList()
            }
        }.getOrNull()?.takeIf { it.isNotEmpty() } ?: DetectorModelConfig.DEFAULT_ANDROID_UI_LABELS

        return runCatching {
            val raw = context.assets.open(BUNDLED_META_ASSET).bufferedReader().use { it.readText() }
            val json = JSONObject(raw)
            val layoutStr = json.optString("output_layout", "auto")
            val layout = when (layoutStr) {
                "nms_xyxy_score_cls" -> DetectionOutputLayout.NMS_XYXY_SCORE_CLS
                "yolov8_raw_transposed" -> DetectionOutputLayout.YOLOV8_RAW_TRANSPOSED
                "yolov8_raw_row_major" -> DetectionOutputLayout.YOLOV8_RAW_ROW_MAJOR
                else -> DetectionOutputLayout.AUTO
            }
            DetectorModelConfig(
                inputWidth = json.optInt("input_width", 640).coerceIn(128, 1280),
                inputHeight = json.optInt("input_height", 640).coerceIn(128, 1280),
                useLetterbox = json.optBoolean("use_letterbox", true),
                mean = json.optDouble("normalize_mean", 0.0).toFloat(),
                std = json.optDouble("normalize_std", 255.0).toFloat(),
                outputLayout = layout,
                labels = labels,
            )
        }.getOrElse {
            DetectorModelConfig(labels = labels)
        }
    }

    private fun resolveFileName(uri: Uri): String? = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    }.getOrNull()
}
