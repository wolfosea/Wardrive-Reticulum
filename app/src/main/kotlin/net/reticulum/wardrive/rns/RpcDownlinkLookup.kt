package net.reticulum.wardrive.rns

import net.reticulum.wardrive.probe.Downlink
import net.reticulum.wardrive.probe.DownlinkLookup

/**
 * Reads a received packet's RSSI/SNR from the shared instance's RPC port. The instance stores both for
 * every packet its radio receives, keyed by packet hash, so this is a lookup of that exact packet and
 * cannot be confused by another packet arriving in between. Needs the instance's RPC key
 * (Settings -> Shared Instance -> RPC Key).
 */
class RpcDownlinkLookup(
    private val port: Int,
    private val rpcKey: ByteArray,
    private val host: String = "127.0.0.1",
    private val timeoutMs: Int = 1_500,
) : DownlinkLookup {
    override fun lookup(packetHash: ByteArray): Downlink? {
        val rssi = (SharedInstanceRpcClient.queryPacketStat(host, port, rpcKey, "packet_rssi", packetHash, timeoutMs) as? Number)
            ?.toInt() ?: return null
        val snr = (SharedInstanceRpcClient.queryPacketStat(host, port, rpcKey, "packet_snr", packetHash, timeoutMs) as? Number)
            ?.toDouble()
        return Downlink(rssiDbm = rssi, snrDb = snr)
    }
}
