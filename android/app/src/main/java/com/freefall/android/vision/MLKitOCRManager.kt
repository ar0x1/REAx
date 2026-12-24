package com.freefall.android.vision

import android.graphics.Bitmap
import android.util.Log
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.devanagari.DevanagariTextRecognizerOptions
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

/**
 * Fully offline on-device OCR powered by Google ML Kit Text Recognition v2.
 * Supports both Latin (English) and Devanagari (Hindi) scripts, caches results
 * by screen fingerprint, and maps bounding boxes back to screen coordinates.
 */
class MLKitOCRManager {
    companion object {
        private const val TAG = "MLKitOCRManager"
    }

    private val latinRecognizer: TextRecognizer =
        TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)

    private val devanagariRecognizer: TextRecognizer =
        TextRecognition.getClient(DevanagariTextRecognizerOptions.Builder().build())

    @Volatile
    private var lastCacheKey: Long? = null

    @Volatile
    private var lastCachedResults: List<OcrTextElement> = emptyList()

    suspend fun recognize(
        bitmap: Bitmap,
        fingerprintHash: Long,
        mapper: ActionCoordinateMapper,
        includeDevanagari: Boolean = true,
    ): List<OcrTextElement> {
        if (lastCacheKey == fingerprintHash && lastCachedResults.isNotEmpty()) {
            return lastCachedResults
        }

        val inputImage = InputImage.fromBitmap(bitmap, 0)
        val collected = mutableListOf<OcrTextElement>()

        val latinText = runRecognizer(latinRecognizer, inputImage, "latin")
        if (latinText != null) {
            collected.addAll(extractLines(latinText, "latin", mapper))
        }

        if (includeDevanagari) {
            val hindiText = runRecognizer(devanagariRecognizer, inputImage, "devanagari")
            if (hindiText != null) {
                val devLines = extractLines(hindiText, "devanagari", mapper)
                // Only add Devanagari lines that actually contain Devanagari script or aren't duplicates.
                for (line in devLines) {
                    val hasDevanagari = line.text.any { it in '\u0900'..'\u097F' }
                    val overlapsExisting = collected.any { it.bounds.iou(line.bounds) >= 0.5f }
                    if (hasDevanagari || !overlapsExisting) {
                        collected.add(line)
                    }
                }
            }
        }

        lastCacheKey = fingerprintHash
        lastCachedResults = collected
        return collected
    }

    private suspend fun runRecognizer(
        recognizer: TextRecognizer,
        image: InputImage,
        script: String,
    ): Text? = suspendCancellableCoroutine { cont ->
        recognizer.process(image)
            .addOnSuccessListener { result ->
                if (cont.isActive) cont.resume(result)
            }
            .addOnFailureListener { err ->
                Log.w(TAG, "ML Kit OCR ($script) failed: ${err.message}")
                if (cont.isActive) cont.resume(null)
            }
    }

    private fun extractLines(
        text: Text,
        script: String,
        mapper: ActionCoordinateMapper,
    ): List<OcrTextElement> {
        val out = mutableListOf<OcrTextElement>()
        for (block in text.textBlocks) {
            for (line in block.lines) {
                val rect = line.boundingBox ?: continue
                val lineText = line.text.trim()
                if (lineText.isEmpty()) continue
                val screenBounds = mapper.captureBoundsToScreen(
                    PixelBounds(rect.left, rect.top, rect.right, rect.bottom)
                )
                out.add(
                    OcrTextElement(
                        text = lineText,
                        bounds = screenBounds,
                        script = script,
                        confidence = 0.9f,
                    )
                )
            }
        }
        return out
    }

    fun clearCache() {
        lastCacheKey = null
        lastCachedResults = emptyList()
    }

    fun close() {
        clearCache()
        runCatching { latinRecognizer.close() }
        runCatching { devanagariRecognizer.close() }
    }
}
