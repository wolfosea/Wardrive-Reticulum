package net.reticulum.wardrive.ui.map

import java.util.Locale
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/** A point picked on the map with the ruler. */
data class RulerPoint(val lat: Double, val lon: Double)

/** Where the distance label goes on screen (pixels) and how far to turn it so it reads along the line. */
data class RulerLabel(val x: Float, val y: Float, val angleDeg: Float)

/** The ruler's two ends and what to show about them. */
object Ruler {
    private const val EARTH_RADIUS_M = 6_371_008.8

    /** Great-circle distance between two points, in metres (haversine). */
    fun distanceMeters(a: RulerPoint, b: RulerPoint): Double {
        val dLat = Math.toRadians(b.lat - a.lat)
        val dLon = Math.toRadians(b.lon - a.lon)
        val h = sin(dLat / 2).pow(2) + cos(Math.toRadians(a.lat)) * cos(Math.toRadians(b.lat)) * sin(dLon / 2).pow(2)
        return 2 * EARTH_RADIUS_M * asin(sqrt(h.coerceIn(0.0, 1.0)))
    }

    /** "850 m" below a kilometre, "1.25 km" above, "12.3 km" from ten kilometres on. */
    fun format(meters: Double): String = when {
        meters < 1_000 -> String.format(Locale.ROOT, "%.0f m", meters)
        meters < 10_000 -> String.format(Locale.ROOT, "%.2f km", meters / 1_000)
        else -> String.format(Locale.ROOT, "%.1f km", meters / 1_000)
    }

    /** A tap adds the next end; a tap after both are set starts a new measurement from that point. */
    fun withTap(points: List<RulerPoint>, tap: RulerPoint): List<RulerPoint> =
        if (points.size >= 2) listOf(tap) else points + tap

    /**
     * The label sits in the middle of the line, [lift] pixels above it, turned to run along it. The
     * angle is kept within -90..90 degrees so the text is never upside down.
     */
    fun labelPlacement(ax: Float, ay: Float, bx: Float, by: Float, lift: Float): RulerLabel {
        var angle = Math.toDegrees(atan2((by - ay).toDouble(), (bx - ax).toDouble()))
        if (angle > 90) angle -= 180 else if (angle < -90) angle += 180
        val rad = Math.toRadians(angle)
        // "Above" is the perpendicular that points up on screen, whichever way the line runs.
        return RulerLabel(
            x = (ax + bx) / 2 + (sin(rad) * lift).toFloat(),
            y = (ay + by) / 2 - (cos(rad) * lift).toFloat(),
            angleDeg = angle.toFloat(),
        )
    }
}
