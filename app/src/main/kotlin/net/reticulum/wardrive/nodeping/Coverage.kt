package net.reticulum.wardrive.nodeping

import net.reticulum.wardrive.data.local.WardriveSampleEntity

/** Which map squares the timer can skip because this phone got an answer there lately. */
object Coverage {
    const val RECENT_MS = 7 * 86_400_000L

    /**
     * Whether [rows] hold a two-way result for the square at this position within [RECENT_MS]. Only this
     * phone's own pings count: the public map is unverified, and fake points there must not stop others
     * pinging. With a [target] radio, only an answer from that radio counts.
     */
    fun covered(rows: List<WardriveSampleEntity>, lat: Double, lon: Double, nowMs: Long, target: String? = null): Boolean {
        val square = NodePingRules.square(lat, lon)
        return rows.any { r ->
            r.source == 0 && r.net > 0 && r.responderId != null && nowMs - r.timestampMs <= RECENT_MS &&
                NodePingRules.square(r.lat, r.lon) == square &&
                (target == null || HeardRadio.decode(r.radios).any { it.answered && it.hash == target })
        }
    }
}
