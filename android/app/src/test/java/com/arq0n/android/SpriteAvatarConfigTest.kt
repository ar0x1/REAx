package com.arq0n.android

import com.arq0n.android.data.AgentVisualState
import com.arq0n.android.service.AvatarCorner
import com.arq0n.android.service.SpriteAvatarConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SpriteAvatarConfigTest {

    @Test
    fun defaultConfigCoversAllAgentStatesAndComputesCells() {
        val cfg = SpriteAvatarConfig.default()
        for (state in AgentVisualState.entries) {
            val name = SpriteAvatarConfig.stateNameFor(state)
            val spec = cfg.specFor(name)
            assertTrue("Missing row for $state", spec.row in 0 until cfg.rows)
            val c0 = cfg.cellFor(spec, 0)
            val c5 = cfg.cellFor(spec, 5)
            val cWrap = cfg.cellFor(spec, 6)
            assertEquals(0, c0.left)
            assertEquals(5 * cfg.frameWidth, c5.left)
            assertEquals(c0, cWrap)
        }
    }

    @Test
    fun oneShotAnimationsChainToExpectedNextStates() {
        val cfg = SpriteAvatarConfig.default()
        val peek = cfg.specFor(SpriteAvatarConfig.STATE_PEEK_IN)
        assertFalse(peek.loop)
        assertEquals(SpriteAvatarConfig.STATE_LISTENING, peek.next)

        val tap1 = cfg.specFor(SpriteAvatarConfig.STATE_TAP_CUTE_1)
        assertFalse(tap1.loop)
        assertEquals(SpriteAvatarConfig.STATE_IDLE, tap1.next)

        val tap2 = cfg.specFor(SpriteAvatarConfig.STATE_TAP_CUTE_2)
        assertFalse(tap2.loop)
        assertEquals(SpriteAvatarConfig.STATE_IDLE, tap2.next)

        val done = cfg.specFor(SpriteAvatarConfig.STATE_COMPLETED)
        assertFalse(done.loop)
        assertEquals(SpriteAvatarConfig.STATE_IDLE, done.next)
    }

    @Test
    fun parsesJsonAndHandlesCorruptInputGracefully() {
        val valid = """{"version":2,"character":"custom","frameWidth":128,"frameHeight":128,"columns":4,"rows":4,"states":{"IDLE":{"row":0,"frames":4,"fps":8,"loop":true}}}"""
        val parsed = SpriteAvatarConfig.parse(valid)
        assertEquals(2, parsed.version)
        assertEquals("custom", parsed.character)
        assertEquals(128, parsed.frameWidth)
        assertEquals(4, parsed.columns)

        val fallback = SpriteAvatarConfig.parse("{not valid json")
        assertEquals("ar0x-chibi", fallback.character)
        assertEquals(192, fallback.frameWidth)
    }

    @Test
    fun cornerFlagsMatchScreenEdges() {
        assertTrue(AvatarCorner.BOTTOM_RIGHT.isRight)
        assertTrue(AvatarCorner.BOTTOM_RIGHT.isBottom)
        assertFalse(AvatarCorner.BOTTOM_LEFT.isRight)
        assertTrue(AvatarCorner.BOTTOM_LEFT.isBottom)
        assertTrue(AvatarCorner.TOP_RIGHT.isRight)
        assertFalse(AvatarCorner.TOP_RIGHT.isBottom)
        assertEquals(AvatarCorner.BOTTOM_RIGHT, AvatarCorner.fromWire("unknown"))
    }
}
