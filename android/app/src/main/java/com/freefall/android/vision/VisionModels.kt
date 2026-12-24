package com.freefall.android.vision

import com.freefall.android.protocol.SafetyGate
import kotlinx.serialization.Serializable

@Serializable
data class PixelBounds(
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int,
) {
    val width: Int get() = (right - left).coerceAtLeast(0)
    val height: Int get() = (bottom - top).coerceAtLeast(0)
    val area: Long get() = width.toLong() * height.toLong()
    val centerX: Int get() = left + width / 2
    val centerY: Int get() = top + height / 2

    fun center(): Point2D = Point2D(centerX, centerY)

    fun toSafetyBounds(): SafetyGate.Bounds = SafetyGate.Bounds(left, top, right, bottom)

    fun intersects(other: PixelBounds): Boolean =
        left < other.right && right > other.left && top < other.bottom && bottom > other.top

    fun intersectionArea(other: PixelBounds): Long {
        val ix1 = maxOf(left, other.left)
        val iy1 = maxOf(top, other.top)
        val ix2 = minOf(right, other.right)
        val iy2 = minOf(bottom, other.bottom)
        return if (ix2 > ix1 && iy2 > iy1) (ix2 - ix1).toLong() * (iy2 - iy1).toLong() else 0L
    }

    fun iou(other: PixelBounds): Float {
        val inter = intersectionArea(other)
        if (inter == 0L) return 0f
        val union = area + other.area - inter
        return if (union <= 0L) 0f else inter.toFloat() / union.toFloat()
    }

    fun containmentRatio(other: PixelBounds): Float {
        val inter = intersectionArea(other)
        val minArea = minOf(area, other.area)
        return if (minArea <= 0L) 0f else inter.toFloat() / minArea.toFloat()
    }

    fun clampTo(maxW: Int, maxH: Int): PixelBounds {
        val l = left.coerceIn(0, maxW)
        val t = top.coerceIn(0, maxH)
        val r = right.coerceIn(l, maxW)
        val b = bottom.coerceIn(t, maxH)
        return PixelBounds(l, t, r, b)
    }
}

@Serializable
data class Point2D(
    val x: Int,
    val y: Int,
)

@Serializable
data class ScreenDimensions(
    val width: Int,
    val height: Int,
)

/**
 * OCR text block/line extracted locally by ML Kit Text Recognition v2 (Latin / Devanagari).
 */
data class OcrTextElement(
    val text: String,
    val bounds: PixelBounds,
    val script: String, // "latin" or "devanagari"
    val confidence: Float = 0.9f,
)

/**
 * Visual UI element detected locally by a LiteRT `.tflite` detection model.
 */
data class VisualDetection(
    val label: String, // "button", "icon", "input_field", "control", etc.
    val bounds: PixelBounds,
    val confidence: Float,
)

/**
 * Accessibility node normalized into screen coordinates for fusion.
 */
data class AccessibilityElement(
    val axIndex: Int,
    val role: String,
    val text: String?,
    val bounds: PixelBounds,
    val actions: List<String>,
    val isPassword: Boolean,
    val enabled: Boolean,
)

/**
 * Unified screen element combining Accessibility, OCR, and Visual Detection.
 */
@Serializable
data class UnifiedElement(
    val id: String,
    val type: String,
    val text: String? = null,
    val bounds: PixelBounds,
    val center: Point2D,
    val source: List<String>,
    val actions: List<String> = emptyList(),
    val axIndex: Int? = null,
    val confidence: Float = 1.0f,
    val isPassword: Boolean = false,
)

@Serializable
enum class ScreenCaptureState {
    OK,
    PRIVACY_SHIELD,
    SECURE_OR_UNAVAILABLE,
    CONSENT_REQUIRED,
    ACCESSIBILITY_UNAVAILABLE,
}

@Serializable
data class ScreenContext(
    val screen: ScreenDimensions,
    val elements: List<UnifiedElement>,
    val captureSource: String = "none",
    val captureState: ScreenCaptureState = ScreenCaptureState.OK,
    val captureReason: String = "",
    val ocrActive: Boolean = false,
    val visualDetectorActive: Boolean = false,
)

/**
 * Snapshot returned by `VisionAutomationCoordinator` for a single planning turn.
 */
data class VisionSnapshot(
    val context: ScreenContext,
    val activePackage: String?,
    val passwordBounds: List<SafetyGate.Bounds>,
    val frameFingerprint: Long,
    val latencyMs: Long,
    val captureState: ScreenCaptureState = ScreenCaptureState.OK,
    val captureReason: String = "",
)
