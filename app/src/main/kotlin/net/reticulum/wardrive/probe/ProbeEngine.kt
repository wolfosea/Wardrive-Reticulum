package net.reticulum.wardrive.probe

import net.reticulum.wardrive.data.model.WardriveSample
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/** A position fix, with enough metadata to judge whether it can be trusted. */
data class Fix(
    val lat: Double,
    val lon: Double,
    val accuracyM: Float?,
    val provider: String?,
    val timeMs: Long,
)

data class ProbeConfig(
    /** Probe spacing when everything is healthy. ~1 s is the fastest the radio's CSMA sustains at SF8/BW125. */
    val baseIntervalMs: Long = 1_000,
    /** Backoff ceiling. */
    val maxIntervalMs: Long = 8_000,
    /**
     * Late or lost replies in a row before the cadence slows. Losses are normal on LoRa (a weak link is
     * exactly what is being mapped), so a single miss must not change anything.
     */
    val backoffAfter: Int = 3,
    /** How long to wait for a reply before recording "no reply". Replies were measured up to ~3 s late. */
    val replyTimeoutMs: Long = 4_000,
    /** A reply slower than this counts as "late" and triggers backoff. */
    val lateReplyMs: Long = 2_500,
    /** Never have more probes outstanding than this. */
    val maxInFlight: Int = 3,
    /** Number of recent probe outcomes the cadence logic looks at. */
    val outcomeWindow: Int = 8,
    /** Reject a fix older than this. */
    val maxFixAgeMs: Long = 5_000,
    /** Reject a fix less accurate than this. */
    val maxAccuracyM: Float = 100f,
    /** Reject a position that implies moving faster than this since the last accepted fix. */
    val maxSpeedMps: Double = 70.0,
    /** After this many consecutive "jump" rejections, accept the new position as the real one. */
    val jumpReanchorAfter: Int = 5,
    /**
     * Skip probing until the phone has moved at least this far since the last probe (and further than
     * the current fix's accuracy radius). 0 disables.
     */
    val minDistanceM: Double = 0.0,
) {
    companion object {
        /** Shortest interval the app allows: below this the radio's CSMA delays or drops replies anyway. */
        const val MIN_INTERVAL_SECS = 2

        /**
         * The config for what the user chose in Settings: the probe interval, and "smart location"
         * (don't probe again until the phone has moved [minDistanceM] metres, so standing still sends
         * nothing). The backoff ceiling follows the interval (twice it, at least 8 s) so a slow cadence
         * can still back off, but never to the point of leaving long gaps in the map.
         */
        fun forUser(intervalSecs: Int, smartUpdates: Boolean, minDistanceM: Int): ProbeConfig {
            val base = intervalSecs.coerceAtLeast(MIN_INTERVAL_SECS) * 1_000L
            return ProbeConfig(
                baseIntervalMs = base,
                maxIntervalMs = maxOf(8_000L, base * 2),
                minDistanceM = if (smartUpdates) minDistanceM.coerceAtLeast(0).toDouble() else 0.0,
            )
        }
    }
}

/** How much of the channel a probe cadence uses, so Settings can show the cost of the number the user picks. */
object ProbeAirtime {
    /** A 26-byte probe plus its 34-byte reply on air at SF8 / 125 kHz / CR 4:7: 142 ms + 170 ms. */
    const val EXCHANGE_SECONDS_SF8 = 0.312

    fun channelBusyPercent(intervalSecs: Int): Double =
        100.0 * EXCHANGE_SECONDS_SF8 / intervalSecs.coerceAtLeast(1)
}

enum class SkipReason { NO_FIX, STALE_FIX, LOW_ACCURACY, IMPLAUSIBLE_JUMP, TOO_CLOSE }

sealed interface ProbeDecision {
    /** Transmit [payload] now as a PLAIN `wardrive.probe` packet. */
    class Send(val seq: Int, val payload: ByteArray) : ProbeDecision

    /** Not time yet (pacing) or too many probes outstanding. */
    data object Wait : ProbeDecision

    /** It is time, but the position is not usable. */
    data class Skip(val reason: SkipReason) : ProbeDecision
}

/**
 * Drives the wardrive probe/reply exchange: decides when to send, pairs replies with the probe that
 * caused them, and times out probes nobody answered. It knows nothing about Android or Reticulum;
 * callers feed it a clock, fixes and received reply payloads, and send what it returns.
 *
 * Pairing keys on (session, seq) and uses the position stamped when the probe was SENT, never the
 * position at reply time: replies can arrive seconds late (CSMA backoff), and the phone moves.
 *
 * Not thread-safe; serialize calls from one coroutine or lock around them.
 */
class ProbeEngine(
    val session: Int,
    private val config: ProbeConfig = ProbeConfig(),
) {
    private class Pending(val sentAtMs: Long, val fix: Fix) {
        val repliedBy = HashSet<Int>()
    }

    private sealed interface Outcome {
        data class Replied(val rttMs: Long) : Outcome
        data object Lost : Outcome
    }

    private var nextSeq = 0
    private val pending = LinkedHashMap<Int, Pending>()
    private val outcomes = ArrayDeque<Outcome>()
    private var lastSendMs: Long? = null
    private var lastSentFix: Fix? = null
    private var lastAcceptedFix: Fix? = null
    private var consecutiveJumps = 0

    /** Current spacing between probes. Rises on late/lost replies and falls back when clean. */
    var intervalMs: Long = config.baseIntervalMs
    private var badStreak = 0
        private set

    /** The configured interval, i.e. what [intervalMs] returns to when everything is healthy. */
    val baseIntervalMs: Long get() = config.baseIntervalMs

    var sentCount = 0
        private set
    var repliedCount = 0
        private set
    var lostCount = 0
        private set
    var skippedCount = 0
        private set

    /** Probes still waiting for their first reply. Answered ones linger until the timeout (for other responders' replies) but do not count. */
    val inFlight: Int get() = pending.values.count { it.repliedBy.isEmpty() }

    /**
     * Call whenever a probe could be sent. Returns what to do; only [ProbeDecision.Send] must be acted on.
     *
     * [manual] is for a probe the user asked for ("Send now"): it skips the pacing interval, the
     * in-flight cap and the smart-location distance gate, because the user has decided to probe here
     * and now. It still rejects a missing, stale, inaccurate or jumping position, since a probe from a
     * bad position would be a bad sample.
     */
    fun poll(nowMs: Long, fix: Fix?, manual: Boolean = false): ProbeDecision {
        if (!manual) {
            if (inFlight >= config.maxInFlight) return ProbeDecision.Wait
            val last = lastSendMs
            if (last != null && nowMs - last < intervalMs) return ProbeDecision.Wait
        }

        if (fix == null) return skip(SkipReason.NO_FIX)
        if (nowMs - fix.timeMs > config.maxFixAgeMs) return skip(SkipReason.STALE_FIX)
        if (fix.accuracyM != null && fix.accuracyM > config.maxAccuracyM) return skip(SkipReason.LOW_ACCURACY)

        val anchor = lastAcceptedFix
        if (anchor != null) {
            val dtS = (fix.timeMs - anchor.timeMs) / 1000.0
            val distM = distanceM(anchor, fix)
            val speed = if (dtS > 0) distM / dtS else if (distM > 1.0) Double.MAX_VALUE else 0.0
            if (speed > config.maxSpeedMps) {
                // Possibly spoofed or glitching GNSS. Reject, but if the "new" position keeps
                // showing up it is probably the real one (e.g. after a long tunnel), so re-anchor.
                consecutiveJumps++
                if (consecutiveJumps < config.jumpReanchorAfter) return skip(SkipReason.IMPLAUSIBLE_JUMP)
            }
        }
        consecutiveJumps = 0
        lastAcceptedFix = fix

        val sent = lastSentFix
        if (!manual && config.minDistanceM > 0 && sent != null) {
            // A move smaller than the fix's own error radius cannot be told from positioning jitter
            // (indoors, fused fixes were 6-29 m off), so a stationary phone must not count as moving.
            val needed = maxOf(config.minDistanceM, (fix.accuracyM ?: 0f).toDouble())
            if (distanceM(sent, fix) < needed) return skip(SkipReason.TOO_CLOSE)
        }

        val seq = allocateSeq()
        pending[seq] = Pending(nowMs, fix)
        lastSendMs = nowMs
        lastSentFix = fix
        sentCount++
        return ProbeDecision.Send(seq, ProbeProtocol.encodeProbe(seq, session))
    }

    /**
     * Feed the payload of a received `wardrive.reply` packet. Returns a sample when it answers one
     * of our outstanding probes; null for garbage, another prober's reply, an expired probe, or a
     * duplicate from the same responder.
     */
    fun onReply(nowMs: Long, payload: ByteArray): WardriveSample? {
        val reply = ProbeProtocol.decodeReply(payload) ?: return null
        if (reply.session != session) return null
        val p = pending[reply.seq] ?: return null
        if (!p.repliedBy.add(reply.responderId)) return null

        val rtt = nowMs - p.sentAtMs
        if (p.repliedBy.size == 1) {
            repliedCount++
            record(Outcome.Replied(rtt))
        }
        return WardriveSample(
            timestampMs = p.sentAtMs,
            lat = p.fix.lat,
            lon = p.fix.lon,
            accuracyM = p.fix.accuracyM,
            provider = p.fix.provider,
            session = session,
            seq = reply.seq,
            responderId = reply.responderId,
            ulRssiDbm = reply.ulRssiDbm,
            ulSnrDb = reply.ulSnrDb,
            txPowerDbm = reply.txPowerDbm,
            rttMs = rtt,
        )
    }

    /** Call regularly. Retires probes older than the timeout; unanswered ones yield a "no reply" sample. */
    fun expire(nowMs: Long): List<WardriveSample> {
        val out = ArrayList<WardriveSample>()
        val it = pending.entries.iterator()
        while (it.hasNext()) {
            val (seq, p) = it.next()
            if (nowMs - p.sentAtMs < config.replyTimeoutMs) continue
            it.remove()
            if (p.repliedBy.isEmpty()) {
                lostCount++
                record(Outcome.Lost)
                out += WardriveSample(
                    timestampMs = p.sentAtMs,
                    lat = p.fix.lat,
                    lon = p.fix.lon,
                    accuracyM = p.fix.accuracyM,
                    provider = p.fix.provider,
                    session = session,
                    seq = seq,
                    responderId = null,
                    ulRssiDbm = null,
                    ulSnrDb = null,
                    txPowerDbm = null,
                    rttMs = null,
                )
            }
        }
        return out
    }

    /**
     * Forgets a probe that [poll] returned but that could not actually be transmitted (no interface,
     * socket error). Without this it would later time out as a "no reply" sample, wrongly marking a
     * coverage hole at a place where nothing was ever sent.
     */
    fun cancel(seq: Int) {
        val p = pending[seq] ?: return
        if (p.repliedBy.isNotEmpty()) return
        pending.remove(seq)
        sentCount--
    }

    private fun skip(reason: SkipReason): ProbeDecision {
        skippedCount++
        return ProbeDecision.Skip(reason)
    }

    /** Next 16-bit sequence number not currently outstanding (the counter wraps). */
    private fun allocateSeq(): Int {
        repeat(0x10000) {
            val s = nextSeq
            nextSeq = (nextSeq + 1) and 0xFFFF
            if (s !in pending) return s
        }
        error("no free sequence number")
    }

    private fun record(o: Outcome) {
        outcomes.addLast(o)
        while (outcomes.size > config.outcomeWindow) outcomes.removeFirst()
        adapt(o)
    }

    /**
     * Ease off gently when several late or lost replies come in a row (a busy channel), and recover
     * after a run of clean, quick ones. An isolated miss changes nothing: it is just a data point.
     */
    private fun adapt(newest: Outcome) {
        val bad = newest is Outcome.Lost || (newest is Outcome.Replied && newest.rttMs > config.lateReplyMs)
        if (bad) {
            badStreak++
            if (badStreak >= config.backoffAfter) intervalMs = (intervalMs * 3 / 2).coerceAtMost(config.maxIntervalMs)
            return
        }
        badStreak = 0
        val recent = outcomes.takeLast(RECOVERY_RUN)
        val clean = recent.size == RECOVERY_RUN &&
            recent.all { it is Outcome.Replied && it.rttMs <= config.lateReplyMs / 2 }
        if (clean) intervalMs = (intervalMs * 3 / 4).coerceAtLeast(config.baseIntervalMs)
    }

    private fun distanceM(a: Fix, b: Fix): Double {
        val r = 6_371_000.0
        val p1 = Math.toRadians(a.lat)
        val p2 = Math.toRadians(b.lat)
        val dp = p2 - p1
        val dl = Math.toRadians(b.lon - a.lon)
        val h = sin(dp / 2) * sin(dp / 2) + cos(p1) * cos(p2) * sin(dl / 2) * sin(dl / 2)
        return 2 * r * atan2(sqrt(h), sqrt(1 - h))
    }

    private companion object {
        const val RECOVERY_RUN = 4
    }
}
