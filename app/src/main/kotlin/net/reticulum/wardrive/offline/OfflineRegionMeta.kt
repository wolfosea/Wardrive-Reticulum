package net.reticulum.wardrive.offline

import net.reticulum.wardrive.util.MiniJson

/**
 * What the app remembers about a downloaded area, stored in the metadata of MapLibre's own offline
 * region (so the region list can never disagree with the tiles actually on disk).
 *
 * A follow-theme style downloads two regions (its light and dark halves) that share one [group].
 */
data class OfflineRegionMeta(
    val name: String,
    val lat: Double,
    val lon: Double,
    val radiusKm: Int,
    val minZoom: Int,
    val maxZoom: Int,
    /** The style URL this region's tiles were downloaded for. */
    val styleUrl: String,
    /** Regions created by one download share this id. */
    val group: String,
    val createdMs: Long,
) {
    fun encode(): ByteArray = MiniJson.toJson(
        mapOf(
            "name" to name, "lat" to lat, "lon" to lon, "radiusKm" to radiusKm.toDouble(),
            "minZoom" to minZoom.toDouble(), "maxZoom" to maxZoom.toDouble(),
            "style" to styleUrl, "group" to group, "created" to createdMs.toDouble(),
        ),
    ).toByteArray(Charsets.UTF_8)

    companion object {
        fun decode(bytes: ByteArray?): OfflineRegionMeta? {
            if (bytes == null) return null
            val m = runCatching { MiniJson.parse(String(bytes, Charsets.UTF_8)) as? Map<*, *> }.getOrNull() ?: return null
            return OfflineRegionMeta(
                name = m["name"] as? String ?: return null,
                lat = m["lat"] as? Double ?: return null,
                lon = m["lon"] as? Double ?: return null,
                radiusKm = (m["radiusKm"] as? Double)?.toInt() ?: return null,
                minZoom = (m["minZoom"] as? Double)?.toInt() ?: return null,
                maxZoom = (m["maxZoom"] as? Double)?.toInt() ?: return null,
                styleUrl = m["style"] as? String ?: return null,
                group = m["group"] as? String ?: return null,
                createdMs = (m["created"] as? Double)?.toLong() ?: return null,
            )
        }
    }
}
