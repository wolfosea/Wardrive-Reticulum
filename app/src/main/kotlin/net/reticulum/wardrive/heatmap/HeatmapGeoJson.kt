package net.reticulum.wardrive.heatmap

import net.reticulum.wardrive.data.model.WardriveSample
import java.util.Locale
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.roundToInt

enum class HeatDirection { UPLINK, DOWNLINK }

data class HeatmapOptions(
    /** Side of one aggregation cell. Colour then reflects signal strength, not how often a street was driven. */
    val cellMeters: Double = 10.0,
    /**
     * Count probes nobody answered as [unansweredRssiDbm] (uplink only), so dead zones appear as cold
     * spots instead of being absent. An unanswered probe can also be an RF collision, which is why
     * this is optional.
     */
    val includeUnanswered: Boolean = true,
    val unansweredRssiDbm: Int = -120,
)

class HeatmapResult(val geoJson: String, val cellCount: Int, val sampleCount: Int, val cells: List<HeatCell> = emptyList())

/**
 * Turns stored wardrive samples into the GeoJSON the map's heatmap layers consume: a FeatureCollection
 * of points with an `rssi` property (the layers weight on it, -120 dBm cold to -50 dBm hot), plus
 * `snr`, `n` (samples in the cell), `ts` (newest sample, epoch seconds) and `source`.
 *
 * Samples are averaged per grid cell first: the map layer adds up point weights, so without this a
 * heavily driven road would look "hotter" than a strong signal seen once.
 */
object HeatmapGeoJson {
    private const val METERS_PER_DEGREE_LAT = 111_320.0

    private class Cell {
        var n = 0
        var sumLat = 0.0
        var sumLon = 0.0
        var sumRssi = 0.0
        var sumSnr = 0.0
        var snrN = 0
        var newestMs = 0L
    }

    fun build(
        samples: List<WardriveSample>,
        direction: HeatDirection,
        options: HeatmapOptions = HeatmapOptions(),
    ): HeatmapResult {
        val cells = LinkedHashMap<Pair<Long, Long>, Cell>()
        var used = 0
        val dLat = options.cellMeters / METERS_PER_DEGREE_LAT

        for (s in samples) {
            val rssi: Double
            val snr: Double?
            when (direction) {
                HeatDirection.UPLINK -> when {
                    s.ulRssiDbm != null -> { rssi = s.ulRssiDbm.toDouble(); snr = s.ulSnrDb }
                    options.includeUnanswered && !s.replied -> { rssi = options.unansweredRssiDbm.toDouble(); snr = null }
                    else -> continue
                }
                HeatDirection.DOWNLINK -> {
                    if (s.dlRssiDbm == null) continue
                    rssi = s.dlRssiDbm.toDouble(); snr = s.dlSnrDb
                }
            }
            // Longitude degrees shrink with latitude; size the cell from the latitude row's centre so
            // two samples in the same row always agree on the cell width.
            val latIdx = floor(s.lat / dLat).toLong()
            val centreLat = (latIdx + 0.5) * dLat
            val dLon = options.cellMeters / (METERS_PER_DEGREE_LAT * cos(Math.toRadians(centreLat)).coerceAtLeast(0.01))
            val lonIdx = floor(s.lon / dLon).toLong()

            val c = cells.getOrPut(latIdx to lonIdx) { Cell() }
            c.n++
            c.sumLat += s.lat
            c.sumLon += s.lon
            c.sumRssi += rssi
            if (snr != null) { c.sumSnr += snr; c.snrN++ }
            if (s.timestampMs > c.newestMs) c.newestMs = s.timestampMs
            used++
        }

        val heatCells = ArrayList<HeatCell>(cells.size)
        val sb = StringBuilder(64 + cells.size * 150)
        sb.append("{\"type\":\"FeatureCollection\",\"features\":[")
        var first = true
        for (c in cells.values) {
            if (!first) sb.append(',')
            first = false
            val lat = c.sumLat / c.n
            val lon = c.sumLon / c.n
            heatCells.add(HeatCell(lat, lon, (c.sumRssi / c.n).roundToInt(), if (c.snrN > 0) c.sumSnr / c.snrN else null, c.n, c.newestMs))
            sb.append("{\"type\":\"Feature\",\"geometry\":{\"type\":\"Point\",\"coordinates\":[")
                .append(fmt(lon, 6)).append(',').append(fmt(lat, 6))
                .append("]},\"properties\":{\"rssi\":").append((c.sumRssi / c.n).roundToInt())
            if (c.snrN > 0) sb.append(",\"snr\":").append(fmt(c.sumSnr / c.snrN, 1))
            sb.append(",\"n\":").append(c.n)
                .append(",\"ts\":").append(c.newestMs / 1000)
                .append(",\"source\":\"fw\"}}")
        }
        sb.append("]}")
        return HeatmapResult(sb.toString(), cells.size, used, heatCells)
    }

    private fun fmt(v: Double, decimals: Int) = String.format(Locale.ROOT, "%.${decimals}f", v)
}
