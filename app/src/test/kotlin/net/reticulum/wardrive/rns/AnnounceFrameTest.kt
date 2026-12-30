package net.reticulum.wardrive.rns

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AnnounceFrameTest {
    private val address = ByteArray(16) { 0x22 }
    private val body = byteArrayOf(5, 6, 7)
    private val direct = byteArrayOf(0x01, 0) + address + byteArrayOf(0x0B) + body
    private val passedOn = byteArrayOf(0x51, 1) + ByteArray(16) { 0x11 } + address + byteArrayOf(0x00) + body

    @Test fun readsBothHeaderForms() {
        assertEquals("22".repeat(16), AnnounceFrame.parse(direct)!!.destination)
        assertEquals("22".repeat(16), AnnounceFrame.parse(passedOn)!!.destination)
        assertFalse(AnnounceFrame.parse(direct)!!.relayed)
        assertTrue(AnnounceFrame.parse(passedOn)!!.relayed)
    }

    @Test fun hashIgnoresHopsAndTransportAddress() {
        assertArrayEquals(AnnounceFrame.parse(direct)!!.hashAs(0x0B), AnnounceFrame.parse(passedOn)!!.hashAs(0x0B))
    }

    @Test fun otherPacketsAreIgnored() {
        assertNull(AnnounceFrame.parse(byteArrayOf(0x00, 0) + address + byteArrayOf(0) + body))
        assertNull(AnnounceFrame.parse(ByteArray(0)))
        assertNull(AnnounceFrame.parse(byteArrayOf(0x41, 0) + address))
    }
}
