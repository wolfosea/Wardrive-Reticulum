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
            val ring = listOf(west to south, east to south, east to north, west to north, west to south)
                .joinToString(",") { (x, y) -> "[%.6f,%.6f]".format(Locale.ROOT, x, y) }
            feature("square", NodePingRules.best(inside).id, "Polygon", "[[$ring]]")
        }
        // Newest last, so it is drawn on top.
        val dots = rows.asReversed().map { r ->
            feature("dot", result(r).id, "Point", "[%.6f,%.6f]".format(Locale.ROOT, r.lon, r.lat))
        }
        return (squares + dots).joinToString(",", "{\"type\":\"FeatureCollection\",\"features\":[", "]}")
    }

    private fun feature(kind: String, result: String, type: String, coordinates: String) =
        "{\"type\":\"Feature\",\"geometry\":{\"type\":\"$type\",\"coordinates\":$coordinates}," +
            "\"properties\":{\"kind\":\"$kind\",\"result\":\"$result\"}}"
}
