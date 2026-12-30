package net.reticulum.wardrive.probe

import net.reticulum.wardrive.data.model.WardriveSample
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DownlinkTest {
    private val sample = WardriveSample(0, 1.0, 2.0, 5f, "gps", 1, 0, 7, -83, 9.5, 17, 700)

    @Test
    fun aDownlinkIsAddedAndTheUplinkIsKept() {
        val s = sample.withDownlink(Downlink(-91, 6.25))
        assertEquals(-91, s.dlRssiDbm)
        assertEquals(6.25, s.dlSnrDb!!, 0.0)
        assertEquals(-83, s.ulRssiDbm)
        assertEquals(9.5, s.ulSnrDb!!, 0.0)
    }

    @Test
    fun noDownlinkLeavesTheSampleUntouched() {
        assertEquals(sample, sample.withDownlink(null))
        assertNull(sample.withDownlink(null).dlRssiDbm)
    }

    @Test
    fun aDownlinkWithoutSnrKeepsTheRssi() {
        val s = sample.withDownlink(Downlink(-91, null))
        assertEquals(-91, s.dlRssiDbm)
        assertNull(s.dlSnrDb)
    }

    private fun status(sample: WardriveSample?) = ResponderStatus(sent = 1, replied = 1, lastSample = sample)

    @Test
    fun aStoredDownlinkIsMergedIntoTheStatusForTheSameReply() {
        val merged = status(sample).withDownlink(StoredDownlink(1, 0, 7, Downlink(-91, 6.25)))
        assertEquals(-91, merged.lastSample!!.dlRssiDbm)
        assertEquals(-83, merged.lastSample!!.ulRssiDbm)
    }

    @Test
    fun aDownlinkForAnotherReplyIsIgnored() {
        val other = StoredDownlink(session = 1, seq = 5, responderId = 7, downlink = Downlink(-91, null))     // different seq
        assertNull(status(sample).withDownlink(other).lastSample!!.dlRssiDbm)
        val otherResponder = StoredDownlink(1, 0, 8, Downlink(-91, null))
        assertNull(status(sample).withDownlink(otherResponder).lastSample!!.dlRssiDbm)
        val otherSession = StoredDownlink(2, 0, 7, Downlink(-91, null))
        assertNull(status(sample).withDownlink(otherSession).lastSample!!.dlRssiDbm)
    }

    @Test
    fun nothingToMergeLeavesTheStatusAlone() {
        assertEquals(status(sample), status(sample).withDownlink(null))
        assertEquals(status(null), status(null).withDownlink(StoredDownlink(1, 0, 7, Downlink(-91, null))))
    }
}
