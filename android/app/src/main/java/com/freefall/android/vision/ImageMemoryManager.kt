package com.freefall.android.vision

import android.graphics.Bitmap
import android.util.Log
import java.util.Collections
import java.util.WeakHashMap

/**
 * Manages temporary screenshot and preprocessed Bitmaps to minimize RAM spikes
 * and prevent native allocation leaks during repeated vision passes.
 */
class ImageMemoryManager(
    private val minFreeMemoryBytes: Long = 32L * 1024L * 1024L,
) {
    companion object {
        private const val TAG = "ImageMemoryManager"
    }

    private val trackedBitmaps = Collections.newSetFromMap(WeakHashMap<Bitmap, Boolean>())

    fun track(bitmap: Bitmap): Bitmap {
        synchronized(trackedBitmaps) { trackedBitmaps.add(bitmap) }
        return bitmap
    }

    fun recycleSafe(bitmap: Bitmap?) {
        if (bitmap == null) return
        synchronized(trackedBitmaps) { trackedBitmaps.remove(bitmap) }
        if (!bitmap.isRecycled) {
            runCatching { bitmap.recycle() }
                .onFailure { Log.w(TAG, "Failed to recycle bitmap: ${it.message}") }
        }
    }

    inline fun <T> useAndRecycle(bitmap: Bitmap, block: (Bitmap) -> T): T {
        track(bitmap)
        return try {
            block(bitmap)
        } finally {
            recycleSafe(bitmap)
        }
    }

    fun hasSufficientMemory(): Boolean {
        val rt = Runtime.getRuntime()
        val used = rt.totalMemory() - rt.freeMemory()
        val available = rt.maxMemory() - used
        return available >= minFreeMemoryBytes
    }

    fun releaseAll() {
        val snapshot = synchronized(trackedBitmaps) {
            trackedBitmaps.toList().also { trackedBitmaps.clear() }
        }
        for (bmp in snapshot) {
            if (!bmp.isRecycled) {
                runCatching { bmp.recycle() }
            }
        }
    }
}
