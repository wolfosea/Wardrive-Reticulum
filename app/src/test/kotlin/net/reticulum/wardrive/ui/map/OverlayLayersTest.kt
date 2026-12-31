package net.reticulum.wardrive.ui.map

import net.reticulum.wardrive.data.model.WardriveSample
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OverlayLayersTest {
    @Test
    fun twoHeatmapLayersAreNeverVisibleTogetherWhateverTheModeOrData() {
        // The crash this guards against: Both with data in both directions took down the native renderer.
        for (mode in OverlayMode.entries) for (ul in listOf(false, true)) for (dl in listOf(false, true)) {
            val v = overlayLayers(mode, ul, dl)
            assertTrue("$mode ul=$ul dl=$dl showed ${v.heatmapCount} heatmaps", v.heatmapCount <= 1)
        }
    }

    @Test
    fun bothDrawsUplinkAsAHeatmapAndDownlinkAsDots() {
        val v = overlayLayers(OverlayMode.BOTH, hasUplink = true, hasDownlink = true)
        assertEquals(OverlayLayerVisibility(uplinkHeatmap = true, downlinkHeatmap = false, downlinkDots = true), v)
    }

    @Test
    fun theSingleDirectionModesKeepTheirHeatmaps() {
        assertEquals(OverlayLayerVisibility(true, false, false), overlayLayers(OverlayMode.UL, true, true))
        assertEquals(OverlayLayerVisibility(false, true, false), overlayLayers(OverlayMode.DL, true, true))
    }

    @Test
    fun aDirectionWithoutDataDrawsNothing() {
        assertEquals(OverlayLayerVisibility(false, false, false), overlayLayers(OverlayMode.UL, hasUplink = false, hasDownlink = true))
        assertEquals(OverlayLayerVisibility(false, false, false), overlayLayers(OverlayMode.DL, hasUplink = true, hasDownlink = false))
        // Both with only uplink data is just the uplink heatmap
        assertEquals(OverlayLayerVisibility(true, false, false), overlayLayers(OverlayMode.BOTH, true, false))
        // Both with only downlink data is just the dots
        assertEquals(OverlayLayerVisibility(false, false, true), overlayLayers(OverlayMode.BOTH, false, true))
    }

    @Test
    fun offShowsNothing() {
        assertFalse(overlayLayers(OverlayMode.OFF, true, true).let { it.uplinkHeatmap || it.downlinkHeatmap || it.downlinkDots })
    }

    private fun row(ul: Int?, dl: Int?, unconfirmed: Boolean = false) = WardriveSample(
        timestampMs = 1, lat = 0.0, lon = 0.0, accuracyM = null, provider = null, session = 1, seq = 1,
        responderId = if (ul != null || dl != null) 1 else null, ulRssiDbm = ul, ulSnrDb = null, txPowerDbm = null,
        rttMs = null, dlRssiDbm = dl, unconfirmed = unconfirmed,
    )

    @Test
    fun oneLinkTestWithAnUplinkDoesNotHideADownlinkImport() {
        assertEquals(OverlayMode.BOTH, overlayForImport(listOf(row(null, -80), row(null, -85), row(-97, -90))))
    }

    @Test
    fun importsWithOneKindOfReadingShowThatKind() {
        assertEquals(OverlayMode.DL, overlayForImport(listOf(row(null, -80), row(null, null, unconfirmed = true))))
        assertEquals(OverlayMode.UL, overlayForImport(listOf(row(-80, null), row(null, null))))
        // Firmware responder files carry an uplink in every answer, and open on it as before.
        assertEquals(OverlayMode.UL, overlayForImport(listOf(row(-80, -85), row(-81, null), row(null, null))))
    }
}
