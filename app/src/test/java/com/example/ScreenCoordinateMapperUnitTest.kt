package com.example

import com.example.domain.NormalizedRect
import com.example.engine.ScreenCoordinateMapper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScreenCoordinateMapperUnitTest {

    @Test
    fun toNormalizedRect_mapsAbsoluteScreenCoordsIncludingNotchAndStatusBar() {
        // Full physical display: 1080 x 2400 (with e.g. 120px status bar/notch already included in getLocationOnScreen)
        val rect = ScreenCoordinateMapper.toNormalizedRect(
            screenLeftPx = 810,
            screenTopPx = 480,
            widthPx = 216,
            heightPx = 720,
            displayWidthPx = 1080,
            displayHeightPx = 2400
        )
        assertEquals(0.75f, rect.left, 0.0005f)
        assertEquals(0.20f, rect.top, 0.0005f)
        assertEquals(0.95f, rect.right, 0.0005f)
        assertEquals(0.50f, rect.bottom, 0.0005f)
    }

    @Test
    fun roundTrip_portraitAndLandscape_preservesExactPixelAlignment() {
        val original = NormalizedRect(0.54f, 0.07f, 0.78f, 0.13f)

        // Portrait 1080x2400
        val portPx = ScreenCoordinateMapper.toScreenRectPx(original, 1080, 2400)
        val portBack = ScreenCoordinateMapper.toNormalizedRect(
            portPx.left, portPx.top, portPx.width, portPx.height, 1080, 2400
        )
        assertEquals(original.left, portBack.left, 0.002f)
        assertEquals(original.top, portBack.top, 0.002f)
        assertEquals(original.right, portBack.right, 0.002f)
        assertEquals(original.bottom, portBack.bottom, 0.002f)

        // Landscape 2400x1080
        val landPx = ScreenCoordinateMapper.toScreenRectPx(original, 2400, 1080)
        val landBack = ScreenCoordinateMapper.toNormalizedRect(
            landPx.left, landPx.top, landPx.width, landPx.height, 2400, 1080
        )
        assertEquals(original.left, landBack.left, 0.002f)
        assertEquals(original.top, landBack.top, 0.002f)
        assertEquals(original.right, landBack.right, 0.002f)
        assertEquals(original.bottom, landBack.bottom, 0.002f)
    }

    @Test
    fun clampScreenBox_preventsOffscreenAndTinyCollapse() {
        val clamped = ScreenCoordinateMapper.clampScreenBox(
            leftPx = 1050,
            topPx = -40,
            widthPx = 10,
            heightPx = 5,
            displayWidthPx = 1080,
            displayHeightPx = 2400,
            minWidthPx = 120,
            minHeightPx = 80
        )
        assertEquals(120, clamped.width)
        assertEquals(80, clamped.height)
        assertEquals(960, clamped.left)
        assertEquals(0, clamped.top)
        assertEquals(1080, clamped.right)
        assertEquals(80, clamped.bottom)
    }

    @Test
    fun isLandscape_detectsOrientationFromPhysicalBounds() {
        assertFalse(ScreenCoordinateMapper.isLandscape(1080, 2400))
        assertTrue(ScreenCoordinateMapper.isLandscape(2400, 1080))
        assertFalse(ScreenCoordinateMapper.isLandscape(1080, 1080))
    }
}
