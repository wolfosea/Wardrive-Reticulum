package net.reticulum.wardrive.ui.offline

import net.reticulum.wardrive.theme.WarrigalTopBar
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import net.reticulum.wardrive.offline.OfflineArea
import net.reticulum.wardrive.offline.OfflineDownloadState
import net.reticulum.wardrive.offline.OfflineStorage

/** Downloaded areas: size, progress, pause/resume and delete, plus the way to a new download. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OfflineMapsScreen(
    onBack: () -> Unit,
    onDownload: () -> Unit,
    viewModel: OfflineMapsViewModel = hiltViewModel(),
) {
    val areas by viewModel.areas.collectAsState()
    val used by viewModel.usedBytes.collectAsState()
    val state by viewModel.state.collectAsState()
    var deleting by remember { mutableStateOf<OfflineArea?>(null) }

    Scaffold(
        topBar = {
            WarrigalTopBar(
                title = { Text("Offline maps") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") } },
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item { Text(OfflineStorage.summary(used, areas.size), style = MaterialTheme.typography.bodyMedium) }
            item {
                Button(onClick = onDownload, enabled = state !is OfflineDownloadState.Running, modifier = Modifier.fillMaxWidth()) {
                    Text("Download area")
                }
            }
            (state as? OfflineDownloadState.Running)?.let { running ->
                item { RunningCard(running, onPause = viewModel::pause, onCancel = viewModel::cancel) }
            }
            if (areas.isEmpty() && state !is OfflineDownloadState.Running) {
                item { Text("No areas downloaded yet. The map works offline inside a downloaded area.", style = MaterialTheme.typography.bodySmall) }
            }
            items(areas, key = { it.group }) { area ->
                AreaCard(
                    area = area,
                    busy = state is OfflineDownloadState.Running,
                    onResume = { viewModel.resume(area.group) },
                    onDelete = { deleting = area },
                )
            }
        }
    }

    deleting?.let { area ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("Delete ${area.meta.name}?") },
            text = { Text("Frees ${OfflineStorage.formatBytes(area.bytes)}. You can download it again later.") },
            confirmButton = {
                TextButton(onClick = { viewModel.delete(area.group); deleting = null }) {
                    Text("Delete", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun RunningCard(state: OfflineDownloadState.Running, onPause: () -> Unit, onCancel: () -> Unit) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Downloading ${state.name}", style = MaterialTheme.typography.titleSmall)
            LinearProgressIndicator(progress = { state.fraction }, modifier = Modifier.fillMaxWidth())
            Text("${(state.fraction * 100).toInt()}% · ${OfflineStorage.formatBytes(state.bytes)}", style = MaterialTheme.typography.bodySmall)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onPause) { Text("Pause") }
                TextButton(onClick = onCancel) { Text("Cancel", color = MaterialTheme.colorScheme.error) }
            }
        }
    }
}

@Composable
private fun AreaCard(area: OfflineArea, busy: Boolean, onResume: () -> Unit, onDelete: () -> Unit) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(area.meta.name, style = MaterialTheme.typography.titleSmall)
            Text(
                "${area.meta.radiusKm} km around ${"%.3f".format(java.util.Locale.ROOT, area.meta.lat)}, ${"%.3f".format(java.util.Locale.ROOT, area.meta.lon)} · zoom ${area.meta.minZoom}-${area.meta.maxZoom}",
                style = MaterialTheme.typography.bodySmall,
            )
            Text(
                if (area.complete) "Complete · ${OfflineStorage.formatBytes(area.bytes)}"
                else "Incomplete (${area.percent}%) · ${OfflineStorage.formatBytes(area.bytes)}",
                style = MaterialTheme.typography.bodySmall,
                color = if (area.complete) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.error,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!area.complete) OutlinedButton(onClick = onResume, enabled = !busy) { Text("Resume") }
                TextButton(onClick = onDelete) { Text("Delete", color = MaterialTheme.colorScheme.error) }
            }
        }
    }
}
