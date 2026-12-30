package net.reticulum.wardrive.ui.offline

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import net.reticulum.wardrive.offline.OfflineStorage

/**
 * The offline-maps block of Settings > Maps: how much room map tiles take, a button to download an
 * area, and one to delete every stored tile.
 */
@Composable
fun OfflineMapsSection(
    onOpen: () -> Unit,
    viewModel: OfflineMapsViewModel = hiltViewModel(),
) {
    val used by viewModel.usedBytes.collectAsState()
    val areas by viewModel.areas.collectAsState()
    var confirmDelete by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { viewModel.refresh() }       // the card may have been closed while a download finished
    val hasTiles = areas.isNotEmpty() || used > OfflineMapsViewModel.EMPTY_DB_BYTES

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Offline maps", style = MaterialTheme.typography.bodyMedium)
        Text(OfflineStorage.summary(used, areas.size), style = MaterialTheme.typography.bodySmall)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            Button(onClick = onOpen) { Text("Download Offline Maps") }
        }
        OutlinedButton(onClick = { confirmDelete = true }, enabled = hasTiles) {
            Text(
                "Delete All Map Tiles",
                color = if (hasTiles) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f),
            )
        }
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete All Map Tiles?") },
            text = {
                Text("This removes every downloaded area and the tiles cached while browsing, freeing ${OfflineStorage.formatBytes(used)}. The map loads tiles from the internet again as needed.")
            },
            confirmButton = {
                TextButton(onClick = { confirmDelete = false; viewModel.deleteAll() }) {
                    Text("Delete", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } },
        )
    }
}
