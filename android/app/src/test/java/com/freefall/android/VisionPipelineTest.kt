package com.freefall.android

import com.freefall.android.vision.AccessibilityElement
import com.freefall.android.vision.AccessibilityVisionFusion
import com.freefall.android.vision.ActionCoordinateMapper
import com.freefall.android.vision.DetectorModelConfig
import com.freefall.android.vision.LetterboxTransform
import com.freefall.android.vision.OcrTextElement
import com.freefall.android.vision.PixelBounds
import com.freefall.android.vision.ScreenChangeDetector
import com.freefall.android.vision.ScreenContextBuilder
import com.freefall.android.vision.ScreenProtectionDetector
import com.freefall.android.vision.VisualDetection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VisionPipelineTest {
    @Test
    fun fusionDeduplicatesAndPreservesPasswordMasking() {
        val ax = listOf(
            AccessibilityElement(
                axIndex = 1,
                role = "button",
                text = "Settings",
                bounds = PixelBounds(100, 300, 400, 400),
                actions = listOf("press", "focus"),
                isPassword = false,
                enabled = true,
            ),
            AccessibilityElement(
                axIndex = 2,
                role = "secure_text_field",
                text = null,
                bounds = PixelBounds(100, 600, 800, 720),
                actions = emptyList(),
                isPassword = true,
                enabled = true,
            ),
        )
        val ocr = listOf(
            OcrTextElement("Settings", PixelBounds(110, 305, 390, 395), "latin", 0.92f),
            OcrTextElement("MySecret123", PixelBounds(150, 620, 500, 690), "latin", 0.95f),
            OcrTextElement("सेटिंग्स", PixelBounds(100, 900, 360, 980), "devanagari", 0.89f),
        )
        val visual = listOf(
            VisualDetection("Icon", PixelBounds(900, 120, 1000, 220), 0.81f),
        )

        val ctx = AccessibilityVisionFusion.fuse(
            screenWidth = 1080,
            screenHeight = 2400,
            accessibilityElements = ax,
            ocrElements = ocr,
            visualDetections = visual,
            captureSource = "accessibility_display",
            ocrActive = true,
            visualDetectorActive = true,
        )

        val json = ScreenContextBuilder.toJson(ctx)
        assertFalse(json.contains("MySecret123"))
        assertEquals(4, ctx.elements.size)

        val settingsEl = ctx.elements.first { it.text == "Settings" }
        assertTrue("accessibility" in settingsEl.source)
        assertTrue("ocr" in settingsEl.source)
        assertEquals(1, settingsEl.axIndex)

        val hindiEl = ctx.elements.first { it.text == "सेटिंग्स" }
        assertEquals(listOf("ocr"), hindiEl.source)
        assertNull(hindiEl.axIndex)

        val iconEl = ctx.elements.first { it.type == "Icon" }
        assertEquals(listOf("visual"), iconEl.source)
        assertNull(iconEl.text)
    }

    @Test
    fun coordinateMapperValidatesAndRejectsAmbiguousOrPasswordTargets() {
        val mapper = ActionCoordinateMapper(screenWidth = 1080, screenHeight = 2400, captureWidth = 540, captureHeight = 1200)
        val scaled = mapper.captureBoundsToScreen(PixelBounds(50, 150, 200, 200))
        assertEquals(PixelBounds(100, 300, 400, 400), scaled)

        val norm = mapper.normalizedToScreen(0.1f, 0.25f, 0.5f, 0.5f)
        assertEquals(PixelBounds(108, 600, 540, 1200), norm)

        val pwHit = mapper.validateTapPoint(200, 650, passwordBounds = listOf(PixelBounds(100, 600, 800, 720)))
        assertTrue(pwHit is ActionCoordinateMapper.TargetValidation.Rejected)
        assertEquals("secure_field", (pwHit as ActionCoordinateMapper.TargetValidation.Rejected).errorCode)

        val ctx = AccessibilityVisionFusion.fuse(
            1080, 2400,
            accessibilityElements = listOf(
                AccessibilityElement(1, "button", "Open Menu", PixelBounds(10, 10, 200, 90), listOf("press"), false, true),
                AccessibilityElement(2, "button", "Open Details", PixelBounds(10, 200, 200, 290), listOf("press"), false, true),
            ),
            ocrElements = emptyList(),
            visualDetections = emptyList(),
        )
        val ambiguous = mapper.resolveUniqueElement("Open", ctx.elements)
        assertTrue(ambiguous is ActionCoordinateMapper.TargetValidation.Rejected)
    }

    @Test
    fun letterboxReversesPortraitCoordinatesAccurately() {
        val transform = LetterboxTransform.compute(srcW = 1080, srcH = 2400, targetW = 640, targetH = 640)
        // Center of the 640x640 letterboxed canvas must map back to the center of 1080x2400.
        val centerBox = transform.modelPixelsToScreen(270f, 270f, 370f, 370f, 1080, 2400)
        assertTrue(centerBox.centerX in 530..550)
        assertTrue(centerBox.centerY in 1190..1210)
    }

    @Test
    fun defaultYoloLabelsMatchModelCard() {
        val labels = DetectorModelConfig.DEFAULT_ANDROID_UI_LABELS
        assertEquals(21, labels.size)
        assertEquals("BackgroundImage", labels.first())
        assertEquals("UpperTaskBar", labels.last())
        assertTrue("TextButton" in labels)
        assertTrue("Icon" in labels)
        assertTrue("EditText" in labels)
    }

    @Test
    fun screenProtectionDetectorDistinguishesBlackFrameFromDarkMode() {
        val pureBlack = IntArray(256) { 0 }
        val blackRes = ScreenProtectionDetector.assessLumaSamples(pureBlack)
        assertEquals(ScreenProtectionDetector.FrameStatus.SECURE_OR_UNAVAILABLE, blackRes.status)
        assertTrue(blackRes.reason.startsWith("uniform_black_frame"))

        // Dark mode app with readable text highlights
        val darkMode = IntArray(256) { if (it in 40..46) 220 else 12 }
        val darkRes = ScreenProtectionDetector.assessLumaSamples(darkMode)
        assertEquals(ScreenProtectionDetector.FrameStatus.OK, darkRes.status)

        // Android API 30+ ERROR_TAKE_SCREENSHOT_SECURE_WINDOW == 6
        val secureErr = ScreenProtectionDetector.assessAccessibilityError(6)
        assertEquals(ScreenProtectionDetector.FrameStatus.SECURE_OR_UNAVAILABLE, secureErr.status)
        assertEquals("accessibility_secure_window", secureErr.reason)
    }

    @Test
    fun screenChangeDetectorSuppressesDuplicatesAndBumpsGeneration() {
        val detector = ScreenChangeDetector()
        val same = ScreenChangeDetector.fromLumaGrid(IntArray(256) { 120 })
        val different = ScreenChangeDetector.fromLumaGrid(IntArray(256) { if (it < 128) 20 else 230 })

        assertTrue(detector.checkAndUpdate(same))
        val gen1 = detector.currentGeneration()
        assertFalse(detector.checkAndUpdate(same))
        assertEquals(gen1, detector.currentGeneration())
        assertTrue(detector.checkAndUpdate(different))
        assertTrue(detector.currentGeneration() > gen1)
    }
}
