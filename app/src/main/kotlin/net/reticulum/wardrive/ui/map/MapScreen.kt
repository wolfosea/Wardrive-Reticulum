package net.reticulum.wardrive.ui.map

import androidx.compose.material.icons.filled.Straighten
import androidx.compose.material.icons.filled.Info
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.clickable
import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CellTower
import androidx.compose.material.icons.filled.Hub
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Storage
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import net.reticulum.wardrive.export.ExportFormat
import net.reticulum.wardrive.session.SessionPrerequisites
import net.reticulum.wardrive.export.SampleExporter
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import kotlinx.coroutines.delay
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberUpdatedState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import net.reticulum.wardrive.data.model.MapStyles
import net.reticulum.wardrive.util.MiniJson
import androidx.compose.runtime.setValue
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.ui.Alignment
import net.reticulum.wardrive.R
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.hilt.navigation.compose.hiltViewModel
import net.reticulum.wardrive.data.model.LocationPoint
import net.reticulum.wardrive.data.model.ThemeMode
import net.reticulum.wardrive.location.WardriveLocationTrackerFactory
import net.reticulum.wardrive.permissions.RequiredPermissions
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.location.LocationComponentActivationOptions
import org.maplibre.android.gestures.MoveGestureDetector
import org.maplibre.android.gestures.RotateGestureDetector
import org.maplibre.android.location.LocationComponentOptions
import org.maplibre.android.location.OnCameraTrackingChangedListener
import org.maplibre.android.location.modes.CameraMode
import org.maplibre.android.location.modes.RenderMode
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.expressions.Expression
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.FillLayer
import org.maplibre.android.style.layers.HeatmapLayer
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.LineString
import org.maplibre.geojson.Point

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MapScreen(
    onOpenSessions: () -> Unit = {},
    viewModel: MapViewModel = hiltViewModel(),
    /** Height of the see-through bottom menu, which the map runs underneath. */
    bottomInset: androidx.compose.ui.unit.Dp = 0.dp,
) {
    val uiState by viewModel.uiState.collectAsState()
    val snackbarHostState = remember { SnackbarHostState() }
    val context = LocalContext.current
    val startReady = SessionPrerequisites(uiState.airplaneMode, uiState.bluetoothOn, uiState.rnodeLink).ready
    var showDataMenu by remember { mutableStateOf(false) }
    var confirmClear by remember { mutableStateOf(false) }
    val exportLaunchers = ExportFormat.entries.associateWith { format ->
        rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(format.mimeType)) { uri ->
            if (uri != null) viewModel.exportSamples(format, uri)
        }
    }
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        if (grants.values.all { it }) {
            viewModel.startPassiveLocationTracking()
            viewModel.toggleSession()
        }
    }

    // Starting first checks Flight mode, Bluetooth and the RNode; if something is in the way, say what.
    (uiState.startCheck as? StartCheck.Blocked)?.let { blocked ->
        AlertDialog(
            onDismissRequest = viewModel::clearStartCheck,
            title = { Text("Can't start a session yet") },
            text = { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { blocked.reasons.forEach { Text("• $it") } } },
            confirmButton = { TextButton(onClick = viewModel::clearStartCheck) { Text("OK") } },
        )
    }

    // Start and Stop act at once; only something in the way of starting gets a message.
    LaunchedEffect(uiState.startCheck) {
        if (uiState.startCheck is StartCheck.Ready) {
            viewModel.clearStartCheck()
            permissionLauncher.launch(RequiredPermissions.location)
        }
    }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("Clear Local Data?") },
            text = { Text("This permanently removes ${uiState.localSampleCount} samples from this phone. Export them first if you want to keep them. Tiles on the public map stay.") },
            confirmButton = {
                TextButton(onClick = { confirmClear = false; viewModel.clearSamples() }) {
                    Text("Clear", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("Cancel") } },
        )
    }

    LaunchedEffect(uiState.dataMessage) {
        uiState.dataMessage?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.clearDataMessage()
        }
    }

    LaunchedEffect(uiState.lastError) {
        uiState.lastError?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.clearError()
        }
    }

    LaunchedEffect(uiState.pingResult) {
        uiState.pingResult?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.clearPingResult()
        }
    }

    var mapLibreMap by remember { mutableStateOf<MapLibreMap?>(null) }

    // Navigator mode: the camera follows the position and turns with the direction of travel. A swipe or a rotate

    // pulls the map out of it, which turns the (green) center button off again.

    var following by remember { mutableStateOf(false) }
    var showOverlaySheet by remember { mutableStateOf(false) }
    var metersPerPixel by remember { mutableStateOf(1.0) }
    // Bumped on every camera move, so things pinned to map points (the ruler label) are placed again.
    var cameraTick by remember { mutableStateOf(0) }
    val overlaySheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    val systemDark = isSystemInDarkTheme()
    val appDark = when (uiState.settings.themeMode) {
        ThemeMode.DARK -> true
        ThemeMode.LIGHT -> false
        ThemeMode.SYSTEM -> systemDark
    }
    val nodeViewModel: net.reticulum.wardrive.nodeping.NodePingViewModel = androidx.hilt.navigation.compose.hiltViewModel()
    val nodeSettings by nodeViewModel.settings.collectAsState()
    net.reticulum.wardrive.nodeping.PublicMapDialog(nodeViewModel)
    val darkTheme = when (nodeSettings?.mapLook) {
        net.reticulum.wardrive.nodeping.MapLook.DARK -> true
        net.reticulum.wardrive.nodeping.MapLook.LIGHT -> false
        else -> appDark
    }
    // Theme-following presets (OpenFreeMap, rns.moscow Light/Dark) pick their light or dark half; the rest are shown as chosen.
    val effectiveStyleUrl = MapStyles.forTheme(uiState.settings.mapStyleUrl, darkTheme)

    // With no internet, show the saved style of a downloaded area (if any) instead of a blank map.
    val online by viewModel.online.collectAsState()
    val offlineStyleFile = if (!online) viewModel.offlineStyleFor(effectiveStyleUrl) else null

    LaunchedEffect(uiState.overlayFetchStatus) {
        if (uiState.overlayFetchStatus is OverlayFetchStatus.Success) {
            delay(3_000L)
            viewModel.clearOverlayStatus()
        }
    }
    val overlayFlashing = uiState.overlayFetchStatus is OverlayFetchStatus.Success
    val overlayFlashTransition = rememberInfiniteTransition(label = "overlay-flash")
    val overlayBorderAlpha by overlayFlashTransition.animateFloat(
        initialValue = 1f,
        targetValue = 0.15f,
        animationSpec = infiniteRepeatable(
            animation = tween(450, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "overlay-border-alpha",
    )

    val dataMenu: @Composable () -> Unit = {
                DropdownMenu(expanded = showDataMenu, onDismissRequest = { showDataMenu = false }) {
                    DropdownMenuItem(
                        text = { Text("Local Data · ${uiState.localSampleCount} samples", fontWeight = FontWeight.SemiBold) },
                        onClick = {},
                        enabled = false,
                    )
                    HorizontalDivider()
                    ExportFormat.entries.forEach { format ->
                        DropdownMenuItem(
                            text = { Text("Export as ${format.label}") },
                            enabled = uiState.localSampleCount > 0,
                            onClick = {
                                showDataMenu = false
                                exportLaunchers.getValue(format).launch(SampleExporter.fileName(format, System.currentTimeMillis()))
                            },
                        )
                    }
                    DropdownMenuItem(
                        text = { Text("Sessions…") },
                        onClick = { showDataMenu = false; onOpenSessions() },
                    )
                    HorizontalDivider()
                    DropdownMenuItem(
                        // An explicit colour overrides the menu's own disabled tint, so grey it out by hand when there is nothing to clear.
                        text = {
                            Text(
                                "Clear Local Data",
                                color = if (uiState.localSampleCount > 0) MaterialTheme.colorScheme.error
                                else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f),
                            )
                        },
                        enabled = uiState.localSampleCount > 0,
                        onClick = { showDataMenu = false; confirmClear = true },
                    )
                }
    }

    val nodeMode = uiState.settings.sendMode == net.reticulum.wardrive.data.model.SendMode.NODE
    val hud: net.reticulum.wardrive.nodeping.HudViewModel = androidx.hilt.navigation.compose.hiltViewModel()
    val rmapGeoJson by hud.geoJson.collectAsState()
    val uploaded by hud.uploaded.collectAsState()
    val uploadNote by hud.uploadNote.collectAsState()
    val battery by hud.battery.collectAsState()
    val internetOn by hud.internetOn.collectAsState()
    var showNodes by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(true) }
    var detail by remember { mutableStateOf<net.reticulum.wardrive.nodeping.MapDetail?>(null) }
    val pingGeoJson by hud.pingGeoJson.collectAsState()
    var showLegend by remember { mutableStateOf(false) }

    Box(modifier = Modifier.fillMaxSize()) {
        MapLibreMapView(
            styleUrl = effectiveStyleUrl,
            offlineStyleFile = offlineStyleFile,
            points = uiState.sessionPoints,
            sessionActive = uiState.sessionActive,
            outgoingPings = uiState.outgoingPings,
            incomingPings = uiState.incomingPings,
            nodeGeoJson = pingGeoJson,
            rmapGeoJson = if (showNodes) rmapGeoJson else EMPTY_FEATURES,
            overlayUlGeoJson = uiState.overlayUlGeoJson,
            overlayDlGeoJson = uiState.overlayDlGeoJson,
            overlayMode = uiState.overlayMode,
            selectedSpot = uiState.selectedSpot,
            rulerPoints = uiState.rulerPoints,
            darkTheme = darkTheme,
            onMapTap = { lat, lon, radius ->
                detail = if (!nodeMode || uiState.rulerActive) null else hud.detailAt(lat, lon, radius, showNodes)
                if (detail == null) viewModel.onMapTap(lat, lon, radius)
            },
            following = following,
            onFollowingChanged = { following = it },
            onMapReady = { mapLibreMap = it },
            onMetersPerPixelChanged = { metersPerPixel = it; cameraTick++ },
            modifier = Modifier.fillMaxSize(),
        )

        Box(Modifier.fillMaxSize().padding(bottom = bottomInset)) {
        if (uiState.rulerActive && uiState.rulerPoints.size == 2) {
            val map = mapLibreMap
            if (map != null) {
                @Suppress("UNUSED_EXPRESSION") cameraTick
                val a = map.projection.toScreenLocation(LatLng(uiState.rulerPoints[0].lat, uiState.rulerPoints[0].lon))
                val b = map.projection.toScreenLocation(LatLng(uiState.rulerPoints[1].lat, uiState.rulerPoints[1].lon))
                val lift = with(LocalDensity.current) { 14.dp.toPx() }
                RulerDistanceLabel(
                    text = Ruler.format(Ruler.distanceMeters(uiState.rulerPoints[0], uiState.rulerPoints[1])),
                    placement = Ruler.labelPlacement(a.x, a.y, b.x, b.y, lift),
                )
            }
        }

        // Fly to freshly imported data once.
        LaunchedEffect(uiState.importBounds, mapLibreMap) {
            val b = uiState.importBounds ?: return@LaunchedEffect
            val map = mapLibreMap ?: return@LaunchedEffect
            val camera = if (b.minLat == b.maxLat && b.minLon == b.maxLon) {
                CameraUpdateFactory.newLatLngZoom(LatLng(b.minLat, b.minLon), 15.0)
            } else {
                CameraUpdateFactory.newLatLngBounds(
                    org.maplibre.android.geometry.LatLngBounds.Builder().include(LatLng(b.minLat, b.minLon)).include(LatLng(b.maxLat, b.maxLon)).build(),
                    120,
                )
            }
            map.animateCamera(camera)
            viewModel.clearImportBounds()
        }

        if (nodeMode) {
            Column(
                modifier = Modifier.align(Alignment.TopStart).fillMaxWidth().padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                val node = uiState.nodeStatus
                HudCounters(
                    status = node,
                    uploaded = uploaded,
                    battery = battery,
                    connection = rnsStatus(
                        uiState.sessionActive, uiState.rnsConnected, uiState.rnsSharedInstance, uiState.sharedInstanceAvailable,
                    ).label,
                )
                HudRadios(node, Modifier.align(Alignment.End))
                if (uiState.rulerActive) RulerCard(points = uiState.rulerPoints, onReset = viewModel::clearRuler)
            }

            detail?.let { shownDetail ->
                AlertDialog(
                    onDismissRequest = { detail = null },
                    title = { Text(shownDetail.title) },
                    text = {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            shownDetail.lines.forEach { Text(it) }
                        }
                    },
                    confirmButton = { TextButton(onClick = { detail = null }) { Text("Close") } },
                    dismissButton = {
                        shownDetail.dotId?.let { id ->
                            TextButton(onClick = { hud.deleteDot(id); detail = null }) {
                                Text("Delete this dot", color = MaterialTheme.colorScheme.error)
                            }
                        }
                    },
                )
            }

            Column(
                modifier = Modifier.align(Alignment.CenterEnd).padding(end = 8.dp)
                    .clip(RoundedCornerShape(14.dp)).background(HudPanel),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                HudIcon(Icons.Default.MyLocation, "Follow my location", following) {
                    if (following) following = false else if (uiState.currentLocation != null) following = true
                }
                HudIcon(Icons.Default.Hub, "Show repeaters from rmap.world", showNodes) {
                    showNodes = !showNodes
                    val count = hud.nodes.value.size
                    android.widget.Toast.makeText(
                        context,
                        when {
                            !showNodes -> "Repeaters hidden"
                            count == 0 -> "Repeaters not loaded yet. Check the phone's internet"
                            else -> "Showing $count nodes from rmap.world. Zoom out to see them"
                        },
                        android.widget.Toast.LENGTH_SHORT,
                    ).show()
                }
                HudIcon(
                    Icons.Default.Straighten, "Ruler", uiState.rulerActive, viewModel::toggleRuler,
                )
                Box {
                    HudIcon(Icons.Default.Storage, "Local data") { showDataMenu = true }
                    dataMenu()
                }
                HudIcon(Icons.Default.Info, "What the colours mean") { showLegend = true }
                HudIcon(Icons.Default.Add, "Zoom in") { mapLibreMap?.let { zoomBy(it, +1.0, following) } }
                HudIcon(Icons.Default.Remove, "Zoom out") { mapLibreMap?.let { zoomBy(it, -1.0, following) } }
            }

            HudBottomBar(
                note = uploadNote,
                sessionActive = uiState.sessionActive,
                autoPing = nodeSettings?.autoPing ?: true,
                autoPingSecs = nodeSettings?.everySecs ?: 30,
                nextPingAtMs = uiState.nodeStatus.nextPingAtMs,
                pingedAtMs = uiState.nodeStatus.pingedAtMs,
                waitingToMove = uiState.nodeStatus.waitingToMove,
                internetConfirmedOff = nodeSettings?.internetOff == true,
                internetDetected = internetOn,
                onInternetToggle = {
                    val off = nodeSettings?.internetOff == true
                    nodeViewModel.save { setInternetOff(!off) }
                },
                onPing = viewModel::sendNow,
                onMode = { pingMode ->
                    val current = nodeSettings?.autoPing ?: true
                    if (uiState.sessionActive && current == pingMode) {
                        viewModel.toggleSession()
                    } else {
                        nodeViewModel.save { setAutoPing(pingMode) }
                        if (!uiState.sessionActive) viewModel.checkStart()
                    }
                },
                modifier = Modifier.align(Alignment.BottomCenter),
            )

            if (showLegend) {
                AlertDialog(
                    onDismissRequest = { showLegend = false },
                    title = { Text("Map colours") },
                    text = {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            NodePingKey()
                            Text("Squares show the best result there. Orange dots are radio nodes and blue dots are other nodes, from rmap.world.")
                        }
                    },
                    confirmButton = { TextButton(onClick = { showLegend = false }) { Text("Close") } },
                )
            }
        } else {
            // Both status panels share the top-left corner, stacked, so they never overlap each other.
            // The width cap keeps the responder card clear of the overlay button at the top-right.
            Column(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(12.dp)
                    // Wide enough for the ruler card ("Ruler: tap the second point" and Reset on one line), still
                    // clear of the buttons at the top-right on a 360 dp phone.
                    .widthIn(max = 290.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                RnsStatusOverlay(
                    offlineMap = offlineStyleFile != null,
                    rnsConnected = uiState.rnsConnected,
                    rnsSharedInstance = uiState.rnsSharedInstance,
                    botPathPending = uiState.botPathPending,
                    sessionActive = uiState.sessionActive,
                    sendMode = uiState.settings.sendMode,
                    pointCount = uiState.sessionPoints.size,
                    pointsReceivedCount = uiState.probeRepliesReceived,
                    sharedInstanceAvailable = uiState.sharedInstanceAvailable,
                )
                if (uiState.sessionActive && uiState.settings.sendMode == net.reticulum.wardrive.data.model.SendMode.RESPONDER) {
                    ResponderStatusCard(status = uiState.responderStatus)
                }
                if (uiState.sessionActive && uiState.settings.sendMode == net.reticulum.wardrive.data.model.SendMode.NODE) {
                    val node = uiState.nodeStatus
                    androidx.compose.material3.Card {
                        Column(modifier = Modifier.padding(8.dp)) {
                            Text(
                                "${node.message}\n${node.totals()}",
                                style = MaterialTheme.typography.bodySmall,
                            )
                            NodePingKey()
                        }
                    }
                }
                uiState.selectedSpot?.let { SpotCard(spot = it, onClose = viewModel::clearSelectedSpot) }
                if (uiState.rulerActive) RulerCard(points = uiState.rulerPoints, onReset = viewModel::clearRuler)
            }

            Column(
                modifier = Modifier.align(Alignment.TopEnd).padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                horizontalAlignment = Alignment.End,
            ) {
                Box {
                    Surface(
                        onClick = { showDataMenu = true },
                        color = Color.Black.copy(alpha = 0.45f),
                        shape = RoundedCornerShape(8.dp),
                    ) {
                        Row(modifier = Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Storage, contentDescription = "Local data", tint = Color.White)
                        }
                    }
                    dataMenu()
                }
                if (uiState.overlayAvailable) {
                    val overlayIcon = overlayModeIcon(uiState.overlayMode)
                    Surface(
                        onClick = { showOverlaySheet = true },
                        color = Color.Black.copy(alpha = 0.45f),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier
                            .then(
                                if (overlayFlashing) Modifier.border(
                                    width = 2.dp,
                                    color = Color(0xFFC29A52).copy(alpha = overlayBorderAlpha),
                                    shape = RoundedCornerShape(8.dp),
                                ) else Modifier
                            ),
                    ) {
                        Row(
                            modifier = Modifier.padding(8.dp),
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                Icons.Default.Layers,
                                contentDescription = "Signal overlay",
                                tint = Color.White,
                            )
                            if (overlayIcon != null) {
                                Icon(
                                    painterResource(overlayIcon),
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }
                    }
                }
                // Below the overlay button. The icon shows the state: the plain ruler while measuring, the
                // crossed-out one while it is off.
                Surface(
                    onClick = viewModel::toggleRuler,
                    color = if (uiState.rulerActive) Color(0xFFC29A52).copy(alpha = 0.75f) else Color.Black.copy(alpha = 0.45f),
                    shape = RoundedCornerShape(8.dp),
                ) {
                    Row(modifier = Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            painterResource(if (uiState.rulerActive) R.drawable.ic_ruler_on else R.drawable.ic_ruler_off),
                            contentDescription = if (uiState.rulerActive) "Ruler on" else "Ruler off",
                            tint = Color.White,
                        )
                    }
                }
            }

            Column(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 16.dp, bottom = 16.dp)
                    // The buttons take the width of the widest one, which used to change with the label
                    // (Start/Stop, Pause/Resume) and made them jump in size. The minimum width fits the
                    // longest label ("Resume Session"), so every button stays the same size.
                    .widthIn(min = 200.dp)
                    .width(IntrinsicSize.Max),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                horizontalAlignment = Alignment.End,
            ) {
                if (uiState.sessionActive) {
                    // Manual sending works in a paused session too: pausing stops the automatic probes only.
                    SmallFloatingActionButton(
                        onClick = viewModel::sendNow,
                        containerColor = MaterialTheme.colorScheme.secondary,
                        contentColor = MaterialTheme.colorScheme.onSecondary,
                    ) {
                        Icon(Icons.Default.CellTower, contentDescription = "Ping now")
                    }
                }
                // Green while the map follows the position (navigator mode). Pressing it again, or swiping or rotating
                // the map, ends that. Zoom is the user's own throughout: the buttons beside it change it by one level.
                // Bottom-aligned, so the center button is level with the zoom-out button.
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.Bottom) {
                    SmallFloatingActionButton(
                        onClick = {
                            if (following) following = false
                            else if (uiState.currentLocation != null) following = true
                        },
                        containerColor = if (following) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondaryContainer,
                        contentColor = if (following) Color.White else MaterialTheme.colorScheme.onSecondaryContainer,
                    ) {
                        Icon(
                            Icons.Default.MyLocation,
                            contentDescription = if (following) "Stop following my location" else "Follow my location",
                        )
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        SmallFloatingActionButton(
                            onClick = { mapLibreMap?.let { zoomBy(it, +1.0, following) } },
                            containerColor = MaterialTheme.colorScheme.secondaryContainer,
                            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                        ) { Icon(Icons.Default.Add, contentDescription = "Zoom in") }
                        SmallFloatingActionButton(
                            onClick = { mapLibreMap?.let { zoomBy(it, -1.0, following) } },
                            containerColor = MaterialTheme.colorScheme.secondaryContainer,
                            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                        ) { Icon(Icons.Default.Remove, contentDescription = "Zoom out") }
                    }
                }
                // A ping needs a bot to answer it: Announce sends no packets to one and the firmware responder
                // is answered by the RNode itself, so the button would do nothing in either mode.
                val pingApplies = uiState.settings.sendMode.let {
                    it != net.reticulum.wardrive.data.model.SendMode.ANNOUNCE &&
                        it != net.reticulum.wardrive.data.model.SendMode.RESPONDER &&
                        it != net.reticulum.wardrive.data.model.SendMode.NODE
                }
                if (pingApplies && uiState.settings.effectiveBotHashes().isNotEmpty()) {
                    val pingLabel = when (val phase = uiState.pingPhase) {
                        is PingPhase.Idle            -> "Ping"
                        is PingPhase.Connecting      -> "Connecting..."
                        is PingPhase.SendingAnnounce -> "Announce..."
                        is PingPhase.FindingPath     -> "Path... ${phase.secondsRemaining}s"
                        is PingPhase.WaitingReply    -> "Waiting... ${phase.secondsRemaining}s"
                        is PingPhase.Success         -> "✅ Ping OK"
                        is PingPhase.Failure         -> "❌ Ping FAIL"
                    }
                    val pingColor = when (uiState.pingPhase) {
                        is PingPhase.Success -> Color(0xFF4CAF50)
                        is PingPhase.Failure -> MaterialTheme.colorScheme.error
                        else                 -> MaterialTheme.colorScheme.surfaceVariant
                    }
                    val infiniteTransition = rememberInfiniteTransition(label = "ping-waiting")
                    val waitingAlpha by infiniteTransition.animateFloat(
                        initialValue = 1f,
                        targetValue = 0.35f,
                        animationSpec = infiniteRepeatable(
                            animation = tween(700, easing = LinearEasing),
                            repeatMode = RepeatMode.Reverse,
                        ),
                        label = "waiting-alpha",
                    )
                    val pingAlpha = if (uiState.pingPhase is PingPhase.WaitingReply) waitingAlpha else 1f
                    ExtendedFloatingActionButton(
                        onClick = viewModel::pingBot,
                        modifier = Modifier.fillMaxWidth().alpha(pingAlpha),
                        containerColor = pingColor,
                    ) {
                        Text(pingLabel, fontFamily = FontFamily.Monospace)
                    }
                }
                if (uiState.sessionActive) {
                    // Same size as the Stop button and directly above it. Orange so it is not mistaken for
                    // Stop (red) or Start (primary); dark content because white on orange is hard to read.
                    ExtendedFloatingActionButton(
                        onClick = viewModel::togglePause,
                        modifier = Modifier.fillMaxWidth(),
                        icon = {
                            Icon(
                                if (uiState.sessionPaused) Icons.Default.PlayArrow else Icons.Default.Pause,
                                contentDescription = null,
                            )
                        },
                        text = { Text(if (uiState.sessionPaused) "Resume Session" else "Pause Session") },
                        containerColor = Color(0xFFFF9800),
                        contentColor = Color(0xFF212121),
                    )
                }
                ExtendedFloatingActionButton(
                    onClick = { if (uiState.sessionActive) viewModel.toggleSession() else viewModel.checkStart() },
                    modifier = Modifier.fillMaxWidth(),
                    icon = {
                        Icon(
                            if (uiState.sessionActive) Icons.Default.Stop else Icons.Default.PlayArrow,
                            contentDescription = null,
                        )
                    },
                    text = {
                        Text(if (uiState.sessionActive) "Stop Session" else "Start Session")
                    },
                    // Yellow while something is in the way of starting (Flight mode, Bluetooth off, RNode not
                    // connected). Still tappable: it then explains what to fix.
                    containerColor = when {
                        uiState.sessionActive -> MaterialTheme.colorScheme.error
                        !startReady -> Color(0xFFFFC107)
                        else -> MaterialTheme.colorScheme.primary
                    },
                    contentColor = when {
                        uiState.sessionActive -> MaterialTheme.colorScheme.onError
                        !startReady -> Color(0xFF212121)
                        else -> MaterialTheme.colorScheme.onPrimary
                    },
                )
            }

            ScaleBar(
                metersPerPixel = metersPerPixel,
                darkTheme = darkTheme,
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(start = 16.dp, bottom = 16.dp),
            )
        }

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = if (nodeMode) 96.dp else 0.dp),
        ) { data ->
            val msg = data.visuals.message
            val containerColor = when {
                msg.startsWith("✅") -> Color(0xFFC8E6C9)
                msg.startsWith("⚠️") -> Color(0xFFFFF9C4)
                else -> null
            }
            if (containerColor != null) {
                Snackbar(
                    snackbarData = data,
                    containerColor = containerColor,
                    contentColor = Color(0xFF1B1B1B),
                )
            } else {
                Snackbar(snackbarData = data)
            }
        }
        }
    }

    if (showOverlaySheet) {
        ModalBottomSheet(
            onDismissRequest = { showOverlaySheet = false },
            sheetState = overlaySheetState,
        ) {
            OverlayModeSheetContent(
                current = uiState.overlayMode,
                onSelect = { mode ->
                    viewModel.setOverlayMode(mode)
                    showOverlaySheet = false
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .padding(bottom = 24.dp),
            )
        }
    }
}

@Composable
private fun MapLibreMapView(
    styleUrl: String,
    offlineStyleFile: java.io.File?,
    points: List<LocationPoint>,
    sessionActive: Boolean,
    outgoingPings: Int,
    incomingPings: Int,
    nodeGeoJson: String?,
    rmapGeoJson: String?,
    overlayUlGeoJson: String?,
    overlayDlGeoJson: String?,
    overlayMode: OverlayMode,
    selectedSpot: SelectedSpot?,
    rulerPoints: List<RulerPoint>,
    darkTheme: Boolean,
    following: Boolean,
    onFollowingChanged: (Boolean) -> Unit,
    onMapTap: (lat: Double, lon: Double, radiusMeters: Double) -> Unit,
    onMapReady: (MapLibreMap) -> Unit = {},
    onMetersPerPixelChanged: (Double) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val loadedStyleUrl = remember { mutableStateOf("") }
    // Raw style files are downloaded and made absolute first (see MapStyles.needsResolving); null while that runs.
    val resolvedStyle by produceState<ResolvedStyle?>(initialValue = null, styleUrl, offlineStyleFile?.path) {
        value = null
        // Tell MapLibre not to wait on the network while the saved offline style is in use.
        MapLibre.setConnected(if (offlineStyleFile != null) false else null)
        value = if (offlineStyleFile != null) {
            withContext(Dispatchers.IO) {
                runCatching { ResolvedStyle.Json("offline:$styleUrl", offlineStyleFile.readText()) }.getOrElse { ResolvedStyle.Url(styleUrl) }
            }
        } else if (MapStyles.needsResolving(styleUrl)) {
            withContext(Dispatchers.IO) {
                runCatching { ResolvedStyle.Json(styleUrl, fetchAbsoluteStyle(styleUrl)) }.getOrElse { ResolvedStyle.Url(styleUrl) }
            }
        } else ResolvedStyle.Url(styleUrl)
    }
    val mapRef = remember { mutableStateOf<MapLibreMap?>(null) }
    // rememberUpdatedState ensures the async setStyle callback always reads the latest values.
    val currentSessionActive by rememberUpdatedState(sessionActive)
    val currentOnMapTap by rememberUpdatedState(onMapTap)
    val currentFollowing by rememberUpdatedState(following)
    val currentOnFollowingChanged by rememberUpdatedState(onFollowingChanged)
    var trackingListenerAdded by remember { mutableStateOf(false) }

    // Re-apply the location component colour only when the relevant state actually changes.
    // Keying on mapRef.value also fires once the map becomes ready.
    LaunchedEffect(mapRef.value, sessionActive) {
        val map = mapRef.value ?: return@LaunchedEffect
        applyLocationComponentColor(context, map, sessionActive, currentFollowing)
    }

    LaunchedEffect(mapRef.value, following) {
        val map = mapRef.value ?: return@LaunchedEffect
        setFollowing(map, following) { currentFollowing }
    }

    // One radar ring per packet sent and per reply received. The first value of each counter is the state
    // the screen was opened with, not a packet, so it draws nothing.
    val pingRing = remember { PingRing(context.resources.displayMetrics.density) }
    DisposableEffect(Unit) { onDispose { pingRing.cancel() } }
    var seenOutgoing by remember { mutableStateOf(outgoingPings) }
    var seenIncoming by remember { mutableStateOf(incomingPings) }
    LaunchedEffect(outgoingPings) {
        if (outgoingPings > seenOutgoing) mapRef.value?.let { pingRing.fire(it, PingRing.OUTGOING_COLOR) }
        seenOutgoing = outgoingPings
    }
    LaunchedEffect(incomingPings) {
        if (incomingPings > seenIncoming) mapRef.value?.let { pingRing.fire(it, PingRing.INCOMING_COLOR, inward = true) }
        seenIncoming = incomingPings
    }

    AndroidView(
        factory = { ctx ->
            MapLibre.getInstance(ctx)
            MapView(ctx).apply {
                getMapAsync { map ->
                    map.uiSettings.isLogoEnabled = false
                    map.uiSettings.isAttributionEnabled = false
                    // The compass used to sit at the top-right, under the signal overlay button. Put it
                    // at the bottom-left, aligned with the scale bar and just above it (the scale bar is
                    // about 28 dp tall and sits 16 dp from the bottom).
                    val dp = ctx.resources.displayMetrics.density
                    map.uiSettings.compassGravity = android.view.Gravity.BOTTOM or android.view.Gravity.START
                    map.uiSettings.setCompassMargins((8 * dp).toInt(), 0, 0, (52 * dp).toInt())
                    onMapReady(map)
                    onMetersPerPixelChanged(
                        map.projection.getMetersPerPixelAtLatitude(map.cameraPosition.target?.latitude ?: 0.0)
                    )
                    map.addOnCameraMoveListener {
                        val cx = map.width / 2f
                        val cy = map.height / 2f
                        val ll1 = map.projection.fromScreenLocation(android.graphics.PointF(cx - 50f, cy))
                        val ll2 = map.projection.fromScreenLocation(android.graphics.PointF(cx + 50f, cy))
                        if (ll1 != null && ll2 != null) {
                            onMetersPerPixelChanged(ll1.distanceTo(ll2) / 100.0)
                        }
                    }
                    // A tap picks the heatmap cell under the finger, within about 28 dp.
                    map.addOnMapClickListener { latLng ->
                        val radius = 28 * dp * map.projection.getMetersPerPixelAtLatitude(latLng.latitude)
                        currentOnMapTap(latLng.latitude, latLng.longitude, radius.coerceAtLeast(8.0))
                        false
                    }
                    // Touching the map with a swipe or a rotate pulls it out of navigator mode. Zooming does not.
                    map.addOnMoveListener(object : MapLibreMap.OnMoveListener {
                        override fun onMoveBegin(detector: MoveGestureDetector) { if (currentFollowing) currentOnFollowingChanged(false) }
                        override fun onMove(detector: MoveGestureDetector) {}
                        override fun onMoveEnd(detector: MoveGestureDetector) {}
                    })
                    map.addOnRotateListener(object : MapLibreMap.OnRotateListener {
                        override fun onRotateBegin(detector: RotateGestureDetector) { if (currentFollowing) currentOnFollowingChanged(false) }
                        override fun onRotate(detector: RotateGestureDetector) {}
                        override fun onRotateEnd(detector: RotateGestureDetector) {}
                    })
                    mapRef.value = map
                }
            }
        },
        update = { mapView ->
            val map = mapRef.value ?: return@AndroidView
            val resolved = resolvedStyle ?: return@AndroidView
            if (loadedStyleUrl.value != resolved.key) {
                loadedStyleUrl.value = resolved.key
                val onStyle = Style.OnStyleLoaded { style ->
                    setupTrackLayers(style)
                    setupRmapLayer(style)
                    setupNodeLayer(style)
                    pingRing.setup(style)
                    setupRulerLayers(style)
                    enableLocationComponent(mapView.context, map, style, currentSessionActive, currentFollowing)
                    if (!trackingListenerAdded) {
                        // The location component itself can also drop the tracking (for example on a fling).
                        trackingListenerAdded = runCatching {
                            map.locationComponent.addOnCameraTrackingChangedListener(object : OnCameraTrackingChangedListener {
                                override fun onCameraTrackingDismissed() { currentOnFollowingChanged(false) }
                                override fun onCameraTrackingChanged(currentMode: Int) {}
                            })
                        }.isSuccess
                    }
                    updateTrack(style, points)
                    updateNodes(style, nodeGeoJson)
                    updateRmap(style, rmapGeoJson)
                    updateOverlays(style, overlayUlGeoJson, overlayDlGeoJson, overlayMode)
                    updateSelection(style, selectedSpot)
                    updateRuler(style, rulerPoints, darkTheme)
                    zoomToCurrentLocation(mapView.context, map)
                }
                when (resolved) {
                    is ResolvedStyle.Url -> map.setStyle(resolved.url, onStyle)
                    is ResolvedStyle.Json -> map.setStyle(Style.Builder().fromJson(resolved.json), onStyle)
                }
            } else {
                map.style?.let { style ->
                    updateTrack(style, points)
                    updateNodes(style, nodeGeoJson)
                    updateRmap(style, rmapGeoJson)
                    updateOverlays(style, overlayUlGeoJson, overlayDlGeoJson, overlayMode)
                    updateSelection(style, selectedSpot)
                    updateRuler(style, rulerPoints, darkTheme)
                }
            }
        },
        modifier = modifier,
    )
}

/** A style ready to load: either by URL, or as JSON that was downloaded and had its relative URLs made absolute. */
private sealed class ResolvedStyle(val key: String) {
    class Url(val url: String) : ResolvedStyle(url)
    class Json(url: String, val json: String) : ResolvedStyle("json:$url")
}

@Suppress("UNCHECKED_CAST")
private fun fetchAbsoluteStyle(url: String): String {
    val conn = java.net.URL(url).openConnection().apply { connectTimeout = 8_000; readTimeout = 15_000 }
    val text = conn.getInputStream().bufferedReader().use { it.readText() }
    val style = MiniJson.parse(text) as? Map<String, Any?> ?: error("not a style object")
    return MiniJson.toJson(MapStyles.absolutize(style, url))
}

private fun zoomToCurrentLocation(context: Context, map: MapLibreMap) {
    try {
        WardriveLocationTrackerFactory.create(context).getLastLocation { lat, lon ->
            map.animateCamera(CameraUpdateFactory.newLatLngZoom(LatLng(lat, lon), 14.0))
        }
    } catch (_: SecurityException) {
        // Location permission not yet granted — map stays at default view
    }
}

/*
 * The heatmap paint below is the wardrive map page's own (map/map_server.py: HEAT_RADIUS, HEAT_INTENSITY,
 * HEAT_UL_COLOR, HEAT_DL_COLOR, rssiToIntensity), so a drive looks the same here as on the web map.
 * Change them together.
 */

/** A reading's weight: -120 dBm is 0, -50 dBm is 1 (the page's rssiToIntensity). A cell stands for [n] readings, which the page draws one by one and adds up. */
private fun heatmapWeightExpr() = Expression.product(
    Expression.interpolate(
        Expression.linear(),
        Expression.coalesce(Expression.get("rssi"), Expression.literal(-99)),   // the page treats a missing value as 0.3
        Expression.stop(-120, 0f),
        Expression.stop(-50, 1f),
    ),
    Expression.coalesce(Expression.get("n"), Expression.literal(1)),
)

/** Grows with the zoom, like the page: 0.6 at the world view up to 1.4 at the page's zoom 17 (this map's 16). */
private fun heatmapIntensityExpr() = Expression.interpolate(
    Expression.linear(),
    Expression.zoom(),
    Expression.stop(0, 0.6f),
    Expression.stop(16, 1.4f),
)

private fun heatmapPaint(color: Expression) = arrayOf(
    PropertyFactory.heatmapWeight(heatmapWeightExpr()),
    PropertyFactory.heatmapRadius(20f),
    PropertyFactory.heatmapIntensity(heatmapIntensityExpr()),
    PropertyFactory.heatmapColor(color),
    PropertyFactory.visibility(Property.NONE),
)

private val heatmapUplinkColor: Expression = Expression.interpolate(
    Expression.linear(),
    Expression.heatmapDensity(),
    Expression.stop(0.0, Expression.rgba(0, 0, 255, 0f)),
    Expression.stop(0.05, Expression.rgba(0, 0, 255, 0.55f)),
    Expression.stop(0.4, Expression.rgb(0, 255, 255)),     // cyan
    Expression.stop(0.6, Expression.rgb(0, 255, 0)),       // lime
    Expression.stop(0.8, Expression.rgb(255, 255, 0)),     // yellow
    Expression.stop(1.0, Expression.rgb(255, 0, 0)),       // red
)

private val heatmapDownlinkColor: Expression = Expression.interpolate(
    Expression.linear(),
    Expression.heatmapDensity(),
    Expression.stop(0.0, Expression.rgba(128, 0, 128, 0f)),
    Expression.stop(0.05, Expression.rgba(128, 0, 128, 0.55f)),
    Expression.stop(0.3, Expression.rgb(255, 0, 204)),     // #ff00cc
    Expression.stop(0.6, Expression.rgb(255, 165, 0)),     // orange
    Expression.stop(0.85, Expression.rgb(255, 255, 0)),    // yellow
    Expression.stop(1.0, Expression.rgb(255, 255, 128)),   // #ffff80
)

private fun setupTrackLayers(style: Style) {
    style.addSource(GeoJsonSource("wardrive-overlay-ul-source"))
    style.addSource(GeoJsonSource("wardrive-overlay-dl-source"))
    style.addSource(GeoJsonSource("wardrive-track-source"))
    style.addSource(GeoJsonSource("wardrive-points-source"))

    // Uplink: blue, cyan, green, yellow, red. Downlink: purple, magenta, orange, yellow.
    style.addLayer(HeatmapLayer("wardrive-overlay-ul-layer", "wardrive-overlay-ul-source").apply { setProperties(*heatmapPaint(heatmapUplinkColor)) })
    style.addLayer(HeatmapLayer("wardrive-overlay-dl-layer", "wardrive-overlay-dl-source").apply { setProperties(*heatmapPaint(heatmapDownlinkColor)) })

    // Downlink as dots, used in "Both" mode instead of a second heatmap (two visible heatmap layers crash
    // MapLibre's native renderer, see overlayLayers). Same red-yellow-green scale as the signal bars.
    style.addLayer(
        CircleLayer("wardrive-overlay-dl-dots", "wardrive-overlay-dl-source").apply {
            setProperties(
                PropertyFactory.circleColor(
                    Expression.interpolate(
                        Expression.linear(),
                        Expression.coalesce(Expression.get("rssi"), Expression.literal(-85)),
                        Expression.stop(-110, Expression.rgb(204, 51, 51)),
                        Expression.stop(-70, Expression.rgb(204, 204, 51)),
                        Expression.stop(-30, Expression.rgb(51, 170, 51)),
                    )
                ),
                PropertyFactory.circleRadius(7f),
                PropertyFactory.circleStrokeColor("#FFFFFF"),
                PropertyFactory.circleStrokeWidth(1.5f),
                PropertyFactory.circleOpacity(0.9f),
                PropertyFactory.visibility(Property.NONE),
            )
        }
    )

    style.addLayer(
        LineLayer("wardrive-track-layer", "wardrive-track-source").apply {
            setProperties(
                PropertyFactory.lineColor("#4CAF50"),
                PropertyFactory.lineWidth(3f),
                PropertyFactory.lineOpacity(0.8f),
            )
        }
    )

    style.addLayer(
        CircleLayer("wardrive-points-layer", "wardrive-points-source").apply {
            setProperties(
                PropertyFactory.circleColor("#4CAF50"),
                PropertyFactory.circleRadius(6f),
                PropertyFactory.circleStrokeColor("#FFFFFF"),
                PropertyFactory.circleStrokeWidth(1.5f),
            )
        }
    )

    // A white ring around the heatmap spot the user tapped. A circle layer, not a heatmap, so it is
    // safe next to the overlay (two visible heatmap layers crash the renderer).
    style.addSource(GeoJsonSource("wardrive-selection-source"))
    style.addLayer(
        CircleLayer("wardrive-selection-layer", "wardrive-selection-source").apply {
            setProperties(
                PropertyFactory.circleColor("#00000000"),
                PropertyFactory.circleRadius(16f),
                PropertyFactory.circleStrokeColor("#FFFFFF"),
                PropertyFactory.circleStrokeWidth(3f),
            )
        }
    )
}

/** The ruler's line and its two end markers, drawn above everything else. */
private fun setupRulerLayers(style: Style) {
    style.addSource(GeoJsonSource("wardrive-ruler-line-source"))
    style.addSource(GeoJsonSource("wardrive-ruler-points-source"))
    style.addLayer(
        LineLayer("wardrive-ruler-line-layer", "wardrive-ruler-line-source").apply {
            setProperties(
                PropertyFactory.lineColor("#FFC107"),
                PropertyFactory.lineWidth(3f),
                PropertyFactory.lineDasharray(arrayOf(2f, 1.5f)),
            )
        }
    )
    style.addLayer(
        CircleLayer("wardrive-ruler-points-layer", "wardrive-ruler-points-source").apply {
            setProperties(
                PropertyFactory.circleColor("#FFC107"),
                PropertyFactory.circleRadius(7f),
                PropertyFactory.circleStrokeColor("#FFFFFF"),
                PropertyFactory.circleStrokeWidth(2f),
            )
        }
    )
}

/** Amber reads well on a dark map; on a light one it washes out, so it becomes a deep orange there. */
private fun rulerColor(dark: Boolean) = if (dark) "#FFC107" else "#D84315"

private fun updateRuler(style: Style, points: List<RulerPoint>, dark: Boolean) {
    val coords = points.map { Point.fromLngLat(it.lon, it.lat) }
    val color = rulerColor(dark)
    style.getLayer("wardrive-ruler-line-layer")?.setProperties(PropertyFactory.lineColor(color))
    style.getLayer("wardrive-ruler-points-layer")?.setProperties(PropertyFactory.circleColor(color))
    (style.getSource("wardrive-ruler-points-source") as? GeoJsonSource)
        ?.setGeoJson(FeatureCollection.fromFeatures(coords.map { Feature.fromGeometry(it) }))
    (style.getSource("wardrive-ruler-line-source") as? GeoJsonSource)?.let { src ->
        if (coords.size == 2) src.setGeoJson(Feature.fromGeometry(LineString.fromLngLats(coords)))
        else src.setGeoJson(FeatureCollection.fromFeatures(emptyList<Feature>()))
    }
}

private fun updateSelection(style: Style, spot: SelectedSpot?) {
    val src = style.getSource("wardrive-selection-source") as? GeoJsonSource ?: return
    if (spot == null) {
        src.setGeoJson(FeatureCollection.fromFeatures(emptyList<Feature>()))
    } else {
        src.setGeoJson(Feature.fromGeometry(Point.fromLngLat(spot.lon, spot.lat)))
    }
}

private fun locationComponentOptions(context: Context, sessionActive: Boolean): LocationComponentOptions {
    val dotColor = if (sessionActive)
        android.graphics.Color.parseColor("#4CAF50")
    else
        android.graphics.Color.parseColor("#9E9E9E")
    return LocationComponentOptions.builder(context)
        .foregroundTintColor(dotColor)
        .accuracyColor(dotColor)
        .build()
}

@android.annotation.SuppressLint("MissingPermission")
private fun enableLocationComponent(context: Context, map: MapLibreMap, style: Style, sessionActive: Boolean, following: Boolean) {
    try {
        map.locationComponent.apply {
            activateLocationComponent(
                LocationComponentActivationOptions.builder(context, style)
                    .locationComponentOptions(locationComponentOptions(context, sessionActive))
                    .build()
            )
            isLocationComponentEnabled = true
            cameraMode = if (following) CameraMode.TRACKING_GPS else CameraMode.NONE
            renderMode = RenderMode.COMPASS   // the same marker whether or not the map follows it
        }
    } catch (_: SecurityException) {}
}

private fun applyLocationComponentColor(context: Context, map: MapLibreMap, sessionActive: Boolean, following: Boolean) {
    val style = map.style ?: return
    enableLocationComponent(context, map, style, sessionActive, following)
}

/**
 * Changes the zoom by [delta] levels. While following, the camera is driven by the location component and an
 * ordinary camera animation would end the following, so the zoom goes through it instead.
 */
@android.annotation.SuppressLint("MissingPermission")
private fun zoomBy(map: MapLibreMap, delta: Double, following: Boolean) {
    val target = (map.cameraPosition.zoom + delta).coerceIn(map.minZoomLevel, map.maxZoomLevel)
    if (following) {
        runCatching { map.locationComponent.zoomWhileTracking(target, 300) }
    } else {
        map.animateCamera(CameraUpdateFactory.zoomTo(target), 300)
    }
}

/**
 * Starts or ends navigator mode. Following, the camera stays on the position and turns so the direction of
 * travel (from GPS, so it only changes while moving) points up. Not following, the camera stays where the user
 * left it. The marker is the same either way: the library's "GPS" marker is a different, larger puck.
 */
@android.annotation.SuppressLint("MissingPermission")
private fun setFollowing(map: MapLibreMap, on: Boolean, stillWanted: () -> Boolean) {
    runCatching {
        val lc = map.locationComponent
        if (!lc.isLocationComponentActivated) return
        if (!on) {
            lc.cameraMode = CameraMode.NONE
            return
        }
        val start = {
            if (stillWanted()) lc.cameraMode = CameraMode.TRACKING_GPS
        }
        // The tracking only moves the camera on the next location fix, which may be a while away for a phone
        // standing still, so bring the camera to the position first. Tracking starts once it has arrived: a
        // camera animation running while tracking counts as the user taking over and would end it again.
        val loc = lc.lastKnownLocation
        if (loc == null) {
            start()
        } else {
            map.easeCamera(
                CameraUpdateFactory.newLatLng(LatLng(loc.latitude, loc.longitude)),
                700,
                object : MapLibreMap.CancelableCallback {
                    override fun onFinish() = start()
                    override fun onCancel() {}   // the user grabbed the map: stay out of navigator mode
                },
            )
        }
    }
}

private const val EMPTY_FEATURES = "{\"type\":\"FeatureCollection\",\"features\":[]}"

private fun updateRmap(style: Style, geoJson: String?) {
    if (geoJson != null) (style.getSource("rmap-source") as? GeoJsonSource)?.setGeoJson(geoJson)
}

/** Node positions from rmap.world: orange for radio nodes, blue for the rest. */
private fun setupRmapLayer(style: Style) {
    if (style.getSource("rmap-source") != null) return
    style.addSource(GeoJsonSource("rmap-source"))
    style.addLayer(
        CircleLayer("rmap-layer", "rmap-source").apply {
            setProperties(
                PropertyFactory.circleColor(
                    Expression.match(
                        Expression.get("radio"), Expression.color(android.graphics.Color.parseColor("#3B82F6")),
                        Expression.stop(1, Expression.color(android.graphics.Color.parseColor("#F59E0B"))),
                    )
                ),
                PropertyFactory.circleRadius(6f),
                PropertyFactory.circleStrokeColor("#FFFFFF"),
                PropertyFactory.circleStrokeWidth(2f),
            )
        }
    )
}

private fun updateNodes(style: Style, geoJson: String?) {
    if (geoJson != null) (style.getSource("wardrive-node-source") as? GeoJsonSource)?.setGeoJson(geoJson)
}

/** What the dot colours mean, matching the shared map. */
@Composable
private fun NodePingKey() {
    val kinds = listOf(
        Color(0xFF00C000) to "RF + internet",
        Color(0xFFFFD600) to "RF link",
        Color(0xFF9C27B0) to "Heard only",
        Color(0xFFD32F2F) to "No signal",
        Color(0xFF9E9E9E) to "Unconfirmed",
    )
    kinds.chunked(2).forEach { pair ->
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            pair.forEach { (colour, label) ->
                // Only the square is coloured: pale green words are unreadable on a light card.
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(10.dp).background(colour))
                    Text(label, style = MaterialTheme.typography.labelSmall)
                }
            }
        }
    }
}

/** Node pings: light yellow-green for RF, pure green for internet too, purple heard only, red for nothing, grey for unconfirmed. */
private fun setupNodeLayer(style: Style) {
    style.addSource(GeoJsonSource("wardrive-node-source"))
    fun byResult(rf: Any, net: Any, rx: Any, none: Any, unconfirmed: Any) = Expression.match(
        Expression.get("result"), Expression.literal(none),
        Expression.stop("rf", rf), Expression.stop("net", net), Expression.stop("rx", rx),
        Expression.stop("unconfirmed", unconfirmed),
    )
    fun only(kind: String) = Expression.eq(Expression.get("kind"), Expression.literal(kind))
    style.addLayer(
        FillLayer("wardrive-node-squares", "wardrive-node-source").apply {
            setFilter(only("square"))
            setProperties(
                PropertyFactory.fillColor(byResult("#FFD600", "#00C000", "#9C27B0", "#D32F2F", "#9E9E9E")),
                PropertyFactory.fillOpacity(0.3f),
                PropertyFactory.fillOutlineColor(byResult("#C7A600", "#00C000", "#9C27B0", "#D32F2F", "#9E9E9E")),
            )
        }
    )
    style.addLayer(
        CircleLayer("wardrive-node-layer", "wardrive-node-source").apply {
            setFilter(only("dot"))
            setProperties(
                PropertyFactory.circleColor(byResult("#FFD600", "#00C000", "#9C27B0", "#D32F2F", "#9E9E9E")),
                PropertyFactory.circleRadius(7f),
                PropertyFactory.circleStrokeColor(byResult("#333333", "#FFFFFF", "#333333", "#333333", "#333333")),
                PropertyFactory.circleStrokeWidth(byResult(1f, 3f, 1f, 1f, 1f)),
            )
        }
    )
}

private fun updateTrack(style: Style, points: List<LocationPoint>) {
    if (points.isEmpty()) return

    val coords = points.map { Point.fromLngLat(it.lon, it.lat) }

    (style.getSource("wardrive-track-source") as? GeoJsonSource)?.setGeoJson(
        Feature.fromGeometry(LineString.fromLngLats(coords))
    )

    (style.getSource("wardrive-points-source") as? GeoJsonSource)?.setGeoJson(
        FeatureCollection.fromFeatures(
            coords.map { Feature.fromGeometry(it) }
        )
    )
}

private fun updateOverlays(
    style: Style,
    ulGeoJson: String?,
    dlGeoJson: String?,
    mode: OverlayMode,
) {
    val layers = overlayLayers(mode, hasUplink = ulGeoJson != null, hasDownlink = dlGeoJson != null)
    fun vis(on: Boolean) = PropertyFactory.visibility(if (on) Property.VISIBLE else Property.NONE)
    (style.getSource("wardrive-overlay-ul-source") as? GeoJsonSource)?.let { src ->
        if (ulGeoJson != null) src.setGeoJson(ulGeoJson)
        style.getLayer("wardrive-overlay-ul-layer")?.setProperties(vis(layers.uplinkHeatmap))
    }
    (style.getSource("wardrive-overlay-dl-source") as? GeoJsonSource)?.let { src ->
        if (dlGeoJson != null) src.setGeoJson(dlGeoJson)
        style.getLayer("wardrive-overlay-dl-layer")?.setProperties(vis(layers.downlinkHeatmap))
        style.getLayer("wardrive-overlay-dl-dots")?.setProperties(vis(layers.downlinkDots))
    }
}

/** Tabler-style arrows, the same ones the wardrive map page uses; null when the overlay is off. */
private fun overlayModeIcon(mode: OverlayMode): Int? = when (mode) {
    OverlayMode.OFF  -> null
    OverlayMode.UL   -> R.drawable.ic_overlay_uplink
    OverlayMode.DL   -> R.drawable.ic_overlay_downlink
    OverlayMode.BOTH -> R.drawable.ic_overlay_both
}

@Composable
private fun OverlayModeSheetContent(
    current: OverlayMode,
    onSelect: (OverlayMode) -> Unit,
    modifier: Modifier = Modifier,
) {
    val options = listOf(
        OverlayMode.OFF  to "Off",
        OverlayMode.UL   to "Uplink",
        OverlayMode.DL   to "Downlink",
        OverlayMode.BOTH to "Both",
    )
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = "Signal Overlay",
            style = MaterialTheme.typography.titleSmall,
        )
        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
            options.forEachIndexed { index, (mode, label) ->
                SegmentedButton(
                    selected = current == mode,
                    onClick = { onSelect(mode) },
                    shape = SegmentedButtonDefaults.itemShape(index = index, count = options.size),
                    // Four equal segments are narrow, and "Downlink" is the longest label: with the
                    // default 12 dp side padding and the selected-state check icon it wrapped to two
                    // lines and made that button taller than the rest. Selection is already shown by
                    // the fill colour, so drop the icon, trim the side padding, and keep one line.
                    icon = {},
                    colors = SegmentedButtonDefaults.colors(
                        activeContainerColor = MaterialTheme.colorScheme.primary,
                        activeContentColor = MaterialTheme.colorScheme.onPrimary,
                    ),
                    contentPadding = PaddingValues(horizontal = 4.dp),
                    label = {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                            overlayModeIcon(mode)?.let {
                                Icon(painterResource(it), contentDescription = null, modifier = Modifier.size(14.dp))
                            }
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelSmall,
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                    },
                )
            }
        }
    }
}

@Composable
private fun RnsStatusOverlay(
    offlineMap: Boolean,
    rnsConnected: Boolean,
    rnsSharedInstance: Boolean,
    botPathPending: Boolean,
    sessionActive: Boolean,
    sendMode: net.reticulum.wardrive.data.model.SendMode,
    pointCount: Int,
    pointsReceivedCount: Int,
    sharedInstanceAvailable: Boolean?,
    modifier: Modifier = Modifier,
) {
    val rns = rnsStatus(sessionActive, rnsConnected, rnsSharedInstance, sharedInstanceAvailable)
    val rnsColor = when (rns.dot) {
        RnsDot.GREEN -> Color(0xFF4CAF50)
        RnsDot.ORANGE -> Color(0xFFFF9800)
        RnsDot.GRAY -> Color.Gray
    }
    val rnsLabel = rns.label
    val pathPendingWarning = sessionActive &&
        (sendMode == net.reticulum.wardrive.data.model.SendMode.PACKET ||
         sendMode == net.reticulum.wardrive.data.model.SendMode.PROBE) &&
        botPathPending

    Card(
        modifier = modifier,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.9f),
        ),
    ) {
        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .background(
                            rnsColor,
                            shape = androidx.compose.foundation.shape.CircleShape,
                        )
                )
                Text(text = rnsLabel, style = MaterialTheme.typography.labelSmall)
            }
            // Shown while the saved offline style is in use (no internet and a downloaded area exists).
            if (offlineMap) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .background(Color(0xFF4CAF50), shape = androidx.compose.foundation.shape.CircleShape)
                    )
                    Text(text = "Offline map", style = MaterialTheme.typography.labelSmall)
                }
            }
            // The firmware-responder card below already shows sent/replied/no-reply counts, and this
            // number is only the app's own session track points, so it is hidden in that mode.
            if (sendMode != net.reticulum.wardrive.data.model.SendMode.RESPONDER) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    val ptsColor = if (sessionActive && pointCount > 0) Color(0xFF4CAF50) else Color.Gray
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .background(ptsColor, shape = androidx.compose.foundation.shape.CircleShape)
                    )
                    Text(
                        text = "$pointCount pts sent",
                        style = MaterialTheme.typography.labelSmall,
                    )
                }
            }
            if (sendMode == net.reticulum.wardrive.data.model.SendMode.PROBE) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    val rcvColor = if (sessionActive && pointsReceivedCount > 0) Color(0xFF4CAF50) else Color.Gray
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .background(rcvColor, shape = androidx.compose.foundation.shape.CircleShape)
                    )
                    Text(
                        text = "$pointsReceivedCount pts received",
                        style = MaterialTheme.typography.labelSmall,
                    )
                }
            }
            if (pathPendingWarning) {
                Text(
                    text = "Waiting for path...",
                    style = MaterialTheme.typography.labelSmall,
                    color = Color(0xFFFF9800),
                )
            }
        }
    }
}

@Composable
private fun ScaleBar(
    metersPerPixel: Double,
    darkTheme: Boolean,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current.density
    val minBarWidthPx = 80f * density
    val maxBarWidthPx = 140f * density
    val minMeters = metersPerPixel * minBarWidthPx
    val maxMeters = metersPerPixel * maxBarWidthPx

    val niceDistances = listOf(
        5, 10, 20, 50, 100, 200, 500,
        1_000, 2_000, 5_000, 10_000, 20_000, 50_000,
        100_000, 200_000, 500_000, 1_000_000, 2_000_000, 5_000_000, 10_000_000,
    )
    val selectedDistance = niceDistances.findLast { it >= minMeters && it <= maxMeters }
        ?: niceDistances.firstOrNull { it >= minMeters }
        ?: niceDistances.last()

    val barWidthDp = with(LocalDensity.current) { (selectedDistance / metersPerPixel).toFloat().toDp() }

    val distanceText = when {
        selectedDistance >= 1_000_000 -> "${selectedDistance / 1_000_000} km"
        selectedDistance >= 1_000 -> "${selectedDistance / 1_000} km"
        else -> "$selectedDistance m"
    }

    val lineColor = if (darkTheme) Color.White else Color.Black
    val bgColor = if (darkTheme) Color.Black.copy(alpha = 0.55f) else Color.White.copy(alpha = 0.7f)
    val lineThickness = 2.dp
    val capHeight = 8.dp

    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.Start,
    ) {
        Text(
            text = distanceText,
            style = MaterialTheme.typography.labelSmall,
            color = lineColor,
            modifier = Modifier
                .background(bgColor, RoundedCornerShape(2.dp))
                .padding(horizontal = 4.dp, vertical = 1.dp),
        )
        Spacer(modifier = Modifier.height(2.dp))
        Box(
            modifier = Modifier
                .width(barWidthDp)
                .height(capHeight),
        ) {
            Box(
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .width(lineThickness)
                    .fillMaxHeight()
                    .background(lineColor),
            )
            Box(
                modifier = Modifier
                    .align(Alignment.Center)
                    .fillMaxWidth()
                    .height(lineThickness)
                    .background(lineColor),
            )
            Box(
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .width(lineThickness)
                    .fillMaxHeight()
                    .background(lineColor),
            )
        }
    }
}

/** The ruler's readout: what to tap, then the distance between the two points. */
@Composable
private fun RulerCard(points: List<RulerPoint>, onReset: () -> Unit, modifier: Modifier = Modifier) {
    // Always the same size, whatever it says: a fixed width, and Reset always takes its place (invisible
    // and inactive before the first point), so going from "first point" to "second point" to the distance
    // never makes the card grow or shrink.
    Surface(color = Color.Black.copy(alpha = 0.55f), shape = RoundedCornerShape(8.dp), modifier = modifier.width(272.dp)) {
        Row(
            modifier = Modifier.padding(start = 10.dp, top = 4.dp, bottom = 4.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = when (points.size) {
                    0 -> "Ruler: tap the first point"
                    1 -> "Ruler: tap the second point"
                    else -> "Distance: ${Ruler.format(Ruler.distanceMeters(points[0], points[1]))}"
                },
                color = Color.White,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f),
            )
            TextButton(
                onClick = onReset,
                enabled = points.isNotEmpty(),
                contentPadding = PaddingValues(horizontal = 8.dp),
                modifier = Modifier.alpha(if (points.isNotEmpty()) 1f else 0f),
            ) {
                Text("Reset", maxLines = 1, softWrap = false)
            }
        }
    }
}

/** The distance, written along the middle of the ruler's line, a little above it. [placement] is in map pixels. */
@Composable
private fun RulerDistanceLabel(text: String, placement: RulerLabel) {
    Box(
        modifier = Modifier.layout { measurable, constraints ->
            val p = measurable.measure(constraints.copy(minWidth = 0, minHeight = 0))
            layout(constraints.maxWidth, constraints.maxHeight) {
                p.placeWithLayer(
                    (placement.x - p.width / 2f).toInt(),
                    (placement.y - p.height / 2f).toInt(),
                ) { rotationZ = placement.angleDeg }
            }
        },
    ) {
        Surface(color = Color.Black.copy(alpha = 0.6f), shape = RoundedCornerShape(6.dp)) {
            Text(
                text,
                color = Color.White,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
            )
        }
    }
}
