package net.reticulum.wardrive.ui.map

import kotlinx.coroutines.delay
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.material.icons.filled.PublicOff
import androidx.compose.material.icons.filled.Public
import android.os.SystemClock
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BatteryStd
import androidx.compose.material.icons.filled.CellTower
import androidx.compose.material.icons.filled.Hearing
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import net.reticulum.wardrive.nodeping.NodePingStatus

// See-through warm grey panels, the same in light and dark so the map stays readable underneath.
internal val HudPanel = Color(0xB31E1D1C)
internal val HudText = Color(0xFFF2F1EF)
private val HudAccent = Color(0xFFF59E0B)
private val Net = Color(0xFF00C000)
private val Rf = Color(0xFFFFD600)
private val Heard = Color(0xFFC05BD6)
private val Lost = Color(0xFFEF5350)
private val Unconfirmed = Color(0xFF9E9E9E)

/** Small counters and the radio's state, top-left. */
@Composable
internal fun HudCounters(status: NodePingStatus, uploaded: Int, battery: Int?, connection: String) {
    var about by remember { mutableStateOf<Pair<String, String>?>(null) }
    about?.let { (title, text) ->
        AlertDialog(
            onDismissRequest = { about = null },
            title = { Text(title) },
            text = { Text(text) },
            confirmButton = { TextButton(onClick = { about = null }) { Text("Got it") } },
        )
    }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Chip(Net, "${status.net}") {
                about = "Green: RF + internet" to "Pings answered over radio where the internet-side node answered too."
            }
            Chip(Rf, "${status.rf}") {
                about = "Yellow: RF link" to "Pings a radio answered. Two-way radio coverage here."
            }
            Chip(Heard, "${status.heardOnly}") {
                about = "Purple: heard only" to "A radio was heard here, but no ping was answered."
            }
            Chip(Lost, "${status.none}") {
                about = "Red: no signal" to "Pings with no answer and nothing heard."
            }
            // Only a link test can cause one, and that is off by default.
            if (status.unconfirmed > 0) Chip(Unconfirmed, "${status.unconfirmed}") {
                about = "Grey: unconfirmed" to "Link tests nobody answered. The repeater may have its responder off, or have " +
                    "just answered someone else, so these are not counted as lost and stay on this phone."
            }
            Chip(HudText, "$uploaded", Icons.Default.CloudDone) {
                about = "Published" to "Pings sent to the public map since the app opened. Pings near home are never sent."
            }
        }
        Row(
            Modifier.clip(RoundedCornerShape(10.dp)).background(HudPanel)
                .clickable {
                    about = "Your radio" to "Battery of the radio connected to your radio app, signal strength of the last reply, " +
                        "and whether the app is connected. Battery and signal need the radio app key in Settings."
                }
                .padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(Icons.Default.BatteryStd, "Radio battery", Modifier.size(14.dp), tint = HudText)
            Text(battery?.let { "$it%" } ?: "--%", color = HudText, style = MaterialTheme.typography.labelSmall)
            Icon(Icons.Default.CellTower, "Last reply signal", Modifier.size(14.dp), tint = HudText)
            Text(
                status.lastRssiDbm?.let { "$it dBm" } ?: "-- dBm",
                color = HudText,
                style = MaterialTheme.typography.labelSmall,
            )
            Text(connection, color = HudText.copy(alpha = 0.7f), style = MaterialTheme.typography.labelSmall)
        }
    }
}

@Composable
private fun Chip(colour: Color, value: String, icon: ImageVector? = null, onClick: () -> Unit) {
    Row(
        Modifier
            .clip(RoundedCornerShape(10.dp))
            .background(HudPanel)
            .clickable(onClick = onClick)
            .border(1.dp, colour.copy(alpha = 0.6f), RoundedCornerShape(10.dp))
            .padding(horizontal = 8.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        if (icon != null) Icon(icon, "Uploaded", Modifier.size(12.dp), tint = colour)
        else Box(Modifier.size(7.dp).clip(CircleShape).background(colour))
        Text(value, color = HudText, style = MaterialTheme.typography.labelMedium)
    }
}

/** The radios being pinged and their signal. The width never changes; it gains a row per radio, up to six. */
@Composable
internal fun HudRadios(status: NodePingStatus, modifier: Modifier = Modifier) {
    val small = MaterialTheme.typography.labelSmall
    Column(modifier.width(220.dp).clip(RoundedCornerShape(10.dp)).background(HudPanel).padding(8.dp)) {
        Text(
            status.message.ifBlank { "No ping yet" },
            color = HudText, style = small, minLines = 2, maxLines = 2, overflow = TextOverflow.Ellipsis,
        )
        RadioRow("Radio", "RSSI", "SNR", HudText.copy(alpha = 0.6f))
        if (status.radios.isEmpty()) RadioRow("-", "-", "-", HudText)
        status.radios.take(6).forEach { r ->
            RadioRow(
                r.name,
                if (r.answered) r.rssi?.toString() ?: "?" else "-",
                if (r.answered) r.snr?.toString() ?: "?" else "-",
                if (r.answered) Rf else HudText.copy(alpha = 0.5f),
            )
        }
    }
}

@Composable
private fun RadioRow(name: String, rssi: String, snr: String, colour: Color) {
    val small = MaterialTheme.typography.labelSmall
    Row(Modifier.fillMaxWidth()) {
        Text(name, Modifier.weight(1f), color = colour, style = small, maxLines = 1)
        Text(rssi, Modifier.width(48.dp), color = colour, style = small, maxLines = 1)
        Text(snr, Modifier.width(40.dp), color = colour, style = small, maxLines = 1)
    }
}

/** One ping, ping and listen, or listen only, along the bottom. */
@Composable
internal fun HudBottomBar(
    sessionActive: Boolean,
    autoPing: Boolean,
    autoPingSecs: Int,
    nextPingAtMs: Long,
    pingedAtMs: Long,
    waitingToMove: Boolean,
    internetConfirmedOff: Boolean,
    internetDetected: String?,
    onInternetToggle: () -> Unit,
    onPing: () -> Unit,
    onMode: (ping: Boolean) -> Unit,
    note: String? = null,
    modifier: Modifier = Modifier,
) {
    // Ticks while a session runs, for the countdown and the green flash on each ping.
    var now by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    LaunchedEffect(sessionActive) {
        while (sessionActive) {
            now = SystemClock.elapsedRealtime()
            delay(250L)
        }
    }
    val flash = sessionActive && pingedAtMs > 0 && now - pingedAtMs in -500L..1_200L
    val left = ((nextPingAtMs - now + 999) / 1000).coerceIn(0, autoPingSecs.toLong())
    val pinging = sessionActive && autoPing
    val listening = sessionActive && !autoPing
    Column(modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        note?.let {
            Text(
                it,
                Modifier.clip(RoundedCornerShape(10.dp)).background(HudPanel).padding(horizontal = 8.dp, vertical = 4.dp),
                color = HudAccent,
                style = MaterialTheme.typography.labelSmall,
            )
        }
        InternetButton(internetConfirmedOff, internetDetected, onInternetToggle, Modifier.align(Alignment.End))
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(HudPanel).padding(8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Pill(
                Icons.Default.CellTower,
                if (flash && !pinging) "Ping!" else "Ping",
                if (flash && !pinging) Net else HudText,
                true,
                Modifier.weight(1f),
                filled = flash && !pinging,
                onClick = onPing,
            )
            Pill(
                if (pinging) Icons.Default.Stop else Icons.Default.PlayArrow,
                when {
                    !pinging -> "Ping + Listen"
                    flash -> "Ping!"
                    waitingToMove -> "Move 20 m"
                    nextPingAtMs > 0 -> "Next ${left}s"
                    else -> "Stop"
                },
                if (pinging && flash) Net else if (pinging) Lost else Net,
                true,
                Modifier.weight(1.4f),
                filled = pinging && flash,
                onClick = { onMode(true) },
            )
            Pill(
                if (listening) Icons.Default.Stop else Icons.Default.Hearing,
                if (listening) "Listening" else "Listen",
                if (listening) Lost else HudText,
                true,
                Modifier.weight(1f),
                onClick = { onMode(false) },
            )
        }
    }
}

@Composable
private fun Pill(
    icon: ImageVector,
    label: String,
    colour: Color,
    enabled: Boolean,
    modifier: Modifier,
    filled: Boolean = false,
    onClick: () -> Unit,
) {
    val ink = if (filled) Color(0xFF1E1D1C) else colour
    Column(
        modifier
            .alpha(if (enabled) 1f else 0.4f)
            .clip(RoundedCornerShape(18.dp))
            .background(if (filled) colour else Color.Transparent)
            .border(1.dp, colour.copy(alpha = 0.5f), RoundedCornerShape(18.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(icon, contentDescription = null, tint = ink)
        Text(label, color = ink, style = MaterialTheme.typography.labelMedium)
    }
}

/**
 * Columba's internet has to be off for a ping to mean "over radio". A wide red button until that is
 * confirmed, then a small green icon; tapping the icon undoes it.
 */
@Composable
private fun InternetButton(confirmedOff: Boolean, detected: String?, onClick: () -> Unit, modifier: Modifier) {
    if (confirmedOff && detected == null) {
        Box(modifier.clip(CircleShape).background(HudPanel).clickable(onClick = onClick).padding(9.dp)) {
            Icon(Icons.Default.PublicOff, "Internet is off in your radio app", Modifier.size(20.dp), tint = Net)
        }
    } else {
        Row(
            modifier.clip(RoundedCornerShape(20.dp)).background(Color(0xE6D32F2F)).clickable(onClick = onClick)
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(Icons.Default.Public, contentDescription = null, tint = Color.White)
            Text(
                if (detected != null) "Radio app has $detected on" else "Radio app internet off? Tap to confirm",
                color = Color.White,
                style = MaterialTheme.typography.labelLarge,
            )
        }
    }
}

/** One icon of the right-hand strip. */
@Composable
internal fun HudIcon(icon: ImageVector, label: String, active: Boolean = false, onClick: () -> Unit) {
    Box(Modifier.clickable(onClick = onClick).padding(11.dp)) {
        Icon(icon, contentDescription = label, tint = if (active) HudAccent else HudText)
    }
}
