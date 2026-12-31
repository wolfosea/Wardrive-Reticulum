package net.reticulum.wardrive.nodeping

import net.reticulum.wardrive.data.local.WardriveSampleEntity
import java.util.Locale

/** The phone map's node pings: a see-through grid square under the dots. */
object NodePingGeoJson {
    /** [shared] are pings on the public map: they colour squares but are never drawn as dots. */
    fun build(rows: List<WardriveSampleEntity>, shared: List<PublicPing> = emptyList()): String {
        fun result(r: WardriveSampleEntity) = NodePingRules.resultOf(r.net, r.responderId != null)
        val cells = rows.map { NodePingRules.square(it.lat, it.lon) to result(it) } +
            shared.map { p ->
                NodePingRules.square(p.lat, p.lon) to (PingResult.entries.firstOrNull { it.id == p.result } ?: PingResult.NONE)
            }
        val squares = cells.groupBy({ it.first }, { it.second }).map { (cell, inside) ->
            val (row, col) = cell
            val south = row * NodePingRules.squareHeight()
            val north = south + NodePingRules.squareHeight()
            val west = col * NodePingRules.squareWidth(row)
            val east = west + NodePingRules.squareWidth(row)
            val ring = rounded(west, south, east, north).joinToString(",") { (x, y) -> "[%.6f,%.6f]".format(Locale.ROOT, x, y) }
            feature("square", NodePingRules.best(inside).id, "Polygon", "[[$ring]]")
        }
        // Newest last, so it is drawn on top.
        val dots = rows.asReversed().map { r ->
            feature("dot", result(r).id, "Point", "[%.6f,%.6f]".format(Locale.ROOT, r.lon, r.lat))
        }
        return (squares + dots).joinToString(",", "{\"type\":\"FeatureCollection\",\"features\":[", "]}")
    }

    /** The square as [longitude to latitude] points with rounded corners and a small gap to its neighbours. */
    private fun rounded(west: Double, south: Double, east: Double, north: Double): List<Pair<Double, Double>> {
        val gx = (east - west) * 0.03
        val gy = (north - south) * 0.03
        val w = west + gx
        val e = east - gx
        val s = south + gy
        val n = north - gy
        val rx = (e - w) * 0.25
        val ry = (n - s) * 0.25
        fun corner(a: Pair<Double, Double>, c: Pair<Double, Double>, b: Pair<Double, Double>) = (0..4).map {
            val t = it / 4.0
            val u = 1 - t
            u * u * a.first + 2 * u * t * c.first + t * t * b.first to u * u * a.second + 2 * u * t * c.second + t * t * b.second
        }
        val ring = corner(w to s + ry, w to s, w + rx to s) + corner(e - rx to s, e to s, e to s + ry) +
            corner(e to n - ry, e to n, e - rx to n) + corner(w + rx to n, w to n, w to n - ry)
        return ring + ring.first()
    }

    private fun feature(kind: String, result: String, type: String, coordinates: String) =
        "{\"type\":\"Feature\",\"geometry\":{\"type\":\"$type\",\"coordinates\":$coordinates}," +
            "\"properties\":{\"kind\":\"$kind\",\"result\":\"$result\"}}"
}
