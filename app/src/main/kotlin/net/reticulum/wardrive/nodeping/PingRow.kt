package net.reticulum.wardrive.nodeping

import net.reticulum.wardrive.data.local.WardriveSampleEntity

/** One radio's answer to a ping. Uplink values exist only for a link test whose pong carried them. */
class Answered(
    val hash: String,
    /** How the phone's radio heard the answer. */
    val dlRssi: Int?,
    val dlSnr: Double?,
    val rttMs: Long?,
    val linkTest: Boolean = false,
    /** How the answering radio says it heard us. */
    val ulRssi: Int? = null,
    val ulSnr: Double? = null,
)

/** Turns a finished ping into its database row. */
object PingRow {
    /**
     * The one radio a row describes, so its id, uplink, downlink and time all belong together. A link
     * test answer comes first, preferably one with uplink figures; then the strongest. A repeated
     * announce does not say who sent it, so it is used only when nobody else answered.
     */
    fun pick(answers: List<Answered>): Answered? {
        val pool = answers.filter { it.linkTest }
            .ifEmpty { answers.filter { it.hash != REPEATER } }
            .ifEmpty { answers }
        return pool.maxWithOrNull(compareBy({ it.ulRssi != null }, { it.dlRssi ?: Int.MIN_VALUE }))
    }

    fun build(
        lat: Double,
        lon: Double,
        startMs: Long,
        session: Int,
        seq: Int,
        result: PingResult,
        picked: Answered?,
        radios: List<HeardRadio>,
        /** The internet-side node and its reply time, when it answered. */
        internetHash: String? = null,
        internetRttMs: Long? = null,
    ) = WardriveSampleEntity(
        timestampMs = startMs, lat = lat, lon = lon, accuracyM = null, provider = "node",
        session = session, seq = seq,
        responderId = if (picked?.hash == REPEATER) REPEATER_ID else (picked?.hash ?: internetHash)?.substring(0, 8)?.toLong(16)?.toInt(),
        ulRssiDbm = picked?.ulRssi, ulSnrDb = picked?.ulSnr, txPowerDbm = null,
        rttMs = internetRttMs ?: picked?.rttMs,
        dlRssiDbm = picked?.dlRssi, dlSnrDb = picked?.dlSnr,
        net = result.net, radios = HeardRadio.encode(radios),
    )
}
