package com.freefall.android.vision

/**
 * Classifies screenshot availability and suspiciously blank/black frames WITHOUT
 * assuming every black frame is definitively `FLAG_SECURE` (e.g., dark loading screen
 * or OLED black splash can look identical).
 *
 * Pure Kotlin (no Android framework imports) for JVM unit testing.
 */
object ScreenProtectionDetector {

    enum class FrameStatus {
        OK,
        SECURE_OR_UNAVAILABLE,
    }

    data class Assessment(
        val status: FrameStatus,
        val reason: String,
    )

    /**
     * Evaluates a downsampled luma array (values 0..255) for uniform-black frames.
     *
     * Rules:
     * - Normal dark mode apps still have text/icons/dividers (`maxLuma > 18` or `nonBlackRatio > 0.015`).
     * - A frame is flagged `SECURE_OR_UNAVAILABLE` only when nearly EVERY pixel is pure/near black
     *   (`nearBlackRatio >= 0.995` and `maxLuma <= 8`).
     */
    fun assessLumaSamples(luma: IntArray): Assessment {
        if (luma.isEmpty()) {
            return Assessment(FrameStatus.SECURE_OR_UNAVAILABLE, "empty_frame")
        }
        var maxLuma = 0
        var nearBlackCount = 0
        var sum = 0L
        for (value in luma) {
            val v = value.coerceIn(0, 255)
            if (v > maxLuma) maxLuma = v
            if (v <= 8) nearBlackCount++
            sum += v
        }
        val nearBlackRatio = nearBlackCount.toFloat() / luma.size.toFloat()
        val mean = sum.toFloat() / luma.size.toFloat()

        return if (nearBlackRatio >= 0.995f && maxLuma <= 8) {
            Assessment(
                status = FrameStatus.SECURE_OR_UNAVAILABLE,
                reason = "uniform_black_frame(max=$maxLuma,mean=${"%.1f".format(mean)})",
            )
        } else {
            Assessment(FrameStatus.OK, "valid_visual_frame")
        }
    }

    /**
     * Classifies `AccessibilityService.TakeScreenshotCallback.onFailure(errorCode)`.
     * Never claims certainty beyond what Android explicitly reports.
     */
    fun assessAccessibilityError(errorCode: Int): Assessment {
        val reason = when (errorCode) {
            1 -> "accessibility_internal_error" // ERROR_TAKE_SCREENSHOT_INTERNAL_ERROR
            2 -> "accessibility_no_access" // ERROR_TAKE_SCREENSHOT_NO_ACCESSIBILITY_ACCESS
            3 -> "accessibility_interval_rate_limited" // ERROR_TAKE_SCREENSHOT_INTERVAL_TIME_SHORT
            4 -> "accessibility_invalid_display" // ERROR_TAKE_SCREENSHOT_INVALID_DISPLAY
            5 -> "accessibility_invalid_window" // ERROR_TAKE_SCREENSHOT_INVALID_WINDOW
            6 -> "accessibility_secure_window" // ERROR_TAKE_SCREENSHOT_SECURE_WINDOW
            else -> "accessibility_error_code_$errorCode"
        }
        return Assessment(FrameStatus.SECURE_OR_UNAVAILABLE, reason)
    }
}
