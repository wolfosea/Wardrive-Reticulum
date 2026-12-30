package net.reticulum.wardrive.probe

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class ProbeProtocolTest {
    private fun hex(s: String) = s.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
    private fun ByteArray.toHex() = joinToString("") { "%02x".format(it) }

    @Test
    fun destinationHashesMatchTheFirmwareAndPythonRns() {
        // Values checked against Python RNS 1.5.4, microReticulum and reticulum-kt v0.0.21.
        assertEquals("452d1f3c7ad51f6b62f69432be311006", ProbeProtocol.plainDestinationHash("wardrive.probe").toHex())
        assertEquals("f566d1cd3384615cae08479cfbe9db89", ProbeProtocol.plainDestinationHash("wardrive.reply").toHex())
    }

    @Test
    fun probeEncoding() {
        assertArrayEquals(hex("010003c0ffee01"), ProbeProtocol.encodeProbe(seq = 3, session = 0xC0FFEE01.toInt()))
        // seq is a u16: only the low 16 bits are sent
        assertArrayEquals(hex("01ffff00000001"), ProbeProtocol.encodeProbe(seq = 0x1FFFF, session = 1))
    }

    @Test
    fun decodesARealFirmwareReply() {
        // Captured from the MeshAdventurer-S3 responder: seq 3, responder 0x2d9fc114,
        // UL RSSI -29 dBm, UL SNR 12.5 dB, TX power 17 dBm.
        val r = ProbeProtocol.decodeReply(hex("010003c0ffee012d9fc114ffe33211"))
        assertNotNull(r)
        r!!
        assertEquals(1, r.version)
        assertEquals(3, r.seq)
        assertEquals(0xC0FFEE01.toInt(), r.session)
        assertEquals(0x2d9fc114, r.responderId)
        assertEquals(-29, r.ulRssiDbm)
        assertEquals(12.5, r.ulSnrDb, 0.0)
        assertEquals(17, r.txPowerDbm)
    }

    @Test
    fun signedFieldsAndFullSequenceRange() {
        // seq 0xFFFF, SNR -7.25 dB (-29 = 0xE3), RSSI -120, TX power -4
        val r = ProbeProtocol.decodeReply(hex("01ffff00000001000000ffff88e3fc"))
        assertNotNull(r)
        assertEquals(0xFFFF, r!!.seq)
        assertEquals(-120, r.ulRssiDbm)
        assertEquals(-7.25, r.ulSnrDb, 0.0)
        assertEquals(-4, r.txPowerDbm)
    }

    @Test
    fun ignoresWrongVersionAndShortPayloads() {
        assertNull(ProbeProtocol.decodeReply(hex("020003c0ffee012d9fc114ffe33211")))
        assertNull(ProbeProtocol.decodeReply(hex("010003c0ffee012d9fc114ffe332")))
        assertNull(ProbeProtocol.decodeReply(ByteArray(0)))
    }

    @Test
    fun ignoresTrailingBytesFromFutureVersions() {
        assertNotNull(ProbeProtocol.decodeReply(hex("010003c0ffee012d9fc114ffe33211aabbcc")))
    }
}
