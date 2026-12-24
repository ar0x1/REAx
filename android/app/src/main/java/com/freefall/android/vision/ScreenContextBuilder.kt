package com.freefall.android.vision

import com.freefall.android.protocol.AXElementInfo
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * Builds compact structured JSON screen context for FunctionGemma 270M and
 * logging/debugging without ever sending raw screenshots to the LLM.
 */
object ScreenContextBuilder {
    private val compactJson = Json {
        encodeDefaults = true
        explicitNulls = false
        prettyPrint = false
    }

    fun toJson(context: ScreenContext): String =
        compactJson.encodeToString(context)

    /**
     * Compact line-oriented representation optimized for tiny on-device LLMs
     * (FunctionGemma 270M token budget).
     */
    fun toCompactPrompt(context: ScreenContext, maxItems: Int = 40): String = buildString {
        val stateSuffix = if (context.captureState != ScreenCaptureState.OK) " state=${context.captureState.name}" else ""
        appendLine("screen=${context.screen.width}x${context.screen.height} elements=${context.elements.size}$stateSuffix")
        for (el in context.elements.take(maxItems)) {
            val src = el.source.joinToString("+")
            if (el.isPassword) {
                appendLine("${el.id} secure_text_field [PASSWORD HIDDEN] (${el.bounds.left},${el.bounds.top},${el.bounds.right},${el.bounds.bottom}) src=$src")
                continue
            }
            val label = el.text?.take(48)?.replace("\n", " ") ?: "(unlabeled)"
            val axRef = if (el.axIndex != null) " ax=#${el.axIndex}" else ""
            appendLine("${el.id}$axRef ${el.type} \"$label\" center=(${el.center.x},${el.center.y}) src=$src")
        }
    }

    /**
     * Projects unified elements back into [AXElementInfo] list so the existing
     * `OnDevicePlanner` rules work seamlessly over OCR + visual elements too!
     */
    fun toAXElements(context: ScreenContext): List<AXElementInfo> =
        context.elements.mapIndexed { idx, el ->
            AXElementInfo(
                n = el.axIndex ?: (1000 + idx + 1),
                role = el.type,
                label = if (el.isPassword) null else el.text,
                enabled = !el.isPassword,
                x = el.bounds.left,
                y = el.bounds.top,
                w = el.bounds.width.coerceAtLeast(1),
                h = el.bounds.height.coerceAtLeast(1),
            )
        }
}
