package com.freefall.android.service

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.graphics.Rect
import android.os.Bundle
import android.os.SystemClock
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.freefall.android.FreefallApplication
import com.freefall.android.protocol.AXElementInfo
import com.freefall.android.protocol.FrameMapper
import com.freefall.android.protocol.SafetyGate
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

/**
 * Real Android AccessibilityService mirroring Freefall's AX backend:
 * - Reads only the bound target package when Private mode is active.
 * - Never reads text/values or descends into `isPassword` nodes.
 * - Executes touch gestures (`dispatchGesture`) and node actions (`ACTION_CLICK`, `ACTION_SET_TEXT`, `ACTION_FOCUS`).
 * - Listens for double Volume Down press as an emergency STOP (equivalent to desktop double-Esc).
 */
class FreefallAccessibilityService : AccessibilityService() {

    companion object {
        @Volatile
        var instance: FreefallAccessibilityService? = null
            private set

        private const val DOUBLE_VOL_DOWN_WINDOW_MS = 650L
    }

    data class ElementEntry(
        val index: Int,
        val info: AXElementInfo,
        val screenBounds: SafetyGate.Bounds,
        val isPassword: Boolean,
        val enabled: Boolean,
    )

    data class Snapshot(
        val packageName: String?,
        val elements: List<ElementEntry>,
        val passwordBounds: List<SafetyGate.Bounds>,
    )

    @Volatile
    private var lastVolumeDownAtMs: Long = 0L

    @Volatile
    var lastActivePackage: String? = null
        private set

    private val nodeIndexCache = mutableMapOf<Int, AccessibilityNodeInfo>()

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        (application as? FreefallApplication)?.runtime?.refreshPermissions()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        val pkg = event.packageName?.toString()
        if (!pkg.isNullOrBlank() && pkg != packageName) {
            lastActivePackage = pkg
        }
    }

    override fun onInterrupt() {
        // Nothing queued long-term; emergency stop handles cancellation.
    }

    override fun onKeyEvent(event: KeyEvent?): Boolean {
        if (event == null) return false
        if (event.keyCode == KeyEvent.KEYCODE_VOLUME_DOWN && event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
            val now = SystemClock.uptimeMillis()
            if (now - lastVolumeDownAtMs in 50L..DOUBLE_VOL_DOWN_WINDOW_MS) {
                lastVolumeDownAtMs = 0L
                (application as? FreefallApplication)?.runtime?.triggerEmergencyStop("escape")
                return true
            }
            lastVolumeDownAtMs = now
        }
        return false
    }

    override fun onDestroy() {
        clearNodeCache()
        instance = null
        (application as? FreefallApplication)?.runtime?.refreshPermissions()
        super.onDestroy()
    }

    fun clearNodeCache() {
        synchronized(nodeIndexCache) {
            nodeIndexCache.values.forEach {
                runCatching { it.recycle() }
            }
            nodeIndexCache.clear()
        }
    }

    fun captureSnapshot(
        mapper: FrameMapper,
        privateTargetPackage: String?,
        maxElements: Int = 120,
    ): Snapshot {
        clearNodeCache()
        val root = rootInActiveWindow ?: return Snapshot(lastActivePackage, emptyList(), emptyList())
        val rootPkg = root.packageName?.toString() ?: lastActivePackage

        // Private mode: fail closed when foreground package doesn't match bound target.
        if (!privateTargetPackage.isNullOrBlank() && rootPkg != privateTargetPackage) {
            return Snapshot(rootPkg, emptyList(), emptyList())
        }

        val elements = mutableListOf<ElementEntry>()
        val passwordBounds = mutableListOf<SafetyGate.Bounds>()
        val rect = Rect()

        fun walk(node: AccessibilityNodeInfo, ancestorLabel: String?, depth: Int) {
            if (depth > 28 || elements.size >= maxElements) return
            if (!node.isVisibleToUser) return

            node.getBoundsInScreen(rect)
            val screenBounds = SafetyGate.Bounds(rect.left, rect.top, rect.right, rect.bottom)

            if (node.isPassword) {
                passwordBounds.add(screenBounds)
                val topLeft = mapper.toShot(rect.left.toDouble(), rect.top.toDouble())
                val bottomRight = mapper.toShot(rect.right.toDouble(), rect.bottom.toDouble())
                val idx = elements.size + 1
                elements.add(
                    ElementEntry(
                        index = idx,
                        info = AXElementInfo(
                            n = idx,
                            role = "secure_text_field",
                            // NEVER read password text, label, or children!
                            label = null,
                            value = null,
                            enabled = node.isEnabled,
                            x = topLeft?.x ?: 0,
                            y = topLeft?.y ?: 0,
                            w = ((bottomRight?.x ?: 0) - (topLeft?.x ?: 0)).coerceAtLeast(1),
                            h = ((bottomRight?.y ?: 0) - (topLeft?.y ?: 0)).coerceAtLeast(1),
                        ),
                        screenBounds = screenBounds,
                        isPassword = true,
                        enabled = node.isEnabled,
                    )
                )
                return
            }

            val interactive = node.isClickable || node.isEditable || node.isCheckable || node.isScrollable || node.isFocusable
            val desc = node.contentDescription?.toString()?.take(120)?.takeIf { it.isNotBlank() }
            val text = node.text?.toString()?.take(160)?.takeIf { it.isNotBlank() }
            val ownLabel = desc ?: text

            if (interactive && rect.width() > 4 && rect.height() > 4) {
                val topLeft = mapper.toShot(rect.left.toDouble(), rect.top.toDouble())
                val bottomRight = mapper.toShot(rect.right.toDouble(), rect.bottom.toDouble())
                if (topLeft != null) {
                    val idx = elements.size + 1
                    val copy = AccessibilityNodeInfo.obtain(node)
                    synchronized(nodeIndexCache) { nodeIndexCache[idx] = copy }
                    elements.add(
                        ElementEntry(
                            index = idx,
                            info = AXElementInfo(
                                n = idx,
                                role = mapRole(node),
                                title = text?.take(80),
                                label = ownLabel,
                                id = node.viewIdResourceName?.substringAfterLast('/'),
                                value = if (node.isEditable) text else null,
                                enabled = node.isEnabled,
                                ancestor = if (ownLabel == null) ancestorLabel else null,
                                x = topLeft.x,
                                y = topLeft.y,
                                w = ((bottomRight?.x ?: (topLeft.x + 24)) - topLeft.x).coerceAtLeast(1),
                                h = ((bottomRight?.y ?: (topLeft.y + 24)) - topLeft.y).coerceAtLeast(1),
                            ),
                            screenBounds = screenBounds,
                            isPassword = false,
                            enabled = node.isEnabled,
                        )
                    )
                }
            }

            val nextAncestor = ownLabel ?: ancestorLabel
            for (i in 0 until node.childCount) {
                val child = node.getChild(i) ?: continue
                walk(child, nextAncestor, depth + 1)
                runCatching { child.recycle() }
            }
        }

        walk(root, null, 0)
        return Snapshot(rootPkg, elements, passwordBounds)
    }

    fun getNode(elementIndex: Int): AccessibilityNodeInfo? =
        synchronized(nodeIndexCache) { nodeIndexCache[elementIndex] }

    fun isNodePassword(elementIndex: Int): Boolean =
        getNode(elementIndex)?.isPassword == true

    fun performElementPress(elementIndex: Int): Boolean {
        val node = getNode(elementIndex) ?: return false
        if (!node.isEnabled) return false
        return node.performAction(AccessibilityNodeInfo.ACTION_CLICK)
    }

    fun performElementFocus(elementIndex: Int): Boolean {
        val node = getNode(elementIndex) ?: return false
        return node.performAction(AccessibilityNodeInfo.ACTION_FOCUS) ||
            node.performAction(AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS)
    }

    fun performElementType(elementIndex: Int, text: String): Boolean {
        val node = getNode(elementIndex) ?: return false
        if (!node.isEnabled) return false
        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        }
        return node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
    }

    fun performFocusedType(text: String): Pair<Boolean, String?> {
        val focused = rootInActiveWindow?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
            ?: return Pair(false, "background_focus")
        return try {
            if (focused.isPassword) return Pair(false, "secure_field")
            val args = Bundle().apply {
                putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
            }
            Pair(focused.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args), null)
        } finally {
            runCatching { focused.recycle() }
        }
    }

    fun isFocusedPassword(): Boolean {
        val focused = rootInActiveWindow?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT) ?: return false
        return try {
            focused.isPassword
        } finally {
            runCatching { focused.recycle() }
        }
    }

    suspend fun performTap(x: Float, y: Float, count: Int = 1): Boolean {
        var ok = true
        repeat(count.coerceIn(1, 3)) {
            val path = Path().apply { moveTo(x, y) }
            val stroke = GestureDescription.StrokeDescription(path, 0L, 60L)
            val gesture = GestureDescription.Builder().addStroke(stroke).build()
            ok = ok && dispatchGestureAwait(gesture)
        }
        return ok
    }

    suspend fun performDrag(x1: Float, y1: Float, x2: Float, y2: Float, durationMs: Long = 280L): Boolean {
        val path = Path().apply {
            moveTo(x1, y1)
            lineTo(x2, y2)
        }
        val stroke = GestureDescription.StrokeDescription(path, 0L, durationMs.coerceIn(60L, 2_000L))
        val gesture = GestureDescription.Builder().addStroke(stroke).build()
        return dispatchGestureAwait(gesture)
    }

    fun performKeyCombo(combo: String): Boolean = when (combo.lowercase()) {
        "escape", "esc", "back" -> performGlobalAction(GLOBAL_ACTION_BACK)
        "home", "cmd+h", "meta+h" -> performGlobalAction(GLOBAL_ACTION_HOME)
        "recents", "alt+tab", "app_switch" -> performGlobalAction(GLOBAL_ACTION_RECENTS)
        "notifications" -> performGlobalAction(GLOBAL_ACTION_NOTIFICATIONS)
        "power" -> performGlobalAction(GLOBAL_ACTION_POWER_DIALOG)
        else -> false
    }

    private suspend fun dispatchGestureAwait(gesture: GestureDescription): Boolean =
        suspendCancellableCoroutine { cont ->
            val dispatched = dispatchGesture(
                gesture,
                object : GestureResultCallback() {
                    override fun onCompleted(gestureDescription: GestureDescription?) {
                        if (cont.isActive) cont.resume(true)
                    }

                    override fun onCancelled(gestureDescription: GestureDescription?) {
                        if (cont.isActive) cont.resume(false)
                    }
                },
                null,
            )
            if (!dispatched && cont.isActive) {
                cont.resume(false)
            }
        }

    private fun mapRole(node: AccessibilityNodeInfo): String {
        val cls = node.className?.toString().orEmpty()
        return when {
            node.isEditable || cls.contains("EditText") -> "text_field"
            cls.contains("Button") -> "button"
            cls.contains("CheckBox") -> "checkbox"
            cls.contains("Switch") -> "switch"
            cls.contains("RadioButton") -> "radio"
            cls.contains("TextView") -> "text"
            cls.contains("ImageView") || cls.contains("ImageButton") -> "image"
            cls.contains("RecyclerView") || cls.contains("ListView") || cls.contains("ScrollView") -> "scroll_area"
            node.isClickable -> "button"
            else -> "element"
        }
    }
}
