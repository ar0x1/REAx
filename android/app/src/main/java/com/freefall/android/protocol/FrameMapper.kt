package com.freefall.android.protocol

import kotlin.math.max
import kotlin.math.min
import kotlin.math.round

/**
 * Pure-math coordinate mapping between downscaled captured frame pixels and
 * real Android display pixels. Exact port of `src/freefall/act/mapping.py`.
 */
data class FrameMapper(
    val shotWidth: Int,
    val shotHeight: Int,
    val originX: Double = 0.0,
    val originY: Double = 0.0,
    val displayWidthPx: Double,
    val displayHeightPx: Double,
    val displayId: Int = 0,
) {
    init {
        require(shotWidth > 0 && shotHeight > 0) { "Shot dimensions must be positive" }
        require(displayWidthPx > 0.0 && displayHeightPx > 0.0) { "Display dimensions must be positive" }
    }

    data class Point(val x: Double, val y: Double)
    data class IntPoint(val x: Int, val y: Int)

    /**
     * Maps frame pixel `(x, y)` to clamped global display coordinate rounded to 0.1 px.
     */
    fun toGlobal(x: Double, y: Double): Point {
        val cx = min(max(x, 0.0), (shotWidth - 1).toDouble())
        val cy = min(max(y, 0.0), (shotHeight - 1).toDouble())
        val gx = originX + (cx + 0.5) * displayWidthPx / shotWidth
        val gy = originY + (cy + 0.5) * displayHeightPx / shotHeight
        return Point(round1(gx), round1(gy))
    }

    /**
     * Maps global display coordinate `(gx, gy)` back to screenshot pixel, or null if outside display.
     */
    fun toShot(gx: Double, gy: Double): IntPoint? {
        val lx = gx - originX
        val ly = gy - originY
        if (lx < 0.0 || lx >= displayWidthPx || ly < 0.0 || ly >= displayHeightPx) {
            return null
        }
        return IntPoint(
            x = (lx * shotWidth / displayWidthPx).toInt(),
            y = (ly * shotHeight / displayHeightPx).toInt(),
        )
    }

    fun scaleDelta(dx: Double, dy: Double): Point =
        Point(dx * displayWidthPx / shotWidth, dy * displayHeightPx / shotHeight)

    private fun round1(value: Double): Double = round(value * 10.0) / 10.0
}
