package net.reticulum.wardrive.probe

import net.reticulum.wardrive.data.model.WardriveSample

/** What the phone's own radio measured for a received packet. */
data class Downlink(val rssiDbm: Int, val snrDb: Double?)

/**
 * Finds the downlink signal of a packet the phone received, by the packet's hash. A shared-instance
 * client cannot see its radio's per-packet RSSI itself; the shared instance (Sideband/Columba) keeps it
 * and serves it over its RPC port. May block, so call it off the main thread. Returns null when the
 * instance has no value for that packet.
 */
fun interface DownlinkLookup {
    fun lookup(packetHash: ByteArray): Downlink?
}

/** The sample with its downlink filled in; unchanged when there is none. */
fun WardriveSample.withDownlink(dl: Downlink?): WardriveSample =
    if (dl == null) this else copy(dlRssiDbm = dl.rssiDbm, dlSnrDb = dl.snrDb)

/** A downlink that was just stored for a reply, identified by the same key the sample has. */
data class StoredDownlink(val session: Int, val seq: Int, val responderId: Int, val downlink: Downlink)

/**
 * The status with [stored] merged into its last sample when it is for that very reply. The downlink
 * arrives a moment after the reply (the lookup runs once the sample is saved), but the status holds the
 * sample as it was at reply time.
 */
fun ResponderStatus.withDownlink(stored: StoredDownlink?): ResponderStatus {
    val last = lastSample ?: return this
    if (stored == null || last.session != stored.session || last.seq != stored.seq || last.responderId != stored.responderId) return this
    return copy(lastSample = last.withDownlink(stored.downlink))
}
