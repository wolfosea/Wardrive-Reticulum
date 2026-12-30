package net.reticulum.wardrive.nodeping

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LinkTestTest {
    private val nonce = byteArrayOf(9, 8, 7, 6)
    private val id = ByteArray(16) { 0x5A }
    // As the responder packs it: rssi -97, snr -2.5 (sent as quarters), name "Hill".
    private val pong = byteArrayOf(1, 2) + nonce + id + byteArrayOf(1, -97, -10, 4) + "Hill".toByteArray()

    @Test fun pingIsVersionTypeAndNonce() = assertArrayEquals(byteArrayOf(1, 1, 9, 8, 7, 6), LinkTest.ping(nonce))

    @Test fun readsAnAnswer() {
        val p = LinkTest.pong(pong, nonce)!!
        assertArrayEquals(id, p.id)
        assertEquals("Hill", p.name)
        assertEquals(-97, p.heardUsRssi)
        assertEquals(-2.5, p.heardUsSnr!!, 0.001)
    }

    @Test fun ignoresOtherNoncesAndBrokenPackets() {
        assertNull(LinkTest.pong(pong, byteArrayOf(0, 0, 0, 0)))
        assertNull(LinkTest.pong(pong.copyOf(pong.size - 1), nonce))
        assertNull(LinkTest.pong(LinkTest.ping(nonce), nonce))
        assertNull(LinkTest.pong(ByteArray(0), nonce))
    }
}
