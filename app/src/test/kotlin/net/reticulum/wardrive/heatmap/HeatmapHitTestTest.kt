package net.reticulum.wardrive.heatmap

import net.reticulum.wardrive.data.model.WardriveSample
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HeatmapHitTestTest {
    private fun cell(lat: Double, lon: Double, rssi: Int = -80) = HeatCell(lat, lon, rssi, 5.0, 1, 0)

    @Test
    fun picksTheNearestCellWithinRange() {
        val cells = listOf(cell(55.0, 37.0, -70), cell(55.0003, 37.0, -90))     // ~33 m apart
        assertEquals(-70, HeatmapHitTest.nearest(cells, 55.00005, 37.0, 30.0)?.rssiDbm)
        assertEquals(-90, HeatmapHitTest.nearest(cells, 55.00025, 37.0, 30.0)?.rssiDbm)
    }

    @Test
    fun emptyMapAndFarTapsHitNothing() {
        assertNull(HeatmapHitTest.nearest(emptyList(), 55.0, 37.0, 50.0))
        assertNull(HeatmapHitTest.nearest(listOf(cell(55.0, 37.0)), 55.001, 37.0, 50.0))   // ~111 m away
    }

    @Test
    fun longitudeDistanceShrinksTowardsThePoles() {
        // 0.001 deg of longitude is ~111 m at the equator but only ~56 m at 60 N.
        val c = listOf(cell(60.0, 30.001))
        assertEquals(c[0], HeatmapHitTest.nearest(c, 60.0, 30.0, 70.0))
        assertNull(HeatmapHitTest.nearest(listOf(cell(0.0, 0.001)), 0.0, 0.0, 70.0))
    }

    @Test
    fun cellsComeBackFromTheOverlayGeoJsonTheMapDraws() {
        val s = WardriveSample(1_790_000_000_000, 55.75, 37.62, 5f, "gps", 1, 1, 2, -83, 9.5, 17, 500)
        val built = HeatmapGeoJson.build(listOf(s, s.copy(seq = 2, ulRssiDbm = -87)), HeatDirection.UPLINK)
        val parsed = HeatmapHitTest.cellsFromGeoJson(built.geoJson)
        assertEquals(built.cells.size, parsed.size)
        assertEquals(-85, parsed.single().rssiDbm)
        assertEquals(2, parsed.single().count)
        assertEquals(built.cells.single().rssiDbm, parsed.single().rssiDbm)
    }

    @Test
    fun badGeoJsonYieldsNoCells() {
        assertEquals(0, HeatmapHitTest.cellsFromGeoJson(null).size)
        assertEquals(0, HeatmapHitTest.cellsFromGeoJson("garbage").size)
        assertEquals(0, HeatmapHitTest.cellsFromGeoJson("{\"features\":[{\"geometry\":null}]}").size)
    }
}
