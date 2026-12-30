package net.reticulum.wardrive.offline

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OfflineTileMathTest {
    private val world = GeoBounds(-85.0, -179.9, 85.0, 179.9)

    @Test
    fun worldIsOneTileAtZoomZeroAndFourToTheZoomAfter() {
        assertEquals(1L, OfflineTileMath.tilesAt(world, 0))
        assertEquals(4L, OfflineTileMath.tilesAt(world, 1))
        assertEquals(16L, OfflineTileMath.tilesAt(world, 2))
        assertEquals(1L + 4 + 16, OfflineTileMath.countTiles(world, 0, 2))
    }

    @Test
    fun tileNumbersMatchTheSlippyMapConvention() {
        // London, 51.5074 N 0.1278 W is tile 10/511/340 (the standard OSM tile numbering); Moscow at z14 was
        // computed independently with the reference formula from the OSM wiki.
        assertEquals(511, OfflineTileMath.tileX(-0.1278, 10))
        assertEquals(340, OfflineTileMath.tileY(51.5074, 10))
        assertEquals(9904, OfflineTileMath.tileX(37.6175, 14))
        assertEquals(5121, OfflineTileMath.tileY(55.7520, 14))
        // z0 is a single tile
        assertEquals(0, OfflineTileMath.tileX(37.6, 0)); assertEquals(0, OfflineTileMath.tileY(55.7, 0))
        // y grows southwards
        assertTrue(OfflineTileMath.tileY(10.0, 8) < OfflineTileMath.tileY(-10.0, 8))
    }

    @Test
    fun aSmallBoxAtHighZoomIsAFewTiles() {
        val b = OfflineTileMath.boundsAround(55.7520, 37.6175, 5.0)
        val z14 = OfflineTileMath.tilesAt(b, 14)
        assertTrue("z14 5 km radius was $z14", z14 in 20..120)
        val total = OfflineTileMath.countTiles(b, 0, 14)
        assertTrue(total > z14 && total < 400)
    }

    @Test
    fun theBoxWidensTowardsThePolesAndIsSymmetricAtTheEquator() {
        val eq = OfflineTileMath.boundsAround(0.0, 0.0, 50.0)
        assertEquals(-eq.west, eq.east, 1e-9); assertEquals(-eq.south, eq.north, 1e-9)
        assertEquals(eq.north - eq.south, eq.east - eq.west, 1e-6)
        val n = OfflineTileMath.boundsAround(60.0, 30.0, 50.0)
        assertEquals(2.0, (n.east - n.west) / (n.north - n.south), 0.02)       // cos 60 = 0.5
        val polar = OfflineTileMath.boundsAround(89.9, 0.0, 50.0)
        assertTrue(polar.north <= OfflineTileMath.MAX_LATITUDE)
    }

    @Test
    fun boundsAreClampedAtTheEdgesOfTheWorld() {
        val b = OfflineTileMath.boundsAround(0.0, 179.9, 100.0)
        assertEquals(180.0, b.east, 0.0)
        assertTrue(OfflineTileMath.tilesAt(b, 10) > 0)
    }

    @Test
    fun theLimitCatchesBigRegionsAndEstimateIsLinear() {
        val big = OfflineTileMath.boundsAround(55.75, 37.6, 100.0)
        assertTrue(OfflineTileMath.countTiles(big, 0, 14) < OfflineTileMath.TILE_COUNT_LIMIT)
        assertTrue(OfflineTileMath.countTiles(OfflineTileMath.boundsAround(55.75, 37.6, 100.0), 0, 14) > 1000)
        assertEquals(2 * OfflineTileMath.estimateBytes(10), OfflineTileMath.estimateBytes(20))
    }

    @Test
    fun zoomRangesAreValidated() {
        assertTrue(OfflineTileMath.validZoomRange(0, 14))
        assertTrue(OfflineTileMath.validZoomRange(10, 10))
        assertFalse(OfflineTileMath.validZoomRange(10, 9))
        assertFalse(OfflineTileMath.validZoomRange(-1, 5))
        assertFalse(OfflineTileMath.validZoomRange(0, 15))
    }
}
