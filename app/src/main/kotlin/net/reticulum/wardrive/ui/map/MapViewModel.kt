package net.reticulum.wardrive.ui.map

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.sample
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.StringReader
import java.net.URL
import org.json.JSONObject
import net.reticulum.wardrive.data.SettingsRepository
import net.reticulum.wardrive.data.local.WardriveSampleDao
import net.reticulum.wardrive.data.local.SOURCE_IMPORTED
import net.reticulum.wardrive.data.local.toEntity
import net.reticulum.wardrive.data.local.toModel
import net.reticulum.wardrive.export.ExportFormat
import net.reticulum.wardrive.export.SampleExporter
import net.reticulum.wardrive.export.SampleImporter
import net.reticulum.wardrive.data.model.LocationPoint
import net.reticulum.wardrive.data.model.SendMode
import net.reticulum.wardrive.data.model.WardriveSettings
import net.reticulum.wardrive.heatmap.HeatDirection
import net.reticulum.wardrive.offline.OfflineMapManager
import net.reticulum.wardrive.rns.SharedInstanceRpcClient
import net.reticulum.wardrive.session.DeviceState
import net.reticulum.wardrive.session.RnodeLink
import net.reticulum.wardrive.session.SessionPrerequisites
import net.reticulum.wardrive.heatmap.HeatCell
import net.reticulum.wardrive.heatmap.HeatmapGeoJson
import net.reticulum.wardrive.heatmap.HeatmapHitTest
import net.reticulum.wardrive.service.SentCounter
import net.reticulum.wardrive.heatmap.SessionVisibility
import net.reticulum.wardrive.data.local.HiddenSessionsRepository
import net.reticulum.wardrive.probe.ResponderStatus
import net.reticulum.wardrive.probe.withDownlink
import net.reticulum.wardrive.probe.ResponderStatusText
import net.reticulum.wardrive.rns.FirmwareResponderManager
import net.reticulum.wardrive.location.WardriveLocationTrackerFactory
import net.reticulum.wardrive.rns.PingStatus
import net.reticulum.wardrive.rns.RnsEvent
import net.reticulum.wardrive.rns.WardriveRnsManager
import net.reticulum.wardrive.service.WardriveForegroundService
import network.reticulum.Reticulum
import javax.inject.Inject

sealed class OverlayFetchStatus {
    data class Success(val direction: String, val count: Int) : OverlayFetchStatus()
    data class Failure(val direction: String) : OverlayFetchStatus()
}

enum class OverlayMode { OFF, UL, DL, BOTH }

/** Outcome of the pre-start check: either what is in the way, or "go ahead and confirm". */
sealed interface StartCheck {
    data class Blocked(val reasons: List<String>) : StartCheck
    data object Ready : StartCheck
}

/** The overlay's cells under a tap, per direction (null when that direction has none there or is not shown). */
data class SelectedSpot(val lat: Double, val lon: Double, val uplink: HeatCell?, val downlink: HeatCell?)

data class DataBounds(val minLat: Double, val minLon: Double, val maxLat: Double, val maxLon: Double)

sealed class PingPhase {
    data object Idle : PingPhase()
    data object Connecting : PingPhase()
    data object SendingAnnounce : PingPhase()
    data class FindingPath(val secondsRemaining: Int) : PingPhase()
    data class WaitingReply(val secondsRemaining: Int) : PingPhase()
    data object Success : PingPhase()
    data object Failure : PingPhase()
}

private fun PingStatus.toMapPingPhase(): PingPhase = when (this) {
    PingStatus.Idle -> PingPhase.Idle
    PingStatus.Connecting -> PingPhase.Connecting
    PingStatus.SendingAnnounce -> PingPhase.SendingAnnounce
    is PingStatus.FindingPath -> PingPhase.FindingPath(secondsRemaining)
    is PingStatus.WaitingReply -> PingPhase.WaitingReply(secondsRemaining)
    is PingStatus.Success -> PingPhase.Success
    is PingStatus.Failure -> PingPhase.Failure
}

private fun PingStatus.toResultText(): String? = when (this) {
    is PingStatus.Success -> "✅ $replyText"
    is PingStatus.Failure -> "⚠️ Ping failed: $reason"
    else -> null
}

data class MapUiState(
    val sessionActive: Boolean = false,
    /** The session is running but not transmitting (GPS and the shared-instance connection stay up). */
    val sessionPaused: Boolean = false,
    val sessionPoints: List<LocationPoint> = emptyList(),
    val probeRepliesReceived: Int = 0,
    val rnsConnected: Boolean = false,
    val rnsSharedInstance: Boolean = false,
    val botPathPending: Boolean = false,
    val settings: WardriveSettings = WardriveSettings(),
    val lastError: String? = null,
    val currentLocation: LocationPoint? = null,
    val overlayUlGeoJson: String? = null,
    val overlayDlGeoJson: String? = null,
    val overlayMode: OverlayMode = OverlayMode.OFF,
    /** Phone and RNode state a session depends on (see [SessionPrerequisites]). */
    val airplaneMode: Boolean = false,
    val bluetoothOn: Boolean = true,
    val rnodeLink: RnodeLink = RnodeLink.UNKNOWN,
    /** Result of the check run when Start Session is tapped: null when none is pending. */
    val startCheck: StartCheck? = null,
    /** The cells behind the two overlay layers, kept so a tap can be answered with the numbers. */
    val overlayUlCells: List<HeatCell> = emptyList(),
    val overlayDlCells: List<HeatCell> = emptyList(),
    /** The heatmap spot the user tapped, shown as a card and a ring on the map. */
    val selectedSpot: SelectedSpot? = null,
    /** The ruler is on: map taps place its two ends instead of picking heatmap spots. */
    val rulerActive: Boolean = false,
    val rulerPoints: List<RulerPoint> = emptyList(),
    /** One-shot result of the last import/export/clear, shown in a snackbar. */
    val dataMessage: String? = null,
    /** Where the last import put data; the map flies there once, then this is cleared. */
    val importBounds: DataBounds? = null,
    val overlayFetchStatus: OverlayFetchStatus? = null,
    val pingResult: String? = null,
    val pingPhase: PingPhase = PingPhase.Idle,
    /** Counts of packets sent and replies received this run; each increase starts one ring on the map. */
    val outgoingPings: Int = 0,
    val incomingPings: Int = 0,
    /** Live counters of a firmware-responder session. */
    val responderStatus: ResponderStatus = ResponderStatus(),
    /** Samples stored in the local database. */
    val localSampleCount: Int = 0,
    val nodeGeoJson: String? = null,
    val nodeStatus: net.reticulum.wardrive.nodeping.NodePingStatus = net.reticulum.wardrive.nodeping.NodePingStatus(),
    /** Whether a shared instance (Sideband/Columba) answers on the configured port; null until first checked. Only polled while no session runs. */
    val sharedInstanceAvailable: Boolean? = null,
) {
    /** The overlay button is useful with a bot map server, in firmware-responder mode, or once local samples exist. */
    val overlayAvailable: Boolean
        get() = settings.botMapUrl.isNotBlank() || settings.sendMode == SendMode.RESPONDER || localSampleCount > 0
}

@HiltViewModel
class MapViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val rnsManager: WardriveRnsManager,
    private val responderManager: FirmwareResponderManager,
    private val sampleDao: WardriveSampleDao,
    private val settingsRepository: SettingsRepository,
    private val hiddenSessions: HiddenSessionsRepository,
    private val offlineMaps: OfflineMapManager,
    private val deviceState: DeviceState,
    private val nodePinger: net.reticulum.wardrive.nodeping.NodePinger,
) : ViewModel() {

    /** Whether the phone has internet; the map falls back to a saved offline style when it does not. */
    val online: StateFlow<Boolean> = offlineMaps.online

    /** The saved offline style for [styleUrl] (a downloaded area), or null when none was downloaded. */
    fun offlineStyleFor(styleUrl: String): java.io.File? = offlineMaps.localStyleFor(styleUrl)

    private val _uiState = MutableStateFlow(MapUiState())
    val uiState: StateFlow<MapUiState> = _uiState.asStateFlow()

    private val locationTracker = WardriveLocationTrackerFactory.create(context)
    private var locationTrackingActive = false

    private var overlayUlPollJob: Job? = null
    private var overlayDlPollJob: Job? = null
    private var localOverlayJob: Job? = null
    private var lastOverlayUrl = ""
    private var lastOverlayMode = OverlayMode.OFF
    /** Set by an import: show the phone's own samples even when a bot map server is configured. */
    private var preferLocalOverlay = false

    init {
        settingsRepository.settings
            .onEach { settings ->
                _uiState.update { it.copy(settings = settings) }
                restartOverlayPolling(overlaySource(settings))
            }
            .launchIn(viewModelScope)

        // Hiding or showing a session on the Sessions tab redraws the overlay built from the phone's own samples.
        hiddenSessions.hidden
            .drop(1)
            .onEach {
                val mode = _uiState.value.overlayMode
                if (mode != OverlayMode.OFF && lastOverlayUrl == LOCAL_OVERLAY) withContext(Dispatchers.IO) { rebuildLocalOverlay(mode) }
            }
            .launchIn(viewModelScope)

        // The downlink of a reply arrives a moment after the reply itself, so merge it into the status.
        // The firmware responder never raises RnsEvent.BeaconSent or ProbeReply, so its rings on the map follow
        // the running totals instead, like the beep and vibration do.
        val sentCounter = SentCounter()
        val repliedCounter = SentCounter()
        combine(responderManager.status, responderManager.lastDownlink) { status, downlink -> status.withDownlink(downlink) }
            .onEach { status ->
                _uiState.update { it.copy(responderStatus = status) }
                if (sentCounter.advance(status.sent)) pulseOutgoing()
                if (repliedCounter.advance(status.replied)) pulseIncoming()
            }
            .launchIn(viewModelScope)

        sampleDao.observeNodePings()
            .onEach { rows ->
                val json = net.reticulum.wardrive.nodeping.NodePingGeoJson.build(rows)
                _uiState.update { it.copy(nodeGeoJson = json) }
            }
            .launchIn(viewModelScope)

        nodePinger.status
            .onEach { status -> _uiState.update { it.copy(nodeStatus = status) } }
            .launchIn(viewModelScope)

        sampleDao.observeCount()
            .onEach { count -> _uiState.update { it.copy(localSampleCount = count) } }
            .launchIn(viewModelScope)

        // Between sessions the app has no RNS connection of its own, so check whether a shared
        // instance is reachable instead. During a session the live connection state is used.
        viewModelScope.launch(Dispatchers.IO) {
            while (true) {
                val state = _uiState.value
                if (!state.sessionActive) {
                    val up = runCatching { Reticulum.isSharedInstanceRunning(state.settings.sharedInstancePort) }.getOrDefault(false)
                    _uiState.update { it.copy(sharedInstanceAvailable = up) }
                }
                delay(SHARED_INSTANCE_CHECK_MS)
            }
        }

        rnsManager.connected
            .onEach { connected -> _uiState.update { it.copy(rnsConnected = connected) } }
            .launchIn(viewModelScope)

        deviceState.airplaneMode.onEach { on -> _uiState.update { it.copy(airplaneMode = on) } }.launchIn(viewModelScope)
        deviceState.bluetoothOn.onEach { on -> _uiState.update { it.copy(bluetoothOn = on) } }.launchIn(viewModelScope)

        // Flight mode and Bluetooth arrive as events (DeviceState); the RNode behind Sideband has no push
        // signal, so it is the one thing polled. Only possible with the RPC key; without it the state stays
        // unknown, which never blocks a session.
        viewModelScope.launch(Dispatchers.IO) {
            while (true) {
                val link = queryRnodeLink()
                if (link != _uiState.value.rnodeLink) android.util.Log.d("SessionState", "rnode=$link")
                _uiState.update { it.copy(rnodeLink = link) }
                delay(RNODE_CHECK_MS)
            }
        }

        rnsManager.sharedInstance
            .onEach { shared -> _uiState.update { it.copy(rnsSharedInstance = shared) } }
            .launchIn(viewModelScope)

        rnsManager.pathPending
            .onEach { pending -> _uiState.update { it.copy(botPathPending = pending) } }
            .launchIn(viewModelScope)

        WardriveForegroundService.isPaused
            .onEach { paused -> _uiState.update { it.copy(sessionPaused = paused) } }
            .launchIn(viewModelScope)

        // Single source of truth for session state — reflects the foreground service's actual
        // lifecycle, so stopping from the notification's own action keeps this in sync too.
        WardriveForegroundService.isRunning
            .onEach { running ->
                _uiState.update { state ->
                    if (!running && state.sessionActive) {
                        state.copy(sessionActive = false, sessionPoints = emptyList(), probeRepliesReceived = 0)
                    } else {
                        state.copy(sessionActive = running)
                    }
                }
            }
            .launchIn(viewModelScope)

        // Shared with the Bots screen — pinging a bot from either screen updates both.
        // Only reflected here when it's for the currently effective bot; a ping for some
        // other hash (e.g. started from the Bots screen for a non-active node) is ignored
        // so it doesn't hijack this screen's Ping button.
        rnsManager.pingSession
            .onEach { session ->
                val effectiveHash = _uiState.value.settings.effectiveBotHashes().firstOrNull()
                when {
                    session.hash == null -> _uiState.update { it.copy(pingPhase = PingPhase.Idle, pingResult = null) }
                    session.hash == effectiveHash -> _uiState.update {
                        it.copy(pingPhase = session.status.toMapPingPhase(), pingResult = session.status.toResultText())
                    }
                }
            }
            .launchIn(viewModelScope)

        rnsManager.events
            .onEach { event ->
                when (event) {
                    is RnsEvent.BeaconSent -> {
                        _uiState.update { state -> state.copy(sessionPoints = state.sessionPoints + LocationPoint(event.lat, event.lon)) }
                        pulseOutgoing()
                    }
                    is RnsEvent.ProbeReply -> {
                        _uiState.update { it.copy(probeRepliesReceived = it.probeRepliesReceived + 1) }
                        pulseIncoming()
                    }
                    is RnsEvent.BotResponse -> pulseIncoming()
                    is RnsEvent.Error -> _uiState.update { it.copy(lastError = event.message) }
                    else -> Unit
                }
            }
            .launchIn(viewModelScope)

        // Autoconnect to RNS (and Columba's shared instance, if reachable) as soon as the
        // app opens, rather than waiting for the user to start a session or send a ping.
        // No-op if already started; WardriveRnsManager retries in the background if the
        // shared instance isn't up yet.
        viewModelScope.launch(Dispatchers.IO) {
            rnsManager.start(settingsRepository.settings.first())
        }

        startPassiveLocationTracking()
    }

    fun startPassiveLocationTracking() {
        if (locationTrackingActive) return
        try {
            locationTracker.requestLocationUpdates(
                highAccuracy = false,
                intervalMs = 5_000L,
                minUpdateIntervalMs = 2_000L,
            ) { lat, lon ->
                _uiState.update { it.copy(currentLocation = LocationPoint(lat, lon)) }
            }
            locationTrackingActive = true
        } catch (_: SecurityException) {
            // Called again from toggleSession() once permissions are granted
        }
    }

    override fun onCleared() {
        locationTracker.removeLocationUpdates()
        super.onCleared()
    }

    private fun queryRnodeLink(): RnodeLink {
        val settings = _uiState.value.settings
        val key = settings.sharedInstanceRpcKey.trim().takeIf { it.isNotEmpty() }
            ?.let { runCatching { it.hexToByteArray() }.getOrNull() } ?: return RnodeLink.UNKNOWN
        return runCatching {
            SessionPrerequisites.rnodeLinkFrom(SharedInstanceRpcClient.queryInterfaceStats("127.0.0.1", settings.sharedInstanceRpcPort, key))
        }.getOrDefault(RnodeLink.UNKNOWN)
    }

    /**
     * Called when Start Session is tapped: re-reads Flight mode, Bluetooth and the RNode right now (the
     * values shown may be a few seconds old) and reports what, if anything, is in the way.
     */
    fun checkStart() {
        viewModelScope.launch(Dispatchers.IO) {
            deviceState.refresh()
            val link = queryRnodeLink()
            // Node ping works with a radio on a USB cable, so Bluetooth is not required for it.
            val bluetoothOk = deviceState.bluetoothOn.value || _uiState.value.settings.sendMode == SendMode.NODE
            val prerequisites = SessionPrerequisites(deviceState.airplaneMode.value, bluetoothOk, link)
            _uiState.update {
                it.copy(
                    airplaneMode = prerequisites.airplaneMode, bluetoothOn = prerequisites.bluetoothOn, rnodeLink = link,
                    startCheck = if (prerequisites.ready) StartCheck.Ready else StartCheck.Blocked(prerequisites.blockers()),
                )
            }
        }
    }

    fun clearStartCheck() {
        _uiState.update { it.copy(startCheck = null) }
    }

    fun toggleSession() {
        val active = _uiState.value.sessionActive
        if (active) {
            WardriveForegroundService.stop(context)
        } else {
            // The Start button runs checkStart() first; this keeps any other caller from starting in Flight mode.
            deviceState.refresh()
            if (deviceState.airplaneMode.value) {
                _uiState.update { it.copy(lastError = "Flight mode is on: turn it off to start a session") }
                return
            }
            startPassiveLocationTracking()
            WardriveForegroundService.start(context)
            _uiState.update { it.copy(lastError = null) }
        }
    }

    fun togglePause() {
        if (_uiState.value.sessionActive) WardriveForegroundService.togglePause(context)
    }

    fun sendNow() {
        // Firmware responder mode: an immediate probe, allowed while paused. The engine checks the
        // position itself, so the legacy "current location" check below does not apply.
        if (_uiState.value.settings.sendMode == SendMode.RESPONDER) {
            val message = ResponderStatusText.manualProbeMessage(responderManager.sendNow())
            if (message != null) _uiState.update { it.copy(lastError = message) }
            return
        }
        if (_uiState.value.settings.sendMode == SendMode.NODE && !_uiState.value.sessionActive) {
            if (!net.reticulum.wardrive.permissions.RequiredPermissions.hasLocation(context)) {
                _uiState.update { it.copy(lastError = "Allow location first") }
                return
            }
            startPassiveLocationTracking()
            WardriveForegroundService.singlePing(context)
            return
        }
        val location = _uiState.value.currentLocation ?: run {
            _uiState.update { it.copy(lastError = "No location fix yet") }
            return
        }
        val settings = _uiState.value.settings
        viewModelScope.launch(Dispatchers.IO) {
            if (settings.sendMode == SendMode.NODE) {
                if (_uiState.value.sessionActive) {
                    nodePinger.ping(location.lat, location.lon, settings.pingTimeoutSecs, 0, force = true, manualTap = true)
                }
                return@launch
            }
            rnsManager.sendBeacon(location.lat, location.lon, settings, forceOverride = true)
        }
    }

    fun clearError() {
        _uiState.update { it.copy(lastError = null) }
    }

    /**
     * Pings the currently effective bot. Delegates to [WardriveRnsManager.pingBot] — the
     * [MapUiState] ping fields above are just a reactive view of
     * [WardriveRnsManager.pingSession], so this (and its result) is visible on the Bots
     * screen too. Tapping again while a result is showing dismisses it instead of
     * re-pinging (matches the button's prior toggle behavior).
     */
    fun pingBot() {
        val settings = _uiState.value.settings
        val botHashHex = settings.effectiveBotHashes().firstOrNull()
        if (botHashHex == null) {
            _uiState.update { it.copy(lastError = "No bot hash configured") }
            return
        }
        when (_uiState.value.pingPhase) {
            PingPhase.Success, PingPhase.Failure -> {
                rnsManager.clearPingSession()
                return
            }
            PingPhase.Idle -> rnsManager.pingBot(settings, botHashHex)
            else -> return
        }
    }

    fun clearPingResult() {
        _uiState.update { it.copy(pingResult = null) }
    }

    /** One ring goes out from the position marker: our packet has just left. */
    private fun pulseOutgoing() = _uiState.update { it.copy(outgoingPings = it.outgoingPings + 1) }

    /** A second, differently coloured ring: a reply has just come in. */
    private fun pulseIncoming() = _uiState.update { it.copy(incomingPings = it.incomingPings + 1) }

    fun setOverlayMode(mode: OverlayMode) {
        _uiState.update { it.copy(overlayMode = mode, selectedSpot = null) }
        restartOverlayPolling(overlaySource(_uiState.value.settings))
    }

    fun cycleOverlay() {
        _uiState.update {
            it.copy(selectedSpot = null, overlayMode = when (it.overlayMode) {
                OverlayMode.OFF  -> OverlayMode.UL
                OverlayMode.UL   -> OverlayMode.DL
                OverlayMode.DL   -> OverlayMode.BOTH
                OverlayMode.BOTH -> OverlayMode.OFF
            })
        }
        restartOverlayPolling(overlaySource(_uiState.value.settings))
    }

    fun clearOverlayStatus() {
        _uiState.update { it.copy(overlayFetchStatus = null) }
    }

    private fun restartOverlayPolling(url: String) {
        val mode = _uiState.value.overlayMode
        if (url == lastOverlayUrl && mode == lastOverlayMode) return
        lastOverlayUrl = url
        lastOverlayMode = mode
        overlayUlPollJob?.cancel()
        overlayDlPollJob?.cancel()
        localOverlayJob?.cancel()
        if (url == LOCAL_OVERLAY) {
            if (mode != OverlayMode.OFF) startLocalOverlay(mode)
            return
        }
        if (url.isBlank() || mode == OverlayMode.OFF) {
            return
        }
        if (mode == OverlayMode.UL || mode == OverlayMode.BOTH) {
            overlayUlPollJob = viewModelScope.launch(Dispatchers.IO) {
                while (true) {
                    fetchOverlay(url, "up")
                    delay(30_000L)
                }
            }
        }
        if (mode == OverlayMode.DL || mode == OverlayMode.BOTH) {
            overlayDlPollJob = viewModelScope.launch(Dispatchers.IO) {
                while (true) {
                    fetchOverlay(url, "down")
                    delay(30_000L)
                }
            }
        }
    }

    /**
     * Where the overlay comes from: the phone's own samples when there is no bot map server (or in
     * firmware-responder mode, where no bot is involved), otherwise the server at [WardriveSettings.botMapUrl].
     */
    private fun overlaySource(settings: WardriveSettings): String =
        if (preferLocalOverlay || settings.sendMode == SendMode.RESPONDER || settings.botMapUrl.isBlank()) LOCAL_OVERLAY else settings.botMapUrl

    /** Builds the first overlay right away, then refreshes it every few seconds while new samples arrive. */
    @OptIn(FlowPreview::class)
    private fun startLocalOverlay(mode: OverlayMode) {
        localOverlayJob = viewModelScope.launch(Dispatchers.IO) {
            rebuildLocalOverlay(mode)
            // sample(), not debounce(): during a session a new row lands every second, and debounce
            // would wait for a quiet period that never comes. Also bounds the rebuild cost.
            sampleDao.observeCount().drop(1).sample(LOCAL_OVERLAY_REFRESH_MS).collect { rebuildLocalOverlay(mode) }
        }
    }

    private suspend fun rebuildLocalOverlay(mode: OverlayMode) {
        // Node pings have no signal strength and are drawn as their own dots, not in the heatmap.
        val samples = SessionVisibility.visible(sampleDao.all(), hiddenSessions.hidden.first()).filter { it.net == 0 }.map { it.toModel() }
        val ul = if (mode == OverlayMode.UL || mode == OverlayMode.BOTH) HeatmapGeoJson.build(samples, HeatDirection.UPLINK) else null
        val dl = if (mode == OverlayMode.DL || mode == OverlayMode.BOTH) HeatmapGeoJson.build(samples, HeatDirection.DOWNLINK) else null
        _uiState.update {
            it.copy(
                overlayUlGeoJson = ul?.geoJson ?: it.overlayUlGeoJson,
                overlayDlGeoJson = dl?.geoJson ?: it.overlayDlGeoJson,
                overlayUlCells = ul?.cells ?: it.overlayUlCells,
                overlayDlCells = dl?.cells ?: it.overlayDlCells,
                // A refresh can move or remove the tapped cell; drop a selection that no longer exists.
                selectedSpot = it.selectedSpot?.takeIf { _ -> samples.isNotEmpty() },
            )
        }
    }

    private fun fetchOverlay(url: String, direction: String) {
        try {
            val conn = URL("$url/api/geojson?direction=$direction").openConnection()
            conn.connectTimeout = 5_000
            conn.readTimeout = 10_000
            val json = conn.getInputStream().bufferedReader().readText()
            val count = runCatching { JSONObject(json).getJSONArray("features").length() }.getOrDefault(0)
            val cells = HeatmapHitTest.cellsFromGeoJson(json)
            _uiState.update {
                if (direction == "down")
                    it.copy(overlayDlGeoJson = json, overlayDlCells = cells, overlayFetchStatus = OverlayFetchStatus.Success("down", count))
                else
                    it.copy(overlayUlGeoJson = json, overlayUlCells = cells, overlayFetchStatus = OverlayFetchStatus.Success("up", count))
            }
        } catch (_: Exception) {
            _uiState.update { it.copy(overlayFetchStatus = OverlayFetchStatus.Failure(direction)) }
        }
    }

    // ── tapping the heatmap ────────────────────────────────────────────────

    /** Answers a map tap with the overlay cell(s) near it, or clears the selection when there are none. */
    fun onMapTap(lat: Double, lon: Double, radiusMeters: Double) {
        val st = _uiState.value
        if (st.rulerActive) {
            _uiState.update { it.copy(rulerPoints = Ruler.withTap(it.rulerPoints, RulerPoint(lat, lon)), selectedSpot = null) }
            return
        }
        val showUl = st.overlayMode == OverlayMode.UL || st.overlayMode == OverlayMode.BOTH
        val showDl = st.overlayMode == OverlayMode.DL || st.overlayMode == OverlayMode.BOTH
        val ul = if (showUl) HeatmapHitTest.nearest(st.overlayUlCells, lat, lon, radiusMeters) else null
        val dl = if (showDl) HeatmapHitTest.nearest(st.overlayDlCells, lat, lon, radiusMeters) else null
        val anchor = ul ?: dl
        _uiState.update { it.copy(selectedSpot = anchor?.let { c -> SelectedSpot(c.lat, c.lon, ul, dl) }) }
    }

    /** Turns the ruler on or off; turning it off removes the measurement. */
    fun toggleRuler() {
        _uiState.update { it.copy(rulerActive = !it.rulerActive, rulerPoints = emptyList(), selectedSpot = null) }
    }

    /** Starts the measurement over without turning the ruler off. */
    fun clearRuler() {
        _uiState.update { it.copy(rulerPoints = emptyList()) }
    }

    fun clearSelectedSpot() {
        _uiState.update { it.copy(selectedSpot = null) }
    }

    // ── local data: import / export / clear ────────────────────────────────

    /** Writes every stored sample to [uri] (chosen through the system file picker). */
    fun exportSamples(format: ExportFormat, uri: Uri) {
        viewModelScope.launch {
            val message = withContext(Dispatchers.IO) {
                runCatching {
                    val samples = sampleDao.all().map { it.toModel() }
                    val stream = context.contentResolver.openOutputStream(uri) ?: error("could not open the chosen file")
                    stream.bufferedWriter().use { SampleExporter.write(format, samples, it) }
                    "Exported ${samples.size} samples as ${format.label}"
                }.getOrElse { "Export failed: ${it.message}" }
            }
            _uiState.update { it.copy(dataMessage = message) }
        }
    }

    /**
     * Merges the samples of a GeoJSON / CSV / GPX file into the database. Duplicates (same session, seq
     * and responder, which includes unanswered probes) are skipped, so importing a file twice is harmless.
     */
    fun importSamples(uri: Uri) {
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) { runCatching { doImport(uri) } }
            result.onSuccess { outcome ->
                _uiState.update {
                    it.copy(
                        dataMessage = outcome.message,
                        importBounds = outcome.bounds,
                        overlayMode = if (outcome.bounds != null && it.overlayMode == OverlayMode.OFF) outcome.suggestedMode else it.overlayMode,
                    )
                }
                if (outcome.bounds != null) showLocalData()
            }.onFailure { e ->
                _uiState.update { it.copy(dataMessage = "Import failed: ${e.message ?: e.javaClass.simpleName}") }
            }
        }
    }

    private class ImportOutcome(val message: String, val bounds: DataBounds?, val suggestedMode: OverlayMode)

    private suspend fun doImport(uri: Uri): ImportOutcome {
        val resolver = context.contentResolver
        var name: String? = null
        var size = 0L
        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
            if (c.moveToFirst()) {
                name = c.getString(0)
                size = c.getLong(1)
            }
        }
        val text = resolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() } ?: error("could not open the chosen file")
        val format = SampleImporter.detectFormat(name, text.take(256)) ?: error("not a GeoJSON, CSV or GPX file")
        val parsed = SampleImporter.parse(format, StringReader(text), fallbackSession = "$name:$size".hashCode())

        // Replied rows are deduplicated by the unique index; unanswered ones (no responder) need a check here.
        val seenInFile = HashSet<Pair<Int, Int>>()
        val fresh = parsed.samples.filter { s ->
            s.replied || (seenInFile.add(s.session to s.seq) && !sampleDao.unansweredExists(s.session, s.seq))
        }
        var inserted = 0
        for (chunk in fresh.chunked(500)) {
            inserted += sampleDao.insertAll(chunk.map { it.toEntity(SOURCE_IMPORTED) }).count { it >= 0 }
        }
        val duplicates = parsed.samples.size - inserted
        val message = buildString {
            append("Imported $inserted samples from ${format.label}")
            if (duplicates > 0) append(", skipped $duplicates duplicates")
            if (parsed.unreadable > 0) append(", ${parsed.unreadable} unreadable")
        }
        val bounds = parsed.samples.takeIf { it.isNotEmpty() }?.let { l ->
            DataBounds(l.minOf { it.lat }, l.minOf { it.lon }, l.maxOf { it.lat }, l.maxOf { it.lon })
        }
        val mode = if (parsed.samples.any { it.ulRssiDbm != null || !it.replied } || parsed.samples.none { it.dlRssiDbm != null }) OverlayMode.UL else OverlayMode.DL
        return ImportOutcome(message, bounds, mode)
    }

    /** Switches the overlay to the phone's own samples (even if a bot map server is set) and redraws it. */
    private fun showLocalData() {
        preferLocalOverlay = true
        restartOverlayPolling(overlaySource(_uiState.value.settings))
    }

    fun clearSamples() {
        viewModelScope.launch {
            val count = _uiState.value.localSampleCount
            withContext(Dispatchers.IO) {
                sampleDao.deleteAll()
                val mode = _uiState.value.overlayMode
                if (mode != OverlayMode.OFF && lastOverlayUrl == LOCAL_OVERLAY) rebuildLocalOverlay(mode)
            }
            _uiState.update { it.copy(dataMessage = "Cleared $count samples", selectedSpot = null) }
        }
    }

    fun clearDataMessage() {
        _uiState.update { it.copy(dataMessage = null) }
    }

    fun clearImportBounds() {
        _uiState.update { it.copy(importBounds = null) }
    }

    private companion object {
        const val LOCAL_OVERLAY = "local:"
        const val LOCAL_OVERLAY_REFRESH_MS = 5_000L
        const val SHARED_INSTANCE_CHECK_MS = 5_000L
        const val RNODE_CHECK_MS = 5_000L
    }
}
