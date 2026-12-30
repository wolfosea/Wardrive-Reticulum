package net.reticulum.wardrive.ui.log

import net.reticulum.wardrive.data.model.LogEntry
import net.reticulum.wardrive.data.model.SendMode
import net.reticulum.wardrive.data.model.WardriveSample
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ResponderLogTest {
    private fun answered(t: Long = 1_000, rssi: Int = -83, snr: Double? = 9.5, responder: Int = 0x2d9fc114, rtt: Long = 702) =
        WardriveSample(t, 55.75, 37.62, 6f, "fused", 1, 0, responder, rssi, snr, 17, rtt)

    private fun unanswered(t: Long = 2_000) =
        WardriveSample(t, 55.75, 37.62, 6f, "fused", 1, 1, null, null, null, null, null)

    @Test
    fun aReplyShowsWhatTheResponderReported() {
        val e = answered().toLogEntry()
        assertEquals(SendMode.RESPONDER, e.mode)
        assertEquals(true, e.acknowledged)
        assertEquals("responder 2d9fc114 · 702 ms", e.detail)
        assertEquals(-83, e.rssiDbm)                // RSSI and SNR go to the bars, not the text
        assertEquals(9.5, e.snrDb!!, 0.0)
    }

    @Test
    fun aMissingSnrLeavesThatBarEmpty() {
        val e = answered(snr = null).toLogEntry()
        assertEquals(-83, e.rssiDbm)
        assertNull(e.snrDb)
        assertEquals("responder 2d9fc114 · 702 ms", e.detail)
    }

    @Test
    fun anUnansweredProbeIsAcknowledgedFalseWithNoDetail() {
        val e = unanswered().toLogEntry()
        assertEquals(false, e.acknowledged)
        assertNull(e.detail)
        assertNull(e.rssiDbm)
        assertNull(e.snrDb)
    }

    @Test
    fun legacyAndResponderEntriesMergeOldestFirst() {
        val legacy = listOf(LogEntry(timestampMs = 500, lat = 0.0, lon = 0.0, mode = SendMode.ANNOUNCE),
                            LogEntry(timestampMs = 2_500, lat = 0.0, lon = 0.0, mode = SendMode.PACKET))
        val merged = mergeLog(legacy, listOf(answered(t = 1_000).toLogEntry(), unanswered(t = 2_000).toLogEntry()))
        assertEquals(listOf(500L, 1_000L, 2_000L, 2_500L), merged.map { it.timestampMs })
    }

    @Test
    fun theMergedLogKeepsOnlyTheNewestRows() {
        val many = (1..LOG_LIMIT + 50).map { answered(t = it.toLong()).toLogEntry() }
        val merged = mergeLog(emptyList(), many)
        assertEquals(LOG_LIMIT, merged.size)
        assertEquals((51L..LOG_LIMIT + 50L).toList(), merged.map { it.timestampMs })
    }

    @Test
    fun tworespondersAnsweringTheSameProbeGetDistinctListKeys() {
        // they share the probe's send time; a LazyColumn crashes on duplicate keys
        val a = answered(t = 1_000, responder = 1).toLogEntry()
        val b = answered(t = 1_000, responder = 2).toLogEntry()
        assertEquals(a.timestampMs, b.timestampMs)
        assertFalse(a.key == b.key)
    }

    @Test
    fun theTextLineReadsLikeTheStatusCard() {
        assertEquals("Reply: responder 2d9fc114 · 702 ms", answered().toLogEntry().responderLine())
        assertEquals("No reply", unanswered().toLogEntry().responderLine())
        // a reply with no responder id or round trip still says it was a reply
        assertEquals("Reply", answered().toLogEntry().copy(detail = null).responderLine())
    }

    @Test
    fun aRepliesDownlinkTravelsIntoTheLogEntryWhenItWasObtained() {
        val e = answered().copy(dlRssiDbm = -91, dlSnrDb = 6.25).toLogEntry()
        assertEquals(-91, e.dlRssiDbm)
        assertEquals(6.25, e.dlSnrDb!!, 0.0)
        assertEquals(-83, e.rssiDbm)                     // the uplink is still the uplink
        assertNull(answered().toLogEntry().dlRssiDbm)    // and without one there is none
    }
}
