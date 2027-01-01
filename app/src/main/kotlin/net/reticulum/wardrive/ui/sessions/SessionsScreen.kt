package net.reticulum.wardrive.ui.sessions

import net.reticulum.wardrive.theme.WarrigalTopBar
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.Icons
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import net.reticulum.wardrive.export.ExportFormat
import net.reticulum.wardrive.export.SampleExporter

/**
 * Every session on the phone, newest first. A session can be exported as a file, and, when a server
 * address and token are set under Settings, sent to the community map. Sending is always a deliberate
 * tap followed by a confirmation that says what will and will not leave the phone.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SessionsScreen(viewModel: SessionsViewModel = hiltViewModel()) {
    val ui by viewModel.uiState.collectAsState()
    val pings by viewModel.pings.collectAsState()
    pings?.let { (title, entries) -> PingsDialog(title, entries, viewModel::closePings) }
    val snackbar = remember { SnackbarHostState() }
    var expanded by remember { mutableStateOf<String?>(null) }
    var exportTarget by remember { mutableStateOf<SessionRow?>(null) }
    var deleteTarget by remember { mutableStateOf<SessionRow?>(null) }
    var confirmDeleteAll by remember { mutableStateOf(false) }

    val exportLaunchers = ExportFormat.entries.associateWith { format ->
        rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(format.mimeType)) { uri ->
            val row = exportTarget
            if (uri != null && row != null) viewModel.exportSession(row, format, uri)
        }
    }

    LaunchedEffect(ui.message) {
        ui.message?.let { snackbar.showSnackbar(it); viewModel.dismissMessage() }
    }

    val unshared = ui.rows.filter { !it.imported && !it.shared }
    val hiddenCount = ui.rows.count { it.hidden }
    // The list is newest first, so while recording the first recorded row is the session being written.
    val liveRow = if (ui.recording) ui.rows.firstOrNull { !it.imported } else null

    Scaffold(
        topBar = { WarrigalTopBar(title = { Text("Sessions") }) },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        if (ui.rows.isEmpty()) {
            Column(Modifier.padding(padding).fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.Center) {
                Text("No sessions yet", style = MaterialTheme.typography.titleMedium)
                Text(
                    "Start a session on the Map screen. Each one will be listed here, where you can export it or share it.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.padding(padding).fillMaxSize(),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            if (ui.canShare) {
                                Button(
                                    onClick = { viewModel.prepareShare(unshared) },
                                    enabled = unshared.isNotEmpty() && !ui.preparing && !ui.sharing,
                                ) { Text("Share all unshared (${unshared.size})") }
                            }
                            OutlinedButton(
                                onClick = { confirmDeleteAll = true },
                                enabled = !ui.recording && !ui.sharing,
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                            ) { Text("Delete all") }
                            if (ui.preparing || ui.sharing) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                        }
                        if (hiddenCount > 0) {
                            Text(
                                "${ui.rows.size - hiddenCount} of ${ui.rows.size} sessions are shown on the map overlay.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        if (!ui.canShare) {
                            Text(
                                "To share sessions, add the server address and your token in Settings, under Community map.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
                items(ui.rows, key = { "${it.summary.session}:${it.summary.source}" }) { row ->
                    SessionCard(
                        row = row,
                        isExpanded = expanded == "${row.summary.session}:${row.summary.source}",
                        canShare = ui.canShare,
                        busy = ui.preparing || ui.sharing,
                        recording = ui.recording,
                        live = row === liveRow,
                        onToggle = {
                            val key = "${row.summary.session}:${row.summary.source}"
                            expanded = if (expanded == key) null else key
                        },
                        onExport = { format ->
                            exportTarget = row
                            exportLaunchers.getValue(format).launch(SampleExporter.fileName(format, row.summary.startMs))
                        },
                        onShare = { viewModel.prepareShare(listOf(row)) },
                        onDelete = { deleteTarget = row },
                        onView = { viewModel.viewPings(row) },
                        onOverlayHidden = { viewModel.setOverlayHidden(row, it) },
                    )
                }
            }
        }
    }

    if (confirmDeleteAll) {
        DeleteAllConfirmDialog(
            rows = ui.rows,
            onConfirm = { viewModel.deleteAllSessions(); confirmDeleteAll = false },
            onCancel = { confirmDeleteAll = false },
        )
    }

    deleteTarget?.let { row ->
        DeleteConfirmDialog(
            row = row,
            onConfirm = { viewModel.deleteSession(row); deleteTarget = null },
            onCancel = { deleteTarget = null },
        )
    }

    ui.preview?.let { preview ->
        ShareConfirmDialog(preview, onConfirm = viewModel::confirmShare, onCancel = viewModel::cancelShare)
    }
}

@Composable
private fun SessionCard(
    row: SessionRow,
    isExpanded: Boolean,
    canShare: Boolean,
    busy: Boolean,
    recording: Boolean,
    /** The session being recorded right now: it cannot be hidden, or its live points would vanish. */
    live: Boolean,
    onToggle: () -> Unit,
    onExport: (ExportFormat) -> Unit,
    onShare: () -> Unit,
    onDelete: () -> Unit,
    onView: () -> Unit,
    onOverlayHidden: (Boolean) -> Unit,
) {
    val s = row.summary
    var showFormats by remember { mutableStateOf(false) }
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
    ) {
        Column(Modifier.clickable(onClick = onToggle).padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(SessionFormat.start(s.startMs), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                Text(
                    when {
                        row.imported -> "Imported"
                        row.shared -> "Shared"
                        else -> "Recorded"
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = if (row.shared) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "${SessionFormat.duration(s.startMs, s.endMs)} · ${SessionFormat.counts(s.sampleCount, s.repliedCount, s.unconfirmedCount)}",
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.weight(1f),
                )
                TextButton(
                    onClick = { onOverlayHidden(!row.hidden) },
                    enabled = !live,
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                ) {
                    Icon(
                        if (row.hidden) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(if (row.hidden) "Show" else "Hide")
                }
            }
            OutlinedButton(onClick = onView) { Text("View pings") }
            row.result?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }

            if (isExpanded) {
                Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    androidx.compose.foundation.layout.Box {
                        OutlinedButton(onClick = { showFormats = true }) { Text("Export") }
                        DropdownMenu(expanded = showFormats, onDismissRequest = { showFormats = false }) {
                            ExportFormat.entries.forEach { format ->
                                DropdownMenuItem(text = { Text(format.label) }, onClick = { showFormats = false; onExport(format) })
                            }
                        }
                    }
                    if (!row.imported && canShare) {
                        Button(onClick = onShare, enabled = !busy) { Text("Share") }
                    }
                    OutlinedButton(
                        onClick = onDelete,
                        enabled = !recording,
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                    ) { Text("Delete") }
                }
                if (recording) {
                    Text(
                        "Stop the running session to delete sessions.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (row.imported) {
                    Text(
                        "Imported from a file, so it can be exported but not shared.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun DeleteConfirmDialog(row: SessionRow, onConfirm: () -> Unit, onCancel: () -> Unit) {
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text("Delete this session?") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("${SessionFormat.start(row.summary.startMs)}: ${row.summary.sampleCount} samples will be removed from this phone. This cannot be undone.")
                if (!row.imported && !row.shared) {
                    Text(
                        "It has not been shared. Export it first if you want to keep a copy.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (row.shared) {
                    Text(
                        "Only your dots are removed from this phone. Tiles on the public map stay.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onConfirm, colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) { Text("Delete") }
        },
        dismissButton = { TextButton(onClick = onCancel) { Text("Cancel") } },
    )
}

@Composable
private fun DeleteAllConfirmDialog(rows: List<SessionRow>, onConfirm: () -> Unit, onCancel: () -> Unit) {
    val samples = rows.sumOf { it.summary.sampleCount }
    val unshared = rows.count { !it.imported && !it.shared }
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text("Delete all sessions?") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("${rows.size} sessions ($samples samples) will be removed from this phone. This cannot be undone.")
                if (unshared > 0) {
                    Text(
                        "$unshared of them ${if (unshared == 1) "has" else "have"} not been shared. Export what you want to keep first.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Text(
                    "Tiles on the public map stay.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onConfirm, colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) { Text("Delete all") }
        },
        dismissButton = { TextButton(onClick = onCancel) { Text("Cancel") } },
    )
}

@Composable
private fun ShareConfirmDialog(preview: SharePreview, onConfirm: () -> Unit, onCancel: () -> Unit) {
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text(if (preview.sessions.size == 1) "Share this session?" else "Share ${preview.sessions.size} sessions?") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("${preview.totalRows} entries will be sent to the community map.")
                Text(
                    if (preview.privacyRadiusM > 0) {
                        "The first and last ${preview.privacyRadiusM} m of each route are left out."
                    } else {
                        "The privacy zone is off: the whole route, including where it starts and ends, will be sent."
                    },
                )
                Text(
                    "The map shows positions to about a meter and times to the hour, with no names or ids. " +
                        "Unanswered probes are kept to mark gaps in coverage. Unconfirmed link tests are not sent.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                val again = preview.sessions.filter { it.alreadyShared }
                if (again.isNotEmpty()) {
                    Text(
                        if (preview.sessions.size == 1) {
                            "This session was already shared. Sending it again only adds entries the server does not have yet."
                        } else {
                            "Already shared: ${again.joinToString { it.title }}. Sending them again only adds entries the server does not have yet."
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                preview.sessions.filter { it.skipped != null }.forEach {
                    Text("${it.title}: ${it.skipped}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = { TextButton(onClick = onConfirm, enabled = preview.sendable) { Text("Send") } },
        dismissButton = { TextButton(onClick = onCancel) { Text("Cancel") } },
    )
}

@Composable
private fun PingsDialog(title: String, entries: List<net.reticulum.wardrive.data.model.LogEntry>, onClose: () -> Unit) {
    androidx.compose.ui.window.Dialog(
        onDismissRequest = onClose,
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false),
    ) {
        androidx.compose.material3.Surface(Modifier.fillMaxSize()) {
            Column {
                Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                    TextButton(onClick = onClose) { Text("Close") }
                }
                LazyColumn {
                    items(entries) { entry ->
                        net.reticulum.wardrive.ui.log.LogEntryRow(entry)
                        androidx.compose.material3.HorizontalDivider()
                    }
                }
            }
        }
    }
}
