package net.reticulum.wardrive.nodeping

import net.reticulum.wardrive.data.local.WardriveSampleEntity
import java.util.Locale

/** One ping as the shared map receives it. */
object PointPayload {
    /** Keeps a full batch under the server's size limit. */
    const val MAX_ANSWERS = 4

    fun of(r: WardriveSampleEntity, who: String): Map<String, Any> = fields(
        "id" to "%08x-%d-%d".format(Locale.ROOT, r.session, r.seq, r.timestampMs),
        // Four decimals is about 10 m.
        "lat" to Math.round(r.lat * 10_000) / 10_000.0,
        "lon" to Math.round(r.lon * 10_000) / 10_000.0,
        "t" to r.timestampMs,
        "result" to NodePingRules.resultOf(r.net, r.responderId != null).id,
        "who" to who,
        "node" to r.responderId?.takeIf { it != REPEATER_ID }?.let { "%08x".format(Locale.ROOT, it) },
        "rtt" to r.rttMs,
        "ulRssi" to r.ulRssiDbm,
        "ulSnr" to r.ulSnrDb,
        "dlRssi" to r.dlRssiDbm,
        "dlSnr" to r.dlSnrDb,
        "answers" to HeardRadio.decode(r.radios).filter { it.answered }.take(MAX_ANSWERS).map {
            fields(
                "node" to it.name.takeIf { _ -> it.hash != REPEATER },
                "ulRssi" to it.ulRssi,
                "ulSnr" to it.ulSnr,
                "dlRssi" to it.rssi,
                "dlSnr" to it.snr,
            )
        }.takeIf { it.isNotEmpty() },
    )

    /** Leaves out what is not known. */
    private fun fields(vararg pairs: Pair<String, Any?>): Map<String, Any> =
        pairs.mapNotNull { (k, v) -> v?.let { k to it } }.toMap()
}
