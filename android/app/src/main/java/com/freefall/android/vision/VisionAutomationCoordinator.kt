package com.freefall.android.vision

import android.content.Context
import android.os.SystemClock
import android.util.Log
import com.freefall.android.protocol.SafetyGate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext

/**
 * Coordinates the complete on-device screen vision pipeline:
 * 1. Read Accessibility tree (`AccessibilityScreenReader`)
 * 2. Capture screenshot locally (`ScreenCaptureManager`: API 34+ window -> API 30+ display -> API 26–29 MediaProjection)
 * 3. Detect uniform-black / protected / unavailable frames (`ScreenProtectionDetector`) -> Accessibility-only fallback
 * 4. Detect screen change (`ScreenChangeDetector`) & resize (`ImageProcessingManager`)
 * 5. Run ML Kit OCR (Latin + Devanagari) & bundled/imported LiteRT YOLOv8 UI detector concurrently
 * 6. Fuse & deduplicate (`AccessibilityVisionFusion`), strictly keeping password fields masked
 * 7. Return compact `VisionSnapshot` (never sends raw screenshots to FunctionGemma 270M!)
 */
class VisionAutomationCoordinator(
    context: Context,
    private val maxCaptureWidth: Int = 720,
) {
    companion object {
        private const val TAG = "VisionCoordinator"
    }

    val memoryManager = ImageMemoryManager()
    val imageProcessor = ImageProcessingManager(memoryManager)
    val changeDetector = ScreenChangeDetector()
    val captureManager = ScreenCaptureManager(memoryManager)
    val ocrManager = MLKitOCRManager()
    val inferenceManager = LiteRTInferenceManager()
    val detectionManager = VisionDetectionManager(context, inferenceManager, imageProcessor)
    val accessibilityReader = AccessibilityScreenReader()

    @Volatile
    private var lastOcrElements: List<OcrTextElement> = emptyList()

    @Volatile
    private var lastVisualDetections: List<VisualDetection> = emptyList()

    suspend fun inspectCurrentScreen(
        screenWidth: Int,
        screenHeight: Int,
        privateTargetPackage: String?,
        hidePasswordManagers: Boolean,
        enableOcr: Boolean = true,
    ): VisionSnapshot = withContext(Dispatchers.Default) {
        val started = SystemClock.elapsedRealtime()
        val generationAtStart = changeDetector.currentGeneration()

        // 1. Always read Accessibility first (fast, zero-memory, enforces Private mode & password bounds).
        val axResult = accessibilityReader.read(
            screenWidth = screenWidth,
            screenHeight = screenHeight,
            privateTargetPackage = privateTargetPackage,
        )

        // Never capture pixels when a password manager is foreground and privacy shield is enabled.
        val skipPixels = (hidePasswordManagers && SafetyGate.isPasswordManager(axResult.activePackage)) ||
            (!privateTargetPackage.isNullOrBlank() && axResult.activePackage != privateTargetPackage)

        var captureSource = "none"
        var captureState = ScreenCaptureState.OK
        var captureReason = ""
        var fingerprintHash = 0L
        var ocrElements: List<OcrTextElement> = emptyList()
        var visualDetections: List<VisualDetection> = emptyList()
        var ocrRan = false
        var visualRan = false

        val needPixels = enableOcr || detectionManager.status.value == VisionDetectorStatus.READY

        if (skipPixels) {
            captureState = ScreenCaptureState.PRIVACY_SHIELD
            captureReason = "privacy_shield_active"
            lastOcrElements = emptyList()
            lastVisualDetections = emptyList()
            Log.d(TAG, "Privacy shield skipped screenshot capture for pkg=${axResult.activePackage}")
        } else if (needPixels) {
            val captured = captureManager.capture(
                privateTargetWindowId = if (!privateTargetPackage.isNullOrBlank()) axResult.activeWindowId else null,
            )
            captureState = captured.state
            captureReason = captured.reason
            val rawBmp = captured.bitmap

            if (rawBmp != null && captured.state == ScreenCaptureState.OK) {
                captureSource = captured.source
                var processedBmp = rawBmp
                try {
                    processedBmp = imageProcessor.resizeIfNeeded(rawBmp, maxCaptureWidth)
                    val lumaGrid = imageProcessor.extractLumaGrid(processedBmp)

                    // Check for uniform-black frames WITHOUT assuming every black frame is FLAG_SECURE.
                    val protectionCheck = ScreenProtectionDetector.assessLumaSamples(lumaGrid)
                    if (protectionCheck.status == ScreenProtectionDetector.FrameStatus.SECURE_OR_UNAVAILABLE) {
                        captureState = ScreenCaptureState.SECURE_OR_UNAVAILABLE
                        captureReason = protectionCheck.reason
                        captureSource = "none"
                        lastOcrElements = emptyList()
                        lastVisualDetections = emptyList()
                        Log.i(TAG, "Frame flagged SECURE_OR_UNAVAILABLE (${protectionCheck.reason}); falling back to Accessibility-only")
                    } else {
                        val fingerprint = ScreenChangeDetector.fromLumaGrid(lumaGrid)
                        fingerprintHash = fingerprint.hash64

                        val changed = changeDetector.checkAndUpdate(fingerprint)
                        if (!changed && (lastOcrElements.isNotEmpty() || lastVisualDetections.isNotEmpty())) {
                            ocrElements = lastOcrElements
                            visualDetections = lastVisualDetections
                            ocrRan = enableOcr
                            visualRan = detectionManager.status.value == VisionDetectorStatus.READY
                        } else {
                            val ocrMapper = ActionCoordinateMapper(
                                screenWidth = screenWidth,
                                screenHeight = screenHeight,
                                captureWidth = processedBmp.width,
                                captureHeight = processedBmp.height,
                            )

                            coroutineScope {
                                val ocrDeferred = async(Dispatchers.Default) {
                                    if (enableOcr) {
                                        ocrManager.recognize(
                                            bitmap = processedBmp,
                                            fingerprintHash = fingerprintHash,
                                            mapper = ocrMapper,
                                            includeDevanagari = true,
                                        )
                                    } else {
                                        emptyList()
                                    }
                                }
                                val visualDeferred = async(Dispatchers.Default) {
                                    if (detectionManager.status.value == VisionDetectorStatus.READY) {
                                        detectionManager.detect(processedBmp, screenWidth, screenHeight)
                                    } else {
                                        emptyList()
                                    }
                                }
                                ocrElements = ocrDeferred.await()
                                visualDetections = visualDeferred.await()
                            }

                            if (changeDetector.currentGeneration() >= generationAtStart) {
                                lastOcrElements = ocrElements
                                lastVisualDetections = visualDetections
                            }
                            ocrRan = enableOcr
                            visualRan = detectionManager.status.value == VisionDetectorStatus.READY
                        }
                    }
                } finally {
                    if (processedBmp !== rawBmp) {
                        memoryManager.recycleSafe(processedBmp)
                    }
                    memoryManager.recycleSafe(rawBmp)
                }
            } else {
                // Capture unavailable / protected: clear stale vision caches and use Accessibility-only.
                lastOcrElements = emptyList()
                lastVisualDetections = emptyList()
            }
        }

        val fused = AccessibilityVisionFusion.fuse(
            screenWidth = screenWidth,
            screenHeight = screenHeight,
            accessibilityElements = axResult.elements,
            ocrElements = ocrElements,
            visualDetections = visualDetections,
            captureSource = captureSource,
            ocrActive = ocrRan,
            visualDetectorActive = visualRan,
        ).copy(
            captureState = captureState,
            captureReason = captureReason,
        )

        val elapsed = SystemClock.elapsedRealtime() - started
        Log.d(
            TAG,
            "Screen context ready in ${elapsed}ms: state=$captureState reason=$captureReason " +
                "elements=${fused.elements.size} (ax=${axResult.elements.size}, ocr=${ocrElements.size}, vis=${visualDetections.size}, src=$captureSource)"
        )

        VisionSnapshot(
            context = fused,
            activePackage = axResult.activePackage,
            passwordBounds = axResult.passwordBounds,
            frameFingerprint = fingerprintHash,
            latencyMs = elapsed,
            captureState = captureState,
            captureReason = captureReason,
        )
    }

    fun release() {
        ocrManager.close()
        inferenceManager.shutdown()
        captureManager.release()
        memoryManager.releaseAll()
    }
}
