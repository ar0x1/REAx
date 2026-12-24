package com.freefall.android.vision

import com.freefall.android.protocol.FrameMapper
import com.freefall.android.protocol.SafetyGate
import com.freefall.android.service.FreefallAccessibilityService

/**
 * Adapter around the existing [FreefallAccessibilityService] that produces
 * normalized [AccessibilityElement] items for [AccessibilityVisionFusion]
 * without duplicating the AccessibilityService.
 */
class AccessibilityScreenReader {

    data class ReadResult(
        val activePackage: String?,
        val activeWindowId: Int?,
        val elements: List<AccessibilityElement>,
        val passwordBounds: List<SafetyGate.Bounds>,
    )

    fun read(
        screenWidth: Int,
        screenHeight: Int,
        privateTargetPackage: String?,
    ): ReadResult {
        val ax = FreefallAccessibilityService.instance
            ?: return ReadResult(null, null, emptyList(), emptyList())

        val mapper = FrameMapper(
            shotWidth = screenWidth.coerceAtLeast(1),
            shotHeight = screenHeight.coerceAtLeast(1),
            displayWidthPx = screenWidth.toDouble().coerceAtLeast(1.0),
            displayHeightPx = screenHeight.toDouble().coerceAtLeast(1.0),
        )
        val snap = ax.captureSnapshot(
            mapper = mapper,
            privateTargetPackage = privateTargetPackage,
        )
        val windowId = runCatching { ax.rootInActiveWindow?.windowId }.getOrNull()

        val elements = snap.elements.map { entry ->
            val actions = buildList {
                if (!entry.isPassword && entry.enabled) {
                    if (entry.info.role == "text_field") add("type")
                    add("press")
                    add("focus")
                }
            }
            AccessibilityElement(
                axIndex = entry.index,
                role = entry.info.role,
                text = if (entry.isPassword) null else (entry.info.label ?: entry.info.title),
                bounds = PixelBounds(
                    left = entry.screenBounds.left,
                    top = entry.screenBounds.top,
                    right = entry.screenBounds.right,
                    bottom = entry.screenBounds.bottom,
                ),
                actions = actions,
                isPassword = entry.isPassword,
                enabled = entry.enabled,
            )
        }

        return ReadResult(
            activePackage = snap.packageName,
            activeWindowId = windowId,
            elements = elements,
            passwordBounds = snap.passwordBounds,
        )
    }
}
