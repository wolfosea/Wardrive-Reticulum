package net.reticulum.wardrive.ui.components

import org.junit.Assert.assertTrue
import org.junit.Test

class DirectionColorsTest {
    @Test
    fun uplinkIsBlueAndDownlinkIsGreenInBothThemes() {
        for (dark in listOf(true, false)) {
            val up = DirectionColors.uplink(dark)
            val down = DirectionColors.downlink(dark)
            assertTrue("uplink must be blue (dark=$dark)", up.blue > up.red && up.blue > up.green)
            assertTrue("downlink must be green (dark=$dark)", down.green > down.red && down.green > down.blue)
        }
    }

    @Test
    fun theCaptionsStayLegibleOnTheirBackground() {
        // light shades for a dark background, darker ones for a light background
        fun luma(c: androidx.compose.ui.graphics.Color) = 0.2126f * c.red + 0.7152f * c.green + 0.0722f * c.blue
        assertTrue(luma(DirectionColors.uplink(true)) > luma(DirectionColors.uplink(false)))
        assertTrue(luma(DirectionColors.downlink(true)) > luma(DirectionColors.downlink(false)))
    }
}
