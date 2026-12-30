package net.reticulum.wardrive.ui.map

import android.animation.ValueAnimator
import android.view.animation.DecelerateInterpolator
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.Style
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.Point

/**
 * A ring at the position marker, like a radar ping: it grows out of the marker and fades for a packet that
 * went out, and closes in on the marker for a reply that came back. It is a plain circle layer animated from
 * here, because the location component's own pulse could not be made to show per packet.
 *
 * The ring is anchored where the marker was when it started and does not follow it; it lasts about a
 * second, so the difference is a few metres at most.
 */
class PingRing(private val density: Float) {
    private var animator: ValueAnimator? = null

    /** Adds the ring's source and layer. Call once per style, after the other layers so it draws on top of them. */
    fun setup(style: Style) {
        style.addSource(GeoJsonSource(SOURCE))
        style.addLayer(
            CircleLayer(LAYER, SOURCE).apply {
                setProperties(
                    PropertyFactory.circleRadius(0f),
                    PropertyFactory.circleColor("#FFFFFF"),
                    PropertyFactory.circleOpacity(0f),
                    PropertyFactory.circleStrokeColor("#FFFFFF"),
                    PropertyFactory.circleStrokeWidth(2.5f),
                    PropertyFactory.circleStrokeOpacity(0f),
                    // Rings lie flat on the map: they keep their pixel size when the map is tilted.
                    PropertyFactory.circlePitchAlignment("map"),
                )
            }
        )
    }

    /**
     * Starts one ring at the marker, in [color] (a "#RRGGBB" string): going out, or with [inward] shrinking to
     * the marker. Does nothing until the marker has a position.
     */
    fun fire(map: MapLibreMap, color: String, inward: Boolean = false, durationMs: Long = DURATION_MS) {
        val style = map.style ?: return
        val layer = style.getLayer(LAYER) as? CircleLayer ?: return
        val source = style.getSource(SOURCE) as? GeoJsonSource ?: return
        val where = runCatching { map.locationComponent.lastKnownLocation }.getOrNull() ?: return
        source.setGeoJson(Feature.fromGeometry(Point.fromLngLat(where.longitude, where.latitude)))
        layer.setProperties(PropertyFactory.circleColor(color), PropertyFactory.circleStrokeColor(color))

        animator?.cancel()
        animator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = durationMs
            interpolator = DecelerateInterpolator()
            addUpdateListener { a ->
                val t = a.animatedValue as Float
                val radiusDp = if (inward) MAX_DP - t * (MAX_DP - START_DP) else START_DP + t * (MAX_DP - START_DP)
                // Going out the ring starts strong and fades; coming in it is faint at the rim, strongest as it lands,
                // then gone in the last stretch so it does not sit on the marker.
                val fade = if (inward) minOf(0.35f + 0.65f * t, (1f - t) * 6f).coerceIn(0f, 1f) else 1f - t
                // The style can be replaced (new map style) while a ring is running; the layer is then gone.
                val l = map.style?.getLayer(LAYER) as? CircleLayer ?: return@addUpdateListener
                l.setProperties(
                    PropertyFactory.circleRadius(radiusDp * density),
                    PropertyFactory.circleOpacity(0.18f * fade),
                    PropertyFactory.circleStrokeOpacity(0.9f * fade),
                )
            }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(a: android.animation.Animator) {
                    map.style?.getLayer(LAYER)?.setProperties(
                        PropertyFactory.circleOpacity(0f),
                        PropertyFactory.circleStrokeOpacity(0f),
                    )
                }
            })
            start()
        }
    }

    fun cancel() {
        animator?.cancel()
        animator = null
    }

    companion object {
        const val SOURCE = "wardrive-ping-source"
        const val LAYER = "wardrive-ping-layer"
        const val DURATION_MS = 900L
        private const val START_DP = 6f
        private const val MAX_DP = 34f

        const val OUTGOING_COLOR = "#4CAF50"
        const val INCOMING_COLOR = "#2196F3"
    }
}
