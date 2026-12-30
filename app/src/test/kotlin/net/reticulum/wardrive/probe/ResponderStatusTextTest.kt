package net.reticulum.wardrive.probe

import net.reticulum.wardrive.data.model.WardriveSample
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ResponderStatusTextTest {
    private fun sample(rssi: Int = -83, snr: Double? = 9.5, responder: Int? = 0x2d9fc114) = WardriveSample(
        timestampMs = 0, lat = 0.0, lon = 0.0, accuracyM = null, provider = null, session = 1, seq = 1,
        responderId = responder, ulRssiDbm = rssi, ulSnrDb = snr, txPowerDbm = 17, rttMs = 600,
    )

    @Test
    fun theCounterLineIsAlwaysFirst() {
        val l = ResponderStatusText.lines(ResponderStatus(sent = 12, replied = 10, lost = 1))
        assertEquals("Sent 12 · Replied 10 · No reply 1", l[0].text)
        assertFalse(l[0].warning)
    }

    @Test
    fun theLastReplyNamesTheResponderAndRoundTripAndLeavesRssiSnrToTheBars() {
        val l = ResponderStatusText.lines(ResponderStatus(sent = 1, replied = 1, lastSample = sample()))
        assertEquals("Last reply: responder 2d9fc114 · 600 ms", l[1].text)
        assertFalse(l.any { it.text.contains("dBm") })
    }

    @Test
    fun everySkipReasonHasAWarningLine() {
        for (r in SkipReason.entries) {
            val l = ResponderStatusText.lines(ResponderStatus(lastSkip = r))
            assertTrue("$r", l.any { it.warning && it.text == ResponderStatusText.skipReason(r) })
        }
    }

    @Test
    fun aPositionJumpMentionsSpoofingAndJamming() {
        assertTrue(ResponderStatusText.skipReason(SkipReason.IMPLAUSIBLE_JUMP).contains("spoofing"))
    }

    @Test
    fun sendFailuresPointAtTheSharedInstance() {
        val l = ResponderStatusText.lines(ResponderStatus(sendFailures = 2))
        assertTrue(l.any { it.warning && it.text.contains("shared instance") })
    }

    @Test
    fun repeatedTimeoutsWithNoReplyHintAtNoResponderInRange() {
        val l = ResponderStatusText.lines(ResponderStatus(sent = 5, lost = 3, replied = 0))
        assertTrue(l.any { it.warning && it.text.contains("No responder in range") })
        // but not once something has answered
        val ok = ResponderStatusText.lines(ResponderStatus(sent = 5, lost = 3, replied = 2, lastSample = sample()))
        assertFalse(ok.any { it.text.contains("No responder in range") })
    }

    @Test
    fun aSlowedCadenceIsExplained() {
        val l = ResponderStatusText.lines(ResponderStatus(intervalMs = 4_000, baseIntervalMs = 1_000))
        assertTrue(l.any { it.warning && it.text.contains("every 4 s") })
        assertFalse(ResponderStatusText.lines(ResponderStatus(intervalMs = 1_000, baseIntervalMs = 1_000)).any { it.text.contains("Slowed") })
        // a deliberately slow setting is not "slowed": only backing off above the configured interval is
        assertFalse(ResponderStatusText.lines(ResponderStatus(intervalMs = 10_000, baseIntervalMs = 10_000)).any { it.text.contains("Slowed") })
    }

    @Test
    fun severalRespondersAreCounted() {
        val l = ResponderStatusText.lines(ResponderStatus(sent = 3, replied = 3, lastSample = sample(), responders = setOf(1, 2)))
        assertTrue(l.any { it.text == "2 responders heard" })
    }

    @Test
    fun pausedIsShownRightAfterTheCounters() {
        val l = ResponderStatusText.lines(ResponderStatus(sent = 3, replied = 3, paused = true))
        assertEquals("Paused · no probes are being sent", l[1].text)
        assertTrue(l[1].warning)
        assertFalse(ResponderStatusText.lines(ResponderStatus(sent = 3)).any { it.text.startsWith("Paused") })
    }

    @Test
    fun aManualProbeThatDidNotGoOutIsExplained() {
        assertEquals(null, ResponderStatusText.manualProbeMessage(ManualProbeResult.Sent))
        assertEquals("Probe not sent: waiting for a GPS fix", ResponderStatusText.manualProbeMessage(ManualProbeResult.Refused(SkipReason.NO_FIX)))
        assertTrue(ResponderStatusText.manualProbeMessage(ManualProbeResult.Refused(SkipReason.IMPLAUSIBLE_JUMP))!!.contains("spoofing"))
        assertTrue(ResponderStatusText.manualProbeMessage(ManualProbeResult.SendFailed)!!.contains("shared instance"))
    }
}
