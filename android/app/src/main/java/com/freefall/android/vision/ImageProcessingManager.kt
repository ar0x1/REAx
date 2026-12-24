package com.freefall.android.vision

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import java.nio.FloatBuffer
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Describes aspect-ratio-preserving letterbox padding applied before model inference
 * so bounding boxes can be mapped accurately back to original screen pixels.
 */
data class LetterboxTransform(
    val srcWidth: Int,
    val srcHeight: Int,
    val targetWidth: Int,
    val targetHeight: Int,
    val scale: Float,
    val padX: Float,
    val padY: Float,
) {
    /**
     * Maps a box in model input pixel space `[0..targetWidth, 0..targetHeight]`
     * back to screen pixel coordinates `[0..screenWidth, 0..screenHeight]`.
     */
    fun modelPixelsToScreen(
        x1: Float,
        y1: Float,
        x2: Float,
        y2: Float,
        screenWidth: Int,
        screenHeight: Int,
    ): PixelBounds {
        val safeScale = if (scale <= 0f) 1f else scale
        val unpaddedLeft = ((x1 - padX) / safeScale).coerceIn(0f, srcWidth.toFloat())
        val unpaddedTop = ((y1 - padY) / safeScale).coerceIn(0f, srcHeight.toFloat())
        val unpaddedRight = ((x2 - padX) / safeScale).coerceIn(unpaddedLeft, srcWidth.toFloat())
        val unpaddedBottom = ((y2 - padY) / safeScale).coerceIn(unpaddedTop, srcHeight.toFloat())

        val sx = if (srcWidth > 0) screenWidth.toFloat() / srcWidth.toFloat() else 1f
        val sy = if (srcHeight > 0) screenHeight.toFloat() / srcHeight.toFloat() else 1f

        return PixelBounds(
            left = (unpaddedLeft * sx).roundToInt(),
            top = (unpaddedTop * sy).roundToInt(),
            right = (unpaddedRight * sx).roundToInt(),
            bottom = (unpaddedBottom * sy).roundToInt(),
        ).clampTo(screenWidth, screenHeight)
    }

    companion object {
        fun compute(srcW: Int, srcH: Int, targetW: Int, targetH: Int): LetterboxTransform {
            val scale = min(targetW.toFloat() / srcW.coerceAtLeast(1), targetH.toFloat() / srcH.coerceAtLeast(1))
            val scaledW = srcW * scale
            val scaledH = srcH * scale
            val padX = (targetW - scaledW) / 2f
            val padY = (targetH - scaledH) / 2f
            return LetterboxTransform(srcW, srcH, targetW, targetH, scale, padX, padY)
        }
    }
}

/**
 * Low-latency image preprocessing using Android's hardware-accelerated Bitmap/Matrix APIs
 * (avoids adding a ~50 MB OpenCV AAR for simple resize/crop/rotate/tensor packing).
 */
class ImageProcessingManager(private val memoryManager: ImageMemoryManager) {

    fun resizeIfNeeded(source: Bitmap, maxWidth: Int): Bitmap {
        if (source.width <= maxWidth) return source
        val scale = maxWidth.toFloat() / source.width.toFloat()
        val targetW = maxWidth.coerceAtLeast(1)
        val targetH = (source.height * scale).toInt().coerceAtLeast(1)
        val scaled = Bitmap.createScaledBitmap(source, targetW, targetH, true)
        return memoryManager.track(scaled)
    }

    fun rotate(source: Bitmap, degrees: Float): Bitmap {
        if (degrees % 360f == 0f) return source
        val matrix = Matrix().apply { postRotate(degrees) }
        val rotated = Bitmap.createBitmap(source, 0, 0, source.width, source.height, matrix, true)
        return memoryManager.track(rotated)
    }

    fun cropRegion(source: Bitmap, bounds: PixelBounds): Bitmap {
        val clamped = bounds.clampTo(source.width, source.height)
        val w = clamped.width.coerceAtLeast(1)
        val h = clamped.height.coerceAtLeast(1)
        val x = clamped.left.coerceAtMost(max(0, source.width - w))
        val y = clamped.top.coerceAtMost(max(0, source.height - h))
        val cropped = Bitmap.createBitmap(source, x, y, w, h)
        return memoryManager.track(cropped)
    }

    /**
     * Extracts a compact 16x16 luma grid for both [ScreenChangeDetector] and [ScreenProtectionDetector].
     */
    fun extractLumaGrid(source: Bitmap): IntArray {
        val thumb = Bitmap.createScaledBitmap(source, 16, 16, true)
        val pixels = IntArray(256)
        thumb.getPixels(pixels, 0, 16, 0, 0, 16, 16)
        if (thumb !== source) memoryManager.recycleSafe(thumb)

        return IntArray(256) { i ->
            val p = pixels[i]
            val r = (p shr 16) and 0xFF
            val g = (p shr 8) and 0xFF
            val b = p and 0xFF
            (r * 299 + g * 587 + b * 114) / 1000
        }
    }

    fun computeFingerprint(source: Bitmap): ScreenChangeDetector.Fingerprint =
        ScreenChangeDetector.fromLumaGrid(extractLumaGrid(source))

    /**
     * Packs an RGB Bitmap into a float array `[H * W * 3]` normalized as `(pixel - mean) / std`,
     * using aspect-ratio-preserving letterbox padding (gray 114, standard YOLOv8 preprocessing).
     * Reuses caller-owned [output] and optional [pixelScratch] arrays to minimize GC churn.
     */
    fun packRgbLetterboxFloatTensor(
        source: Bitmap,
        targetWidth: Int,
        targetHeight: Int,
        mean: Float = 0f,
        std: Float = 255f,
        padGray: Int = 114,
        output: FloatArray,
        pixelScratch: IntArray? = null,
    ): LetterboxTransform {
        val required = targetWidth * targetHeight * 3
        require(output.size >= required) { "Output buffer too small: ${output.size} < $required" }

        val transform = LetterboxTransform.compute(source.width, source.height, targetWidth, targetHeight)
        val canvasBmp = memoryManager.track(Bitmap.createBitmap(targetWidth, targetHeight, Bitmap.Config.ARGB_8888))
        val scaledW = (source.width * transform.scale).roundToInt().coerceAtLeast(1)
        val scaledH = (source.height * transform.scale).roundToInt().coerceAtLeast(1)
        val scaled = memoryManager.track(Bitmap.createScaledBitmap(source, scaledW, scaledH, true))
        try {
            val canvas = Canvas(canvasBmp)
            canvas.drawColor(Color.rgb(padGray, padGray, padGray))
            canvas.drawBitmap(scaled, transform.padX, transform.padY, null)

            val pixels = if (pixelScratch != null && pixelScratch.size >= targetWidth * targetHeight) {
                pixelScratch
            } else {
                IntArray(targetWidth * targetHeight)
            }
            canvasBmp.getPixels(pixels, 0, targetWidth, 0, 0, targetWidth, targetHeight)

            val invStd = if (std == 0f) 1f else 1f / std
            var outIdx = 0
            val count = targetWidth * targetHeight
            for (i in 0 until count) {
                val p = pixels[i]
                output[outIdx++] = (((p shr 16) and 0xFF) - mean) * invStd
                output[outIdx++] = (((p shr 8) and 0xFF) - mean) * invStd
                output[outIdx++] = ((p and 0xFF) - mean) * invStd
            }
            return transform
        } finally {
            memoryManager.recycleSafe(scaled)
            memoryManager.recycleSafe(canvasBmp)
        }
    }

    /**
     * Plain stretch RGB float packing for non-letterboxed models.
     */
    fun packRgbFloatTensor(
        source: Bitmap,
        targetWidth: Int,
        targetHeight: Int,
        mean: Float = 0f,
        std: Float = 255f,
        output: FloatArray,
    ) {
        val required = targetWidth * targetHeight * 3
        require(output.size >= required) { "Output buffer too small: ${output.size} < $required" }
        val resized = if (source.width == targetWidth && source.height == targetHeight) {
            source
        } else {
            memoryManager.track(Bitmap.createScaledBitmap(source, targetWidth, targetHeight, true))
        }
        try {
            val pixels = IntArray(targetWidth * targetHeight)
            resized.getPixels(pixels, 0, targetWidth, 0, 0, targetWidth, targetHeight)
            val invStd = if (std == 0f) 1f else 1f / std
            var outIdx = 0
            for (p in pixels) {
                output[outIdx++] = (((p shr 16) and 0xFF) - mean) * invStd
                output[outIdx++] = (((p shr 8) and 0xFF) - mean) * invStd
                output[outIdx++] = ((p and 0xFF) - mean) * invStd
            }
        } finally {
            if (resized !== source) memoryManager.recycleSafe(resized)
        }
    }

    fun safeClampUnit(value: Float): Float = min(1f, max(0f, value))

    @Suppress("unused")
    fun writeToFloatBuffer(values: FloatArray, dest: FloatBuffer) {
        dest.clear()
        dest.put(values)
        dest.flip()
    }
}
