package net.reticulum.wardrive.ui.bots

import net.reticulum.wardrive.theme.WarrigalTopBar
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material.icons.filled.Router
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import kotlinx.coroutines.delay
import net.reticulum.wardrive.data.model.BotAddressMode
import net.reticulum.wardrive.data.model.BotNode

private fun relativeTime(pastMs: Long, nowMs: Long): String {
    val seconds = ((nowMs - pastMs) / 1000).coerceAtLeast(0)
    val minutes = seconds / 60
    val hours = minutes / 60
    val days = hours / 24
    return when {
        seconds < 10 -> "just now"
        seconds < 60 -> "${seconds}s ago"
        minutes < 60 -> "${minutes}m ago"
        hours < 24 -> "${hours}h ago"
        else -> "${days}d ago"
    }
}

/**
 * A bot more than one hop away can't be used for direct wardriving: RSSI/SNR readings would
 * reflect an intermediate relay's radio link, not the phone's own, and would be meaningless
 * for coverage mapping.
 */
private fun BotNode.isDirectlyReachable(): Boolean = hopCount <= 1

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BotsScreen(
    viewModel: BotsViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsState()

    // Drives the "last seen" relative-time labels; they'd otherwise only update when a new
    // announce arrives and the node list itself recomposes.
    var nowMillis by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(15_000L)
            nowMillis = System.currentTimeMillis()
        }
    }

    Scaffold(
        topBar = {
            WarrigalTopBar(
                title = { Text("Bots") },
                actions = {
                    Text(
                        text = "${uiState.nodes.size} seen",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f),
                        modifier = Modifier.padding(end = 16.dp),
                    )
                }
            )
        }
    ) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding)) {
            if (!uiState.rnsSharedInstance) {
                ConnectBanner(connected = uiState.rnsConnected, onConnect = viewModel::reconnect)
            }
            if (uiState.nodes.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "No bot announces heard yet.\nMake sure a wardrive bot is running and reachable.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f),
                        modifier = Modifier.padding(horizontal = 32.dp),
                    )
                }
            } else {
                if (uiState.botAddressMode == BotAddressMode.AUTOMATIC && uiState.activeBotHash.isNotBlank()) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "Active bot selected automatically",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        TextButton(onClick = viewModel::clearActive) {
                            Text("Clear")
                        }
                    }
                }
                LazyColumn(modifier = Modifier.fillMaxWidth()) {
                    items(uiState.nodes, key = { it.collectorHash }) { node ->
                        var showMenu by remember { mutableStateOf(false) }
                        val isDirectlyReachable = node.isDirectlyReachable()
                        Box {
                            BotNodeRow(
                                node = node,
                                isActive = uiState.botAddressMode == BotAddressMode.AUTOMATIC &&
                                    node.collectorHash == uiState.activeBotHash,
                                isDirectlyReachable = isDirectlyReachable,
                                pingPhase = if (uiState.pingingHash == node.collectorHash) uiState.pingPhase else null,
                                nowMillis = nowMillis,
                                processStartMs = uiState.processStartMs,
                                onClick = { if (isDirectlyReachable) viewModel.setActive(node.collectorHash) },
                                onLongClick = { showMenu = true },
                            )
                            DropdownMenu(
                                expanded = showMenu,
                                onDismissRequest = { showMenu = false },
                            ) {
                                DropdownMenuItem(
                                    leadingIcon = { Icon(Icons.Default.CheckCircle, contentDescription = null) },
                                    text = { Text(if (isDirectlyReachable) "Set Active" else "Force Set Active") },
                                    onClick = {
                                        viewModel.setActive(node.collectorHash)
                                        showMenu = false
                                    },
                                )
                                DropdownMenuItem(
                                    leadingIcon = { Icon(Icons.AutoMirrored.Filled.Send, contentDescription = null) },
                                    text = { Text("Ping") },
                                    onClick = {
                                        viewModel.pingNode(node.collectorHash)
                                        showMenu = false
                                    },
                                )
                                DropdownMenuItem(
                                    leadingIcon = {
                                        Icon(
                                            Icons.Default.Delete,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.error,
                                        )
                                    },
                                    text = { Text("Delete", color = MaterialTheme.colorScheme.error) },
                                    onClick = {
                                        viewModel.deleteNode(node.collectorHash)
                                        showMenu = false
                                    },
                                )
                            }
                        }
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun BotNodeRow(
    node: BotNode,
    isActive: Boolean,
    isDirectlyReachable: Boolean,
    pingPhase: BotPingPhase?,
    nowMillis: Long,
    processStartMs: Long,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    val hapticFeedback = LocalHapticFeedback.current
    // Solid (not translucent) equivalent of the row's background, so the signal-bar
    // masks below can blend into it seamlessly instead of showing a visible seam.
    val rowBackground = if (isActive) {
        blendOver(MaterialTheme.colorScheme.primaryContainer, 0.35f, MaterialTheme.colorScheme.surface)
    } else {
        MaterialTheme.colorScheme.surface
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(
                onClick = onClick,
                onLongClick = {
                    hapticFeedback.performHapticFeedback(HapticFeedbackType.LongPress)
                    onLongClick()
                },
            )
            .background(rowBackground)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(
            imageVector = Icons.Default.Router,
            contentDescription = null,
            tint = if (isActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(20.dp).padding(top = 2.dp),
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = node.displayName ?: shortHash(node.collectorHash),
                style = MaterialTheme.typography.bodyMedium,
            )
            if (node.displayName != null) {
                Text(
                    text = shortHash(node.collectorHash),
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f),
                )
            }
            Text(
                text = "${node.hopCount} hop${if (node.hopCount == 1) "" else "s"} · last seen ${relativeTime(node.lastSeenMs, nowMillis)}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f),
            )
        }
        // Trailing slot: signal bars on top, then a second line pairing the transient
        // ping-status text (left) with the active checkbox (right) — both right-aligned
        // as a block under the node name line. Bars live on the node itself so they
        // persist across screens, independent of the status line.
        Column(
            horizontalAlignment = Alignment.End,
            modifier = Modifier.padding(top = 2.dp, end = 2.dp),
        ) {
            val hasSignal = node.lastPingRssi != null || node.lastPingSnr != null
            val statusLabel = pingPhase?.let {
                val (label, color) = when (it) {
                    BotPingPhase.Connecting -> "Connecting…" to MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f)
                    BotPingPhase.SendingAnnounce -> "Sending announce…" to MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f)
                    is BotPingPhase.FindingPath -> "Finding path… ${it.secondsRemaining}s" to MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f)
                    is BotPingPhase.WaitingReply -> "Waiting for reply… ${it.secondsRemaining}s" to MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f)
                    is BotPingPhase.Success -> "✅ Pong! ${it.rttMs}ms" to Color(0xFF4CAF50)
                    BotPingPhase.Failure -> "❌ Ping failed" to MaterialTheme.colorScheme.error
                    BotPingPhase.Idle -> null to MaterialTheme.colorScheme.onSurface
                }
                label?.let { l -> l to color }
            }

            val staleSignal = hasSignal &&
                (nowMillis - (node.lastPingAtMs ?: 0L) > STALE_SIGNAL_AFTER_MS ||
                    (node.lastPingAtMs ?: 0L) < processStartMs)

            // Sized to its widest child (the signal-bar row) so the status+checkbox row
            // below can fillMaxWidth() to that same width and put the status text's left
            // edge exactly under the RSSI bar's left edge, with the checkbox pinned right.
            Column(
                horizontalAlignment = Alignment.Start,
                modifier = Modifier.width(IntrinsicSize.Max),
            ) {
                if (hasSignal) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.alpha(if (staleSignal) 0.4f else 1f),
                    ) {
                        node.lastPingRssi?.let { rssi ->
                            SignalBar(
                                label = "RSSI",
                                valueText = "${rssi}dBm",
                                pct = (rssi + 110) / 80f * 100f,
                                maskColor = rowBackground,
                                stale = staleSignal,
                            )
                        }
                        node.lastPingSnr?.let { snr ->
                            SignalBar(
                                label = "SNR",
                                valueText = "${snr}dB",
                                pct = (snr + 20f) / 30f * 100f,
                                maskColor = rowBackground,
                                stale = staleSignal,
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                }
                // Checkbox always lives on this row, at a fixed height, whether or not the
                // status text next to it is populated — so it never moves as pings run,
                // finish, or auto-clear.
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = statusLabel?.first ?: "",
                        style = MaterialTheme.typography.labelSmall,
                        color = statusLabel?.second ?: Color.Transparent,
                    )
                    if (isDirectlyReachable) {
                        Icon(
                            imageVector = if (isActive) Icons.Default.CheckCircle else Icons.Default.RadioButtonUnchecked,
                            contentDescription = if (isActive) "Active bot" else "Set as active",
                            tint = if (isActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.3f),
                        )
                    } else {
                        Spacer(modifier = Modifier.size(24.dp))
                    }
                }
            }
        }
    }
}

// A ping result older than this no longer reflects current RF conditions.
private const val STALE_SIGNAL_AFTER_MS = 10 * 60 * 1000L

private fun shortHash(hash: String): String =
    if (hash.length <= 20) hash else "${hash.take(10)}…${hash.takeLast(6)}"

/** Alpha-composites [fg] over [bg] into an opaque color, e.g. to pre-flatten a translucent row tint. */
private fun blendOver(fg: Color, alpha: Float, bg: Color): Color = Color(
    red = fg.red * alpha + bg.red * (1f - alpha),
    green = fg.green * alpha + bg.green * (1f - alpha),
    blue = fg.blue * alpha + bg.blue * (1f - alpha),
    alpha = 1f,
)

private val SIGNAL_BAR_GRADIENT = listOf(Color(0xFFCC3333), Color(0xFFCCCC33), Color(0xFF33AA33))
private val SIGNAL_BAR_GRADIENT_STALE = listOf(Color(0xFF6E6E6E), Color(0xFF8C8C8C), Color(0xFFAAAAAA))

/**
 * A horizontal "fill bar" matching the wardrive map's Signal Report Stream style: a fixed
 * red→yellow→green gradient with a mask (matching the surrounding background) revealing
 * only the left [pct]% of it, and the value overlaid as centered text. When [stale], the
 * gradient itself switches to greyscale (on top of the caller's alpha dimming) so a stale
 * reading can't be mistaken for a fresh good/bad signal at a glance.
 */
@Composable
private fun SignalBar(label: String, valueText: String, pct: Float, maskColor: Color, stale: Boolean = false) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f),
            modifier = Modifier.padding(end = 3.dp),
        )
        Box(
            modifier = Modifier
                .width(58.dp)
                .height(14.dp)
                .border(1.dp, Color(0xFF888888)),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Brush.horizontalGradient(if (stale) SIGNAL_BAR_GRADIENT_STALE else SIGNAL_BAR_GRADIENT)),
            )
            Box(
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .fillMaxHeight()
                    .fillMaxWidth(1f - pct.coerceIn(0f, 100f) / 100f)
                    .background(maskColor),
            )
            Text(
                text = valueText,
                modifier = Modifier.align(Alignment.Center),
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp, fontWeight = FontWeight.Bold),
                color = Color.White,
            )
        }
    }
}

@Composable
private fun ConnectBanner(connected: Boolean, onConnect: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.4f))
            .padding(horizontal = 16.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = if (connected) "Not connected to a shared RNS instance"
                   else "Not connected to RNS",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onErrorContainer,
        )
        TextButton(onClick = onConnect) {
            Text("Connect")
        }
    }
}
