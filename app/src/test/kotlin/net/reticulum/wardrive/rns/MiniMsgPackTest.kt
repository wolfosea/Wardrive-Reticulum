package net.reticulum.wardrive.rns

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.fail
import org.junit.Test

/** Every vector below was produced by Reticulum's own vendored umsgpack (RNS 1.5.4). */
class MiniMsgPackTest {
    private fun hex(s: String) = s.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
    private val hash = ByteArray(32) { it.toByte() }

    @Test
    fun theRequestIsByteIdenticalToWhatReticulumItselfSends() {
        assertArrayEquals(
            hex("82a3676574ab7061636b65745f72737369ab7061636b65745f68617368c420000102030405060708090a0b0c0d0e0f101112131415161718191a1b1c1d1e1f"),
            MiniMsgPack.encodeGetRequest("packet_rssi", hash),
        )
        assertArrayEquals(
            hex("82a3676574aa7061636b65745f736e72ab7061636b65745f68617368c420000102030405060708090a0b0c0d0e0f101112131415161718191a1b1c1d1e1f"),
            MiniMsgPack.encodeGetRequest("packet_snr", hash),
        )
    }

    @Test
    fun noValueForThePacketIsNull() {
        assertNull(MiniMsgPack.decodeScalar(hex("c0")))
    }

    @Test
    fun integersOfEveryWidthReticulumMightSend() {
        val cases = mapOf(
            "00" to 0, "05" to 5, "7f" to 127, "ff" to -1, "f0" to -16,
            "d0df" to -33, "d0a9" to -87, "d088" to -120, "d080" to -128,   // typical RSSI values are int8
            "d1ff7f" to -129, "d1fed4" to -300,
            "cc80" to 128, "ccff" to 255, "cdffff" to 65535,
        )
        for ((h, expected) in cases) assertEquals("0x$h", expected, MiniMsgPack.decodeScalar(hex(h)))
    }

    @Test
    fun floatsComeBackAsDoubles() {
        assertEquals(12.75, MiniMsgPack.decodeScalar(hex("cb4029800000000000")) as Double, 0.0)
        assertEquals(-9.25, MiniMsgPack.decodeScalar(hex("cbc022800000000000")) as Double, 0.0)
        assertEquals(0.0, MiniMsgPack.decodeScalar(hex("cb0000000000000000")) as Double, 0.0)
        assertEquals(1.5, MiniMsgPack.decodeScalar(hex("ca3fc00000")) as Double, 0.0)           // float32 as well
    }

    @Test
    fun anUnexpectedReplyIsAnErrorNotAGuess() {
        try { MiniMsgPack.decodeScalar(hex("82a3666f6f01")); fail("a map is not a scalar reply") } catch (_: IllegalArgumentException) {}
        try { MiniMsgPack.decodeScalar(ByteArray(0)); fail("empty reply") } catch (_: IllegalArgumentException) {}
    }

    @Test
    fun theDownlinkLookupAcceptsWhateverNumberTypeComesBack() {
        // RpcDownlinkLookup reads the reply as a Number, so an int8 RSSI and a float64 SNR both work
        assertEquals(-87, (MiniMsgPack.decodeScalar(hex("d0a9")) as Number).toInt())
        assertEquals(12.75, (MiniMsgPack.decodeScalar(hex("cb4029800000000000")) as Number).toDouble(), 0.0)
    }
}
