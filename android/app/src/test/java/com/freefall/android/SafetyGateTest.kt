package com.freefall.android

import com.freefall.android.protocol.ParsedCommand
import com.freefall.android.protocol.SafetyGate
import com.freefall.android.protocol.SessionMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SafetyGateTest {
    @Test
    fun dryRunPreviewsInsteadOfActing() {
        val decision = SafetyGate.evaluateCommand(
            command = ParsedCommand.Click(10.0, 20.0),
            mode = SessionMode.DRY_RUN,
            emergencyStopped = false,
            captureMode = "screen",
            targetPackage = null,
            activePackage = "com.android.settings",
            confirmed = false,
            targetIsPasswordField = false,
        )
        assertTrue(decision is SafetyGate.Decision.DryRunPreview)
    }

    @Test
    fun guideRefusesEveryMutatingCommand() {
        val decision = SafetyGate.evaluateCommand(
            command = ParsedCommand.ElementPress(1),
            mode = SessionMode.GUIDE,
            emergencyStopped = false,
            captureMode = "screen",
            targetPackage = null,
            activePackage = "com.android.settings",
            confirmed = true,
            targetIsPasswordField = false,
        )
        assertEquals(SafetyGate.Decision.Refuse("bad_command", "Guide mode never posts input"), decision)
    }

    @Test
    fun privateModeFailsClosedOnForeignPackage() {
        val decision = SafetyGate.evaluateCommand(
            command = ParsedCommand.ElementPress(1),
            mode = SessionMode.BACKGROUND,
            emergencyStopped = false,
            captureMode = "app",
            targetPackage = "com.android.settings",
            activePackage = "com.other.app",
            confirmed = false,
            targetIsPasswordField = false,
        )
        assertTrue(decision is SafetyGate.Decision.Refuse)
        assertEquals("off_target_window", (decision as SafetyGate.Decision.Refuse).errorCode)
    }

    @Test
    fun blocksUnconfirmedPasswordTypingAndPasswordOverlays() {
        val typeDecision = SafetyGate.evaluateCommand(
            command = ParsedCommand.ElementType(2, "secret"),
            mode = SessionMode.DRIVE,
            emergencyStopped = false,
            captureMode = "screen",
            targetPackage = null,
            activePackage = "com.example.login",
            confirmed = false,
            targetIsPasswordField = true,
        )
        assertEquals("secure_field", (typeDecision as SafetyGate.Decision.Refuse).errorCode)

        val drawDecision = SafetyGate.evaluateCommand(
            command = ParsedCommand.Draw("box", listOf(10.0, 10.0, 100.0, 100.0)),
            mode = SessionMode.GUIDE,
            emergencyStopped = false,
            captureMode = "screen",
            targetPackage = null,
            activePackage = "com.example.login",
            confirmed = false,
            targetIsPasswordField = false,
            drawBounds = SafetyGate.Bounds(10, 10, 110, 110),
            passwordBounds = listOf(SafetyGate.Bounds(50, 50, 200, 90)),
        )
        assertEquals("draw_secure_field", (drawDecision as SafetyGate.Decision.Refuse).errorCode)
    }
}
