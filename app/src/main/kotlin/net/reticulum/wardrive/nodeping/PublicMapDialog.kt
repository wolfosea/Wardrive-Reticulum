package net.reticulum.wardrive.nodeping

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.dp

/** First-run questions, one box each: the leaderboard name, then the home privacy zone. */
@Composable
fun PublicMapDialog(viewModel: NodePingViewModel) {
    val settings = viewModel.settings.collectAsState().value ?: return
    var later by rememberSaveable { mutableStateOf(false) }
    var name by rememberSaveable { mutableStateOf(settings.name) }
    var askName by rememberSaveable { mutableStateOf(settings.name.isBlank()) }
    var note by rememberSaveable { mutableStateOf("") }
    if (later || !settings.liveShare || settings.homeLat != null) return
    if (askName) {
        AlertDialog(
            onDismissRequest = { askName = false },
            title = { Text("Name for the leaderboard") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Your pings go on the public map under this name.")
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it.take(24) },
                        label = { Text("Name") },
                        singleLine = true,
                    )
                }
            },
            confirmButton = {
                TextButton(
                    enabled = name.isNotBlank(),
                    onClick = {
                        val chosen = name.trim()
                        viewModel.save { setName(chosen) }
                        askName = false
                    },
                ) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { askName = false }) { Text("Skip") } },
        )
    } else {
        AlertDialog(
            onDismissRequest = { later = true },
            title = { Text("Are you at home now?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Pings near home are never published. Nothing is published until home is set.")
                    if (note.isNotEmpty()) Text(note)
                }
            },
            confirmButton = {
                TextButton(onClick = { viewModel.setHomeHere { note = it } }) { Text("I'm home: hide this area") }
            },
            dismissButton = { TextButton(onClick = { later = true }) { Text("Not home") } },
        )
    }
}
