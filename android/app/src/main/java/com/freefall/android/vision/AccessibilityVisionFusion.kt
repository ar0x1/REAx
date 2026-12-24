package com.freefall.android.vision

/**
 * Pure-Kotlin fusion engine combining:
 * 1. AccessibilityNodeInfo elements (highest priority for actions & role semantics)
 * 2. ML Kit OCR v2 text elements (Latin & Devanagari)
 * 3. LiteRT visual UI detections (unlabeled buttons, icons, controls, inputs)
 *
 * Deduplicates overlapping detections by IoU / containment and strictly preserves
 * password-field masking (OCR/visual detections overlapping any `isPassword` node
 * are stripped so sensitive text never leaks to the model).
 */
object AccessibilityVisionFusion {

    private const val MERGE_IOU_THRESHOLD = 0.45f
    private const val CONTAINMENT_THRESHOLD = 0.72f
    private const val MAX_ELEMENTS = 80

    fun fuse(
        screenWidth: Int,
        screenHeight: Int,
        accessibilityElements: List<AccessibilityElement>,
        ocrElements: List<OcrTextElement>,
        visualDetections: List<VisualDetection>,
        captureSource: String = "none",
        ocrActive: Boolean = false,
        visualDetectorActive: Boolean = false,
    ): ScreenContext {
        val passwordBounds = accessibilityElements.filter { it.isPassword }.map { it.bounds }

        val merged = mutableListOf<MutableEntry>()

        // 1. Seed with Accessibility elements (keep password nodes masked & flagged).
        for (ax in accessibilityElements) {
            val bounds = ax.bounds.clampTo(screenWidth, screenHeight)
            if (bounds.width < 4 || bounds.height < 4) continue
            merged.add(
                MutableEntry(
                    type = ax.role,
                    text = if (ax.isPassword) null else ax.text?.takeIf { it.isNotBlank() },
                    bounds = bounds,
                    sources = linkedSetOf("accessibility"),
                    actions = if (ax.isPassword) mutableListOf() else ax.actions.toMutableList(),
                    axIndex = ax.axIndex,
                    confidence = 1.0f,
                    isPassword = ax.isPassword,
                )
            )
        }

        // 2. Merge OCR text blocks/lines (Latin & Devanagari). Drop anything inside password bounds!
        for (ocr in ocrElements) {
            val bounds = ocr.bounds.clampTo(screenWidth, screenHeight)
            if (bounds.width < 4 || bounds.height < 4 || ocr.text.isBlank()) continue
            if (passwordBounds.any { it.intersects(bounds) }) continue

            val existing = findBestMatch(merged, bounds)
            if (existing != null) {
                if (!existing.isPassword) {
                    existing.sources.add("ocr")
                    if (existing.text.isNullOrBlank()) {
                        existing.text = ocr.text.trim()
                    }
                    existing.confidence = maxOf(existing.confidence, ocr.confidence)
                }
            } else {
                merged.add(
                    MutableEntry(
                        type = "text",
                        text = ocr.text.trim(),
                        bounds = bounds,
                        sources = linkedSetOf("ocr"),
                        actions = mutableListOf("tap"),
                        axIndex = null,
                        confidence = ocr.confidence,
                        isPassword = false,
                    )
                )
            }
        }

        // 3. Merge LiteRT visual UI detections (catches unlabeled buttons/icons/inputs!).
        for (det in visualDetections) {
            val bounds = det.bounds.clampTo(screenWidth, screenHeight)
            if (bounds.width < 8 || bounds.height < 8) continue
            if (passwordBounds.any { it.intersects(bounds) }) continue

            val existing = findBestMatch(merged, bounds)
            if (existing != null) {
                if (!existing.isPassword) {
                    existing.sources.add("visual")
                    if (existing.type == "text" || existing.type == "element") {
                        existing.type = det.label
                    }
                    existing.confidence = maxOf(existing.confidence, det.confidence)
                }
            } else {
                merged.add(
                    MutableEntry(
                        type = det.label,
                        text = null,
                        bounds = bounds,
                        sources = linkedSetOf("visual"),
                        actions = mutableListOf("tap"),
                        axIndex = null,
                        confidence = det.confidence,
                        isPassword = false,
                    )
                )
            }
        }

        // Sort top-to-bottom, left-to-right for stable element numbering.
        val sorted = merged
            .sortedWith(compareBy({ it.bounds.top / 24 }, { it.bounds.left }))
            .take(MAX_ELEMENTS)

        val unified = sorted.mapIndexed { idx, entry ->
            UnifiedElement(
                id = "element_${idx + 1}",
                type = entry.type,
                text = if (entry.isPassword) null else entry.text,
                bounds = entry.bounds,
                center = entry.bounds.center(),
                source = entry.sources.toList(),
                actions = entry.actions.distinct(),
                axIndex = entry.axIndex,
                confidence = entry.confidence,
                isPassword = entry.isPassword,
            )
        }

        return ScreenContext(
            screen = ScreenDimensions(screenWidth, screenHeight),
            elements = unified,
            captureSource = captureSource,
            ocrActive = ocrActive,
            visualDetectorActive = visualDetectorActive,
        )
    }

    private fun findBestMatch(entries: List<MutableEntry>, target: PixelBounds): MutableEntry? {
        var best: MutableEntry? = null
        var bestScore = 0f
        for (entry in entries) {
            val iou = entry.bounds.iou(target)
            val contain = entry.bounds.containmentRatio(target)
            if (iou >= MERGE_IOU_THRESHOLD || contain >= CONTAINMENT_THRESHOLD) {
                val score = maxOf(iou, contain)
                if (score > bestScore) {
                    bestScore = score
                    best = entry
                }
            }
        }
        return best
    }

    private class MutableEntry(
        var type: String,
        var text: String?,
        val bounds: PixelBounds,
        val sources: LinkedHashSet<String>,
        val actions: MutableList<String>,
        val axIndex: Int?,
        var confidence: Float,
        val isPassword: Boolean,
    )
}
