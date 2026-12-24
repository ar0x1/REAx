package com.freefall.android.vision

import android.accessibilityservice.AccessibilityService
import android.graphics.Bitmap
import android.os.Build
import android.util.Log
import android.view.Display
import com.freefall.android.service.FreefallAccessibilityService
import com.freefall.android.service.ScreenCaptureService
import kotlinx.coroutines.suspendCancellableCoroutine
import java.util.concurrent.Executors
import kotlin.coroutines.resume

/**
 * Unified local-only screenshot capture manager following strict priority:
 * 1. Android API 34+ (Private mode): `AccessibilityService.takeScreenshotOfWindow()`
 * 2. Android API 30+: `AccessibilityService.takeScreenshot()`
 *    (NEVER falls back to MediaProjection on API 30+ to bypass protected windows!)
 * 3. Android API 26–29: `ScreenCaptureService` (`MediaProjection` + `ImageReader`) fallback.
 * 4. Accessibility-only fallback (`SECURE_OR_UNAVAILABLE` / `CONSENT_REQUIRED` / `ACCESSIBILITY_UNAVAILABLE`).
 *
 * Never writes screenshots to disk, never uploads images, and never bypasses `FLAG_SECURE`.
 */
class ScreenCaptureManager(
    private val memoryManager: ImageMemoryManager,
) {
    companion object {
        private const val TAG = "ScreenCaptureManager"
    }

    data class CaptureResult(
        val bitmap: Bitmap?,
        val source: String, // "accessibility_window" | "accessibility_display" | "media_projection" | "none"
        val state: ScreenCaptureState,
        val reason: String = "",
    )

    private val callbackExecutor = Executors.newSingleThreadExecutor()

    suspend fun capture(
        privateTargetWindowId: Int? = null,
    ): CaptureResult {
        val service = FreefallAccessibilityService.instance ?: run {
            Log.d(TAG, "AccessibilityService unavailable; cannot capture screenshot")
            return CaptureResult(null, "none", ScreenCaptureState.ACCESSIBILITY_UNAVAILABLE, "accessibility_not_enabled")
        }
        if (!memoryManager.hasSufficientMemory()) {
            Log.w(TAG, "Low memory headroom; skipping screenshot capture")
            return CaptureResult(null, "none", ScreenCaptureState.SECURE_OR_UNAVAILABLE, "low_memory")
        }

        // Priority 1 & 2: Android API 30+ uses official Accessibility screenshot APIs exclusively.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE && privateTargetWindowId != null) {
                val winRes = captureWindowApi34(service, privateTargetWindowId)
                if (winRes.bitmap != null) {
                    return CaptureResult(
                        bitmap = memoryManager.track(winRes.bitmap),
                        source = "accessibility_window",
                        state = ScreenCaptureState.OK,
                    )
                }
                // Explicit secure-window failure: do NOT try alternative capture paths!
                if (winRes.errorCode == AccessibilityService.ERROR_TAKE_SCREENSHOT_SECURE_WINDOW) {
                    val assessed = ScreenProtectionDetector.assessAccessibilityError(winRes.errorCode)
                    return CaptureResult(null, "none", ScreenCaptureState.SECURE_OR_UNAVAILABLE, assessed.reason)
                }
            }

            val dispRes = captureDisplayApi30(service)
            if (dispRes.bitmap != null) {
                return CaptureResult(
                    bitmap = memoryManager.track(dispRes.bitmap),
                    source = "accessibility_display",
                    state = ScreenCaptureState.OK,
                )
            }
            val assessed = dispRes.errorCode?.let { ScreenProtectionDetector.assessAccessibilityError(it) }
                ?: ScreenProtectionDetector.Assessment(ScreenProtectionDetector.FrameStatus.SECURE_OR_UNAVAILABLE, "null_capture")
            Log.w(TAG, "API 30+ screenshot unavailable (${assessed.reason}); switching to Accessibility-only (no MediaProjection workaround)")
            return CaptureResult(null, "none", ScreenCaptureState.SECURE_OR_UNAVAILABLE, assessed.reason)
        }

        // Priority 3: Android API 26–29 uses active MediaProjection session from ScreenCaptureService.
        if (!ScreenCaptureService.isRunning) {
            val reason = if (ScreenCaptureService.consentRevoked) {
                "media_projection_revoked"
            } else {
                "media_projection_consent_required"
            }
            Log.d(TAG, "API ${Build.VERSION.SDK_INT} < 30: $reason")
            return CaptureResult(null, "none", ScreenCaptureState.CONSENT_REQUIRED, reason)
        }

        val mpBitmap = ScreenCaptureService.acquireVisionBitmapCopy()
        return if (mpBitmap != null) {
            CaptureResult(
                bitmap = memoryManager.track(mpBitmap),
                source = "media_projection",
                state = ScreenCaptureState.OK,
            )
        } else {
            CaptureResult(
                bitmap = null,
                source = "none",
                state = ScreenCaptureState.SECURE_OR_UNAVAILABLE,
                reason = "media_projection_frame_unavailable",
            )
        }
    }

    private data class ApiScreenshotOutcome(
        val bitmap: Bitmap?,
        val errorCode: Int?,
    )

    private suspend fun captureDisplayApi30(service: AccessibilityService): ApiScreenshotOutcome {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return ApiScreenshotOutcome(null, null)
        return suspendCancellableCoroutine { cont ->
            runCatching {
                service.takeScreenshot(
                    Display.DEFAULT_DISPLAY,
                    callbackExecutor,
                    object : AccessibilityService.TakeScreenshotCallback {
                        override fun onSuccess(screenshot: AccessibilityService.ScreenshotResult) {
                            val bmp = copyAndCloseResult(screenshot)
                            if (cont.isActive) cont.resume(ApiScreenshotOutcome(bmp, null))
                            else memoryManager.recycleSafe(bmp)
                        }

                        override fun onFailure(errorCode: Int) {
                            Log.w(TAG, "takeScreenshot failed with code=$errorCode")
                            if (cont.isActive) cont.resume(ApiScreenshotOutcome(null, errorCode))
                        }
                    },
                )
            }.onFailure { err ->
                Log.w(TAG, "takeScreenshot threw: ${err.message}")
                if (cont.isActive) cont.resume(ApiScreenshotOutcome(null, null))
            }
        }
    }

    private suspend fun captureWindowApi34(service: AccessibilityService, windowId: Int): ApiScreenshotOutcome {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return ApiScreenshotOutcome(null, null)
        return suspendCancellableCoroutine { cont ->
            runCatching {
                service.takeScreenshotOfWindow(
                    windowId,
                    callbackExecutor,
                    object : AccessibilityService.TakeScreenshotCallback {
                        override fun onSuccess(screenshot: AccessibilityService.ScreenshotResult) {
                            val bmp = copyAndCloseResult(screenshot)
                            if (cont.isActive) cont.resume(ApiScreenshotOutcome(bmp, null))
                            else memoryManager.recycleSafe(bmp)
                        }

                        override fun onFailure(errorCode: Int) {
                            Log.w(TAG, "takeScreenshotOfWindow($windowId) failed code=$errorCode")
                            if (cont.isActive) cont.resume(ApiScreenshotOutcome(null, errorCode))
                        }
                    },
                )
            }.onFailure { err ->
                Log.w(TAG, "takeScreenshotOfWindow threw: ${err.message}")
                if (cont.isActive) cont.resume(ApiScreenshotOutcome(null, null))
            }
        }
    }

    private fun copyAndCloseResult(screenshot: AccessibilityService.ScreenshotResult): Bitmap? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return null
        val hwBuffer = screenshot.hardwareBuffer
        return try {
            val wrapped = Bitmap.wrapHardwareBuffer(hwBuffer, screenshot.colorSpace) ?: return null
            val software = wrapped.copy(Bitmap.Config.ARGB_8888, false)
            wrapped.recycle()
            software
        } catch (t: Throwable) {
            Log.w(TAG, "Failed converting screenshot buffer: ${t.message}")
            null
        } finally {
            runCatching { hwBuffer.close() }
        }
    }

    fun release() {
        callbackExecutor.shutdown()
    }
}
