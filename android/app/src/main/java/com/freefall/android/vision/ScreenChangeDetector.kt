package com.freefall.android.vision

import kotlin.math.abs

/**
 * Pure-Kotlin perceptual screen-change detector using a 16x16 luma grid.
 * Prevents duplicate OCR/inference work and provides a monotonic generation ID
 * so stale background tasks cancel immediately when the screen changes.
 */
class ScreenChangeDetector(
    private val meanDiffThreshold: Float = 4.5f,
    private val hashBitThreshold: Int = 6,
) {
    data class Fingerprint(
        val hash64: Long,
        val lumaGrid: IntArray, // 256 samples (0..255)
    ) {
        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (other !is Fingerprint) return false
            return hash64 == other.hash64 && lumaGrid.contentEquals(other.lumaGrid)
        }

        override fun hashCode(): Int = 31 * hash64.hashCode() + lumaGrid.contentHashCode()
    }

    @Volatile
    private var lastFingerprint: Fingerprint? = null

    @Volatile
    private var generation: Long = 0L

    fun currentGeneration(): Long = generation

    fun bumpGeneration(): Long {
        generation += 1L
        return generation
    }

    /**
     * Returns true if [next] differs significantly from the last processed frame.
     * Updates stored fingerprint when changed.
     */
    @Synchronized
    fun checkAndUpdate(next: Fingerprint): Boolean {
        val prev = lastFingerprint
        if (prev == null || hasChanged(prev, next)) {
            lastFingerprint = next
            generation += 1L
            return true
        }
        return false
    }

    fun hasChanged(a: Fingerprint, b: Fingerprint): Boolean {
        val hamming = java.lang.Long.bitCount(a.hash64 xor b.hash64)
        if (hamming >= hashBitThreshold) return true

        val size = minOf(a.lumaGrid.size, b.lumaGrid.size)
        if (size == 0) return true
        var sum = 0L
        for (i in 0 until size) {
            sum += abs(a.lumaGrid[i] - b.lumaGrid[i])
        }
        return (sum.toFloat() / size.toFloat()) >= meanDiffThreshold
    }

    fun reset() {
        synchronized(this) {
            lastFingerprint = null
            generation += 1L
        }
    }

    companion object {
        /**
         * Builds a compact 64-bit average hash + 256-sample luma grid from a 16x16 luma array.
         */
        fun fromLumaGrid(luma: IntArray): Fingerprint {
            require(luma.isNotEmpty()) { "Luma grid cannot be empty" }
            val avg = luma.sum() / luma.size
            var hash = 0L
            val bits = minOf(64, luma.size)
            val step = maxOf(1, luma.size / bits)
            for (b in 0 until bits) {
                val sample = luma[minOf(b * step, luma.lastIndex)]
                if (sample >= avg) {
                    hash = hash or (1L shl b)
                }
            }
            return Fingerprint(hash64 = hash, lumaGrid = luma.copyOf())
        }
    }
}
