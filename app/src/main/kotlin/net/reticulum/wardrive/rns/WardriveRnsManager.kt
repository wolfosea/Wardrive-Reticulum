package net.reticulum.wardrive.rns

import android.content.Context
import android.location.Location
import android.util.Log
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import net.reticulum.wardrive.data.local.BotNodeDao
import net.reticulum.wardrive.data.local.BotNodeEntity
import net.reticulum.wardrive.data.local.toModel
import net.reticulum.wardrive.data.model.BotAddressMode
import net.reticulum.wardrive.data.model.BotNode
import net.reticulum.wardrive.data.model.LogEntry
import net.reticulum.wardrive.data.model.SendMode
import net.reticulum.wardrive.data.model.WardriveSettings
import network.reticulum.Reticulum
import network.reticulum.common.DestinationDirection
import network.reticulum.common.DestinationType
import network.reticulum.destination.Destination
import network.reticulum.identity.Identity
import network.reticulum.interfaces.Interface as RnsInterface
import network.reticulum.interfaces.toRef
import network.reticulum.interfaces.local.LocalClientInterface
import network.reticulum.packet.Packet
import network.reticulum.transport.RichAnnounceHandler
import network.reticulum.transport.Transport

import java.io.File
import java.io.FileWriter
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

private const val TAG = "WardriveRns"
private const val INT_NULL = Int.MAX_VALUE  // matches Python _INT_NULL = 2147483647

private const val KEEPALIVE_INTERVAL_MS = 8_000L
// Generous margin over KEEPALIVE_INTERVAL_MS: enough to not false-positive on a single
// slow/failed cycle, short enough that a real hang self-heals in well under a minute
// instead of requiring the user to notice and force-restart the app.
private const val KEEPALIVE_DEAD_AFTER_MS = 45_000L
private const val PING_SEND_TIMEOUT_MS = 5_000L

sealed class RnsEvent {
    data class BeaconSent(val lat: Double, val lon: Double, val mode: SendMode) : RnsEvent()
    data class BotResponse(val text: String) : RnsEvent()
    data class Error(val message: String) : RnsEvent()
    data class ProbeReply(
        val dlRssi: Int?, val dlSnr: Float?, val dlQ: Int?,
        val ulRssi: Int?, val ulSnr: Float?, val ulQ: Int?,
    ) : RnsEvent()
    data object Connected : RnsEvent()
    data object Disconnected : RnsEvent()
    data class PingReply(val message: String) : RnsEvent()
}

/**
 * The single in-flight/most-recent ping, published via [WardriveRnsManager.pingSession].
 * Both the Map and Bots screens observe the same instance, so pinging a bot from either
 * screen — and its result — is visible on both, instead of each screen tracking its own
 * separate (and therefore inconsistent) ping state.
 */
data class PingSession(val hash: String? = null, val status: PingStatus = PingStatus.Idle)

sealed class PingStatus {
    data object Idle : PingStatus()
    data object Connecting : PingStatus()
    data object SendingAnnounce : PingStatus()
    // Counts down to 0, not up — see sendPing()/waitForPingReply().
    data class FindingPath(val secondsRemaining: Int) : PingStatus()
    data class WaitingReply(val secondsRemaining: Int) : PingStatus()
    data class Success(val replyText: String, val rttMs: Long) : PingStatus()
    data class Failure(val reason: String) : PingStatus()
}

// Parses the bot's "Pong! [HH:MM:SS, RSSI: -72dBm, SNR: 8.5dB, Q: 100]" reply text.
// RSSI/SNR are only present when the bot actually measured RF stats for the incoming packet.
private val PING_RSSI_REGEX = Regex("""RSSI:\s*(-?\d+)\s*dBm""")
private val PING_SNR_REGEX = Regex("""SNR:\s*(-?[\d.]+)\s*dB""")

private fun parsePingRssi(text: String): Int? = PING_RSSI_REGEX.find(text)?.groupValues?.get(1)?.toIntOrNull()
private fun parsePingSnr(text: String): Float? = PING_SNR_REGEX.find(text)?.groupValues?.get(1)?.toFloatOrNull()

@Singleton
class WardriveRnsManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val botNodeDao: BotNodeDao,
) {
    // Fixed at process creation (this class is a Hilt singleton, re-created fresh on every
    // process start). Used to tell whether a persisted ping result predates this run — such
    // a result is stale even if it's under the 10-minute freshness window.
    val processStartMs: Long = System.currentTimeMillis()

    private var reticulum: Reticulum? = null
    private var beaconDest: Destination? = null
    private var beaconIdentity: Identity? = null
    private var probeReplyDest: Destination? = null
    private var pingReplyDest: Destination? = null
    private var probeReplyAnnounced = false

    // Downlink metrics from the last probe reply — carried on the next probe packet (N+1)
    @Volatile private var lastDlRssi: Int? = null
    @Volatile private var lastDlSnr: Float? = null
    @Volatile private var lastDlQ: Int? = null

    // Advanced/expert-only real-downlink-RSSI support (see SharedInstanceRpcClient) — set
    // from settings each start(). Empty key = feature off, matching the pre-existing
    // (always-null) downlink behavior.
    @Volatile private var rpcKeyHex: String = ""
    @Volatile private var rpcPort: Int = 37429

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var retryJob: Job? = null
    private var connectRetryJob: Job? = null
    private var keepaliveJob: Job? = null
    // Written by the setLocalClientFactory callback (a different thread than the
    // keepalive coroutine that reads it via processOutgoing()); without @Volatile there's
    // no guarantee that write is ever visible to the reader, which manifests as the
    // keepalive watchdog silently no-op'ing forever on a null-looking reference — no
    // exception, no dlog, no dead-detection — while the interface sits detached with
    // zero recovery. Confirmed live: 40+ minutes detached with not one keepalive log line.
    @Volatile private var localClientInterface: LocalClientInterface? = null
    // Settings from the most recent start(), so the keepalive watchdog can call
    // reconnect() on its own without needing them threaded through as a parameter.
    @Volatile private var lastSettings: WardriveSettings? = null
    // Timestamp of the last keepalive send that actually returned (see startKeepalive()
    // for why a send can instead hang forever and never update this).
    @Volatile private var lastKeepaliveSuccessMs: Long = 0L
    private val debugLogFile by lazy { File(context.filesDir, "wardrive_debug.log") }
    private val timeFmt = SimpleDateFormat("HH:mm:ss.SSS", Locale.US)

    private fun dlog(msg: String) {
        val line = "${timeFmt.format(Date())} $msg\n"
        Log.i(TAG, msg)
        runCatching { FileWriter(debugLogFile, true).use { it.write(line) } }
    }

    private val _events = MutableSharedFlow<RnsEvent>(extraBufferCapacity = 64)
    val events: SharedFlow<RnsEvent> = _events.asSharedFlow()

    private val _connected = MutableStateFlow(false)
    val connected: StateFlow<Boolean> = _connected.asStateFlow()

    private val _sharedInstance = MutableStateFlow(false)
    val sharedInstance: StateFlow<Boolean> = _sharedInstance.asStateFlow()

    private val _pathPending = MutableStateFlow(false)
    val pathPending: StateFlow<Boolean> = _pathPending.asStateFlow()

    private val _pingReply = MutableStateFlow<String?>(null)
    val pingReply: StateFlow<String?> = _pingReply.asStateFlow()

    fun clearPingReply() { _pingReply.value = null }

    private val _pingSession = MutableStateFlow(PingSession())
    val pingSession: StateFlow<PingSession> = _pingSession.asStateFlow()

    private val _logEntries = MutableStateFlow<List<LogEntry>>(emptyList())
    val logEntries: StateFlow<List<LogEntry>> = _logEntries.asStateFlow()

    // Persisted in Room so the announce stream survives an app/process restart —
    // it's no longer reconstructed as a side effect of the startup path-request
    // (that request is gone; see start()), so it needs real storage now.
    val botNodes: StateFlow<List<BotNode>> = botNodeDao.observeAll()
        .map { entities -> entities.map { it.toModel() } }
        .stateIn(scope, SharingStarted.Eagerly, emptyList())

    /** Clears a bot from the announce stream. It reappears once the bot announces again. */
    fun removeBotNode(hash: String) {
        scope.launch { botNodeDao.deleteByHash(hash) }
    }

    /** Records RF stats from a successful ping so the Bots list can keep showing them. */
    fun recordPingResult(hash: String, rssi: Int?, snr: Float?) {
        scope.launch { botNodeDao.updatePingStats(hash, rssi, snr, System.currentTimeMillis()) }
    }

    private val collectorAnnounceHandler = object : RichAnnounceHandler {
        override fun handleAnnounceWithContext(
            destinationHash: ByteArray,
            announcedIdentity: Identity,
            appData: ByteArray?,
            hops: Int,
            receivingInterfaceName: String?,
            matchedAspect: String?,
        ): Boolean {
            val hashHex = destinationHash.toHexString()
            val now = System.currentTimeMillis()
            val name = appData
                ?.takeIf { it.isNotEmpty() }
                ?.let { runCatching { it.decodeToString().trim() }.getOrNull() }
                ?.takeIf { it.isNotBlank() }
            // reticulum-kt already decrements the hop count for packets arriving on a genuine
            // shared-instance-client interface (Transport.inbound(), net +1/-1 = 0 for the
            // Columba hand-off) — see WardriveRnsManager.start() for why this only holds true
            // now that we no longer lie about isSharedInstanceClient.
            dlog("Bot announce: collector=${hashHex.take(16)} name=$name hops=$hops iface=$receivingInterfaceName")
            scope.launch {
                val existing = botNodeDao.findByHash(hashHex)
                botNodeDao.upsert(
                    BotNodeEntity(
                        collectorHash = hashHex,
                        // A later announce without a name (or a decode failure) shouldn't blank out a name we already have.
                        displayName = name ?: existing?.displayName,
                        hopCount = hops,
                        firstSeenMs = existing?.firstSeenMs ?: now,
                        lastSeenMs = now,
                        // Preserve signal stats from the last ping; a fresh announce shouldn't wipe them.
                        lastPingRssi = existing?.lastPingRssi,
                        lastPingSnr = existing?.lastPingSnr,
                        lastPingAtMs = existing?.lastPingAtMs,
                    )
                )
            }
            return true
        }
    }

    // Last transmitted position — used by smart-updates distance gating
    private var lastSentLat: Double? = null
    private var lastSentLon: Double? = null

    // ── Start / Stop ──────────────────────────────────────────────────────────

    fun start(settings: WardriveSettings) {
        if (reticulum != null) return
        val configDir = File(context.filesDir, "reticulum").absolutePath

        lastSettings = settings
        rpcKeyHex = settings.sharedInstanceRpcKey.trim()
        rpcPort = settings.sharedInstanceRpcPort

        debugLogFile.delete()
        dlog("=== WardriveRnsManager.start ===")

        val sharedRunning = runCatching {
            Reticulum.isSharedInstanceRunning(settings.sharedInstancePort)
        }.getOrDefault(false)
        dlog("isSharedInstanceRunning(${settings.sharedInstancePort}) = $sharedRunning")

        // Without an interfaceRegistrar, tryConnectToSharedInstance() silently skips
        // Transport.registerInterface() entirely — Transport.interfaces stays empty and
        // processOutbound() is a no-op. Must be set before Reticulum.start().
        //
        // Always register via the plain registerInterface(), never registerLocalClientInterface().
        // Transport.registerInterface() (rns-core Transport.kt) already does exactly what a
        // shared-instance client needs in one call: it unconditionally adds the interface to
        // Transport.interfaces (so the broadcast path used for announces and outbound path
        // requests finds it), and — critically — when interfaceRef.isConnectedToSharedInstance
        // is true, it flips the *global* Transport.isConnectedToSharedInstance flag. That global
        // flag is what makes processOutbound() transport-wrap a 1-hop outbound packet before
        // handing it to Columba, and what makes Transport.inbound() decrement the phantom hop
        // it adds for traffic arriving over this link. registerLocalClientInterface() does
        // neither of those — it only adds to the interfaces lists, so packets we send reach
        // Columba unwrapped and Columba silently fails to relay them onward (this was the
        // real cause of ping/probe/packet-mode never reaching a bot despite hasPath()==true;
        // announces still worked because they're always broadcast, never path-routed).
        Reticulum.setInterfaceRegistrar { ifaceObj ->
            val iface = ifaceObj as? RnsInterface ?: return@setInterfaceRegistrar
            Transport.registerInterface(iface.toRef())
            // Registering sets the receive callback, so the copy is taken in front of it.
            val receive = iface.onPacketReceived
            iface.onPacketReceived = { data, from ->
                runCatching { RadioTap.listener?.invoke(data) }
                receive?.invoke(data, from)
            }
        }

        // Plain shared-instance client — isSharedInstanceClient stays true (the constructor's
        // own default). We used to patch this to false via reflection to force the interface
        // into Transport.interfaces, but registerInterface() above already does that honestly.
        // Leaving the flag true also means the library's own LocalClientInterface.readLoop()/
        // processOutgoing() auto-reconnect on a dropped socket works natively — no app-level
        // reconnect-monitoring needed.
        Reticulum.setLocalClientFactory { port, host ->
            LocalClientInterface("wardrive-client", port, host).also { localClientInterface = it }
        }

        reticulum = runCatching {
            Reticulum.start(
                configDir = configDir,
                connectToSharedInstance = sharedRunning,
                sharedInstancePort = settings.sharedInstancePort,
            )
        }.getOrElse { e ->
            Log.e(TAG, "RNS init failed", e)
            _events.tryEmit(RnsEvent.Error("RNS init failed: ${e.message}"))
            return
        }

        val onShared = reticulum!!.isConnectedToSharedInstance
        dlog("RNS started: isConnectedToSharedInstance=$onShared")

        runCatching {
            Transport.registerAnnounceHandler(collectorAnnounceHandler, "wardrive.collector")
        }.onFailure { e -> dlog("registerAnnounceHandler failed: $e") }

        if (!onShared) {
            _events.tryEmit(RnsEvent.Error(
                "Cannot connect to RNS shared instance on port ${settings.sharedInstancePort}"
            ))
            scheduleReconnectRetry(settings)
        } else {
            startKeepalive()
        }

        val identityFile = File(configDir, "wardrive_beacon_identity")
        beaconIdentity = runCatching {
            if (identityFile.exists()) Identity.fromFile(identityFile.absolutePath)
            else Identity.create().also { it.toFile(identityFile.absolutePath) }
        }.getOrElse { e ->
            Log.e(TAG, "Identity error", e)
            _events.tryEmit(RnsEvent.Error("Identity error: ${e.message}"))
            stop()
            return
        }

        beaconDest = Destination.create(
            identity = beaconIdentity!!,
            direction = DestinationDirection.IN,
            type = DestinationType.SINGLE,
            appName = "wardrive",
            "beacon",
        )
        Transport.registerDestination(beaconDest!!)

        probeReplyDest = Destination.create(
            identity = beaconIdentity!!,
            direction = DestinationDirection.IN,
            type = DestinationType.SINGLE,
            appName = "wardrive",
            "probe_reply",
        ).also { dest ->
            Transport.registerDestination(dest)
            dest.packetCallback = { data: ByteArray, rawPacket: Any ->
                val pkt = rawPacket as? Packet
                lastDlRssi = pkt?.rssi
                lastDlSnr = pkt?.snr
                lastDlQ = pkt?.q?.toInt()
                if (pkt != null) queryRealDownlinkStats(pkt.packetHash)
                if (data.size == 12) {
                    val buf = ByteBuffer.wrap(data).order(ByteOrder.BIG_ENDIAN)
                    val ulRssi = buf.int.let { if (it == INT_NULL) null else it }
                    val ulSnr = buf.float.let { if (it.isNaN()) null else it }
                    val ulQ = buf.int.let { if (it == INT_NULL) null else it }
                    dlog("Probe reply: DL=${pkt?.rssi}dBm UL=${ulRssi}dBm")
                    acknowledgeLastProbe()
                    _events.tryEmit(RnsEvent.ProbeReply(
                        dlRssi = pkt?.rssi, dlSnr = pkt?.snr, dlQ = pkt?.q?.toInt(),
                        ulRssi = ulRssi, ulSnr = ulSnr, ulQ = ulQ,
                    ))
                }
            }
            // Announced lazily by ensureProbeReplyAnnounced(), right before the first
            // probe send of a session — not here, which fired on every app launch.
        }

        pingReplyDest = Destination.create(
            identity = beaconIdentity!!,
            direction = DestinationDirection.IN,
            type = DestinationType.SINGLE,
            appName = "wardrive",
            "ping_reply",
        ).also { dest ->
            Transport.registerDestination(dest)
            dest.packetCallback = { data: ByteArray, rawPacket: Any ->
                val msg = data.decodeToString()
                val pkt = rawPacket as? Packet
                dlog("PING REPLY DEBUG: truncatedHash=${pkt?.truncatedHash?.toHexString()} packetHash=${pkt?.packetHash?.toHexString()}")
                _pingReply.value = msg
                _events.tryEmit(RnsEvent.PingReply(msg))
            }
            // Announced lazily by ensurePingReplyAnnounced(), right before the first
            // ping of a session — not here, which fired on every app launch.
        }

        // No eager path request for the active bot hash here: every real send path
        // (beacon/packet/probe in sendBeacon(), sendPing()) already does its own
        // requestPath()-and-wait on demand. Doing it here too fired a PATH_REQUEST
        // over RF on every app launch — lighting the RNode's RX LED and letting a
        // stale cached PATH_RESPONSE from `ha` masquerade as a fresh announce,
        // resetting "last seen" to "just now" even if the bot's been offline for hours.

        _sharedInstance.value = onShared
        _connected.value = true
        _events.tryEmit(RnsEvent.Connected)
    }

    fun stop() {
        teardownReticulum()
        _pingReply.value = null
        _logEntries.value = emptyList()
        lastSentLat = null
        lastSentLon = null
        _events.tryEmit(RnsEvent.Disconnected)
    }

    /**
     * Tears down and re-establishes the RNS connection, e.g. after the user starts
     * Columba post-launch. Unlike [stop], this preserves the transmission log and
     * discovered bot list — it's a connection-layer reset, not a session end.
     */
    fun reconnect(settings: WardriveSettings) {
        teardownReticulum()
        start(settings)
    }

    private fun teardownReticulum() {
        runCatching { Transport.deregisterAnnounceHandler(collectorAnnounceHandler) }
        retryJob?.cancel()
        retryJob = null
        connectRetryJob?.cancel()
        connectRetryJob = null
        keepaliveJob?.cancel()
        keepaliveJob = null
        // Reticulum.shutdown() skips Transport.stop() for shared-instance clients (by design —
        // see its own "only if we're not just a client" comment), so Transport.interfaces is
        // never cleared here. Left alone, the next start() registers a fresh LocalClientInterface
        // *alongside* this now-detached one instead of replacing it. findInterfaceByHash() (used
        // by every real path-routed unicast send, e.g. the ping packet itself) returns the first
        // match regardless of online state, so it keeps handing packets to the dead entry forever
        // — while broadcast-path sends (announces, path requests, our keepalive) skip non-online
        // entries and keep working, which is why those looked fine while real pings kept vanishing
        // even after a full reconnect(). Deregister explicitly so the slot is actually free.
        runCatching { localClientInterface?.let { Transport.deregisterInterface(it.toRef()) } }
        localClientInterface = null
        beaconDest = null
        beaconIdentity = null
        probeReplyDest = null
        pingReplyDest = null
        probeReplyAnnounced = false
        lastDlRssi = null
        lastDlSnr = null
        lastDlQ = null
        runCatching { Reticulum.stop() }
        reticulum = null
        _connected.value = false
        _sharedInstance.value = false
        _pathPending.value = false
    }

    // Announce our reply destinations only once we actually need someone to be able to
    // route back to us — the first probe send of a session, or the first ping — rather
    // than unconditionally in start(), which transmitted (and lit the RNode RX LED) on
    // every app launch regardless of whether the user did anything.
    private fun ensureProbeReplyAnnounced() {
        if (probeReplyAnnounced) return
        runCatching { probeReplyDest?.announce() }
            .onSuccess { probeReplyAnnounced = true }
            .onFailure { e -> dlog("probeReplyDest announce failed: $e") }
    }

    /**
     * Advanced/expert-only: the ordinary shared-instance link (what [probeReplyDest]'s
     * packetCallback sees `pkt.rssi`/`pkt.snr` from) never carries physical-layer stats —
     * confirmed by tracing both reticulum-kt's and Python RNS's LocalClientInterface, neither
     * of which sets it, on either side of that link. The only place this data exists at all is
     * the shared instance's own authenticated RPC control port (see [SharedInstanceRpcClient]),
     * keyed by the packet's full (untruncated) hash — not the truncated one used elsewhere in
     * this app. No-ops silently when [rpcKeyHex] isn't configured, which is the case for
     * everyone except a user who's manually derived their shared instance's rpc_key.
     */
    private fun queryRealDownlinkStats(packetHash: ByteArray) {
        val keyHex = rpcKeyHex
        if (keyHex.isBlank()) return
        val port = rpcPort
        scope.launch {
            val key = runCatching { keyHex.hexToByteArray() }.getOrNull() ?: run {
                dlog("RPC: invalid sharedInstanceRpcKey hex, skipping")
                return@launch
            }
            val rssi = runCatching {
                SharedInstanceRpcClient.queryPacketStat("127.0.0.1", port, key, "packet_rssi", packetHash) as? Int
            }.onFailure { e -> dlog("RPC packet_rssi query failed: $e") }.getOrNull()
            val snr = runCatching {
                when (val result = SharedInstanceRpcClient.queryPacketStat("127.0.0.1", port, key, "packet_snr", packetHash)) {
                    is Double -> result.toFloat()
                    is Int -> result.toFloat()
                    else -> null
                }
            }.onFailure { e -> dlog("RPC packet_snr query failed: $e") }.getOrNull()
            if (rssi != null) {
                lastDlRssi = rssi
                dlog("RPC: real downlink RSSI=${rssi}dBm")
            }
            if (snr != null) {
                lastDlSnr = snr
                dlog("RPC: real downlink SNR=${snr}dB")
            }
        }
    }

    // Re-announced before every ping, not just once per session: a ping is a manual,
    // infrequent user action (unlike the automatic beacon loop), and a stale announce
    // from earlier in the session — e.g. from before the user switched Columba between
    // interfaces — can keep circulating in the wider mesh as a "valid" but now-wrong-hop
    // route, silently winning path resolution over the current, correct one. See
    // WardriveRnsManager.sendPing() dlog history: the bot resolved a real path and its
    // send() didn't raise, but the reply routed out over the stale interface instead of
    // back to the phone.
    private fun ensurePingReplyAnnounced() {
        runCatching { pingReplyDest?.announce() }
            .onFailure { e -> dlog("pingReplyDest announce failed: $e") }
    }

    /**
     * Columba's shared instance may not be up yet when we first try to connect
     * (cold-boot race). Poll for it in the background and reconnect automatically
     * once it appears, rather than leaving the user stuck in standalone mode.
     */
    private fun scheduleReconnectRetry(settings: WardriveSettings) {
        connectRetryJob?.cancel()
        connectRetryJob = scope.launch {
            while (true) {
                delay(5_000L)
                val nowRunning = runCatching {
                    Reticulum.isSharedInstanceRunning(settings.sharedInstancePort)
                }.getOrDefault(false)
                if (nowRunning) {
                    dlog("Shared instance detected — reconnecting")
                    reconnect(settings)
                    break
                }
            }
        }
    }

    // Upstream RNS's LocalClientInterface (what a shared-instance host like Sideband
    // or rnsd runs) starts a 12s "is this client still awake" timer on Android when we
    // connect, and only resets it when the HOST receives bytes from us — never when it
    // sends to us. Once it lapses, the host silently drops every packet meant for us,
    // including forwarded announces, rather than risk blocking a write to a possibly-
    // frozen client (see LocalInterface.py's pause_on_client_sleep/CLIENT_SLEEP_PAUSE_
    // TIMEOUT). We only ever send when the user acts (beacon/ping), so a purely-idle
    // session goes silent ~12s after connecting without this. A bare empty HDLC frame
    // (just the two flag bytes) is all the host's receive() loop needs to reset its
    // timer — it's below HEADER_MINSIZE so the host discards it as a non-packet,
    // mirroring upstream's own LocalClientInterface.send_keepalive(). Confirmed against
    // a live Sideband-hosted session: without this, "TX paused for LocalInterface
    // client, dropping outbound packet" appears in the host's log for every announce
    // sent our way after the first ~11s.
    // processOutgoing() is a plain blocking call, not suspend — and LocalClientInterface
    // never calls Socket.setSoTimeout() (confirmed by decompiling it), while a plain
    // blocking java.net.Socket has no write-side timeout in the JDK at all, ever. If the
    // connection has gone stale (e.g. Sideband itself got frozen/backgrounded, or the
    // link dropped without a clean FIN/RST — common on mobile), a send can hang forever
    // with no exception. Confirmed live: keepalive sends fired reliably every 8s, then
    // stopped dead with zero further log output of any kind for ~13 minutes until Android
    // force-killed the process — not a crash, a permanent stall.
    //
    // Two-part mitigation, since we can't set a socket timeout ourselves (third-party
    // library) or reliably interrupt a stuck java.io-based blocking call from a coroutine:
    //  1. Each send runs in its own launch{} instead of inline, so a stuck one can't stop
    //     this loop's own delay() from continuing to fire every interval.
    //  2. A watchdog checks how long it's been since a send last actually returned; past
    //     KEEPALIVE_DEAD_AFTER_MS, the connection is presumed dead and we reconnect() —
    //     which abandons the stuck socket/thread (it leaks until the OS's own TCP
    //     retransmission timeout eventually gives up on it) and establishes a fresh one,
    //     same recovery this app already does elsewhere for a ping that can't find a path.
    private fun startKeepalive() {
        keepaliveJob?.cancel()
        lastKeepaliveSuccessMs = System.currentTimeMillis()
        keepaliveJob = scope.launch {
            while (true) {
                delay(KEEPALIVE_INTERVAL_MS)
                launch {
                    runCatching { localClientInterface?.processOutgoing(ByteArray(0)) }
                        .onSuccess { lastKeepaliveSuccessMs = System.currentTimeMillis() }
                        .onFailure { e -> dlog("keepalive send failed: $e") }
                }
                if (System.currentTimeMillis() - lastKeepaliveSuccessMs > KEEPALIVE_DEAD_AFTER_MS) {
                    dlog("keepalive: no successful send in ${KEEPALIVE_DEAD_AFTER_MS / 1000}s, reconnecting")
                    lastSettings?.let { reconnect(it) }
                    break
                }
            }
        }
    }

    // ── Sending ───────────────────────────────────────────────────────────────

    suspend fun sendBeacon(lat: Double, lon: Double, settings: WardriveSettings, forceOverride: Boolean = false) {
        val dest = beaconDest ?: return

        // Smart updates: skip if we haven't moved far enough since the last transmission.
        // forceOverride=true is used by the manual Send button so it always goes through.
        if (settings.smartUpdates && !forceOverride) {
            val prevLat = lastSentLat
            val prevLon = lastSentLon
            if (prevLat != null && prevLon != null) {
                val results = FloatArray(1)
                Location.distanceBetween(prevLat, prevLon, lat, lon, results)
                val distanceMeters = results[0]
                if (distanceMeters < settings.smartUpdatesMinDistanceMeters) {
                    dlog("smart update: skipping (moved ${distanceMeters.toInt()}m < ${settings.smartUpdatesMinDistanceMeters}m)")
                    return
                }
            }
        }

        val announcePayload = ByteBuffer.allocate(8)
            .order(ByteOrder.BIG_ENDIAN)
            .putFloat(lat.toFloat())
            .putFloat(lon.toFloat())
            .array()

        when (settings.sendMode) {
            // Firmware responder sessions are driven by FirmwareResponderManager, never by this path.
            SendMode.RESPONDER -> return
            // Node pings are sent by NodePinger.
            SendMode.NODE -> return
            SendMode.ANNOUNCE -> {
                runCatching {
                    dest.announce(appData = announcePayload)
                }.onFailure { e ->
                    dlog("announce() failed: $e")
                    _events.tryEmit(RnsEvent.Error("Announce failed: ${e.message}"))
                    return
                }
                _events.tryEmit(RnsEvent.BeaconSent(lat, lon, SendMode.ANNOUNCE))
                appendLog(LogEntry(lat = lat, lon = lon, mode = SendMode.ANNOUNCE))
            }

            SendMode.PACKET -> {
                if (settings.effectiveBotHashes().isEmpty()) {
                    _events.tryEmit(RnsEvent.Error(
                        if (settings.botAddressMode == BotAddressMode.AUTOMATIC)
                            "Packet mode: no active bot selected. Pick one on the Bots tab."
                        else
                            "Packet mode: no bot hash configured. Add the collector hash in Settings."
                    ))
                    return
                }
                val packetSent = tryPacketSend(lat, lon, settings, dest.hash, isRetry = false)
                if (!packetSent) {
                    runCatching {
                        dest.announce(appData = announcePayload)
                    }.onSuccess {
                        _events.tryEmit(RnsEvent.BeaconSent(lat, lon, SendMode.ANNOUNCE))
                        appendLog(LogEntry(lat = lat, lon = lon, mode = SendMode.ANNOUNCE))
                    }.onFailure { e ->
                        dlog("fallback announce() failed: $e")
                    }
                }
            }

            SendMode.PROBE -> {
                if (settings.effectiveBotHashes().isEmpty()) {
                    _events.tryEmit(RnsEvent.Error(
                        if (settings.botAddressMode == BotAddressMode.AUTOMATIC)
                            "Probe mode: no active bot selected. Pick one on the Bots tab."
                        else
                            "Probe mode: no bot hash configured. Add the collector hash in Settings."
                    ))
                    return
                }
                // Use probeReplyDest's hash, not beaconDest's: it's the destination the bot
                // must reply to, and (unlike beaconDest) ensureProbeReplyAnnounced() guarantees
                // it's actually been announced, so the bot's Identity.recall() on it succeeds.
                val probeSenderHash = probeReplyDest?.hash ?: dest.hash
                val probeSent = tryProbeSend(lat, lon, settings, probeSenderHash, isRetry = false)
                if (!probeSent) {
                    runCatching {
                        dest.announce(appData = announcePayload)
                    }.onSuccess {
                        _events.tryEmit(RnsEvent.BeaconSent(lat, lon, SendMode.ANNOUNCE))
                        appendLog(LogEntry(lat = lat, lon = lon, mode = SendMode.ANNOUNCE))
                    }.onFailure { e ->
                        dlog("fallback announce() failed: $e")
                    }
                }
            }
        }
    }

    private fun tryPacketSend(lat: Double, lon: Double, settings: WardriveSettings, senderHash: ByteArray, isRetry: Boolean): Boolean {
        var sent = false
        settings.effectiveBotHashes().forEach { hashHex ->
            if (sendCollectorPacket(lat, lon, hashHex.trim(), senderHash)) sent = true
        }
        if (sent) {
            retryJob?.cancel()
            retryJob = null
            _pathPending.value = false
            _events.tryEmit(RnsEvent.BeaconSent(lat, lon, SendMode.PACKET))
            appendLog(LogEntry(lat = lat, lon = lon, mode = SendMode.PACKET))
        } else if (!isRetry) {
            _pathPending.value = true
            retryJob?.cancel()
            retryJob = scope.launch {
                delay(8_000L)
                val d = beaconDest ?: return@launch
                dlog("Retrying packet send after path discovery delay")
                tryPacketSend(lat, lon, settings, d.hash, isRetry = true)
            }
        }
        return sent
    }

    private fun sendCollectorPacket(lat: Double, lon: Double, botHashHex: String, senderHash: ByteArray): Boolean {
        val collectorHash = runCatching { botHashHex.hexToByteArray() }.getOrElse {
            _events.tryEmit(RnsEvent.Error("Invalid bot hash: $botHashHex"))
            return false
        }

        val hasPath = runCatching { Transport.hasPath(collectorHash) }.getOrDefault(false)
        val identity = runCatching { Identity.recall(collectorHash) }.getOrNull()
        dlog("sendCollectorPacket: hash=${botHashHex.take(16)} hasPath=$hasPath identity=${if (identity != null) "known" else "null"}")

        val collectorIdentity = identity ?: run {
            dlog("sendCollectorPacket: identity null, requesting path")
            runCatching { Transport.requestPath(collectorHash) }
                .onFailure { e -> dlog("requestPath error: $e") }
            return false
        }

        if (!hasPath) {
            dlog("sendCollectorPacket: hasPath=false, requesting path")
            runCatching { Transport.requestPath(collectorHash) }
                .onFailure { e -> dlog("requestPath error: $e") }
            return false
        }

        val payload = ByteBuffer.allocate(4 + 4 + senderHash.size)
            .order(ByteOrder.BIG_ENDIAN)
            .putFloat(lat.toFloat())
            .putFloat(lon.toFloat())
            .put(senderHash)
            .array()

        val collectorDest = Destination.create(
            identity = collectorIdentity,
            direction = DestinationDirection.OUT,
            type = DestinationType.SINGLE,
            appName = "wardrive",
            "collector",
        )

        return runCatching {
            Packet.create(collectorDest, payload).send()
            true
        }.getOrElse { e ->
            Log.e(TAG, "Packet send failed", e)
            _events.tryEmit(RnsEvent.Error("Packet send failed: ${e.message}"))
            false
        }
    }

    private fun tryProbeSend(lat: Double, lon: Double, settings: WardriveSettings, senderHash: ByteArray, isRetry: Boolean): Boolean {
        ensureProbeReplyAnnounced()
        var sent = false
        settings.effectiveBotHashes().forEach { hashHex ->
            if (sendProbePacket(lat, lon, hashHex.trim(), senderHash)) sent = true
        }
        if (sent) {
            retryJob?.cancel()
            retryJob = null
            _pathPending.value = false
            _events.tryEmit(RnsEvent.BeaconSent(lat, lon, SendMode.PROBE))
            expirePendingProbes()
            appendLog(LogEntry(lat = lat, lon = lon, mode = SendMode.PROBE))
        } else if (!isRetry) {
            _pathPending.value = true
            retryJob?.cancel()
            retryJob = scope.launch {
                delay(8_000L)
                val d = probeReplyDest ?: beaconDest ?: return@launch
                dlog("Retrying probe send after path discovery delay")
                tryProbeSend(lat, lon, settings, d.hash, isRetry = true)
            }
        }
        return sent
    }

    private fun sendProbePacket(lat: Double, lon: Double, botHashHex: String, senderHash: ByteArray): Boolean {
        val collectorHash = runCatching { botHashHex.hexToByteArray() }.getOrElse {
            _events.tryEmit(RnsEvent.Error("Invalid bot hash: $botHashHex"))
            return false
        }

        // The collector hash lets us recall the bot identity shared by all its destinations
        val identity = runCatching { Identity.recall(collectorHash) }.getOrNull()
        dlog("sendProbePacket: collHash=${botHashHex.take(16)} identity=${if (identity != null) "known" else "null"}")

        val probeIdentity = identity ?: run {
            runCatching { Transport.requestPath(collectorHash) }
                .onFailure { e -> dlog("requestPath error: $e") }
            return false
        }

        val probeDest = Destination.create(
            identity = probeIdentity,
            direction = DestinationDirection.OUT,
            type = DestinationType.SINGLE,
            appName = "wardrive",
            "probe",
        )

        val hasPath = runCatching { Transport.hasPath(probeDest.hash) }.getOrDefault(false)
        if (!hasPath) {
            dlog("sendProbePacket: no path to probe dest, requesting")
            runCatching { Transport.requestPath(probeDest.hash) }
            return false
        }

        val payload = ByteBuffer.allocate(36)
            .order(ByteOrder.BIG_ENDIAN)
            .putFloat(lat.toFloat())
            .putFloat(lon.toFloat())
            .put(senderHash)
            .putInt(lastDlRssi ?: INT_NULL)
            .putFloat(lastDlSnr ?: Float.NaN)
            .putInt(lastDlQ ?: INT_NULL)
            .array()

        return runCatching {
            Packet.create(probeDest, payload).send()
            true
        }.getOrElse { e ->
            Log.e(TAG, "Probe send failed", e)
            _events.tryEmit(RnsEvent.Error("Probe send failed: ${e.message}"))
            false
        }
    }

    private fun acknowledgeLastProbe() {
        _logEntries.update { entries ->
            val idx = entries.indexOfLast { it.mode == SendMode.PROBE && it.acknowledged == null }
            if (idx == -1) entries
            else entries.toMutableList().also { it[idx] = it[idx].copy(acknowledged = true) }
        }
    }

    private fun expirePendingProbes() {
        _logEntries.update { entries ->
            entries.map {
                if (it.mode == SendMode.PROBE && it.acknowledged == null) it.copy(acknowledged = false)
                else it
            }
        }
    }

    private fun appendLog(entry: LogEntry) {
        lastSentLat = entry.lat
        lastSentLon = entry.lon
        _logEntries.update { current -> (current + entry).takeLast(500) }
    }

    suspend fun waitForPath(settings: WardriveSettings, timeoutSecs: Int = 30) {
        val hashes = settings.effectiveBotHashes().mapNotNull {
            runCatching { it.trim().hexToByteArray() }.getOrNull()
        }
        if (hashes.isEmpty()) return
        _pathPending.value = true
        var waited = 0
        while (waited < timeoutSecs) {
            val allReady = hashes.all { hash ->
                val hasPath = runCatching { Transport.hasPath(hash) }.getOrDefault(false)
                val identity = runCatching { Identity.recall(hash) }.getOrNull()
                hasPath && identity != null
            }
            if (allReady) {
                dlog("waitForPath: all paths ready after ${waited}s")
                _pathPending.value = false
                return
            }
            hashes.forEach { hash -> runCatching { Transport.requestPath(hash) } }
            dlog("waitForPath: waiting ${waited}s / ${timeoutSecs}s")
            delay(1_000L)
            waited++
        }
        dlog("waitForPath: timed out after ${timeoutSecs}s")
        _pathPending.value = false
    }

    suspend fun sendPing(botHashHex: String, pathTimeoutSecs: Int, onProgress: (Int) -> Unit): Boolean {
        val senderHash = pingReplyDest?.hash ?: run { dlog("sendPing: pingReplyDest null"); return false }
        val botHash = runCatching { botHashHex.trim().hexToByteArray() }.getOrNull() ?: run { dlog("sendPing: bad botHash"); return false }
        var waited = 0
        while (waited < pathTimeoutSecs) {
            val identity = runCatching { Identity.recall(botHash) }.getOrNull()
            if (identity != null) { dlog("sendPing: identity found after ${waited}s"); break }
            runCatching { Transport.requestPath(botHash) }
            onProgress(pathTimeoutSecs - waited)
            delay(1_000L)
            waited++
        }
        val botIdentity = runCatching { Identity.recall(botHash) }.getOrNull() ?: run { dlog("sendPing: identity still null after wait"); return false }
        val pingDest = Destination.create(
            identity = botIdentity,
            direction = DestinationDirection.OUT,
            type = DestinationType.SINGLE,
            appName = "wardrive",
            "ping",
        )
        // wardrive.ping has a different hash from the collector — request it explicitly.
        // requestPath() is a no-op when hasPath=true, so a stale cached path (e.g. from an
        // earlier ping this session) would otherwise never get refreshed and send() would
        // silently transmit nothing. Expire first to force a genuine fresh broadcast every time.
        runCatching { Transport.expirePath(pingDest.hash) }
        runCatching { Transport.requestPath(pingDest.hash) }
        var pathWaited = 0
        while (pathWaited < pathTimeoutSecs) {
            if (runCatching { Transport.hasPath(pingDest.hash) }.getOrDefault(false)) break
            onProgress(pathTimeoutSecs - pathWaited)
            delay(1_000L)
            pathWaited++
        }
        if (!runCatching { Transport.hasPath(pingDest.hash) }.getOrDefault(false)) {
            dlog("sendPing: no path to ping dest after ${pathWaited}s")
            return false
        }
        dlog("sendPing: sending to ${pingDest.hexHash}, senderHash size=${senderHash.size}")
        // Packet.send() is, like the keepalive's processOutgoing(), a plain blocking call
        // that can hang forever on a stale connection (see startKeepalive()'s comment for
        // why). withTimeoutOrNull can't actually interrupt that underlying blocked call —
        // it just stops *this* coroutine from waiting on it — but that's enough to let the
        // caller (pingBot()) see a normal failure and fall into its existing reconnect-
        // and-retry-once path, instead of the whole ping hanging indefinitely with no
        // feedback to the user at all.
        val sent = withTimeoutOrNull(PING_SEND_TIMEOUT_MS) {
            runCatching { Packet.create(pingDest, senderHash).send(); true }
                .onFailure { e -> dlog("sendPing: send failed: $e") }
                .getOrDefault(false)
        }
        if (sent == null) dlog("sendPing: send timed out after ${PING_SEND_TIMEOUT_MS}ms")
        return sent ?: false
    }

    /**
     * Sends the ping-reply announce (idempotent, see [ensurePingReplyAnnounced]) and attempts
     * to send the ping packet itself, publishing path-discovery progress as it goes.
     */
    private suspend fun attemptPingSend(botHashHex: String, settings: WardriveSettings): Boolean {
        ensurePingReplyAnnounced()
        _pingSession.value = PingSession(botHashHex, PingStatus.FindingPath(settings.pathRequestTimeoutSecs))
        return sendPing(botHashHex, settings.pathRequestTimeoutSecs) { secondsRemaining ->
            _pingSession.value = PingSession(botHashHex, PingStatus.FindingPath(secondsRemaining))
        }
    }

    /**
     * Waits for a ping reply, ticking [PingStatus.WaitingReply]'s countdown every second rather
     * than blocking silently for the whole timeout — each 1s slice still reacts immediately to
     * a reply arriving mid-slice, it just also updates the displayed countdown between slices.
     */
    private suspend fun waitForPingReply(botHashHex: String, pingTimeoutSecs: Int): String? {
        var reply: String? = null
        var secondsWaited = 0
        while (secondsWaited < pingTimeoutSecs && reply == null) {
            _pingSession.value = PingSession(botHashHex, PingStatus.WaitingReply(pingTimeoutSecs - secondsWaited))
            reply = withTimeoutOrNull(1_000L) { pingReply.first { it != null } }
            secondsWaited++
        }
        return reply
    }

    /**
     * Single ping flow shared by the Map and Bots screens: connects, sends the ping, waits
     * for a reply, and on success parses RSSI/SNR out of the reply text and persists them
     * via [recordPingResult]. Progress is published through [pingSession] rather than a
     * per-caller callback, so both screens reactively show the same status for whichever
     * bot is being pinged — pinging from either screen updates the other. No-op if a ping
     * is already in flight (there's only one pingReply channel to wait on).
     *
     * The shared-instance connection can go silently stale if Sideband restarts underneath
     * us: start() below is a no-op once reticulum != null, and the dead interface accepts
     * sends without ever raising (see the sendPing() dlog history in this file). If the first
     * attempt can't find a path, reconnect() once (full teardown + rebuild) and retry before
     * giving up — a genuinely offline bot still fails normally on the second attempt. This is
     * purely reactive: no idle polling or background watchdog, only the extra path-timeout
     * cost on the already-failing path.
     */
    fun pingBot(settings: WardriveSettings, botHashHex: String) {
        val busy = _pingSession.value.status.let {
            it !is PingStatus.Idle && it !is PingStatus.Success && it !is PingStatus.Failure
        }
        if (busy) return
        scope.launch {
            _pingSession.value = PingSession(botHashHex, PingStatus.Connecting)
            start(settings)
            clearPingReply()
            _pingSession.value = PingSession(botHashHex, PingStatus.SendingAnnounce)
            var sent = attemptPingSend(botHashHex, settings)
            if (!sent) {
                dlog("sendPing: no path found, reconnecting once and retrying")
                _pingSession.value = PingSession(botHashHex, PingStatus.Connecting)
                reconnect(settings)
                _pingSession.value = PingSession(botHashHex, PingStatus.SendingAnnounce)
                sent = attemptPingSend(botHashHex, settings)
            }
            if (!sent) {
                finishPing(botHashHex, PingStatus.Failure("bot unreachable"), clearAfterMs = 10_000L)
                return@launch
            }
            // Measured from here, not from the top of this call: identity/path discovery
            // above is one-time setup, not part of the actual over-the-air round trip.
            var sentAtMs = System.currentTimeMillis()
            var reply = waitForPingReply(botHashHex, settings.pingTimeoutSecs)
            if (reply == null) {
                // sendPing() returning true doesn't prove delivery: hasPath() can resolve
                // genuinely and Packet.send() can return normally while the interface itself
                // silently swallows the write (observed live — "processOutgoing called but
                // interface not online" logged inside the library, never surfaced to us as an
                // exception). A plain timeout with zero reply is the only signal we get, so
                // treat it the same as the !sent case above: one reconnect-and-retry before
                // giving up, rather than only covering the "no path at all" failure mode.
                dlog("sendPing: no reply, reconnecting once and retrying")
                _pingSession.value = PingSession(botHashHex, PingStatus.Connecting)
                reconnect(settings)
                _pingSession.value = PingSession(botHashHex, PingStatus.SendingAnnounce)
                clearPingReply()
                sent = attemptPingSend(botHashHex, settings)
                if (sent) {
                    sentAtMs = System.currentTimeMillis()
                    reply = waitForPingReply(botHashHex, settings.pingTimeoutSecs)
                }
            }
            if (reply == null) {
                finishPing(botHashHex, PingStatus.Failure("no reply from bot"), clearAfterMs = 10_000L)
                return@launch
            }
            val rttMs = System.currentTimeMillis() - sentAtMs
            recordPingResult(botHashHex, parsePingRssi(reply), parsePingSnr(reply))
            finishPing(botHashHex, PingStatus.Success(reply, rttMs), clearAfterMs = 30_000L)
        }
    }

    private fun finishPing(hash: String, status: PingStatus, clearAfterMs: Long) {
        _pingSession.value = PingSession(hash, status)
        scope.launch {
            delay(clearAfterMs)
            if (_pingSession.value.hash == hash && _pingSession.value.status == status) {
                _pingSession.value = PingSession()
            }
        }
    }

    /** Dismisses a still-visible ping result (Success/Failure) immediately, e.g. on tap-to-clear. */
    fun clearPingSession() {
        if (_pingSession.value.status.let { it is PingStatus.Success || it is PingStatus.Failure }) {
            _pingSession.value = PingSession()
        }
    }

    fun beaconHash(): String? = beaconDest?.hexHash
}
