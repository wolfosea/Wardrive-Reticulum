package net.reticulum.wardrive.offline

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.tan

/** A rectangle on the map; south/north are latitudes, west/east longitudes (all in degrees). */
data class GeoBounds(val south: Double, val west: Double, val north: Double, val east: Double)

/**
 * Geometry for choosing and sizing an offline map area: the box around a centre and radius, and how
 * many map tiles that box needs at each zoom level. The tile count is exact (standard "slippy map"
 * tile numbering), so the estimate shown before a download is not a rough fraction of the world.
 */
object OfflineTileMath {
    const val MAX_LATITUDE = 85.0511          // the Web Mercator limit
    const val MIN_ZOOM = 0
    const val MAX_ZOOM = 14                   // the deepest level both basemaps provide
    private const val KM_PER_DEGREE_LAT = 111.32

    /** MapLibre's offline tile limit; Columba raises it the same way (the library default is 6000). */
    const val TILE_COUNT_LIMIT = 50_000L

    /** Rough average size of one vector tile, for the estimate shown before downloading. */
    const val ESTIMATED_BYTES_PER_TILE = 20 * 1024L

    /** The box [radiusKm] around a point. Longitude degrees shrink with latitude, so the box widens towards the poles. */
    fun boundsAround(lat: Double, lon: Double, radiusKm: Double): GeoBounds {
        val dLat = radiusKm / KM_PER_DEGREE_LAT
        val cosLat = cos(Math.toRadians(lat)).coerceAtLeast(0.01)
        val dLon = radiusKm / (KM_PER_DEGREE_LAT * cosLat)
        return GeoBounds(
            south = max(lat - dLat, -MAX_LATITUDE),
            west = max(lon - dLon, -180.0),
            north = min(lat + dLat, MAX_LATITUDE),
            east = min(lon + dLon, 180.0),
        )
    }

    fun tileX(lon: Double, zoom: Int): Int {
        val n = 1 shl zoom
        return floor((lon + 180.0) / 360.0 * n).toInt().coerceIn(0, n - 1)
    }

    fun tileY(lat: Double, zoom: Int): Int {
        val n = 1 shl zoom
        val rad = Math.toRadians(lat.coerceIn(-MAX_LATITUDE, MAX_LATITUDE))
        return floor((1.0 - ln(tan(rad) + 1.0 / cos(rad)) / PI) / 2.0 * n).toInt().coerceIn(0, n - 1)
    }

    /** Tiles covering [bounds] at one zoom level. */
    fun tilesAt(bounds: GeoBounds, zoom: Int): Long {
        val w = tileX(bounds.west, zoom)
        val e = tileX(bounds.east, zoom)
        val n = tileY(bounds.north, zoom)      // tile rows grow southwards
        val s = tileY(bounds.south, zoom)
        return (e - w + 1).toLong() * (s - n + 1).toLong()
    }

    /** Tiles for every zoom level from [minZoom] to [maxZoom] inclusive. */
    fun countTiles(bounds: GeoBounds, minZoom: Int, maxZoom: Int): Long =
        (minZoom..maxZoom).sumOf { tilesAt(bounds, it) }

    fun estimateBytes(tiles: Long): Long = tiles * ESTIMATED_BYTES_PER_TILE

    fun validZoomRange(minZoom: Int, maxZoom: Int): Boolean =
        minZoom in MIN_ZOOM..MAX_ZOOM && maxZoom in MIN_ZOOM..MAX_ZOOM && minZoom <= maxZoom

    @Suppress("unused")
    private fun pow2(z: Int) = 2.0.pow(z)
}
