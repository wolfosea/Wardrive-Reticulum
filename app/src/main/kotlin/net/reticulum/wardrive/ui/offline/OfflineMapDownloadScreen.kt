package net.reticulum.wardrive.ui.offline

import net.reticulum.wardrive.theme.WarrigalTopBar
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import net.reticulum.wardrive.data.model.MapStyles
import net.reticulum.wardrive.location.WardriveLocationTrackerFactory
import net.reticulum.wardrive.offline.OfflineDownloadRequest
import net.reticulum.wardrive.offline.OfflineDownloadState
import net.reticulum.wardrive.offline.OfflineStorage
import net.reticulum.wardrive.offline.OfflineTileMath
import java.util.Locale
import kotlin.math.roundToInt

/** Radius steps on the slider: fine at small sizes, coarser for big areas. */
private val RADII = listOf(2, 5, 10, 15, 20, 25, 30, 40, 50, 60, 75, 100)

/**
 * Choose an area (centre + radius), the zoom range and see exactly how many tiles that is before
 * downloading. The selected map style is what gets downloaded.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OfflineMapDownloadScreen(
    onBack: () -> Unit,
    viewModel: OfflineMapsViewModel = hiltViewModel(),
) {
    val context = LocalContext.current
    val state by viewModel.state.collectAsState()
    val styleUrl by viewModel.styleUrl.collectAsState()

    var latText by rememberSaveable { mutableStateOf("") }
    var lonText by rememberSaveable { mutableStateOf("") }
    var name by rememberSaveable { mutableStateOf("") }
    var radius by rememberSaveable { mutableIntStateOf(25) }
    var zoomMin by rememberSaveable { mutableFloatStateOf(0f) }
    var zoomMax by rememberSaveable { mutableFloatStateOf(14f) }
    var locationError by remember { mutableStateOf<String?>(null) }

    fun useMyLocation() {
        locationError = null
        try {
            WardriveLocationTrackerFactory.create(context).getLastLocation { lat, lon ->
                latText = String.format(Locale.ROOT, "%.5f", lat)
                lonText = String.format(Locale.ROOT, "%.5f", lon)
            }
        } catch (_: SecurityException) {
            locationError = "Location permission is not granted"
        }
    }
    LaunchedEffect(Unit) { if (latText.isEmpty()) useMyLocation() }

    val lat = latText.toDoubleOrNull()?.takeIf { it in -90.0..90.0 }
    val lon = lonText.toDoubleOrNull()?.takeIf { it in -180.0..180.0 }
    val minZ = zoomMin.toInt()
    val maxZ = zoomMax.toInt()
    val tiles = if (lat != null && lon != null) OfflineTileMath.countTiles(OfflineTileMath.boundsAround(lat, lon, radius.toDouble()), minZ, maxZ) else 0L
    // A follow-theme style downloads both its halves; they share tiles, so the size barely changes.
    val estimate = OfflineTileMath.estimateBytes(tiles)
    val overLimit = tiles > OfflineTileMath.TILE_COUNT_LIMIT
    val styleLabel = MapStyles.presetFor(styleUrl)?.label ?: styleUrl
    val running = state is OfflineDownloadState.Running

    // When a download finishes, go back to the list; the result is shown there.
    LaunchedEffect(state) { if (state is OfflineDownloadState.Finished) { viewModel.dismissResult(); onBack() } }

    Scaffold(
        topBar = {
            WarrigalTopBar(
                title = { Text("Download area") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") } },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier.fillMaxSize().padding(padding).padding(16.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("Centre", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(latText, { latText = it }, label = { Text("Latitude") }, singleLine = true, keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.weight(1f), isError = latText.isNotEmpty() && lat == null)
                OutlinedTextField(lonText, { lonText = it }, label = { Text("Longitude") }, singleLine = true, keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.weight(1f), isError = lonText.isNotEmpty() && lon == null)
            }
            OutlinedButton(onClick = ::useMyLocation) { Text("Use my location") }
            locationError?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }

            Text("Radius $radius km", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
            Slider(
                value = RADII.indexOf(radius).coerceAtLeast(0).toFloat(),
                onValueChange = { radius = RADII[it.roundToInt().coerceIn(0, RADII.lastIndex)] },
                valueRange = 0f..RADII.lastIndex.toFloat(),
                steps = RADII.size - 2,
            )

            Text("Zoom levels $minZ to $maxZ", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
            RangeSlider(
                value = zoomMin..zoomMax,
                onValueChange = { zoomMin = it.start; zoomMax = it.endInclusive },
                valueRange = OfflineTileMath.MIN_ZOOM.toFloat()..OfflineTileMath.MAX_ZOOM.toFloat(),
                steps = OfflineTileMath.MAX_ZOOM - OfflineTileMath.MIN_ZOOM - 1,
            )
            Text("Higher levels show street detail but take most of the space.", style = MaterialTheme.typography.bodySmall)

            OutlinedTextField(name, { name = it }, label = { Text("Name (optional)") }, singleLine = true, modifier = Modifier.fillMaxWidth())

            Text("Download", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
            Text("Map style: $styleLabel", style = MaterialTheme.typography.bodyMedium)
            Text(
                if (lat == null || lon == null) "Enter a centre to see the size."
                else "$tiles tiles, about ${OfflineStorage.formatBytes(estimate)}",
                style = MaterialTheme.typography.bodyMedium,
            )
            if (overLimit) {
                Text("That is more than the ${OfflineTileMath.TILE_COUNT_LIMIT} tile limit. Choose a smaller radius or a lower maximum zoom.", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
            if (viewModel.isMetered()) {
                Text("You are on a metered connection (mobile data); this download uses your data plan.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }
            (state as? OfflineDownloadState.Failed)?.let { Text("Download failed: ${it.message}", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }

            (state as? OfflineDownloadState.Running)?.let { r ->
                LinearProgressIndicator(progress = { r.fraction }, modifier = Modifier.fillMaxWidth())
                Text("${(r.fraction * 100).toInt()}% · ${OfflineStorage.formatBytes(r.bytes)}. Keep the app open while it downloads.", style = MaterialTheme.typography.bodySmall)
            }

            // One button for both jobs: it starts the download, and while one is running it cancels it.
            Button(
                onClick = if (running) viewModel::cancel else {
                    {
                    viewModel.download(
                        OfflineDownloadRequest(
                            name = name.ifBlank { "Area at ${String.format(Locale.ROOT, "%.2f, %.2f", lat, lon)}" },
                            lat = lat!!, lon = lon!!, radiusKm = radius, minZoom = minZ, maxZoom = maxZ, styleUrl = styleUrl,
                        ),
                    )
                    }
                },
                enabled = running || (lat != null && lon != null && !overLimit && OfflineTileMath.validZoomRange(minZ, maxZ) && styleUrl.isNotBlank()),
                colors = if (running) ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error, contentColor = MaterialTheme.colorScheme.onError) else ButtonDefaults.buttonColors(),
                modifier = Modifier.fillMaxWidth(),
            ) { Text(if (running) "Cancel Download" else "Start Download") }
        }
    }
}
