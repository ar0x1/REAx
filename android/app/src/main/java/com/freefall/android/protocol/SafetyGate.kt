package com.freefall.android.protocol

/**
 * Client-side enforcement of Freefall's protocol safety & privacy rules.
 *
 * Rules guaranteed regardless of what the brain sends:
 * 1. `dry-run` is the default and never posts input.
 * 2. `guide` never acts: every mutating command is refused client-side.
 * 3. Private mode binds to one package name and fails closed on mismatch or null.
 * 4. Secure (password) fields are never typed into without `confirmed = true`,
 *    and overlays are never drawn over password field bounds.
 * 5. Emergency stop immediately blocks all execution.
 */
object SafetyGate {
    /**
     * Common Android password manager package IDs blacked out during screen capture
     * when password-manager privacy shielding is enabled.
     */
    val PASSWORD_MANAGER_PACKAGES = setOf(
        "com.agilebits.onepassword",
        "com.onepassword.android",
        "com.x8bit.bitwarden",
        "com.kunzisoft.keepass.free",
        "com.kunzisoft.keepass.pro",
        "keepass2android.keepass2android",
        "com.lastpass.lpandroid",
        "com.dashlane",
        "proton.android.pass",
        "io.enpass.app",
        "com.nordpass.android.app.password.manager",
        "com.google.android.gms.autofill",
    )

    data class Bounds(val left: Int, val top: Int, val right: Int, val bottom: Int) {
        fun intersects(other: Bounds): Boolean =
            left < other.right && right > other.left && top < other.bottom && bottom > other.top

        fun contains(x: Int, y: Int): Boolean =
            x in left..right && y in top..bottom
    }

    sealed class Decision {
        data object Allow : Decision()
        data class DryRunPreview(val reason: String = "dry-run") : Decision()
        data class Refuse(val errorCode: String, val detail: String) : Decision()
    }

    fun isPasswordManager(packageName: String?): Boolean =
        packageName != null && packageName in PASSWORD_MANAGER_PACKAGES

    fun evaluateCommand(
        command: ParsedCommand,
        mode: SessionMode,
        emergencyStopped: Boolean,
        captureMode: String,
        targetPackage: String?,
        activePackage: String?,
        confirmed: Boolean,
        targetIsPasswordField: Boolean,
        drawBounds: Bounds? = null,
        passwordBounds: List<Bounds> = emptyList(),
    ): Decision {
        if (emergencyStopped) {
            return Decision.Refuse("bad_command", "Emergency stop active")
        }

        if (command is ParsedCommand.Invalid) {
            return Decision.Refuse("bad_command", command.reason)
        }

        // Drawing never posts input, but must NEVER cover a password field.
        if (command is ParsedCommand.Draw || command is ParsedCommand.PointAt) {
            if (drawBounds != null && passwordBounds.any { it.intersects(drawBounds) }) {
                return Decision.Refuse("draw_secure_field", "Refused to draw over a password field")
            }
            return Decision.Allow
        }

        if (command is ParsedCommand.ClearDraw || command is ParsedCommand.Say || command is ParsedCommand.Done || command is ParsedCommand.Wait || command is ParsedCommand.Noop) {
            return Decision.Allow
        }

        // Everything below is mutating.
        if (mode == SessionMode.DRY_RUN) {
            return Decision.DryRunPreview("dry-run")
        }

        if (mode == SessionMode.GUIDE) {
            return Decision.Refuse("bad_command", "Guide mode never posts input")
        }

        if (captureMode == "app") {
            if (targetPackage.isNullOrBlank()) {
                return Decision.Refuse("no_target_app", "Private mode has no bound target package")
            }
            if (activePackage == null || activePackage != targetPackage) {
                return Decision.Refuse("off_target_window", "Foreground package does not match bound target")
            }
        }

        if (targetIsPasswordField && !confirmed && (command is ParsedCommand.TypeText || command is ParsedCommand.ElementType)) {
            return Decision.Refuse("secure_field", "Refused to type into a password field without explicit confirmation")
        }

        return Decision.Allow
    }
}
