package net.reticulum.wardrive.probe

import net.reticulum.wardrive.data.model.WardriveSample
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer

class ResponderSessionTest {
    private val session = 0x5E55102
    private var now = 1_000_000L
    private val sentPayloads = ArrayList<ByteArray>()
    private val samples = ArrayList<WardriveSample>()
    private var transportWorks = true
    private val hashes = ArrayList<ByteArray?>()

    private val s = ResponderSession(
        engine = ProbeEngine(session),
        transport = ProbeTransport { payload -> if (transportWorks) { sentPayloads += payload; true } else false },
        clock = { now },
        onSample = { sample, hash -> samples += sample; hashes += hash },
    )

    private fun fix(lat: Double = 55.75) = Fix(lat, 37.62, 6f, "gps", now)

    private fun reply(seq: Int, responder: Int = 0x2d9fc114, rssi: Int = -77): ByteArray =
        ByteBuffer.allocate(15).put(1).putShort(seq.toShort()).putInt(session).putInt(responder)
            .putShort(rssi.toShort()).put(40).put(17).array()

    @Test
    fun aTickWithAFixSendsAProbe() {
        s.onFix(fix())
        s.tick()
        assertEquals(1, sentPayloads.size)
        assertEquals(ProbeProtocol.encodeProbe(0, session).toList(), sentPayloads[0].toList())
        assertEquals(1, s.status.value.sent)
        assertEquals(1, s.status.value.inFlight)
    }

    @Test
    fun withoutAFixNothingIsSentAndTheReasonIsReported() {
        s.tick()
        assertTrue(sentPayloads.isEmpty())
        assertEquals(SkipReason.NO_FIX, s.status.value.lastSkip)
        s.onFix(fix())
        s.tick()
        assertNull(s.status.value.lastSkip)
    }

    @Test
    fun aReplyBecomesASampleAtTheSendPositionAndUpdatesTheStatus() {
        s.onFix(fix(lat = 55.7500))
        s.tick()
        now += 700
        s.onFix(fix(lat = 55.7503))             // the phone keeps moving
        s.onReplyPayload(reply(seq = 0, rssi = -91))
        assertEquals(1, samples.size)
        assertEquals(55.7500, samples[0].lat, 0.0)
        assertEquals(-91, samples[0].ulRssiDbm)
        val st = s.status.value
        assertEquals(1, st.replied)
        assertEquals(setOf(0x2d9fc114), st.responders)
        assertNotNull(st.lastSample)
    }

    @Test
    fun anUnansweredProbeProducesANoReplySampleAfterTheTimeout() {
        s.onFix(fix())
        s.tick()
        now += 4_000
        s.tick()
        assertEquals(1, samples.size)
        assertFalse(samples[0].replied)
        assertEquals(1, s.status.value.lost)
    }

    @Test
    fun aProbeThatCouldNotBeTransmittedIsNotCountedAsACoverageHole() {
        transportWorks = false
        s.onFix(fix())
        s.tick()
        assertEquals(1, s.status.value.sendFailures)
        assertEquals(0, s.status.value.sent)
        assertEquals(0, s.status.value.inFlight)
        now += 10_000
        s.tick()                                  // later tick must not report a "no reply" for it
        assertTrue(samples.none { !it.replied && it.seq == 0 })
    }

    @Test
    fun severalRespondersAreCountedOnce() {
        s.onFix(fix())
        s.tick()
        now += 600
        s.onReplyPayload(reply(0, responder = 1))
        s.onReplyPayload(reply(0, responder = 2))
        s.onReplyPayload(reply(0, responder = 1))   // duplicate
        assertEquals(2, samples.size)
        assertEquals(setOf(1, 2), s.status.value.responders)
        assertEquals(1, s.status.value.replied)
    }

    @Test
    fun pausingStopsNewProbesAndResumingSendsTheNextOneAtOnce() {
        s.onFix(fix())
        s.tick()                                    // probe 0 goes out
        s.setPaused(true)
        assertTrue(s.status.value.paused)
        now += 60_000                               // a long pause: nothing is sent however much time passes
        s.onFix(fix())
        s.tick()
        assertEquals(1, sentPayloads.size)
        s.setPaused(false)
        assertFalse(s.status.value.paused)
        s.tick()                                    // pacing is long since satisfied, so no waiting
        assertEquals(2, sentPayloads.size)
    }

    @Test
    fun aReplyArrivingWhilePausedIsStillRecorded() {
        s.onFix(fix(lat = 55.7500))
        s.tick()
        s.setPaused(true)
        now += 700
        s.onReplyPayload(reply(seq = 0))
        assertEquals(1, samples.size)
        assertEquals(55.7500, samples[0].lat, 0.0)
    }

    @Test
    fun aProbeInFlightWhenPausedStillTimesOutIntoANoReplySample() {
        s.onFix(fix())
        s.tick()
        s.setPaused(true)
        now += 4_000
        s.tick()
        assertEquals(1, samples.size)
        assertFalse(samples[0].replied)
    }

    @Test
    fun aManualProbeGoesOutWhilePaused() {
        s.onFix(fix())
        s.setPaused(true)
        s.tick()
        assertTrue(sentPayloads.isEmpty())                      // the automatic probes are paused
        assertEquals(ManualProbeResult.Sent, s.probeNow())      // the manual one is not
        assertEquals(1, sentPayloads.size)
        assertEquals(1, s.status.value.sent)
        assertTrue(s.status.value.paused)                        // and it stays paused
    }

    @Test
    fun aManualProbeWithoutAFixSaysWhy() {
        assertEquals(ManualProbeResult.Refused(SkipReason.NO_FIX), s.probeNow())
        assertTrue(sentPayloads.isEmpty())
    }

    @Test
    fun aManualProbeThatCannotBeTransmittedIsNotKept() {
        transportWorks = false
        s.onFix(fix())
        assertEquals(ManualProbeResult.SendFailed, s.probeNow())
        assertEquals(0, s.status.value.sent)
        assertEquals(0, s.status.value.inFlight)
        assertEquals(1, s.status.value.sendFailures)
    }

    @Test
    fun aManualProbeIsAnsweredLikeAnyOther() {
        s.onFix(fix(lat = 55.7500))
        s.probeNow()
        now += 700
        s.onReplyPayload(reply(seq = 0))
        assertEquals(1, samples.size)
        assertEquals(55.7500, samples[0].lat, 0.0)
    }

    @Test
    fun theReplyPacketHashTravelsWithTheSampleAndNoReplyHasNone() {
        s.onFix(fix())
        s.tick()
        val hash = byteArrayOf(1, 2, 3, 4)
        now += 600
        s.onReplyPayload(reply(seq = 0), hash)
        assertEquals(listOf(1, 2, 3, 4), hashes.last()!!.map { it.toInt() })
        // a later probe that nobody answers has no packet, so no hash
        now += 10_000
        s.onFix(fix(lat = 55.7503))
        s.tick()
        now += 4_000
        s.tick()
        assertEquals(null, hashes.last())
    }
}
