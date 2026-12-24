package com.freefall.android

import com.freefall.android.protocol.FrameMapper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FrameMapperTest {
    @Test
    fun matchesFreefallMappingToGlobalFormula() {
        val mapper = FrameMapper(
            shotWidth = 540,
            shotHeight = 1200,
            originX = 0.0,
            originY = 0.0,
            displayWidthPx = 1080.0,
            displayHeightPx = 2400.0,
        )
        // Center of pixel (0, 0) => (0.5 * 2, 0.5 * 2) = (1.0, 1.0)
        assertEquals(FrameMapper.Point(1.0, 1.0), mapper.toGlobal(0.0, 0.0))
        // Clamped beyond right/bottom edge: (539.5 * 2, 1199.5 * 2) = (1079.0, 2399.0)
        assertEquals(FrameMapper.Point(1079.0, 2399.0), mapper.toGlobal(9999.0, 9999.0))
    }

    @Test
    fun toShotMapsDisplayBackAndRejectsOutOfBounds() {
        val mapper = FrameMapper(
            shotWidth = 540,
            shotHeight = 1200,
            displayWidthPx = 1080.0,
            displayHeightPx = 2400.0,
        )
        assertEquals(FrameMapper.IntPoint(270, 600), mapper.toShot(540.0, 1200.0))
        assertNull(mapper.toShot(-1.0, 100.0))
        assertNull(mapper.toShot(1080.0, 100.0))
    }
}
