package net.reticulum.wardrive.probe

import java.nio.ByteBuffer
import java.security.MessageDigest

/**
 * Wire format of the firmware wardrive responder, version 1.
 *
 * Authoritative spec: RNode_Firmware/Documentation/WARDRIVE_PROTOCOL.md. A probe and a reply are
 * Reticulum PLAIN-destination DATA packets; this object only deals with their payloads and
 * names. All multi-byte fields are big-endian.
 */
object ProbeProtocol {
    const val VERSION = 1
    const val APP_NAME = "wardrive"
    const val PROBE_ASPECT = "probe"
    const val REPLY_ASPECT = "reply"

    const val PROBE_PAYLOAD_LEN = 7
    const val REPLY_PAYLOAD_LEN = 15

    /** PLAIN destination hash: SHA256(SHA256(name)[:10])[:16]. */
    fun plainDestinationHash(fullName: String): ByteArray {
        val nameHash = MessageDigest.getInstance("SHA-256").digest(fullName.toByteArray(Charsets.UTF_8)).copyOf(10)
        return MessageDigest.getInstance("SHA-256").digest(nameHash).copyOf(16)
    }

    /** version(1) | seq(u16) | session(u32) */
    fun encodeProbe(seq: Int, session: Int): ByteArray =
        ByteBuffer.allocate(PROBE_PAYLOAD_LEN)
            .put(VERSION.toByte())
            .putShort((seq and 0xFFFF).toShort())
            .putInt(session)
            .array()

    /**
     * version(1) | seq(u16) | session(u32) | responder_id(u32) | ul_rssi(i16) | ul_snr(i8, 1/4 dB)
     * | tx_power(i8). Returns null for anything that is not a version-1 reply, so garbage and
     * future versions are ignored rather than misread.
     */
    fun decodeReply(data: ByteArray): ProbeReply? {
        if (data.size < REPLY_PAYLOAD_LEN) return null
        val b = ByteBuffer.wrap(data)
        val version = b.get().toInt() and 0xFF
        if (version != VERSION) return null
        val seq = b.short.toInt() and 0xFFFF
        val session = b.int
        val responderId = b.int
        val ulRssi = b.short.toInt()
        val ulSnr = b.get().toInt() / 4.0
        val txPower = b.get().toInt()
        return ProbeReply(version, seq, session, responderId, ulRssi, ulSnr, txPower)
    }
}

/** A decoded reply. [responderId] is a stable per-device label, not an address. */
data class ProbeReply(
    val version: Int,
    val seq: Int,
    val session: Int,
    val responderId: Int,
    val ulRssiDbm: Int,
    val ulSnrDb: Double,
    val txPowerDbm: Int,
)
