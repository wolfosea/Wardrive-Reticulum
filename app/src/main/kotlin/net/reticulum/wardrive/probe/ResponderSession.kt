package net.reticulum.wardrive.probe

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import net.reticulum.wardrive.data.model.WardriveSample

/** Sends one probe payload as a PLAIN `wardrive.probe` packet. Returns false if it could not be sent. */
fun interface ProbeTransport {
    fun sendProbe(payload: ByteArray): Boolean
}

/** Outcome of a manual "Send now" probe. */
sealed interface ManualProbeResult {
    data object Sent : ManualProbeResult
    /** The probe was not sent because the position is unusable. */
    data class Refused(val reason: SkipReason) : ManualProbeResult
    /** The probe could not be transmitted (no shared instance, socket error). */
    data object SendFailed : ManualProbeResult
}

/** What the UI shows about a running responder session. */
data class ResponderStatus(
    val sent: Int = 0,
    val replied: Int = 0,
    val lost: Int = 0,
    val skipped: Int = 0,
    val sendFailures: Int = 0,
    val inFlight: Int = 0,
    val intervalMs: Long = 0,
    /** The interval the user configured; [intervalMs] above this means the cadence backed off. */
    val baseIntervalMs: Long = 0,
    /** Why the last due probe was not sent, or null if it was sent / nothing was due. */
    val lastSkip: SkipReason? = null,
    val lastSample: WardriveSample? = null,
    /** Distinct responders heard so far this session. */
    val responders: Set<Int> = emptySet(),
    /** Paused by the user: no new probes are sent, but replies to probes already in flight are still handled. */
    val paused: Boolean = false,
)

/**
 * Runs a [ProbeEngine] against a transport: call [tick] a few times a second, feed it fixes with
 * [onFix] and received reply payloads with [onReplyPayload]. Every finished measurement (a reply, or
 * a probe that timed out unanswered) goes to [onSample].
 *
 * Thread-safe: [onFix] and [onReplyPayload] arrive on other threads than [tick]. Nothing slow runs
 * under the lock (the transport send and the sample callback are both outside it).
 */
class ResponderSession(
    private val engine: ProbeEngine,
    private val transport: ProbeTransport,
    private val clock: () -> Long,
    /**
     * Receives every finished measurement. The second argument is the hash of the reply packet, for
     * looking up its downlink signal; it is null for a probe nobody answered.
     */
    private val onSample: (WardriveSample, ByteArray?) -> Unit,
) {
    private val lock = Any()
    private var fix: Fix? = null
    private var lastSkip: SkipReason? = null
    private var lastSample: WardriveSample? = null
    private var sendFailures = 0
    private var paused = false
    private val responders = LinkedHashSet<Int>()

    private val _status = MutableStateFlow(ResponderStatus())
    val status: StateFlow<ResponderStatus> = _status.asStateFlow()

    /**
     * Pausing stops new probes. Probes already on the air still get their replies handled and their
     * timeouts, so nothing is left half-finished; resuming sends the next probe at the next tick.
     */
    fun setPaused(value: Boolean) {
        synchronized(lock) {
            paused = value
            publish()
        }
    }

    /**
     * Sends one probe now, as asked by the user. Works while paused and ignores pacing and the
     * smart-location gate (see [ProbeEngine.poll]); the position is still checked.
     */
    fun probeNow(): ManualProbeResult {
        val probe: ProbeDecision.Send
        synchronized(lock) {
            when (val d = engine.poll(clock(), fix, manual = true)) {
                is ProbeDecision.Send -> probe = d
                is ProbeDecision.Skip -> return ManualProbeResult.Refused(d.reason)
                ProbeDecision.Wait -> return ManualProbeResult.Refused(SkipReason.NO_FIX)   // cannot happen when manual
            }
            publish()
        }
        if (!transport.sendProbe(probe.payload)) {
            synchronized(lock) {
                engine.cancel(probe.seq)
                sendFailures++
                publish()
            }
            return ManualProbeResult.SendFailed
        }
        return ManualProbeResult.Sent
    }

    fun onFix(newFix: Fix) {
        synchronized(lock) { fix = newFix }
    }

    fun onReplyPayload(payload: ByteArray, packetHash: ByteArray? = null) {
        val sample = synchronized(lock) {
            engine.onReply(clock(), payload)?.also {
                lastSample = it
                it.responderId?.let(responders::add)
                publish()
            }
        } ?: return
        onSample(sample, packetHash)
    }

    fun tick() {
        var toSend: ProbeDecision.Send? = null
        val finished: List<WardriveSample>
        synchronized(lock) {
            val now = clock()
            finished = engine.expire(now)
            if (!paused) {
                when (val d = engine.poll(now, fix)) {
                    is ProbeDecision.Send -> { toSend = d; lastSkip = null }
                    is ProbeDecision.Skip -> lastSkip = d.reason
                    ProbeDecision.Wait -> Unit
                }
            }
            publish()
        }

        toSend?.let { probe ->
            if (!transport.sendProbe(probe.payload)) {
                synchronized(lock) {
                    engine.cancel(probe.seq)
                    sendFailures++
                    publish()
                }
            }
        }
        finished.forEach { onSample(it, null) }
    }

    private fun publish() {
        _status.value = ResponderStatus(
            sent = engine.sentCount,
            replied = engine.repliedCount,
            lost = engine.lostCount,
            skipped = engine.skippedCount,
            sendFailures = sendFailures,
            inFlight = engine.inFlight,
            intervalMs = engine.intervalMs,
            baseIntervalMs = engine.baseIntervalMs,
            lastSkip = lastSkip,
            lastSample = lastSample,
            responders = responders.toSet(),
            paused = paused,
        )
    }
}
