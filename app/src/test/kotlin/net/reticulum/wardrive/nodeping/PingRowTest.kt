package net.reticulum.wardrive.nodeping

import net.reticulum.wardrive.data.local.WardriveSampleEntity
import net.reticulum.wardrive.data.local.toModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PingRowTest {
    private val nonce = byteArrayOf(9, 8, 7, 6)

    /** A pong as Rrptr packs it, read by the app's own parser, heard back at [dl] dBm. */
    private fun link(id: Byte, dl: Int?, flags: Byte = 1, rssi: Byte = -97, snrQuarters: Byte = -10): Answered {
        val bytes = byteArrayOf(1, 2) + nonce + ByteArray(16) { id } + byteArrayOf(flags, rssi, snrQuarters, 4) + "Hill".toByteArray()
        val p = LinkTest.pong(bytes, nonce)!!
        return Answered("%02x".format(id).repeat(16), dl, 5.0, 900, linkTest = true, ulRssi = p.heardUsRssi, ulSnr = p.heardUsSnr)
    }

    private fun other(hash: String, dl: Int?, rtt: Long = 400) = Answered(hash, dl, 3.0, rtt)

    private fun row(vararg answers: Answered, linkOnly: Boolean = false): WardriveSampleEntity {
        val picked = PingRow.pick(answers.toList())
        val result = NodePingRules.result(picked != null, internetReplied = false, linkTestOnly = linkOnly)
        return PingRow.build(-33.87, 151.21, 1_000, 7, 0, result, picked, emptyList())
    }

    @Test fun uplinkRssiAndSnrAreSavedWithTheDownlink() {
        val r = row(link(0x11, dl = -88), linkOnly = true)
        assertEquals(-97, r.ulRssiDbm)
        assertEquals(-2.5, r.ulSnrDb!!, 0.0)
        assertEquals(-88, r.dlRssiDbm)
        assertEquals(5.0, r.dlSnrDb!!, 0.0)
        assertEquals(0x11111111, r.responderId)
        assertEquals(NET_PINGED, r.net)
        assertEquals(-97, r.toModel().ulRssiDbm)
    }

    @Test fun aPongWithoutSignalFiguresLeavesUplinkEmpty() {
        val r = row(link(0x11, dl = -88, flags = 0, rssi = 0, snrQuarters = 0), linkOnly = true)
        assertNull(r.ulRssiDbm)
        assertNull(r.ulSnrDb)
        assertEquals(-88, r.dlRssiDbm)
        assertEquals(PingResult.RF, NodePingRules.resultOf(r.net, r.responderId != null))
    }

    @Test fun otherPingMethodsLeaveUplinkEmpty() {
        val r = row(other("ab".repeat(16), -70))
        assertNull(r.ulRssiDbm)
        assertNull(r.ulSnrDb)
        assertEquals(-70, r.dlRssiDbm)
    }

    @Test fun withSeveralRepeatersEverythingComesFromTheStrongestOne() {
        val r = row(link(0x11, dl = -101, rssi = -60), link(0x22, dl = -80, rssi = -110, snrQuarters = 8))
        assertEquals(0x22222222, r.responderId)
        assertEquals(-80, r.dlRssiDbm)
        assertEquals(-110, r.ulRssiDbm)
        assertEquals(2.0, r.ulSnrDb!!, 0.0)
    }

    @Test fun aRepeaterWithUplinkFiguresIsPreferredOverAStrongerOneWithout() {
        val r = row(link(0x11, dl = -60, flags = 0), link(0x22, dl = -90))
        assertEquals(0x22222222, r.responderId)
        assertEquals(-90, r.dlRssiDbm)
        assertEquals(-97, r.ulRssiDbm)
    }

    @Test fun aStrongerAnswerToAnotherMethodIsNotMixedIn() {
        val r = row(link(0x11, dl = -95), other("ab".repeat(16), -50))
        assertEquals(0x11111111, r.responderId)
        assertEquals(-95, r.dlRssiDbm)
        assertEquals(900L, r.rttMs)
    }

    @Test fun otherMethodsAlsoKeepIdSignalAndTimeTogether() {
        val r = row(other("01".repeat(16), -99, rtt = 100), other("02".repeat(16), -70, rtt = 800))
        assertEquals(0x02020202, r.responderId)
        assertEquals(-70, r.dlRssiDbm)
        assertEquals(800L, r.rttMs)
    }

    @Test fun aRepeatedAnnounceIsUsedOnlyWhenNobodyElseAnswered() {
        assertEquals(REPEATER_ID, row(other(REPEATER, -50)).responderId)
        assertEquals(0x01010101, row(other(REPEATER, -50), other("01".repeat(16), -90)).responderId)
    }

    @Test fun anUnansweredLinkTestIsStoredAsUnconfirmed() {
        val r = row(linkOnly = true)
        assertNull(r.responderId)
        assertEquals(NET_UNCONFIRMED, r.net)
        assertTrue(r.toModel().unconfirmed)
        assertFalse(r.toModel().lost)
    }

    @Test fun anUnansweredPingByAnyOtherMethodIsStillLost() {
        val r = row()
        assertEquals(NET_PINGED, r.net)
        assertTrue(r.toModel().lost)
    }
}
