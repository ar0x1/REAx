package com.freefall.android.vision

import com.freefall.android.protocol.FrameMapper

/**
 * Unified coordinate mapping, normalization, bounds validation, and ambiguity
 * detection shared by Vision fusion, FunctionGemma tool calls, and gesture execution.
 */
class ActionCoordinateMapper(
    val screenWidth: Int,
    val screenHeight: Int,
    val captureWidth: Int = screenWidth,
    val captureHeight: Int = screenHeight,
) {
    private val frameMapper = FrameMapper(
        shotWidth = captureWidth.coerceAtLeast(1),
        shotHeight = captureHeight.coerceAtLeast(1),
        displayWidthPx = screenWidth.toDouble().coerceAtLeast(1.0),
        displayHeightPx = screenHeight.toDouble().coerceAtLeast(1.0),
    )

    data class NormalizedBounds(
        val left: Float,
        val top: Float,
        val right: Float,
        val bottom: Float,
    )

    sealed class TargetValidation {
        data class Valid(val x: Float, val y: Float, val element: UnifiedElement?) : TargetValidation()
        data class Rejected(val reason: String, val errorCode: String) : TargetValidation()
    }

    /**
     * Converts capture/OCR/detector pixel bounds into clamped real screen pixel bounds.
     */
    fun captureBoundsToScreen(bounds: PixelBounds): PixelBounds {
        val sx = screenWidth.toDouble() / captureWidth.coerceAtLeast(1).toDouble()
        val sy = screenHeight.toDouble() / captureHeight.coerceAtLeast(1).toDouble()
        return PixelBounds(
            left = (bounds.left * sx).toInt(),
            top = (bounds.top * sy).toInt(),
            right = (bounds.right * sx).toInt(),
            bottom = (bounds.bottom * sy).toInt(),
        ).clampTo(screenWidth, screenHeight)
    }

    /**
     * Converts normalized `[0..1]` detector coordinates into clamped screen pixel bounds.
     */
    fun normalizedToScreen(left: Float, top: Float, right: Float, bottom: Float): PixelBounds =
        PixelBounds(
            left = (left.coerceIn(0f, 1f) * screenWidth).toInt(),
            top = (top.coerceIn(0f, 1f) * screenHeight).toInt(),
            right = (right.coerceIn(0f, 1f) * screenWidth).toInt(),
            bottom = (bottom.coerceIn(0f, 1f) * screenHeight).toInt(),
        ).clampTo(screenWidth, screenHeight)

    fun toNormalized(bounds: PixelBounds): NormalizedBounds {
        val w = screenWidth.coerceAtLeast(1).toFloat()
        val h = screenHeight.coerceAtLeast(1).toFloat()
        return NormalizedBounds(
            left = (bounds.left / w).coerceIn(0f, 1f),
            top = (bounds.top / h).coerceIn(0f, 1f),
            right = (bounds.right / w).coerceIn(0f, 1f),
            bottom = (bounds.bottom / h).coerceIn(0f, 1f),
        )
    }

    fun capturePointToScreen(x: Double, y: Double): Point2D {
        val p = frameMapper.toGlobal(x, y)
        return Point2D(p.x.toInt(), p.y.toInt())
    }

    /**
     * Validates a tap coordinate against screen dimensions and password-field safety bounds.
     */
    fun validateTapPoint(
        x: Int,
        y: Int,
        element: UnifiedElement? = null,
        passwordBounds: List<PixelBounds> = emptyList(),
    ): TargetValidation {
        if (x !in 0 until screenWidth || y !in 0 until screenHeight) {
            return TargetValidation.Rejected("Coordinate ($x, $y) outside screen ${screenWidth}x$screenHeight", "no_frame_mapping")
        }
        if (element?.isPassword == true || passwordBounds.any { x in it.left..it.right && y in it.top..it.bottom }) {
            return TargetValidation.Rejected("Target lies inside a password field", "secure_field")
        }
        return TargetValidation.Valid(x.toFloat(), y.toFloat(), element)
    }

    /**
     * Resolves a text/visual query unambiguously. Returns Rejected if two distinct
     * candidates tie closely in score, preventing accidental taps.
     */
    fun resolveUniqueElement(
        query: String,
        elements: List<UnifiedElement>,
    ): TargetValidation {
        val q = query.trim().lowercase()
        if (q.isEmpty()) return TargetValidation.Rejected("Empty target query", "bad_command")

        val scored = elements
            .filter { !it.isPassword }
            .mapNotNull { el ->
                val txt = el.text?.trim()?.lowercase().orEmpty()
                val score = when {
                    txt == q -> 100
                    txt.isNotEmpty() && txt.startsWith(q) -> 90
                    txt.isNotEmpty() && q in txt -> 78
                    el.type.lowercase() == q -> 60
                    else -> 0
                }
                if (score > 0) el to score else null
            }
            .sortedByDescending { it.second }

        if (scored.isEmpty()) {
            return TargetValidation.Rejected("No screen element matches '$query'", "stale_target")
        }
        if (scored.size >= 2 && scored[0].second == scored[1].second && scored[0].second < 95) {
            return TargetValidation.Rejected(
                "Ambiguous target '$query' (${scored.size} matching elements)",
                "stale_target",
            )
        }
        val best = scored.first().first
        return validateTapPoint(best.center.x, best.center.y, best)
    }
}
