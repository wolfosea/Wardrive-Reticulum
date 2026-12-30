package net.reticulum.wardrive.probe

import net.reticulum.wardrive.data.model.WardriveSample
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer

class ProbeEngineTest {
    private val session = 0x0BADF00D
    private val t0 = 1_000_000L

    private fun fix(t: Long, lat: Double = 55.75, lon: Double = 37.62, acc: Float? = 8f) =
        Fix(lat, lon, acc, "gps", t)

    /** A reply payload as the firmware would send it. */
    private fun reply(seq: Int, responder: Int = 0x2d9fc114, sess: Int = session, rssi: Int = -80, snr: Double = 9.5, txp: Int = 17): ByteArray =
        ByteBuffer.allocate(15)
            .put(1).putShort(seq.toShort()).putInt(sess).putInt(responder)
            .putShort(rssi.toShort()).put((snr * 4).toInt().toByte()).put(txp.toByte())
            .array()

    private fun ProbeDecision.asSend(): ProbeDecision.Send {
        assertTrue("expected Send but was $this", this is ProbeDecision.Send)
        return this as ProbeDecision.Send
    }

    @Test
    fun firstPollSendsSequenceZero() {
        val e = ProbeEngine(session)
        val d = e.poll(t0, fix(t0)).asSend()
        assertEquals(0, d.seq)
        assertArrayEquals(ProbeProtocol.encodeProbe(0, session), d.payload)
        assertEquals(1, e.inFlight)
    }

    @Test
    fun probesArePacedByTheInterval() {
        val e = ProbeEngine(session)
        e.poll(t0, fix(t0)).asSend()
        assertEquals(ProbeDecision.Wait, e.poll(t0 + 500, fix(t0 + 500)))
        assertEquals(1, e.poll(t0 + 1_000, fix(t0 + 1_000)).asSend().seq)
    }

    @Test
    fun anUnusableFixIsSkippedWithAReason() {
        val e = ProbeEngine(session)
        assertEquals(ProbeDecision.Skip(SkipReason.NO_FIX), e.poll(t0, null))
        assertEquals(ProbeDecision.Skip(SkipReason.STALE_FIX), e.poll(t0, fix(t0 - 6_000)))
        assertEquals(ProbeDecision.Skip(SkipReason.LOW_ACCURACY), e.poll(t0, fix(t0, acc = 250f)))
        assertEquals(3, e.skippedCount)
        assertEquals(0, e.sentCount)
        // a fix with unknown accuracy is allowed
        e.poll(t0, fix(t0, acc = null)).asSend()
    }

    @Test
    fun replyIsPairedWithThePositionAtSendTimeNotAtReplyTime() {
        val e = ProbeEngine(session)
        e.poll(t0, fix(t0, lat = 55.0, lon = 37.0)).asSend()
        // the phone has moved on, and the reply is 2.8 s late (measured CSMA worst case)
        val s = e.onReply(t0 + 2_800, reply(seq = 0, rssi = -91, snr = -3.5))
        assertNotNull(s)
        s!!
        assertEquals(55.0, s.lat, 0.0)
        assertEquals(37.0, s.lon, 0.0)
        assertEquals(t0, s.timestampMs)
        assertEquals(2_800L, s.rttMs)
        assertEquals(-91, s.ulRssiDbm)
        assertEquals(-3.5, s.ulSnrDb!!, 0.0)
        assertEquals(0x2d9fc114, s.responderId)
        assertTrue(s.replied)
    }

    @Test
    fun outOfOrderRepliesPairByMatchingSequence() {
        val e = ProbeEngine(session)
        // two positions ~11 m apart (a car at ~40 km/h), so the engine does not call it a jump
        e.poll(t0, fix(t0, lat = 55.7500)).asSend()
        e.poll(t0 + 1_000, fix(t0 + 1_000, lat = 55.7501)).asSend()
        val second = e.onReply(t0 + 1_600, reply(seq = 1))!!
        val first = e.onReply(t0 + 1_700, reply(seq = 0))!!
        assertEquals(55.7501, second.lat, 0.0)
        assertEquals(55.7500, first.lat, 0.0)
    }

    @Test
    fun foreignAndMalformedRepliesAreIgnored() {
        val e = ProbeEngine(session)
        e.poll(t0, fix(t0)).asSend()
        assertNull(e.onReply(t0 + 500, reply(seq = 0, sess = session + 1)))   // another prober's session
        assertNull(e.onReply(t0 + 500, reply(seq = 9)))                       // a probe we never sent
        assertNull(e.onReply(t0 + 500, ByteArray(3)))                         // garbage
        assertEquals(0, e.repliedCount)
        assertNotNull(e.onReply(t0 + 500, reply(seq = 0)))                    // the real one still works
    }

    @Test
    fun aDuplicateFromTheSameResponderIsIgnoredButAnotherResponderCounts() {
        val e = ProbeEngine(session)
        e.poll(t0, fix(t0)).asSend()
        assertNotNull(e.onReply(t0 + 600, reply(0, responder = 1)))
        assertNull(e.onReply(t0 + 650, reply(0, responder = 1)))
        val other = e.onReply(t0 + 700, reply(0, responder = 2, rssi = -100))
        assertNotNull(other)
        assertEquals(2, other!!.responderId)
        assertEquals(1, e.repliedCount) // one probe answered, however many responders replied
    }

    @Test
    fun anUnansweredProbeBecomesANoReplySampleAtTheTimeout() {
        val e = ProbeEngine(session)
        e.poll(t0, fix(t0, lat = 7.0)).asSend()
        assertTrue(e.expire(t0 + 3_999).isEmpty())
        val out = e.expire(t0 + 4_000)
        assertEquals(1, out.size)
        val s: WardriveSample = out[0]
        assertFalse(s.replied)
        assertNull(s.ulRssiDbm)
        assertNull(s.rttMs)
        assertEquals(7.0, s.lat, 0.0)
        assertEquals(1, e.lostCount)
        assertEquals(0, e.inFlight)
        // a reply that finally shows up after the timeout has nothing to pair with
        assertNull(e.onReply(t0 + 5_000, reply(0)))
    }

    @Test
    fun anAnsweredProbeDoesNotProduceANoReplySample() {
        val e = ProbeEngine(session)
        e.poll(t0, fix(t0)).asSend()
        e.onReply(t0 + 600, reply(0))
        assertTrue(e.expire(t0 + 10_000).isEmpty())
        assertEquals(0, e.lostCount)
    }

    @Test
    fun aRunOfLostProbesBacksOffGentlyUpToTheCap() {
        val e = ProbeEngine(session)
        var now = t0
        val seen = ArrayList<Long>()
        repeat(8) {
            e.poll(now, fix(now)).asSend()
            now += 4_000
            e.expire(now)
            seen += e.intervalMs
            now += e.intervalMs
        }
        // nothing changes for the first two misses; then x1.5 per miss, never past the ceiling
        assertEquals(listOf(1_000L, 1_000L, 1_500L, 2_250L, 3_375L, 5_062L, 7_593L, 8_000L), seen)
    }

    @Test
    fun oneOrTwoLostProbesDoNotSlowTheCadence() {
        val e = ProbeEngine(session)
        var now = t0
        repeat(2) {
            e.poll(now, fix(now)).asSend()
            now += 4_000
            e.expire(now)
            now += e.intervalMs
        }
        assertEquals(1_000L, e.intervalMs)
        // and a good reply in between starts the count again
        val send = e.poll(now, fix(now)).asSend()
        e.onReply(now + 600, reply(send.seq))
        repeat(2) {
            now += 1_000
            e.poll(now, fix(now)).asSend()
            now += 4_000
            e.expire(now)
        }
        assertEquals(1_000L, e.intervalMs)
    }

    @Test
    fun aSingleLateReplyDoesNotBackOffButARunOfThemDoes() {
        val e = ProbeEngine(session)
        var now = t0
        repeat(3) { i ->
            val send = e.poll(now, fix(now)).asSend()
            e.onReply(now + 3_000, reply(send.seq))   // later than lateReplyMs (2.5 s)
            if (i < 2) assertEquals(1_000L, e.intervalMs)
            now += 3_000 + e.intervalMs
        }
        assertEquals(1_500L, e.intervalMs)
    }

    @Test
    fun theCadenceRecoversAfterARunOfQuickReplies() {
        val e = ProbeEngine(session)
        var now = t0
        e.poll(now, fix(now)).asSend()
        now += 4_000
        e.expire(now)
        now += e.intervalMs
        e.poll(now, fix(now)).asSend()
        now += 4_000
        e.expire(now)
        now += e.intervalMs
        e.poll(now, fix(now)).asSend()
        now += 4_000
        e.expire(now)                         // three losses in a row -> 1.5 s
        assertEquals(1_500L, e.intervalMs)
        var seq = 3
        repeat(8) {
            now += e.intervalMs
            val send = e.poll(now, fix(now)).asSend()
            assertEquals(seq++, send.seq)
            e.onReply(now + 600, reply(send.seq))
        }
        assertEquals(1_000L, e.intervalMs)    // back at the base rate, never below it
    }

    @Test
    fun noMoreThanMaxInFlightProbesAreOutstanding() {
        val e = ProbeEngine(session, ProbeConfig(maxInFlight = 2, baseIntervalMs = 100))
        e.poll(t0, fix(t0)).asSend()
        e.poll(t0 + 100, fix(t0 + 100)).asSend()
        assertEquals(ProbeDecision.Wait, e.poll(t0 + 200, fix(t0 + 200)))
        e.onReply(t0 + 250, reply(0))
        // still outstanding probe 1, so one slot is free again
        e.poll(t0 + 300, fix(t0 + 300)).asSend()
    }

    @Test
    fun answeredProbesDoNotCountAsInFlightSoCadenceNeverStalls() {
        val e = ProbeEngine(session)   // default: 1 s spacing, 4 s timeout, max 3 outstanding
        var now = t0
        repeat(20) {
            val d = e.poll(now, fix(now)).asSend()
            e.onReply(now + 500, reply(d.seq))
            now += 1_000
            e.expire(now)
        }
        assertEquals(20, e.sentCount)
        assertEquals(20, e.repliedCount)
    }

    @Test
    fun sequenceNumbersWrapAtSixteenBits() {
        val e = ProbeEngine(session, ProbeConfig(baseIntervalMs = 1, replyTimeoutMs = 10, maxInFlight = 100))
        var now = t0
        var wrapped = false
        var last = -1
        repeat(0x10000 + 3) {
            val d = e.poll(now, fix(now)).asSend()
            if (last == 0xFFFF && d.seq == 0) wrapped = true
            last = d.seq
            e.onReply(now, reply(d.seq))
            now += 1
            e.expire(now)
        }
        assertTrue(wrapped)
    }

    @Test
    fun aTeleportingFixIsRejectedUntilItProvesStable() {
        val cfg = ProbeConfig(baseIntervalMs = 1_000, jumpReanchorAfter = 3, maxInFlight = 100)
        val e = ProbeEngine(session, cfg)
        e.poll(t0, fix(t0, lat = 55.75, lon = 37.62)).asSend()   // Moscow
        var now = t0 + 1_000
        // 600+ km away one second later: not a plausible position
        assertEquals(ProbeDecision.Skip(SkipReason.IMPLAUSIBLE_JUMP), e.poll(now, fix(now, lat = 60.0, lon = 30.3)))
        now += 1_000
        assertEquals(ProbeDecision.Skip(SkipReason.IMPLAUSIBLE_JUMP), e.poll(now, fix(now, lat = 60.0, lon = 30.3)))
        now += 1_000
        // third consecutive sighting: treated as the real position and re-anchored
        e.poll(now, fix(now, lat = 60.0, lon = 30.3)).asSend()
    }

    @Test
    fun ordinaryMovementIsNotAJump() {
        val e = ProbeEngine(session)
        e.poll(t0, fix(t0, lat = 55.7500)).asSend()
        // ~11 m north in 1 s = 11 m/s (a car)
        e.poll(t0 + 1_000, fix(t0 + 1_000, lat = 55.7501)).asSend()
    }

    @Test
    fun minimumDistanceGatingSkipsWhenStationary() {
        val e = ProbeEngine(session, ProbeConfig(minDistanceM = 20.0))
        e.poll(t0, fix(t0)).asSend()
        assertEquals(ProbeDecision.Skip(SkipReason.TOO_CLOSE), e.poll(t0 + 1_000, fix(t0 + 1_000)))
        // ~44 m north
        e.poll(t0 + 2_000, fix(t0 + 2_000, lat = 55.7504)).asSend()
    }

    @Test
    fun aCancelledProbeLeavesNoTrace() {
        val e = ProbeEngine(session)
        val d = e.poll(t0, fix(t0)).asSend()
        e.cancel(d.seq)
        assertEquals(0, e.sentCount)
        assertEquals(0, e.inFlight)
        assertTrue(e.expire(t0 + 10_000).isEmpty())   // no "no reply" sample for a probe that was never sent
        assertEquals(0, e.lostCount)
    }

    @Test
    fun anAnsweredProbeCannotBeCancelled() {
        val e = ProbeEngine(session)
        val d = e.poll(t0, fix(t0)).asSend()
        e.onReply(t0 + 500, reply(d.seq))
        e.cancel(d.seq)
        assertEquals(1, e.sentCount)
    }

    @Test
    fun movementInsideTheFixAccuracyRadiusIsJitterNotMovement() {
        val e = ProbeEngine(session, ProbeConfig(minDistanceM = 20.0))
        e.poll(t0, fix(t0, lat = 55.7500, acc = 8f)).asSend()
        // ~44 m north, but the fix is only good to 60 m: that could be noise, so keep waiting
        assertEquals(ProbeDecision.Skip(SkipReason.TOO_CLOSE), e.poll(t0 + 1_000, fix(t0 + 1_000, lat = 55.7504, acc = 60f)))
        // the same 44 m with a tight 8 m fix is a real move
        e.poll(t0 + 2_000, fix(t0 + 2_000, lat = 55.7504, acc = 8f)).asSend()
    }

    @Test
    fun aStationaryPhoneWithWanderingFixesNeverProbesAgain() {
        val e = ProbeEngine(session, ProbeConfig(baseIntervalMs = 1_000, minDistanceM = 20.0))
        e.poll(t0, fix(t0, lat = 55.7500, acc = 25f)).asSend()
        var sent = 0
        for (i in 1..120) {      // two minutes of jitter up to ~20 m around the same spot, inside the 25 m accuracy radius
            val wander = ((i * 37) % 21 - 10) * 0.00001 * 1.6
            if (e.poll(t0 + i * 1_000L, fix(t0 + i * 1_000L, lat = 55.7500 + wander, lon = 37.62 + wander, acc = 25f)) is ProbeDecision.Send) sent++
        }
        assertEquals("a stationary phone kept probing", 0, sent)
    }

    @Test
    fun aManualProbeSkipsPacingTheInFlightCapAndTheDistanceGate() {
        val e = ProbeEngine(session, ProbeConfig(maxInFlight = 1, minDistanceM = 20.0, baseIntervalMs = 10_000))
        e.poll(t0, fix(t0)).asSend()
        // automatic polling would wait (pacing, and the one allowed probe is still in flight, and nobody moved)
        assertEquals(ProbeDecision.Wait, e.poll(t0 + 500, fix(t0 + 500)))
        // a manual one goes out at once
        assertEquals(1, e.poll(t0 + 500, fix(t0 + 500), manual = true).asSend().seq)
    }

    @Test
    fun aManualProbeStillRefusesAnUnusablePosition() {
        val e = ProbeEngine(session)
        assertEquals(ProbeDecision.Skip(SkipReason.NO_FIX), e.poll(t0, null, manual = true))
        assertEquals(ProbeDecision.Skip(SkipReason.STALE_FIX), e.poll(t0, fix(t0 - 6_000), manual = true))
        assertEquals(ProbeDecision.Skip(SkipReason.LOW_ACCURACY), e.poll(t0, fix(t0, acc = 250f), manual = true))
    }

    @Test
    fun anAutomaticProbeWaitsAFullIntervalAfterAManualOne() {
        val e = ProbeEngine(session)
        e.poll(t0, fix(t0), manual = true).asSend()
        assertEquals(ProbeDecision.Wait, e.poll(t0 + 500, fix(t0 + 500)))
    }
}
