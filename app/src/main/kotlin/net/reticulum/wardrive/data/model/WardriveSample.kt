package net.reticulum.wardrive.data.model

/**
 * One measurement from the firmware wardrive responder protocol: where the phone was when it
 * sent a probe, and what the responder reported back. A probe nobody answered is also kept
 * (responderId == null), because coverage holes are as useful on the map as strong signal.
 *
 * Uplink values come from the reply payload (measured by the responder), which nobody has verified. Downlink values are
 * optional: a shared-instance client cannot read per-packet RSSI without the instance's RPC key.
 */
data class WardriveSample(
    /** When the probe was sent (epoch ms). The position below is the position at this moment. */
    val timestampMs: Long,
    val lat: Double,
    val lon: Double,
    val accuracyM: Float?,
    val provider: String?,
    /** Pairing key, together with [seq]: see Documentation/WARDRIVE_PROTOCOL.md. */
    val session: Int,
    val seq: Int,
    /** Null when no responder answered before the timeout. */
    val responderId: Int?,
    val ulRssiDbm: Int?,
    val ulSnrDb: Double?,
    val txPowerDbm: Int?,
    /** Probe-send to reply-arrival time. Null when there was no reply. */
    val rttMs: Long?,
    val dlRssiDbm: Int? = null,
    val dlSnrDb: Double? = null,
    /** Only a link test was tried and nobody answered, which says nothing about coverage. Never a dead spot. */
    val unconfirmed: Boolean = false,
) {
    val replied: Boolean get() = responderId != null

    /** Nobody answered, and that counts as a coverage hole. */
    val lost: Boolean get() = !replied && !unconfirmed
}
