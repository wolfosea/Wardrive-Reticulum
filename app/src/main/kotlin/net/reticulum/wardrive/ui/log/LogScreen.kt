package net.reticulum.wardrive.ui.log

import net.reticulum.wardrive.theme.WarrigalTopBar
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CellTower
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Campaign
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import net.reticulum.wardrive.data.model.LogEntry
import net.reticulum.wardrive.data.model.SendMode
import net.reticulum.wardrive.nodeping.HeardRadio
import androidx.compose.ui.graphics.luminance
import net.reticulum.wardrive.ui.components.DirectionColors
import net.reticulum.wardrive.ui.components.LazyListScrollbar
import net.reticulum.wardrive.ui.components.RssiSnrMeters
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val timeFormat = SimpleDateFormat("HH:mm:ss", Locale.getDefault())

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LogScreen(
    viewModel: LogViewModel = hiltViewModel(),
) {
    val entries by viewModel.logEntries.collectAsState()

    Scaffold(
        topBar = {
            WarrigalTopBar(
                title = { Text("Transmission Log") },
                actions = {
                    Text(
                        text = "${entries.size} entries",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f),
                        modifier = Modifier.padding(end = 16.dp),
                    )
                }
            )
        }
    ) { padding ->
        if (entries.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "No transmissions yet.\nStart a session to begin wardriving.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f),
                )
            }
        } else {
            val listState = rememberLazyListState()
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding),
            ) {
                LazyColumn(state = listState, modifier = Modifier.fillMaxSize()) {
                    items(entries.asReversed(), key = { it.key }) { entry ->
                        LogEntryRow(entry)
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                    }
                }
                // The log can hold 500 rows: show how far you are, and let the edge be dragged to jump.
                LazyListScrollbar(
                    state = listState,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.align(Alignment.CenterEnd),
                )
            }
        }
    }
}

@Composable
internal fun LogEntryRow(entry: LogEntry) {
    val iconTint = when {
        entry.mode == SendMode.ANNOUNCE -> Color(0xFF2196F3)
        entry.mode == SendMode.PROBE && entry.acknowledged == true -> Color(0xFF4CAF50)
        entry.mode == SendMode.PROBE && entry.acknowledged == false -> Color(0xFFF44336)
        entry.mode == SendMode.PROBE -> Color(0xFFFF9800)
        entry.mode == SendMode.RESPONDER && entry.acknowledged == false -> Color(0xFFF44336)
        else -> Color(0xFF4CAF50)
    }
    val modeLabel = when {
        entry.mode == SendMode.PROBE && entry.acknowledged == true -> "Probe · ack'd"
        entry.mode == SendMode.PROBE && entry.acknowledged == false -> "Probe · no reply"
        entry.mode == SendMode.RESPONDER && entry.acknowledged == true -> "Responder · reply"
        entry.mode == SendMode.RESPONDER -> "Responder · no reply"
        else -> entry.mode.name.lowercase().replaceFirstChar { it.uppercase() }
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(
            imageVector = when (entry.mode) {
                SendMode.ANNOUNCE -> Icons.Default.Campaign
                SendMode.NODE -> Icons.Default.CellTower
                else -> Icons.AutoMirrored.Filled.Send
            },
            contentDescription = null,
            tint = iconTint,
            modifier = Modifier.size(20.dp),
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "%.6f, %.6f".format(entry.lat, entry.lon),
                style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
            )
            if (entry.mode == SendMode.NODE) {
                Text(entry.detail.orEmpty(), style = MaterialTheme.typography.labelSmall)
                val radios = HeardRadio.decode(entry.radios)
                // Only a link test says how the other side heard us: the radio named in the line above.
                if (entry.rssiDbm != null) {
                    RssiSnrMeters(
                        rssiDbm = entry.rssiDbm,
                        snrDb = entry.snrDb,
                        title = "Uplink",
                        titleColor = DirectionColors.uplink(MaterialTheme.colorScheme.surface.luminance() < 0.5f),
                        labelColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f),
                        modifier = Modifier.padding(top = 3.dp),
                    )
                }
                if (radios.isEmpty()) {
                    RssiSnrMeters(
                        rssiDbm = entry.dlRssiDbm,
                        snrDb = entry.dlSnrDb,
                        title = "Downlink",
                        titleColor = MaterialTheme.colorScheme.onSurface,
                        labelColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f),
                        modifier = Modifier.padding(top = 3.dp),
                    )
                }
                radios.forEach { radio ->
                    RssiSnrMeters(
                        rssiDbm = radio.rssi,
                        snrDb = radio.snr,
                        title = if (radio.answered) "${radio.name} downlink" else "${radio.name} (no reply)",
                        titleColor = MaterialTheme.colorScheme.onSurface,
                        labelColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f),
                        modifier = Modifier.padding(top = 3.dp),
                    )
                }
            } else if (entry.mode == SendMode.RESPONDER) {
                // Same order as the status card: bars, then who answered. A probe nobody answered gets
                // empty bars and "No reply" (in red), so the rows keep the same shape.
                val meterLabel = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f)
                val darkBackground = MaterialTheme.colorScheme.surface.luminance() < 0.5f
                RssiSnrMeters(
                    rssiDbm = entry.rssiDbm,
                    snrDb = entry.snrDb,
                    title = "Uplink",
                    titleColor = DirectionColors.uplink(darkBackground),
                    labelColor = meterLabel,
                    modifier = Modifier.padding(top = 3.dp),
                )
                // Downlink only when it was obtained; a row without one just has the uplink line.
                if (entry.dlRssiDbm != null) {
                    RssiSnrMeters(
                        rssiDbm = entry.dlRssiDbm,
                        snrDb = entry.dlSnrDb,
                        title = "Downlink",
                        titleColor = DirectionColors.downlink(darkBackground),
                        labelColor = meterLabel,
                        modifier = Modifier.padding(top = 3.dp),
                    )
                }
                Spacer(Modifier.height(3.dp))
                Text(
                    text = entry.responderLine(),
                    style = MaterialTheme.typography.labelSmall,
                    color = if (entry.acknowledged == true) {
                        MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f)
                    } else {
                        Color(0xFFF44336)
                    },
                )
            } else {
                Text(
                    text = modeLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f),
                )
            }
        }
        Text(
            text = timeFormat.format(Date(entry.timestampMs)),
            style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f),
        )
    }
}
