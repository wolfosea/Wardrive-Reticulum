package net.reticulum.wardrive.heatmap

import net.reticulum.wardrive.util.MiniJson
import kotlin.math.cos
import kotlin.math.hypot

/** One aggregated spot of a heatmap: the mean signal of every probe that fell in it. */
data class HeatCell(
    val lat: Double,
    val lon: Double,
    val rssiDbm: Int,
    val snrDb: Double?,
    /** Probes averaged into this cell. */
    val count: Int,
    val newestMs: Long,
)

/**
 * Finds which heatmap cell a tap landed on. The map's heatmap layers cannot be queried for features
 * (and are aggregated anyway), so the app keeps the cells it drew and answers taps from them.
 */
object HeatmapHitTest {
    private const val METERS_PER_DEGREE_LAT = 111_320.0

    /** The cell nearest to the tap within [maxMeters], or null when the tap is on empty map. */
    fun nearest(cells: List<HeatCell>, lat: Double, lon: Double, maxMeters: Double): HeatCell? {
        var best: HeatCell? = null
        var bestD = Double.MAX_VALUE
        val cosLat = cos(Math.toRadians(lat)).coerceAtLeast(0.01)
        for (c in cells) {
            val dy = (c.lat - lat) * METERS_PER_DEGREE_LAT
            val dx = (c.lon - lon) * METERS_PER_DEGREE_LAT * cosLat
            val d = hypot(dx, dy)
            if (d <= maxMeters && d < bestD) { best = c; bestD = d }
        }
        return best
    }

    /**
     * Cells from heatmap GeoJSON, either our own overlay ([HeatmapGeoJson]) or the bot map server's:
     * Point features with an `rssi` property and optionally `snr`, `n` and `ts` (epoch seconds).
     */
    fun cellsFromGeoJson(json: String?): List<HeatCell> {
        if (json.isNullOrBlank()) return emptyList()
        val features = runCatching { (MiniJson.parse(json) as? Map<*, *>)?.get("features") as? List<*> }.getOrNull() ?: return emptyList()
        return features.mapNotNull { f ->
            val feature = f as? Map<*, *> ?: return@mapNotNull null
            val coords = (feature["geometry"] as? Map<*, *>)?.get("coordinates") as? List<*> ?: return@mapNotNull null
            val lon = coords.getOrNull(0) as? Double ?: return@mapNotNull null
            val lat = coords.getOrNull(1) as? Double ?: return@mapNotNull null
            val props = feature["properties"] as? Map<*, *> ?: return@mapNotNull null
            val rssi = (props["rssi"] as? Double)?.toInt() ?: return@mapNotNull null
            HeatCell(
                lat, lon, rssi,
                snrDb = props["snr"] as? Double,
                count = (props["n"] as? Double)?.toInt() ?: 1,
                newestMs = ((props["ts"] as? Double) ?: 0.0).toLong() * 1000,
            )
        }
    }
}
