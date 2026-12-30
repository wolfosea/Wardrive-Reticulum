package net.reticulum.wardrive.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.Public
import androidx.compose.material3.Icon
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.collectAsState
import androidx.hilt.navigation.compose.hiltViewModel
import net.reticulum.wardrive.ui.components.CollapsibleSettingsCard

/**
 * Where sessions can be sent: the map server's address and the contributor token. The Share action on the
 * Sessions screen appears only when both are filled in. The invite-code box is a convenience for getting
 * a token; a token pasted from the map page or handed over by the operator works just as well.
 */
@Composable
fun CommunityMapCard(
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    viewModel: CommunitySettingsViewModel = hiltViewModel(),
) {
    val ui by viewModel.uiState.collectAsState()
    var showToken by rememberSaveable { mutableStateOf(false) }
    var confirmForget by remember { mutableStateOf(false) }

    CollapsibleSettingsCard(
        title = "Community map",
        icon = Icons.Default.Public,
        isExpanded = expanded,
        onExpandedChange = onExpandedChange,
    ) {
        Text(
            "Send recorded sessions to a shared wardrive map. Nothing is sent unless you press Share on the Sessions screen.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        OutlinedTextField(
            value = ui.urlDraft,
            onValueChange = viewModel::onUrlChanged,
            label = { Text("Server address") },
            placeholder = { Text("https://your-map.workers.dev") },
            singleLine = true,
            isError = ui.urlError != null,
            supportingText = ui.urlError?.let { { Text(it) } },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = ui.tokenDraft,
            onValueChange = viewModel::onTokenChanged,
            label = { Text("Token") },
            singleLine = true,
            isError = ui.tokenError != null,
            supportingText = ui.tokenError?.let { { Text(it) } },
            visualTransformation = if (showToken) VisualTransformation.None else PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            modifier = Modifier.fillMaxWidth(),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = { showToken = !showToken }) { Text(if (showToken) "Hide token" else "Show token") }
            TextButton(onClick = { confirmForget = true }, enabled = ui.tokenDraft.isNotBlank()) { Text("Forget token") }
        }
        val report = ConnectionReportText.of(ui.check, ui.urlDraft.trim())
        val reportColor = if (report?.success == true) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
        // The outcome sits right of the button so it is seen where the finger just was; the details follow below.
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Button(onClick = viewModel::checkConnection, enabled = ui.check != ConnectionCheck.Checking) { Text("Check connection") }
            if (ui.check == ConnectionCheck.Checking) CircularProgressIndicator(modifier = Modifier.padding(4.dp))
            if (report != null) {
                Icon(if (report.success) Icons.Default.Check else Icons.Default.Error, contentDescription = null, tint = reportColor)
                Text(report.headline, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = reportColor)
            }
        }
        report?.lines?.forEach { Text(it, style = MaterialTheme.typography.bodyMedium) }

        OutlinedTextField(
            value = ui.trimDraft,
            onValueChange = viewModel::onTrimChanged,
            label = { Text("Privacy zone (meters)") },
            supportingText = { Text(ui.trimError ?: "Samples within this distance of where a session starts and ends are not sent. 0 sends everything.") },
            isError = ui.trimError != null,
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier.fillMaxWidth(),
        )

        Text("Have an invite code instead?", style = MaterialTheme.typography.titleSmall)
        OutlinedTextField(
            value = ui.inviteCode,
            onValueChange = viewModel::onInviteCodeChanged,
            label = { Text("Invite code") },
            singleLine = true,
            // Codes are case-sensitive: without this the keyboard capitalizes the first letter ("Inv_...")
            // and suggests corrections, and the server then says the code is invalid.
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, keyboardType = KeyboardType.Password),
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = ui.inviteName,
            onValueChange = viewModel::onInviteNameChanged,
            label = { Text("Your name on the map") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        ui.redeemError?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error) }
        OutlinedButton(onClick = viewModel::redeemInvite, enabled = !ui.redeeming) {
            Text(if (ui.redeeming) "Joining…" else "Redeem invite")
        }
    }

    if (confirmForget) {
        AlertDialog(
            onDismissRequest = { confirmForget = false },
            title = { Text("Forget token?") },
            text = { Text("Sharing stops until you enter a token again. Data already on the community map stays there.") },
            confirmButton = { TextButton(onClick = { confirmForget = false; viewModel.forgetToken() }) { Text("Forget") } },
            dismissButton = { TextButton(onClick = { confirmForget = false }) { Text("Cancel") } },
        )
    }
}
