package com.freefall.android.vision

import android.app.Activity
import android.view.WindowManager

/**
 * Manages `FLAG_SECURE` strictly for Freefall's OWN windows only.
 * Never modifies or circumvents security flags belonging to other applications.
 */
object WindowSecurityHelper {
    fun applyOwnWindowSecureFlag(activity: Activity, secure: Boolean) {
        if (secure) {
            activity.window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        } else {
            activity.window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
    }
}
