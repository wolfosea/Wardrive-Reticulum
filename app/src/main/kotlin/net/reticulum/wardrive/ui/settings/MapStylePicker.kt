package net.reticulum.wardrive.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import net.reticulum.wardrive.data.model.MapStyles

private const val CUSTOM_LABEL = "Custom URL…"

/**
 * Map style: a drop-down of presets plus "Custom URL…", which reveals a field for any MapLibre style
 * URL. A stored URL that matches no preset opens as Custom, so older settings keep working.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MapStylePicker(url: String, onUrlChanged: (String) -> Unit, error: String? = null) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    // Stays on Custom while the user types, even if the text happens to equal a preset.
    var customChosen by rememberSaveable { mutableStateOf(MapStyles.presetFor(url) == null) }
    val preset = MapStyles.presetFor(url)
    val shownLabel = if (customChosen || preset == null) CUSTOM_LABEL else preset.label

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Map style", style = MaterialTheme.typography.bodyMedium)
        ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = { expanded = it }) {
            OutlinedTextField(
                value = shownLabel,
                onValueChange = {},
                readOnly = true,
                singleLine = true,
                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
                modifier = Modifier.fillMaxWidth().menuAnchor(),
            )
            ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                MapStyles.PRESETS.forEach { p ->
                    DropdownMenuItem(
                        text = { Text(p.label) },
                        onClick = { customChosen = false; onUrlChanged(p.url); expanded = false },
                    )
                }
                DropdownMenuItem(
                    text = { Text(CUSTOM_LABEL) },
                    onClick = { customChosen = true; expanded = false },
                )
            }
        }
        if (customChosen || preset == null) {
            OutlinedTextField(
                value = url,
                onValueChange = onUrlChanged,
                modifier = Modifier.fillMaxWidth(),
                label = { Text("MapLibre style URL") },
                singleLine = true,
                isError = error != null,
                supportingText = {
                    Text(
                        error ?: "A style hosted by a service, or a style .json file.",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (error != null) MaterialTheme.colorScheme.error else Color.Unspecified,
                    )
                },
            )
        }
    }
}
