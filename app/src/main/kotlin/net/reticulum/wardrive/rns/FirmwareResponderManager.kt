package net.reticulum.wardrive.rns

import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import net.reticulum.wardrive.data.local.WardriveSampleDao
import net.reticulum.wardrive.data.local.toEntity
import net.reticulum.wardrive.data.model.WardriveSettings
import net.reticulum.wardrive.probe.DownlinkLookup
import net.reticulum.wardrive.probe.StoredDownlink
import net.reticulum.wardrive.probe.Fix
import net.reticulum.wardrive.probe.ManualProbeResult
import net.reticulum.wardrive.probe.ProbeConfig
import net.reticulum.wardrive.probe.ProbeEngine
import net.reticulum.wardrive.probe.ProbeProtocol
import net.reticulum.wardrive.probe.ProbeTransport
import net.reticulum.wardrive.probe.ResponderSession
import net.reticulum.wardrive.probe.ResponderStatus
import network.reticulum.common.DestinationDirection
import network.reticulum.common.DestinationType
import network.reticulum.destination.Destination
import network.reticulum.packet.Packet
import network.reticulum.transport.Transport
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.random.Random

/**
 * Talks to RNodes running the firmware wardrive responder (see RNode_Firmware/Documentation/
 * WARDRIVE_PROTOCOL.md): sends `wardrive.probe` PLAIN packets, receives `wardrive.reply`, and stores
 * each measurement in the local database.
 *
 * Needs Reticulum already running and connected to the shared instance, which
 * [WardriveRnsManager.start] takes care of; this class only registers its own destinations on top
 * of that connection and leaves the legacy bot modes alone. The probe/pairing logic lives in
 * [ResponderSession]/[ProbeEngine] so it can be unit-tested without Android or Reticulum.
 */
@Singleton
class FirmwareResponderManager @Inject constructor(
    private val sampleDao: WardriveSampleDao,
) {
    private var scope: CoroutineScope? = null
    private var session: ResponderSession? = null
    private var replyDest: Destination? = null

    private val _running = MutableStateFlow(false)
    val running: StateFlow<Boolean> = _running.asStateFlow()

    private val _status = MutableStateFlow(ResponderStatus())
    val status: StateFlow<ResponderStatus> = _status.asStateFlow()

    /** The most recent downlink stored for a reply, so the status can show it once it arrives. */
    private val _lastDownlink = MutableStateFlow<StoredDownlink?>(null)
    val lastDownlink: StateFlow<StoredDownlink?> = _lastDownlink.asStateFlow()

    /** [settings] supply the probe interval and the smart-location distance. */
    @Synchronized
    fun start(settings: WardriveSettings) {
        if (session != null) return

        val probeOut = Destination.create(
            identity = null,
            direction = DestinationDirection.OUT,
            type = DestinationType.PLAIN,
            appName = ProbeProtocol.APP_NAME,
            ProbeProtocol.PROBE_ASPECT,
        )
        val replyIn = Destination.create(
            identity = null,
            direction = DestinationDirection.IN,
            type = DestinationType.PLAIN,
            appName = ProbeProtocol.APP_NAME,
            ProbeProtocol.REPLY_ASPECT,
        )

        // Downlink needs the shared instance's RPC key; without one, samples simply have no downlink.
        val rpcKey = settings.sharedInstanceRpcKey.trim().takeIf { it.isNotEmpty() }
            ?.let { runCatching { it.hexToByteArray() }.getOrNull() }
        val downlink: DownlinkLookup? = rpcKey?.let { RpcDownlinkLookup(settings.sharedInstanceRpcPort, it) }

        val newScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val newSession = ResponderSession(
            // A fresh random session id per run: the firmware only echoes it, and a reply for another
            // prober's session is ignored here.
            engine = ProbeEngine(
                session = Random.nextInt(),
                config = ProbeConfig.forUser(
                    intervalSecs = settings.responderIntervalSecs,
                    smartUpdates = settings.smartUpdates,
                    minDistanceM = settings.smartUpdatesMinDistanceMeters,
                ),
            ),
            transport = ProbeTransport { payload ->
                runCatching {
                    val packet = Packet.create(probeOut, payload)
                    packet.send()
                    // send() returns null both on failure and for a PLAIN packet without a receipt,
                    // so the packet's own "sent" flag is the only reliable success signal.
                    packet.sent
                }.getOrElse { e ->
                    Log.w(TAG, "probe send failed", e)
                    false
                }
            },
            clock = System::currentTimeMillis,
            onSample = { sample, packetHash ->
                newScope.launch {
                    // Store the reply at once, then attach the downlink when the lookup returns: a slow
                    // or failed lookup then costs only the downlink, never the sample or its log row.
                    runCatching { sampleDao.insert(sample.toEntity()) }
                        .onFailure { Log.e(TAG, "storing sample failed", it) }
                    val responder = sample.responderId
                    if (downlink != null && packetHash != null && responder != null) {
                        val dl = runCatching { downlink.lookup(packetHash) }
                            .onFailure { Log.w(TAG, "downlink lookup failed: ${it.message}") }
                            .getOrNull()
                        if (dl != null) {
                            runCatching { sampleDao.setDownlink(sample.session, sample.seq, responder, dl.rssiDbm, dl.snrDb) }
                                .onSuccess { _lastDownlink.value = StoredDownlink(sample.session, sample.seq, responder, dl) }
                                .onFailure { Log.e(TAG, "storing downlink failed", it) }
                        }
                    }
                }
            },
        )

        replyIn.packetCallback = { data: ByteArray, raw: Any ->
            newSession.onReplyPayload(data, (raw as? Packet)?.packetHash)
        }
        Transport.registerDestination(replyIn)

        scope = newScope
        session = newSession
        replyDest = replyIn

        newScope.launch {
            while (isActive) {
                newSession.tick()
                delay(TICK_MS)
            }
        }
        newScope.launch { newSession.status.collect { _status.value = it } }
        _running.value = true
    }

    /** Sends one probe right now (the "Send now" button), even while paused. */
    fun sendNow(): ManualProbeResult = session?.probeNow() ?: ManualProbeResult.SendFailed

    /** Pause or resume probing without tearing anything down. */
    fun setPaused(paused: Boolean) {
        session?.setPaused(paused)
    }

    /** Feed every position update here; probes only go out while a usable fix is available. */
    fun onFix(fix: Fix) {
        session?.onFix(fix)
    }

    @Synchronized
    fun stop() {
        replyDest?.let { runCatching { Transport.deregisterDestination(it) } }
        replyDest = null
        scope?.cancel()
        scope = null
        session = null
        _running.value = false
    }

    private companion object {
        const val TAG = "FirmwareResponder"
        const val TICK_MS = 250L
    }
}
