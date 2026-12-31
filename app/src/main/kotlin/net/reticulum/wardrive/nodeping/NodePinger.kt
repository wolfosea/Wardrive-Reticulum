package net.reticulum.wardrive.nodeping

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import net.reticulum.wardrive.data.SettingsRepository
import net.reticulum.wardrive.data.local.WardriveSampleDao
import net.reticulum.wardrive.probe.Downlink
import net.reticulum.wardrive.rns.AnnounceFrame
import net.reticulum.wardrive.rns.RadioTap
import net.reticulum.wardrive.rns.RpcDownlinkLookup
import net.reticulum.wardrive.rns.SharedInstanceRpcClient
import net.reticulum.wardrive.data.local.WardriveSampleEntity
import network.reticulum.common.DestinationDirection
import network.reticulum.common.DestinationType
import network.reticulum.destination.Destination
import network.reticulum.identity.Identity
import network.reticulum.packet.Packet
import network.reticulum.packet.PacketReceipt
import network.reticulum.transport.AnnounceHandler
import network.reticulum.transport.Transport
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.random.Random

/**
 * Pings Reticulum nodes that answer probes, the same way `rnprobe` works. Nodes are found from
 * their announces or from the list the shared map holds, so nobody has to type an address.
 */
private const val PROBE_ASPECT = "rnstransport.probe"
private const val STAGGER_MS = 1_000L
private const val ASKED_MS = 60_000L
private const val ECHO_WAIT_SECS = 15
/** Columba needs a moment to clear a route before it will ask over the radio again. */
private const val FORGET_MS = 1_500L
/** No second map point this close to one already taken this session. */
private const val MIN_SPACING_M = 20.0
/** A position older than this is not where the phone is now. */
private const val FRESH_MS = 10_000L
/** Link-test-first waits this long for answers before moving on to the other methods. */
private const val FIRST_TEST_SECS = 8
private const val NOT_CONNECTED = "Not connected to the radio app yet, so no ping was sent"

@Singleton
class NodePinger @Inject constructor(
    private val dao: WardriveSampleDao,
    private val settingsRepository: NodeSettingsRepository,
    private val appSettings: SettingsRepository,
    private val mapAddresses: MapAddresses,
) {
    private val busy = Mutex()
    private val _status = MutableStateFlow(NodePingStatus())
    val status: StateFlow<NodePingStatus> = _status.asStateFlow()

    private var session = Random.nextInt()
    private var seq = 0
    private var last: Pair<Double, Double>? = null
    private var turn = 0
    /** When a node last announced itself without being asked to. */
    @Volatile private var lastHeardMs = 0L
    private var lastPingMs = 0L
    private var tick = 0
    @Volatile private var shoutFailed = false
    private val linkGate = LinkGate()
    @Volatile private var retry: Job? = null
    /** Only a link test is out, which leaves radios heard meanwhile to be noted on their own. */
    @Volatile private var linkOnlyOut = false
    /** The session is paused, so nothing may be sent without a tap. */
    @Volatile var paused = false
        set(value) {
            field = value
            if (value) cancelRetry()
        }
    /** Link test packets as they arrive, with the hash Columba files their signal reading under. */
    private val pongs = java.util.concurrent.CopyOnWriteArrayList<Pair<ByteArray, ByteArray>>()
    /** Our latest nonces, so a late answer to our own ping is not taken for someone else's. */
    private val ourNonces = java.util.concurrent.CopyOnWriteArrayList<String>()
    /** Squares where another driver's answer has already been noted this session. */
    private val heardSquares: MutableSet<Pair<Long, Long>> = ConcurrentHashMap.newKeySet()
    /** Where one timed link-test-first ping went unanswered. A second miss there settles it. */
    private val missSpots = java.util.concurrent.CopyOnWriteArrayList<Pair<Double, Double>>()
    private val linkIn by lazy {
        linkDestination(DestinationDirection.IN).also { dest ->
            dest.packetCallback = { data: ByteArray, raw: Any ->
                (raw as? Packet)?.let { packet ->
                    pongs.add(data to packet.packetHash)
                    if (listening) scope.launch { overheard(data, packet.packetHash) }
                }
            }
        }
    }
    private val linkOut by lazy { linkDestination(DestinationDirection.OUT) }

    private fun linkDestination(direction: DestinationDirection) = Destination.create(
        identity = null,
        direction = direction,
        type = DestinationType.PLAIN,
        appName = LinkTest.APP_NAME,
        LinkTest.ASPECT,
    )
    /** Addresses a path request is out for, and the announces that came back for them. */
    private val wanted: MutableSet<String> = ConcurrentHashMap.newKeySet()
    private val answers = java.util.concurrent.CopyOnWriteArrayList<AnnounceFrame>()

    private val tap: (ByteArray) -> Unit = { raw ->
        val frame = AnnounceFrame.parse(raw)
        if (frame != null && frame.relayed && frame.destination in wanted) answers.add(frame)
    }
    /** Only ever announced, to see who repeats it. */
    private val beacon by lazy {
        Destination.create(
            identity = Identity.create(),
            direction = DestinationDirection.IN,
            type = DestinationType.SINGLE,
            appName = "wardrive",
            "ping",
        )
    }
    private val asked = ConcurrentHashMap<String, Long>()
    /** Addresses a radio repeater should answer on. Tried, but only remembered once one does. */
    private val guesses: MutableSet<String> = ConcurrentHashMap.newKeySet()
    private val lastReply = ConcurrentHashMap<String, Long>()
    /** Keeps first-seen order, so rows on screen do not jump about. */
    private val seen = LinkedHashMap<String, Pair<HeardRadio, Long>>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** True while a session runs, so radios heard between pings are noted too. */
    @Volatile var listening = false
    @Volatile private var here: Pair<Double, Double>? = null
    @Volatile private var hereAtMs = 0L
    private val spots = java.util.concurrent.CopyOnWriteArrayList<Pair<Double, Double>>()
    /** Where a link test went unanswered: the timer sends no more link tests there. */
    private val linkSpots = java.util.concurrent.CopyOnWriteArrayList<Pair<Double, Double>>()

    private fun uptime() = android.os.SystemClock.elapsedRealtime()

    fun position(lat: Double, lon: Double) {
        here = lat to lon
        hereAtMs = uptime()
    }

    fun near(lat: Double, lon: Double): Boolean = spots.near(lat, lon)

    private fun List<Pair<Double, Double>>.near(lat: Double, lon: Double) =
        any { NodePingRules.distanceMeters(it.first, it.second, lat, lon) < MIN_SPACING_M }

    fun waitingToMove(waiting: Boolean) = _status.update { it.copy(waitingToMove = waiting) }

    @Synchronized private fun nextSeq(): Int = seq++

    private fun note(radio: HeardRadio, atMs: Long) = synchronized(seen) { seen[radio.hash] = radio to atMs }

    private fun shownRadios(): List<HeardRadio> = synchronized(seen) {
        val newest = seen.values.sortedByDescending { it.second }.take(6).map { it.first.hash }.toSet()
        seen.values.map { it.first }.filter { it.hash in newest }
    }

    private val heardAll = AnnounceHandler { destinationHash, identity, _ ->
        if (listening) {
            val hash = destinationHash.copyOf()
            val probe = NodePingRules.probeHashFor(identity.hash)
            scope.launch { noteHeard(hash, probe) }
        }
        false
    }

    /** A radio announced itself: show its signal, and mark the spot if nothing is marked nearby. */
    private suspend fun noteHeard(hash: ByteArray, probe: String) {
        if (!settingsRepository.settings.first().internetOff || columbaInternet() != null) return
        val hex = hash.joinToString("") { "%02x".format(it) }
        val now = System.currentTimeMillis()
        // An answer to our own request can come from a copy stored on the phone.
        if (now - (asked[hex] ?: 0L) <= ASKED_MS) return
        // Whoever that was may be a transport node, so try it at the next ping. Listening sends nothing.
        guesses.add(probe)
        val path = runCatching { Transport.pathTable[network.reticulum.common.ByteArrayKey(hash)] }.getOrNull()
        val signal = signalOf(path?.announcePacketHash)
        val radio = HeardRadio(hex, signal?.rssiDbm, signal?.snrDb, true)
        note(radio, now)
        _status.update {
            it.copy(radios = shownRadios(), lastRssiDbm = radio.rssi ?: it.lastRssiDbm, message = "Heard ${radio.name}")
        }
        val spot = here ?: return
        // While a ping is out, the ping records the spot itself. A link test alone only records answers.
        if (busy.isLocked && !linkOnlyOut) return
        synchronized(spots) {
            if (near(spot.first, spot.second)) return
            spots.add(spot)
        }
        dao.insert(
            WardriveSampleEntity(
                timestampMs = now, lat = spot.first, lon = spot.second, accuracyM = null, provider = "node",
                session = session, seq = nextSeq(), responderId = null,
                ulRssiDbm = null, ulSnrDb = null, txPowerDbm = null, rttMs = null,
                dlRssiDbm = radio.rssi, dlSnrDb = radio.snr,
                net = PingResult.HEARD.net, radios = HeardRadio.encode(listOf(radio)),
            ),
        )
        _status.update { it.copy(heardOnly = it.heardOnly + 1) }
    }

    /**
     * A repeater answering another driver's link test. It shows we can hear that repeater from here, and
     * nothing about whether it hears us: the signal figures inside describe the other driver.
     */
    private suspend fun overheard(data: ByteArray, packetHash: ByteArray) {
        val nonce = LinkTest.nonceOf(data) ?: return
        if (hex(nonce) in ourNonces) return
        val pong = LinkTest.pong(data, nonce) ?: return
        val settings = settingsRepository.settings.first()
        if (!settings.useLinkTest || !settings.internetOff || columbaInternet() != null) return
        // The reading can take a moment to appear.
        var signal = signalOf(packetHash)
        var tries = 1
        while (signal == null && tries++ < 3) {
            delay(500L)
            signal = signalOf(packetHash)
        }
        if (signal == null) return
        val spot = here ?: return
        val now = System.currentTimeMillis()
        val radio = HeardRadio(NodePingRules.probeHashFor(pong.id), signal.rssiDbm, signal.snrDb, true, 1)
        note(radio, now)
        _status.update { it.copy(radios = shownRadios(), message = "Heard ${radio.name} answering someone else") }
        // While a ping is out, the ping records the spot itself. A link test alone only records answers.
        if (busy.isLocked && !linkOnlyOut) return
        // Not added to [spots]: hearing someone else's answer must not stop our own ping here.
        if (spots.near(spot.first, spot.second) || !heardSquares.add(NodePingRules.square(spot.first, spot.second))) return
        dao.insert(
            WardriveSampleEntity(
                timestampMs = now, lat = spot.first, lon = spot.second, accuracyM = null, provider = "node",
                session = session, seq = nextSeq(), responderId = null,
                ulRssiDbm = null, ulSnrDb = null, txPowerDbm = null, rttMs = null,
                dlRssiDbm = radio.rssi, dlSnrDb = radio.snr,
                net = PingResult.HEARD.net, radios = HeardRadio.encode(listOf(radio)),
            ),
        )
        _status.update { it.copy(heardOnly = it.heardOnly + 1) }
    }

    private fun hex(bytes: ByteArray) = bytes.joinToString("") { "%02x".format(it) }

    /** The probe address of the one repeater chosen for link tests, or null for any. */
    private fun targetHash(settings: NodeSettings): String? =
        NodePingRules.cleanHash(settings.linkTarget)?.let { NodePingRules.probeHashFor(it.hexToByteArray()) }

    /** Whether the timer should stay quiet here because this square was answered lately. */
    suspend fun covered(lat: Double, lon: Double): Boolean {
        val settings = settingsRepository.settings.first()
        if (!settings.skipCovered) return false
        val now = System.currentTimeMillis()
        val target = if (settings.useLinkTest) targetHash(settings) else null
        return Coverage.covered(dao.answeredSince(now - Coverage.RECENT_MS), lat, lon, now, target)
    }

    fun newSession() {
        listening = false
        cancelRetry()
        here = null
        spots.clear()
        linkSpots.clear()
        missSpots.clear()
        heardSquares.clear()
        session = Random.nextInt()
        seq = 0
        last = null
        lastPingMs = 0L
        lastHeardMs = 0L
        tick = 0
        synchronized(seen) { seen.clear() }
        _status.value = NodePingStatus(message = "Waiting for a position")
        listen()
    }

    fun tell(message: String) = say(message)

    fun nextPingAt(uptimeMs: Long) = _status.update { it.copy(nextPingAtMs = uptimeMs) }

    suspend fun ping(
        lat: Double,
        lon: Double,
        timeoutSecs: Int,
        minMoveM: Int,
        force: Boolean = false,
        manualTap: Boolean = false,
    ) =
        withContext(Dispatchers.IO) {
            if (!busy.tryLock()) return@withContext
            try {
                pingLocked(lat, lon, timeoutSecs, minMoveM, force, manualTap)
            } finally {
                linkOnlyOut = false
                busy.unlock()
            }
        }

    private suspend fun pingLocked(
        lat: Double,
        lon: Double,
        timeoutSecs: Int,
        minMoveM: Int,
        force: Boolean,
        manualTap: Boolean,
    ) {
        val settings = settingsRepository.settings.first()
        if (!settings.internetOff) {
            return say("Turn internet off in your radio app, then tap the red button")
        }
        columbaInternet()?.let { return say("No ping: your radio app still has $it on") }
        // Registered again each time because restarting the Reticulum stack forgets handlers.
        listen()
        val previous = last
        if (!force && previous != null &&
            NodePingRules.distanceMeters(previous.first, previous.second, lat, lon) < minMoveM
        ) {
            return
        }

        val manual = NodePingRules.cleanHash(settings.nodeHash)
        val internetHash = NodePingRules.cleanHash(settings.internetNodeHash)
        val hasKey = appSettings.settings.first().sharedInstanceRpcKey.isNotBlank()
        if (!settings.useAsk && !settings.useProbe && !settings.useAnnounce && !settings.useLinkTest) {
            return say("All ping methods are off in Settings")
        }

        // Once an hour is what repeaters allow. A tap on Ping leaves it for the timer if it can do anything else.
        val announceDue = settings.useAnnounce && hasKey &&
            System.currentTimeMillis() - settings.lastAnnounceMs >= NodePingRules.ANNOUNCE_GAP_MS &&
            (!manualTap || (!settings.useAsk && !settings.useProbe && !settings.useLinkTest))

        // Ones that answered in an earlier session count as repliers too, behind this session's.
        settings.answeredNodes.forEach { lastReply.putIfAbsent(it, 1L) }
        val table = columbaRoutes()
        val routes = table.orEmpty()
        val byRadio = routes.filterValues { it.radio }.keys
        val listed = mapAddresses.near(lat, lon)
        if (settings.useProbe) {
            findRepeaters()
            guesses.addAll(listed)
        }

        val ready = mutableListOf<Pair<String, Destination>>()
        if (settings.useProbe) {
            val known = NodePingRules.candidates(manual, settings.knownNodes + settings.answeredNodes + guesses, internetHash, lastReply)
            val missing = mutableListOf<String>()
            for (hash in known) {
                val dest = destination(hash)
                if (dest != null) ready += hash to dest else missing += hash
            }
            // Ask for a few unheard nodes each time, taking turns so airtime stays low.
            NodePingRules.takeTurns(missing, turn, NodePingRules.PATHS_PER_PING).forEach { requestPath(it) }
        }
        val asks = if (!settings.useAsk || !hasKey) emptyList() else {
            // Best first: heard here by radio or listed near here, then anything else Columba knows of.
            val likely = byRadio + listed + settings.knownNodes + settings.answeredNodes + guesses + listOfNotNull(manual)
            val others = likely.ifEmpty { routes.keys }
            NodePingRules.askAbout(settings.anchors.toList(), others.filter { it != internetHash }, turn)
        }

        // A tap tries every method together. The timer takes them in turns.
        var asking = asks.isNotEmpty() && !announceDue
        var probing = ready.isNotEmpty() && !announceDue
        val linkFirst = settings.linkFirst && settings.useLinkTest && !manualTap
        val linkTriedHere = !manualTap && linkSpots.near(lat, lon)
        var linking = settings.useLinkTest && hasKey && !announceDue && !linkTriedHere && linkGate.waitMs(uptime()) == 0L
        if (!manualTap) {
            val ready3 = listOfNotNull("ask".takeIf { asking }, "probe".takeIf { probing }, "link".takeIf { linking && !linkFirst })
            if (ready3.size > 1) {
                val pick = ready3[tick++ % ready3.size]
                asking = pick == "ask"
                probing = pick == "probe"
                if (!linkFirst) linking = pick == "link"
            }
        }
        val targets = if (!probing) emptyList() else
            NodePingRules.targets(ready.map { it.first }, lastReply, turn, manual) { hash ->
                runCatching { Transport.hopsTo(hash.hexToByteArray()) }.getOrNull() ?: Int.MAX_VALUE
            }
        turn++
        if (linkFirst) linking = hasKey && !announceDue && !linkTriedHere
        // Taken only now, and a retry may have got there first.
        if (linking) linking = linkGate.claim(uptime())
        // Link-test-first: the link test goes alone, and an answer ends the ping.
        var firstTestAtMs: Long? = null
        if (linkFirst && linking) {
            linking = false
            linkOnlyOut = true
            _status.update { it.copy(message = "Pinging: link test", pingedAtMs = uptime()) }
            val testAtMs = System.currentTimeMillis()
            val first = linkTest(minOf(timeoutSecs, FIRST_TEST_SECS), settings)
            linkOnlyOut = false
            if (!first.isNullOrEmpty()) {
                last = lat to lon
                lastPingMs = testAtMs
                val best = PingRow.pick(first.map { it.answered() })
                record(
                    lat, lon, testAtMs, PingResult.RF, best, first.map { it.radio() }, settings,
                    message = linkMessage(first, best),
                )
                return
            }
            if (first == null && targets.isEmpty() && !asking) return say(NOT_CONNECTED)
            // Sent and unanswered. When it could not be sent it says nothing, and counts as not tried.
            if (first != null) firstTestAtMs = testAtMs
        }
        val testedFirst = firstTestAtMs != null
        if (targets.isEmpty() && !asking && !announceDue && !linking && !testedFirst) {
            return say(
                when {
                    !hasKey -> "Paste the radio app key in Settings. It is needed to hear the answers"
                    table == null -> "The radio app did not give its routes. Paste the key again in Settings"
                    settings.useAsk || settings.useProbe ->
                        "Nothing to try: the radio app has ${routes.size} routes (${byRadio.size} by radio), map has ${listed.size} near"
                    linkTriedHere -> "Link test already tried here. Move on to try again"
                    settings.useLinkTest -> "Link test waits ${LinkTest.GAP_MS / 1000} seconds between pings"
                    else -> "Only announce is on, and the next one is not due yet"
                },
            )
        }

        val linkOnly = (linking || testedFirst) && !asking && !announceDue && targets.isEmpty()
        linkOnlyOut = linkOnly
        val internet = internetHash?.let { hash -> destination(hash).also { if (it == null) requestPath(hash) } }
        _status.update {
            it.copy(
                message = when {
                    announceDue -> "Pinging: announce"
                    linkOnly -> "Pinging: link test"
                    asking && targets.isNotEmpty() -> "Pinging: asking and probing"
                    asking -> "Pinging: asking who's there"
                    else -> "Pinging: probing known radios"
                },
                pingedAtMs = uptime(),
            )
        }
        val startMs = firstTestAtMs ?: System.currentTimeMillis()
        val byHash = ready.toMap()
        var replies: List<Pair<String, Reply?>> = emptyList()
        var internetReply: Reply? = null
        var echo: Echo? = null
        var found: List<Answer> = emptyList()
        var linkAnswers: List<Linked>? = emptyList()
        coroutineScope {
            val heardBack = async { if (announceDue) shout(minOf(timeoutSecs, ECHO_WAIT_SECS)) else null }
            val asked = async { if (asking) ask(asks, minOf(timeoutSecs, ECHO_WAIT_SECS)) else emptyList() }
            val tested = async { if (linking) linkTest(minOf(timeoutSecs, ECHO_WAIT_SECS), settings) else emptyList() }
            val nodes = targets.mapIndexed { i, hash ->
                async {
                    // Spaced out so the replies don't talk over each other.
                    delay(i * STAGGER_MS)
                    hash to probe(byHash.getValue(hash), timeoutSecs)
                }
            }
            val far = async { internet?.let { probe(it, timeoutSecs) } }
            replies = nodes.map { it.await() }
            internetReply = far.await()
            echo = heardBack.await()
            found = asked.await()
            linkAnswers = tested.await()
        }
        // Nothing left the phone, so this says nothing about coverage.
        if ((announceDue && shoutFailed) || (linkOnly && linkAnswers == null)) return say(NOT_CONNECTED)
        val linked = linkAnswers.orEmpty()
        if (announceDue) settingsRepository.setLastAnnounce(startMs)
        settingsRepository.addAnchors(found.map { it.about })
        last = lat to lon

        val answered = replies.mapNotNull { (hash, reply) -> reply?.let { hash to it.rttMs } }
        answered.forEach { (hash, _) -> lastReply[hash] = System.currentTimeMillis() }
        settingsRepository.addAnsweredNodes(answered.map { it.first })
        // A path learned earlier may have gone stale, so ask again for nodes that stayed quiet.
        replies.filter { it.second == null }.forEach { requestPath(it.first) }

        val probed = replies.map { (hash, reply) ->
            val s = signalOf(reply?.proofHash)
            HeardRadio(hash, s?.rssiDbm, s?.snrDb, reply != null, reply?.let { hopsTo(hash) }) to reply?.rttMs
        }
        val repeat = echo?.let { HeardRadio(REPEATER, it.signal.rssiDbm, it.signal.snrDb, true) }
            ?: if (announceDue) HeardRadio(REPEATER, null, null, false) else null
        // One row for each repeater, however many questions it answered.
        val told = found.distinctBy { it.by }
        val who = told.map { HeardRadio(it.by, it.signal.rssiDbm, it.signal.snrDb, true, it.hops) }
        val radios = (linked.map { it.radio() } + who + listOfNotNull(repeat) + probed.map { it.first }).distinctBy { it.hash }
        val picked = PingRow.pick(
            linked.map { it.answered() } +
                told.map { Answered(it.by, it.signal.rssiDbm, it.signal.snrDb, it.rttMs) } +
                probed.filter { it.first.answered }.sortedBy { it.second }.map { (r, rtt) -> Answered(r.hash, r.rssi, r.snr, rtt) } +
                listOfNotNull(echo?.let { Answered(REPEATER, it.signal.rssiDbm, it.signal.snrDb, it.rttMs) }),
        )
        // Heard since the last ping, or in the minute before the first one.
        val heard = lastHeardMs > (if (lastPingMs > 0) lastPingMs else startMs - ASKED_MS)
        lastPingMs = startMs
        val result = NodePingRules.result(picked != null, internetReply != null, heard, linkOnly)
        record(
            lat, lon, startMs, result, picked, radios, settings,
            internetHash = internetHash?.takeIf { internetReply != null },
            internetRttMs = internetReply?.rttMs,
            message = when (result) {
                PingResult.INTERNET -> "Reply over RF, and the internet node answered"
                PingResult.RF -> when {
                    linked.isNotEmpty() -> linkMessage(linked, picked)
                    who.isNotEmpty() -> "Repeater ${who.first().name} answered" +
                        (who.first().hops?.let { n -> ", route $n hop(s)" } ?: "")
                    echo != null -> "A repeater passed your announce on"
                    else -> "Reply over RF from ${answered.size} radio(s)"
                }
                PingResult.HEARD -> "A node was heard, but did not answer"
                PingResult.NONE -> "No repeater heard"
                PingResult.UNCONFIRMED ->
                    "Link test: no answer, so unconfirmed" + if (linkFirst) "" else ". Trying once more soon"
            },
            secondChance = linkFirst,
        )
        // In link-test-first mode the next timed ping is the second try.
        if (result == PingResult.UNCONFIRMED && !linkFirst) retryLater()
    }

    /** Saves a finished ping and shows it. */
    private suspend fun record(
        lat: Double,
        lon: Double,
        startMs: Long,
        result: PingResult,
        picked: Answered?,
        radios: List<HeardRadio>,
        settings: NodeSettings,
        message: String,
        internetHash: String? = null,
        internetRttMs: Long? = null,
        /** Leave an unconfirmed spot open for one more try. */
        secondChance: Boolean = false,
    ) {
        dao.insert(PingRow.build(lat, lon, startMs, session, nextSeq(), result, picked, radios, internetHash, internetRttMs))
        radios.forEach { note(it, startMs) }
        // An unconfirmed spot is not settled, so the other methods still get their turn there.
        val othersOn = settings.useAsk || settings.useProbe || settings.useAnnounce
        if (result == PingResult.UNCONFIRMED && secondChance && !missSpots.near(lat, lon)) {
            missSpots.add(lat to lon)
        } else {
            (if (result == PingResult.UNCONFIRMED && othersOn) linkSpots else spots).add(lat to lon)
        }
        val noSignal = when {
            picked == null || picked.dlRssi != null -> ""
            appSettings.settings.first().sharedInstanceRpcKey.isBlank() -> ". Paste the radio app key for RSSI/SNR"
            else -> ". The radio app gave no RSSI/SNR"
        }
        _status.update {
            it.counted(result).copy(radios = shownRadios(), lastRssiDbm = picked?.dlRssi, message = message + noSignal)
        }
    }

    private fun linkMessage(linked: List<Linked>, picked: Answered?): String {
        val l = linked.firstOrNull { it.by == picked?.hash } ?: linked.first()
        return "${l.name.ifBlank { l.by.take(8) }} answered the link test" + (l.heardUsRssi?.let { ", heard you at $it dBm" } ?: "")
    }

    /**
     * Repeats an unanswered link test once, as soon as the gap allows. It waits and runs without [busy],
     * so it never holds up another ping, and the session it belongs to ending or pausing stops it.
     */
    @Synchronized private fun retryLater() {
        retry?.cancel()
        retry = if (paused) null else scope.launch {
            delay(linkGate.waitMs(uptime()))
            retryLinkTest()
        }
    }

    @Synchronized fun cancelRetry() {
        retry?.cancel()
        retry = null
    }

    /** Waits for a retry that is due or running, if there is one. */
    suspend fun awaitRetry() {
        retry?.join()
    }

    private suspend fun retryLinkTest() {
        val settings = settingsRepository.settings.first()
        if (!settings.useLinkTest || !settings.internetOff) return
        columbaInternet()?.let { return say("No ping: your radio app still has $it on") }
        // Where the phone is now, not where the first try was.
        val spot = here?.takeIf { uptime() - hereAtMs <= FRESH_MS }
            ?: return say("Link test unconfirmed. Not tried again: no current position")
        // A newer link test already went out, which does the retry's job.
        if (!linkGate.claim(uptime())) return
        _status.update { it.copy(message = "Pinging: link test, second try", pingedAtMs = uptime()) }
        val startMs = System.currentTimeMillis()
        val linked = linkTest(ECHO_WAIT_SECS, settings) ?: return say(NOT_CONNECTED)
        val picked = PingRow.pick(linked.map { it.answered() })
        val result = NodePingRules.result(picked != null, internetReplied = false, linkTestOnly = true)
        record(
            spot.first, spot.second, startMs, result, picked, linked.map { it.radio() }, settings,
            message = if (picked != null) linkMessage(linked, picked) else "Link test: still no answer, so unconfirmed",
        )
    }

    /** Checked with Columba itself when its RPC key is set; otherwise the user's tick is trusted. */
    private suspend fun columbaInternet(): String? {
        val settings = appSettings.settings.first()
        val key = settings.sharedInstanceRpcKey.trim().takeIf { it.isNotEmpty() } ?: return null
        return runCatching {
            NodePingRules.internetInterfaces(
                SharedInstanceRpcClient.queryInterfaceStats("127.0.0.1", settings.sharedInstanceRpcPort, key.hexToByteArray()),
            )
        .firstOrNull()
        }.getOrNull()
    }

    /** Learns nearby repeaters from the paths Columba has heard over its radio. Needs the RPC key. */
    private suspend fun findRepeaters() {
        val settings = appSettings.settings.first()
        val key = settings.sharedInstanceRpcKey.trim().takeIf { it.isNotEmpty() } ?: return
        runCatching {
            NodePingRules.radioRepeaters(
                SharedInstanceRpcClient.queryPathTable("127.0.0.1", settings.sharedInstanceRpcPort, key.hexToByteArray()),
            )
        }.getOrDefault(emptyList()).forEach {
            val probe = NodePingRules.probeHashFor(it)
            if (guesses.add(probe)) requestPath(probe)
        }
    }

    private fun hopsTo(hash: String): Int? = runCatching { Transport.hopsTo(hash.hexToByteArray()) }.getOrNull()

    /** Null when Columba could not be asked. */
    private suspend fun columbaRoutes(): Map<String, NodePingRules.Route>? {
        val settings = appSettings.settings.first()
        val key = settings.sharedInstanceRpcKey.trim().takeIf { it.isNotEmpty() } ?: return null
        return runCatching {
            NodePingRules.routes(
                SharedInstanceRpcClient.queryPathTable("127.0.0.1", settings.sharedInstanceRpcPort, key.hexToByteArray()),
            )
        }.getOrNull()
    }

    private class Answer(val about: String, val by: String, val signal: Downlink, val hops: Int?, val rttMs: Long)

    /**
     * A path request: "who knows the way to this address?" Any transport node in range that does will
     * answer, whether or not this phone has heard of it. Columba is made to forget its own route first,
     * or it would answer from memory without using the radio. An answer counts only when Columba's radio
     * has a signal reading for that exact packet.
     */
    private suspend fun ask(about: List<String>, timeoutSecs: Int): List<Answer> {
        val settings = appSettings.settings.first()
        val key = settings.sharedInstanceRpcKey.trim().takeIf { it.isNotEmpty() } ?: return emptyList()
        answers.clear()
        wanted.clear()
        RadioTap.listener = tap
        about.forEach { hex ->
            runCatching {
                SharedInstanceRpcClient.dropPath("127.0.0.1", settings.sharedInstanceRpcPort, key.hexToByteArray(), hex.hexToByteArray())
            }
        }
        delay(FORGET_MS)
        val start = System.currentTimeMillis()
        wanted.addAll(about)
        about.forEach { hex ->
            asked[hex] = System.currentTimeMillis()
            runCatching { Transport.sendPathRequestUnconditional(hex.hexToByteArray()) }
            delay(STAGGER_MS)
        }
        val got = LinkedHashMap<String, Pair<Downlink, Long>>()
        var firstAtMs = 0L
        while (System.currentTimeMillis() - start < timeoutSecs * 1000L && got.size < about.size) {
            delay(500L)
            for (frame in answers) {
                if (frame.destination in got) continue
                val signal = signalOf(frame.hashAs(AnnounceFrame.CONTEXT_PATH_RESPONSE))
                    ?: signalOf(frame.hashAs(AnnounceFrame.CONTEXT_NONE)) ?: continue
                got[frame.destination] = signal to (System.currentTimeMillis() - start)
                if (firstAtMs == 0L) firstAtMs = System.currentTimeMillis()
            }
            // Give the others a few seconds after the first one, then stop.
            if (firstAtMs > 0 && System.currentTimeMillis() - firstAtMs > 4_000L) break
        }
        wanted.clear()
        val routes = if (got.isEmpty()) emptyMap() else columbaRoutes().orEmpty().filterValues { it.radio }
        return got.map { (dest, heard) ->
            val route = routes[dest]
            Answer(dest, NodePingRules.answerer(dest, route?.via), heard.first, route?.hops, heard.second)
        }
    }

    private class Linked(
        /** The repeater's full id, needed to test it alone. */
        val id: String,
        val by: String,
        val name: String,
        val signal: Downlink,
        val heardUsRssi: Int?,
        val heardUsSnr: Double?,
        val rttMs: Long,
    ) {
        fun radio() = HeardRadio(by, signal.rssiDbm, signal.snrDb, true, 1, heardUsRssi, heardUsSnr)
        fun answered() = Answered(by, signal.rssiDbm, signal.snrDb, rttMs, linkTest = true, ulRssi = heardUsRssi, ulSnr = heardUsSnr)
    }

    /**
     * Calls out to anyone in direct range. An answer counts only when Columba's radio has a signal
     * reading for that exact packet, so nothing arriving over another link can pass as radio. Needs a slot
     * from [linkGate] first. Null when the ping could not be sent.
     */
    private suspend fun linkTest(timeoutSecs: Int, settings: NodeSettings): List<Linked>? {
        val target = NodePingRules.cleanHash(settings.linkTarget)?.hexToByteArray()
        val packet = runCatching {
            Transport.registerDestination(linkIn)
            val nonce = Random.nextBytes(4)
            pongs.clear()
            ourNonces.add(hex(nonce))
            while (ourNonces.size > 32) ourNonces.removeAt(0)
            Packet.create(linkOut, LinkTest.ping(nonce, target)) to nonce
        }.getOrNull() ?: return null.also { linkGate.failed() }
        val (ping, nonce) = packet
        val start = System.currentTimeMillis()
        val sent = withTimeoutOrNull(5_000L) { runCatching { Transport.outbound(ping) }.getOrDefault(false) }
        if (sent != true) return null.also { linkGate.failed() }
        linkGate.sent(uptime())
        val got = LinkedHashMap<String, Linked>()
        var firstAtMs = 0L
        while (System.currentTimeMillis() - start < timeoutSecs * 1000L) {
            delay(500L)
            for ((data, hash) in pongs) {
                val pong = LinkTest.pong(data, nonce) ?: continue
                if (target != null && !pong.id.contentEquals(target)) continue
                val by = NodePingRules.probeHashFor(pong.id)
                if (by in got) continue
                val signal = signalOf(hash) ?: continue
                got[by] = Linked(hex(pong.id), by, pong.name, signal, pong.heardUsRssi, pong.heardUsSnr, System.currentTimeMillis() - start)
                if (firstAtMs == 0L) firstAtMs = System.currentTimeMillis()
            }
            // Responders wait a random moment, so give the others a few seconds.
            // A targeted test has only one answer to wait for.
            if (firstAtMs > 0 && (target != null || System.currentTimeMillis() - firstAtMs > 4_000L)) break
        }
        settingsRepository.addLinkRepeaters(got.values.map { it.id to it.name })
        return got.values.toList()
    }

    private class Echo(val signal: Downlink, val rttMs: Long)

    /**
     * Announces to everyone, then asks Columba whether its radio heard that same packet come back.
     * Only a repeat over the air has a signal reading, so an internet link cannot fake one.
     */
    private suspend fun shout(timeoutSecs: Int): Echo? {
        shoutFailed = true
        val packet = runCatching { beacon.announce(send = false) }.getOrNull() ?: return null
        val start = System.currentTimeMillis()
        val sent = withTimeoutOrNull(5_000L) { runCatching { Transport.outbound(packet) }.getOrDefault(false) }
        if (sent != true) return null
        shoutFailed = false
        while (System.currentTimeMillis() - start < timeoutSecs * 1000L) {
            delay(700L)
            signalOf(packet.packetHash)?.let { return Echo(it, System.currentTimeMillis() - start) }
        }
        return null
    }

    /** How strongly the phone's radio heard a reply. Needs Columba's RPC key, otherwise null. */
    private suspend fun signalOf(proofHash: ByteArray?): Downlink? {
        if (proofHash == null) return null
        val settings = appSettings.settings.first()
        val key = settings.sharedInstanceRpcKey.trim().takeIf { it.isNotEmpty() } ?: return null
        return runCatching {
            RpcDownlinkLookup(settings.sharedInstanceRpcPort, key.hexToByteArray()).lookup(proofHash)
        }.getOrNull()
    }

    private val announces = AnnounceHandler { destinationHash, _, _ ->
        val hex = destinationHash.joinToString("") { "%02x".format(it) }
        // An answer to our own request can come from a copy stored on the phone, so it proves nothing.
        val now = System.currentTimeMillis()
        if (now - (asked[hex] ?: 0L) > ASKED_MS) lastHeardMs = now
        scope.launch {
            // Only nodes heard while internet is off are certain to be reachable by radio.
            if (settingsRepository.settings.first().internetOff) settingsRepository.addKnownNodes(listOf(hex))
        }
        true
    }

    private fun listen() {
        // Sends nothing; it lets other drivers' answers be heard. They are used only with link test on.
        runCatching { Transport.registerDestination(linkIn) }
        runCatching {
            Transport.deregisterAnnounceHandler(announces)
            Transport.registerAnnounceHandler(announces, PROBE_ASPECT)
            Transport.deregisterAnnounceHandler(heardAll)
            Transport.registerAnnounceHandler(heardAll)
        }
    }

    private fun requestPath(hex: String) {
        asked[hex] = System.currentTimeMillis()
        runCatching { Transport.requestPath(hex.hexToByteArray()) }
    }

    private fun say(message: String) = _status.update { it.copy(message = message) }

    /** The probe destination for [hex], or null while the node's announce has not been received. */
    private fun destination(hex: String): Destination? {
        val hash = hex.hexToByteArray()
        val identity = runCatching { Identity.recall(hash) }.getOrNull() ?: return null
        val dest = runCatching {
            Destination.create(
                identity = identity,
                direction = DestinationDirection.OUT,
                type = DestinationType.SINGLE,
                appName = "rnstransport",
                "probe",
            )
        }.getOrNull() ?: return null
        // A hash that is not a probe destination would be pinged at the wrong address for ever.
        return dest.takeIf { it.hash.contentEquals(hash) }
    }

    private class Reply(val rttMs: Long, val proofHash: ByteArray?)

    /** The reply to one probe, or null when no proof came back in time. */
    private suspend fun probe(dest: Destination, timeoutSecs: Int): Reply? {
        val start = System.currentTimeMillis()
        // send() is a blocking call that can stall on a dead connection, hence the timeout.
        val receipt = withTimeoutOrNull(5_000L) {
            runCatching { Packet.create(dest, Random.nextBytes(16)).send() }.getOrNull()
        } ?: return null
        receipt.setTimeout(timeoutSecs.toDouble())
        while (System.currentTimeMillis() - start < timeoutSecs * 1000L) {
            if (receipt.status == PacketReceipt.DELIVERED) {
                return Reply(System.currentTimeMillis() - start, receipt.proofPacket?.packetHash)
            }
            delay(100L)
        }
        return null
    }
}
