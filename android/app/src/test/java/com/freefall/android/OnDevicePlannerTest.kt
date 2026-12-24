package com.freefall.android

import com.freefall.android.protocol.AXElementInfo
import com.freefall.android.protocol.OnDevicePlanner
import com.freefall.android.protocol.RoutineStep
import com.freefall.android.protocol.SessionMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OnDevicePlannerTest {
    private val sampleApps = listOf(
        OnDevicePlanner.AppCandidate("com.android.settings", "Settings"),
        OnDevicePlanner.AppCandidate("com.android.chrome", "Chrome"),
    )

    private val sampleElements = listOf(
        AXElementInfo(n = 1, role = "button", label = "Network & internet", x = 40, y = 200, w = 500, h = 90),
        AXElementInfo(n = 2, role = "text_field", label = "Search settings", x = 40, y = 100, w = 500, h = 70),
        AXElementInfo(n = 3, role = "secure_text_field", label = null, x = 40, y = 400, w = 500, h = 70),
    )

    @Test
    fun splitsChainedMultiStepCommands() {
        val steps = OnDevicePlanner.splitSteps("open settings and then tap network")
        assertEquals(listOf("open settings", "tap network"), steps)
    }

    @Test
    fun plansAppLaunchAndElementTap() {
        val openPlan = OnDevicePlanner.planStep(
            "open settings",
            SessionMode.DRIVE,
            sampleElements,
            sampleApps,
            1080,
            2400,
        )
        assertEquals("open \"Settings\"", openPlan.lines.first())
        assertTrue(openPlan.needsRescanAfter)

        val tapPlan = OnDevicePlanner.planStep(
            "tap network",
            SessionMode.BACKGROUND,
            sampleElements,
            sampleApps,
            1080,
            2400,
            targetPackage = "com.android.settings",
        )
        assertEquals("press #1", tapPlan.lines.first())
        assertEquals("com.android.settings", tapPlan.suggestedRoutine?.target)
    }

    @Test
    fun guideModeDrawsInsteadOfPressing() {
        val guidePlan = OnDevicePlanner.planStep(
            "tap network",
            SessionMode.GUIDE,
            sampleElements,
            sampleApps,
            1080,
            2400,
        )
        assertTrue(guidePlan.lines.first().startsWith("box "))
    }

    @Test
    fun plansSearchIntoEditableFieldAndNeverSelectsPassword() {
        val searchPlan = OnDevicePlanner.planStep(
            "search wifi",
            SessionMode.DRIVE,
            sampleElements,
            sampleApps,
            1080,
            2400,
        )
        assertEquals("type #2 \"wifi\"", searchPlan.lines.first())

        val resolved = OnDevicePlanner.resolveRoutineStep(
            RoutineStep(action = "press", role = "button", label = "Network & internet"),
            listOf("open", "network"),
            sampleElements,
        )
        assertEquals("press #1", resolved)

        val unresolvedPassword = OnDevicePlanner.resolveRoutineStep(
            RoutineStep(action = "type", role = "secure_text_field", label = "password", word = 1),
            listOf("secret"),
            sampleElements,
        )
        assertNull(unresolvedPassword)
    }
}
