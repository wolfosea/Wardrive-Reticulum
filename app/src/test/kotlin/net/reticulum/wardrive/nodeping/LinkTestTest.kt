package net.reticulum.wardrive.nodeping

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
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

    @Test fun aPongWithoutSignalFiguresHasNone() {
        val quiet = byteArrayOf(1, 2) + nonce + id + byteArrayOf(0, 0, 0, 0)
        val p = LinkTest.pong(quiet, nonce)!!
        assertNull(p.heardUsRssi)
        assertNull(p.heardUsSnr)
    }

    @Test fun ourOwnPingsAreSeventeenSecondsApart() {
        assertEquals(17_000L, LinkTest.GAP_MS)
        val gate = LinkGate()
        assertTrue(gate.claim(100_000))
        gate.sent(100_400)                              // the gap runs from when it really left
        assertFalse(gate.claim(115_400))                // the repeater's own limit is not enough
        assertEquals(2_000L, gate.waitMs(115_400))
        assertFalse(gate.claim(117_399))
        assertTrue(gate.claim(117_400))
        assertFalse(gate.claim(117_400))                // the timer and a retry cannot both go
    }

    @Test fun aLinkTestThatNeverLeftDoesNotUseUpTheGap() {
        val gate = LinkGate()
        assertTrue(gate.claim(5))
        gate.failed()
        assertTrue(gate.claim(6))
        gate.sent(10)
        assertTrue(gate.claim(20_000))
        gate.failed()
        assertEquals(0L, gate.waitMs(20_000))
    }
}
