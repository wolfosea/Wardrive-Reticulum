package net.reticulum.wardrive.nodeping

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import net.reticulum.wardrive.community.CommunityUrl

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NodePingCard(
    signalKeySet: Boolean,
    signalKeyError: String?,
    onPasteSignalKey: (String) -> Unit,
    viewModel: NodePingViewModel = hiltViewModel()) {
    val loaded by viewModel.settings.collectAsState()
    val s = loaded ?: return
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    var homeNote by remember { mutableStateOf("") }

    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Wardriving", style = MaterialTheme.typography.titleMedium)

            Field("Your name (shown on the map and leaderboard)", s.name) { viewModel.save { setName(it) } }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Switch(checked = s.liveShare, onCheckedChange = { v -> viewModel.save { setLiveShare(v) } })
                Text(if (s.liveShare) "Publishing to the public map" else "Offline: pings stay on this phone")
            }
            Text("Auto-ping", style = MaterialTheme.typography.titleSmall)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Switch(checked = s.autoPing, onCheckedChange = { v -> viewModel.save { setAutoPing(v) } })
                Text(if (s.autoPing) "Ping every ${s.everySecs} seconds" else "Off: listen only")
            }
            NodePingRules.AUTO_CHOICES.chunked(3).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    row.forEach { secs ->
                        FilterChip(
                            selected = s.everySecs == secs,
                            enabled = s.autoPing && (!(s.useLinkTest && s.linkFirst) || secs in 20..30),
                            onClick = { viewModel.save { setAutoPingSecs(secs) } },
                            label = { Text("$secs s") },
                        )
                    }
                }
            }
            Text("Short times use more of the shared radio channel.", style = MaterialTheme.typography.bodySmall)
            Method(
                "Skip covered squares",
                "The timer stays quiet in a 300 m square where this phone got an answer in the last 7 days. " +
                    "A tap on Ping still pings.",
                s.skipCovered,
            ) { viewModel.save { setSkipCovered(it) } }

            Text("How a ping finds repeaters", style = MaterialTheme.typography.titleSmall)
            Text(
                "With Ping + Listen, the methods take turns on the timer. A single Ping tries them all at once. " +
                    "Listen only sends nothing.",
                style = MaterialTheme.typography.bodySmall,
            )
            Method(
                "Ask who's there",
                "Asks \"who knows the way to this address?\" Any repeater in range that does can answer, even one " +
                    "you have never heard of. Your radio app forgets its own route to that address first.",
                s.useAsk,
            ) { viewModel.save { setUseAsk(it) } }
            Method(
                "Ping known radios",
                "Sends a ping to radios already on the map or heard before. They only reply if their owner has " +
                    "probe replies switched on.",
                s.useProbe,
            ) { viewModel.save { setUseProbe(it) } }
            Method(
                "Announce once an hour",
                "Shouts to everyone and listens for a repeater passing it on. Sent when you start, then hourly, " +
                    "because repeaters ignore frequent announces.",
                s.useAnnounce,
            ) { viewModel.save { setUseAnnounce(it) } }
            Method(
                "Radio link test (experimental)",
                "Calls out on an open address. Radios in direct range running a link test responder, such as " +
                    "Rrptr repeaters, answer with their signal both ways. Not encrypted or signed. A repeater " +
                    "answers at most once every 15 seconds, shared by everyone, so this app waits " +
                    "${LinkTest.GAP_MS / 1000} seconds between link tests. No answer is saved as unconfirmed, not as no signal.",
                s.useLinkTest,
            ) { viewModel.save { setUseLinkTest(it) } }
            if (s.useLinkTest) {
                Method(
                    "Link test first (experimental)",
                    "Every timed ping starts with a link test, every 20 to 30 seconds. The other methods are " +
                        "tried only if nothing answers. A missed spot gets one more try on a later ping.",
                    s.linkFirst,
                ) { viewModel.save { setLinkFirst(it) } }
                Text("Repeater to test", style = MaterialTheme.typography.titleSmall)
                Text(
                    if (s.linkRepeaters.isEmpty()) "Any in range. Once one has answered you can pick it here."
                    else "Testing one repeater ignores all others.",
                    style = MaterialTheme.typography.bodySmall,
                )
                FilterChip(
                    selected = s.linkTarget.isEmpty(),
                    onClick = { viewModel.save { setLinkTarget("") } },
                    label = { Text("Any") },
                )
                s.linkRepeaters.sortedBy { it.substringAfter('|').lowercase() }.forEach { entry ->
                    val id = entry.substringBefore('|')
                    FilterChip(
                        selected = s.linkTarget == id,
                        onClick = { viewModel.save { setLinkTarget(id) } },
                        label = { Text("${entry.substringAfter('|').ifBlank { "No name" }} (${id.take(8)})") },
                    )
                }
            }

            Text("Privacy zone", style = MaterialTheme.typography.titleSmall)
            Text(
                if (s.homeLat == null) "Home is not set. Nothing is published until it is."
                else "Home is set. Pings within ${s.homeRadiusM} m of it stay on this phone.",
                style = MaterialTheme.typography.bodySmall,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedButton(onClick = { viewModel.setHomeHere { homeNote = it } }) { Text("Set home here") }
                Text(homeNote, style = MaterialTheme.typography.bodySmall)
            }
            Field("Privacy zone radius in metres (200 to 5000)", s.homeRadiusM.toString()) { text ->
                val v = text.toIntOrNull()
                if (v != null && v >= NodePingRules.MIN_HOME_RADIUS_M) viewModel.save { setRadius(v) }
            }

            Text("Signal readings (RSSI and SNR)", style = MaterialTheme.typography.titleSmall)
            Text(
                if (signalKeySet) "Connected to your radio app's signal readings."
                else "Copy the access settings from the app that runs your radio, then tap Paste.\n" +
                    "Columba: Settings, Hosting Shared Instance card, Copy access configuration.\n" +
                    "Sideband: Connectivity, Copy RPC Config To Clipboard.\n" +
                    "MeshChatX (untested): Settings, RPC Access, Copy RPC Config.",
                style = MaterialTheme.typography.bodySmall,
            )
            OutlinedButton(onClick = { clipboard.getText()?.text?.let(onPasteSignalKey) }) { Text("Paste key") }
            signalKeyError?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }

            Text("Map", style = MaterialTheme.typography.titleSmall)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MapLook.entries.forEach { look ->
                    FilterChip(
                        selected = s.mapLook == look,
                        onClick = { viewModel.save { setMapLook(look) } },
                        label = { Text(look.label) },
                    )
                }
            }
            val url = CommunityUrl.normalize(s.mapUrl)
            Text(url?.let { "Address: $it" } ?: "No map address is set", style = MaterialTheme.typography.bodySmall)
            url?.let { address ->
                OutlinedButton(onClick = { clipboard.setText(AnnotatedString(address)) }) { Text("Copy address") }
            }
            Button(
                enabled = url != null,
                onClick = { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) },
            ) { Text("Open public map") }
        }
    }
}

@Composable
private fun Method(title: String, explanation: String, on: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title)
            Text(explanation, style = MaterialTheme.typography.bodySmall)
        }
        Switch(checked = on, onCheckedChange = onChange)
    }
}

/** Fields only someone running their own nodes or their own private map needs. */
@Composable
fun NodeAdvancedFields(viewModel: NodePingViewModel = hiltViewModel()) {
    val s = viewModel.settings.collectAsState().value ?: return
    Text("Nodes are found automatically. Known so far: ${s.knownNodes.size}", style = MaterialTheme.typography.bodySmall)
    if (s.knownNodes.isNotEmpty()) {
        OutlinedButton(onClick = { viewModel.save { forgetKnownNodes() } }) { Text("Forget found nodes") }
    }
    HashField("Node probe hash (optional)", s.nodeHash) { viewModel.save { setNodeHash(it) } }
    HashField("Internet-side node hash (optional)", s.internetNodeHash) { viewModel.save { setInternetNodeHash(it) } }
    Field("Map address (change only for a private map)", s.mapUrl) { viewModel.save { setMapUrl(it) } }
}

@Composable
private fun Field(label: String, value: String, onChange: (String) -> Unit) {
    // Typing is kept locally; saving each key stroke and reading it back would move the cursor about.
    var text by remember { mutableStateOf(value) }
    OutlinedTextField(
        value = text,
        onValueChange = { text = it; onChange(it) },
        label = { Text(label) },
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun HashField(label: String, value: String, onChange: (String) -> Unit) {
    var text by remember { mutableStateOf(value) }
    val bad = text.isNotBlank() && NodePingRules.cleanHash(text) == null
    OutlinedTextField(
        value = text,
        onValueChange = { text = it; onChange(it) },
        label = { Text(label) },
        supportingText = if (bad) ({ Text("Needs 32 characters, 0-9 and a-f") }) else null,
        isError = bad,
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
    )
}
