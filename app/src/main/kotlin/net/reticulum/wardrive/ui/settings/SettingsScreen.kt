package net.reticulum.wardrive.ui.settings

import net.reticulum.wardrive.theme.WarrigalTopBar
import android.content.Intent
import android.media.RingtoneManager
import android.net.Uri
import android.provider.Settings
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Router
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Vibration
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import net.reticulum.wardrive.service.BeepPlayer
import net.reticulum.wardrive.data.model.BuiltInBeeps
import net.reticulum.wardrive.data.model.WardriveSettings
import net.reticulum.wardrive.data.model.BotAddressMode
import net.reticulum.wardrive.data.model.SendMode
import net.reticulum.wardrive.data.model.label
import net.reticulum.wardrive.probe.ProbeAirtime
import net.reticulum.wardrive.probe.ProbeConfig
import net.reticulum.wardrive.data.model.ThemeMode
import net.reticulum.wardrive.permissions.RequiredPermissions
import net.reticulum.wardrive.ui.components.CollapsibleSettingsCard
import net.reticulum.wardrive.ui.offline.OfflineMapsSection

data class NotificationSound(val title: String, val uri: Uri)

fun loadNotificationSounds(context: android.content.Context): List<NotificationSound> {
    val manager = RingtoneManager(context).apply { setType(RingtoneManager.TYPE_NOTIFICATION) }
    val cursor = manager.cursor
    val sounds = mutableListOf<NotificationSound>()
    while (cursor.moveToNext()) {
        val title = cursor.getString(RingtoneManager.TITLE_COLUMN_INDEX)
        val uri = manager.getRingtoneUri(cursor.position)
        sounds.add(NotificationSound(title, uri))
    }
    return sounds
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    onOpenOfflineMaps: () -> Unit = {},
    onOpenBots: () -> Unit = {},
    viewModel: SettingsViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsState()
    val context = LocalContext.current
    val notificationSounds = remember { loadNotificationSounds(context) }
    // Which sound the picker is choosing: the outgoing one or the one for replies.
    var soundPickerFor by remember { mutableStateOf<SoundSlot?>(null) }
    var soundVibrationExpanded by rememberSaveable { mutableStateOf(false) }
    var mapsExpanded by rememberSaveable { mutableStateOf(false) }
    var sharedInstanceExpanded by rememberSaveable { mutableStateOf(false) }
    var permissionsExpanded by rememberSaveable { mutableStateOf(false) }
    var timingsExpanded by rememberSaveable { mutableStateOf(false) }
    var advancedExpanded by rememberSaveable { mutableStateOf(false) }
    var communityExpanded by rememberSaveable { mutableStateOf(false) }

    // Re-checked on every ON_RESUME: permissions can be granted/revoked from system
    // Settings (including via the "Open app settings" fallback below) while this
    // screen sits in the backstack, not just through the launchers here.
    var hasLocation by remember { mutableStateOf(RequiredPermissions.hasLocation(context)) }
    var hasNotifications by remember { mutableStateOf(RequiredPermissions.hasNotifications(context)) }
    var hasBackgroundLocation by remember { mutableStateOf(RequiredPermissions.hasBackgroundLocation(context)) }
    fun refreshPermissionStatus() {
        hasLocation = RequiredPermissions.hasLocation(context)
        hasNotifications = RequiredPermissions.hasNotifications(context)
        hasBackgroundLocation = RequiredPermissions.hasBackgroundLocation(context)
    }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) refreshPermissionStatus()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    val locationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { refreshPermissionStatus() }
    val notificationsPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { refreshPermissionStatus() }
    val backgroundLocationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { refreshPermissionStatus() }

    Scaffold(
        topBar = {
            WarrigalTopBar(
                title = { net.reticulum.wardrive.theme.WarrigalBrand() },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(padding)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            net.reticulum.wardrive.nodeping.NodePingCard(
                signalKeySet = uiState.settings.sharedInstanceRpcKey.isNotBlank(),
                signalKeyError = uiState.errors[SettingField.RPC_KEY],
                onPasteSignalKey = { viewModel.onFieldChanged(SettingField.RPC_KEY, it) },
            )

            CollapsibleSettingsCard(
                title = "Advanced (private wardriving)",
                icon = Icons.Default.Tune,
                isExpanded = advancedExpanded,
                onExpandedChange = { advancedExpanded = it },
            ) {
                Text(
                    "You don't need any of this to use the public map.",
                    style = MaterialTheme.typography.bodySmall,
                )
                net.reticulum.wardrive.nodeping.NodeAdvancedFields()
                TextButton(onClick = onOpenBots) { Text("Bots") }
            SectionLabel("Operating mode")
            val rpcKeyConfigured = uiState.settings.sharedInstanceRpcKey.isNotBlank()
            // Firmware responder is the main mode now, so it is listed first; the bot modes follow in
            // their usual order. (The enum itself keeps its order: stored settings hold its names.)
            val modeOrder = listOf(SendMode.NODE) + SendMode.entries.filter { it != SendMode.NODE }
            modeOrder.forEach { mode ->
                val enabled = mode != SendMode.PROBE || rpcKeyConfigured
                val contentAlpha = if (enabled) 0.6f else 0.38f
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    RadioButton(
                        selected = uiState.settings.sendMode == mode,
                        onClick = { viewModel.onSendModeChanged(mode) },
                        enabled = enabled,
                    )
                    Column {
                        Text(
                            text = mode.label,
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (enabled) {
                                MaterialTheme.colorScheme.onSurface
                            } else {
                                MaterialTheme.colorScheme.onSurface.copy(alpha = contentAlpha)
                            },
                        )
                        Text(
                            text = if (mode == SendMode.PROBE && !rpcKeyConfigured) {
                                "Requires a Shared instance RPC key (below) to be configured"
                            } else {
                                when (mode) {
                                    SendMode.NODE -> "Pings an ordinary Reticulum node that answers probes. Set it up above"
                                    SendMode.ANNOUNCE -> "Broadcasts wardrive.beacon to the network (visible to all)"
                                    SendMode.PACKET -> "Sends encrypted directly to configured bot hashes"
                                    SendMode.PROBE -> "Bidirectional — sends probe packet and receives bot reply with RF metrics"
                                    SendMode.RESPONDER -> "No bot needed — probes RNodes running the firmware responder and keeps the results on this phone (applies on the next session start)"
                                }
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = contentAlpha),
                        )
                    }
                }
            }

            SectionLabel("Bot address")
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                RadioButton(
                    selected = uiState.settings.botAddressMode == BotAddressMode.AUTOMATIC,
                    onClick = { viewModel.onBotAddressModeChanged(BotAddressMode.AUTOMATIC) },
                )
                Column {
                    Text("Automatic", style = MaterialTheme.typography.bodyMedium)
                    Text(
                        "Use the bot selected as active on the Bots tab",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f),
                    )
                }
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                RadioButton(
                    selected = uiState.settings.botAddressMode == BotAddressMode.MANUAL,
                    onClick = { viewModel.onBotAddressModeChanged(BotAddressMode.MANUAL) },
                )
                Column {
                    Text("Manual", style = MaterialTheme.typography.bodyMedium)
                    Text(
                        "Use the hash(es) entered below",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f),
                    )
                }
            }

            if (uiState.settings.botAddressMode == BotAddressMode.AUTOMATIC) {
                Text(
                    text = if (uiState.settings.activeBotHash.isBlank())
                        "No active bot selected yet — pick one on the Bots tab."
                    else
                        "Active bot: ${uiState.settings.activeBotHash}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f),
                )
            }

            SectionLabel("Bot collector hashes")
            OutlinedTextField(
                value = uiState.text(SettingField.BOT_HASHES, uiState.settings.botHashes.joinToString("\n")),
                onValueChange = { v -> viewModel.onFieldChanged(SettingField.BOT_HASHES, v) },
                isError = SettingField.BOT_HASHES in uiState.errors,
                modifier = Modifier.fillMaxWidth(),
                enabled = uiState.settings.botAddressMode == BotAddressMode.MANUAL,
                label = { Text("One hash per line") },
                minLines = 3,
                singleLine = false,
                supportingText = errorOr(uiState.errors[SettingField.BOT_HASHES]) {
                    Text(
                        "Hex collector destination hash from the wardrive bot. " +
                            "Required for packet mode.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                },
            )

            SectionLabel("Smart Location")
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Smart Location",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Text(
                        text = "Skip transmitting if position hasn't changed by the minimum distance",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f),
                    )
                }
                Switch(
                    checked = uiState.settings.smartUpdates,
                    onCheckedChange = viewModel::onSmartUpdatesChanged,
                )
            }
            if (uiState.settings.smartUpdates) {
                OutlinedTextField(
                    value = uiState.text(SettingField.SMART_DISTANCE, uiState.settings.smartUpdatesMinDistanceMeters.toString()),
                    onValueChange = { v -> viewModel.onFieldChanged(SettingField.SMART_DISTANCE, v) },
                    isError = SettingField.SMART_DISTANCE in uiState.errors,
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Minimum distance (meters)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    supportingText = errorOr(uiState.errors[SettingField.SMART_DISTANCE]) { Text("Transmit only after moving at least this many meters") },
                )
            }

            CollapsibleSettingsCard(
                title = "Timings",
                icon = Icons.Default.Timer,
                isExpanded = timingsExpanded,
                onExpandedChange = { timingsExpanded = it },
            ) {
                Text("Probe interval (seconds)", style = MaterialTheme.typography.bodyMedium)
                val probeSecs = uiState.settings.responderIntervalSecs
                OutlinedTextField(
                    value = uiState.text(SettingField.RESPONDER_INTERVAL, probeSecs.toString()),
                    onValueChange = { v -> viewModel.onFieldChanged(SettingField.RESPONDER_INTERVAL, v) },
                    isError = SettingField.RESPONDER_INTERVAL in uiState.errors,
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Default: 10") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    supportingText = errorOr(uiState.errors[SettingField.RESPONDER_INTERVAL]) {
                        Text(
                            "Firmware responder mode: time between probes. Each probe and its reply use " +
                                "about 0.3 s of airtime, so this keeps the channel about " +
                                "${"%.1f".format(java.util.Locale.ROOT, ProbeAirtime.channelBusyPercent(probeSecs))}% busy at SF8. " +
                                "Longer is kinder to the shared radio channel (minimum ${ProbeConfig.MIN_INTERVAL_SECS} s).",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    },
                )

                Text("Ping timeout (seconds)", style = MaterialTheme.typography.bodyMedium)
                OutlinedTextField(
                    value = uiState.text(SettingField.PING_TIMEOUT, uiState.settings.pingTimeoutSecs.toString()),
                    onValueChange = { v -> viewModel.onFieldChanged(SettingField.PING_TIMEOUT, v) },
                    isError = SettingField.PING_TIMEOUT in uiState.errors,
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Default: 30") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    supportingText = errorOr(uiState.errors[SettingField.PING_TIMEOUT]) {
                        Text(
                            "How long to wait for a reply after sending a ping to the bot.",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    },
                )

                Text("Path request timeout (seconds)", style = MaterialTheme.typography.bodyMedium)
                OutlinedTextField(
                    value = uiState.text(SettingField.PATH_TIMEOUT, uiState.settings.pathRequestTimeoutSecs.toString()),
                    onValueChange = { v -> viewModel.onFieldChanged(SettingField.PATH_TIMEOUT, v) },
                    isError = SettingField.PATH_TIMEOUT in uiState.errors,
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Default: 15") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    supportingText = errorOr(uiState.errors[SettingField.PATH_TIMEOUT]) {
                        Text(
                            "How long to wait for a route to the bot to resolve — before " +
                                "starting the beacon loop in Packet or Probe mode, and when " +
                                "manually pinging a bot.",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    },
                )

                Text("Beacon interval (seconds)", style = MaterialTheme.typography.bodyMedium)
                OutlinedTextField(
                    value = uiState.text(SettingField.BEACON_INTERVAL, uiState.settings.announceIntervalSecs.toString()),
                    onValueChange = { v -> viewModel.onFieldChanged(SettingField.BEACON_INTERVAL, v) },
                    isError = SettingField.BEACON_INTERVAL in uiState.errors,
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Default: 30") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    supportingText = errorOr(uiState.errors[SettingField.BEACON_INTERVAL]) {
                        Text(
                            "Interval between wardrive beacons/announces.",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    },
                )
            }

            CollapsibleSettingsCard(
                title = "Shared Instance",
                icon = Icons.Default.Router,
                isExpanded = sharedInstanceExpanded,
                onExpandedChange = { sharedInstanceExpanded = it },
            ) {
                Text("RNS shared instance port", style = MaterialTheme.typography.bodyMedium)
                OutlinedTextField(
                    value = uiState.text(SettingField.SHARED_INSTANCE_PORT, uiState.settings.sharedInstancePort.toString()),
                    onValueChange = { v -> viewModel.onFieldChanged(SettingField.SHARED_INSTANCE_PORT, v) },
                    isError = SettingField.SHARED_INSTANCE_PORT in uiState.errors,
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Default: 37428") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    supportingText = errorOr(uiState.errors[SettingField.SHARED_INSTANCE_PORT]) {
                        Text(
                            "TCP port of RNS shared instance",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    },
                )

                Text("RPC port", style = MaterialTheme.typography.bodyMedium)
                OutlinedTextField(
                    value = uiState.text(SettingField.RPC_PORT, uiState.settings.sharedInstanceRpcPort.toString()),
                    onValueChange = { v -> viewModel.onFieldChanged(SettingField.RPC_PORT, v) },
                    isError = SettingField.RPC_PORT in uiState.errors,
                    supportingText = errorOr(uiState.errors[SettingField.RPC_PORT], null),
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Default: 37429") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                )

                Text("RPC Key", style = MaterialTheme.typography.bodyMedium)
                OutlinedTextField(
                    value = uiState.text(SettingField.RPC_KEY, uiState.settings.sharedInstanceRpcKey),
                    onValueChange = { v -> viewModel.onFieldChanged(SettingField.RPC_KEY, v) },
                    isError = SettingField.RPC_KEY in uiState.errors,
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Empty = disabled") },
                    singleLine = true,
                    supportingText = errorOr(uiState.errors[SettingField.RPC_KEY]) {
                        Text(
                            "Required for Probe mode. Copy the RPC or access configuration from " +
                                "Columba, Sideband or MeshChatX and paste it here directly; " +
                                "only the rpc_key is kept.",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    },
                )

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Button(
                        onClick = viewModel::testRpcKey,
                        enabled = uiState.rpcKeyTestResult != RpcKeyTestResult.Testing,
                    ) {
                        Text("Test RPC Connection")
                    }
                    when (val result = uiState.rpcKeyTestResult) {
                        RpcKeyTestResult.Idle -> Unit
                        RpcKeyTestResult.Testing -> CircularProgressIndicator(modifier = Modifier.size(20.dp))
                        RpcKeyTestResult.Success -> Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(Icons.Default.Check, contentDescription = null, tint = Color(0xFF4CAF50))
                            Text("Connection OK", style = MaterialTheme.typography.bodySmall, color = Color(0xFF4CAF50))
                        }
                        is RpcKeyTestResult.Failure -> Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(Icons.Default.Error, contentDescription = null, tint = MaterialTheme.colorScheme.error)
                            Text(result.message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }

            CommunityMapCard(expanded = communityExpanded, onExpandedChange = { communityExpanded = it })
            }

            CollapsibleSettingsCard(
                title = "Permissions",
                icon = Icons.Default.Security,
                isExpanded = permissionsExpanded,
                onExpandedChange = { permissionsExpanded = it },
                headerAction = {
                    val requiredGranted = hasLocation
                    Icon(
                        imageVector = if (requiredGranted) Icons.Default.Check else Icons.Default.Error,
                        contentDescription = if (requiredGranted) "All required permissions granted" else "Missing required permissions",
                        tint = if (requiredGranted) Color(0xFF4CAF50) else MaterialTheme.colorScheme.error,
                    )
                },
            ) {
                PermissionStatusRow(
                    label = "Location",
                    description = "Required — attaches coordinates to beacons, pings and probes.",
                    granted = hasLocation,
                    onGrant = { locationPermissionLauncher.launch(RequiredPermissions.location) },
                )
                if (RequiredPermissions.notifications.isNotEmpty()) {
                    PermissionStatusRow(
                        label = "Notifications",
                        description = "Optional — shows the session status with Pause/Stop buttons in the notification shade.",
                        granted = hasNotifications,
                        onGrant = { notificationsPermissionLauncher.launch(RequiredPermissions.notifications) },
                    )
                }
                PermissionStatusRow(
                    label = "Background location",
                    description = if (hasLocation) {
                        "Optional — keeps beaconing working when the app isn't the active session anymore."
                    } else {
                        "Optional — grant Location above first."
                    },
                    granted = hasBackgroundLocation,
                    onGrant = { backgroundLocationPermissionLauncher.launch(RequiredPermissions.backgroundLocation) },
                    grantEnabled = hasLocation,
                )
                if (!hasLocation || !hasNotifications || !hasBackgroundLocation) {
                    TextButton(
                        onClick = {
                            context.startActivity(
                                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                                    data = Uri.fromParts("package", context.packageName, null)
                                }
                            )
                        },
                    ) {
                        Text("Open app settings")
                    }
                }
            }

            CollapsibleSettingsCard(
                title = "Sound & Vibration",
                icon = Icons.Default.VolumeUp,
                isExpanded = soundVibrationExpanded,
                onExpandedChange = { soundVibrationExpanded = it },
                headerAction = {
                    Switch(
                        checked = uiState.settings.beaconFeedbackEnabled,
                        onCheckedChange = viewModel::onBeaconFeedbackEnabledChanged,
                    )
                },
            ) {
                val feedbackEnabled = uiState.settings.beaconFeedbackEnabled
                fun soundTitle(uri: String) = when {
                    uri.isEmpty() -> "None"
                    BuiltInBeeps.isBuiltIn(uri) -> "App Default"
                    else -> notificationSounds.find { it.uri.toString() == uri }?.title ?: "None"
                }
                SoundSlot.entries.forEach { slot ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(enabled = feedbackEnabled) { soundPickerFor = slot },
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        Icon(Icons.Default.Notifications, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(slot.label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                        Text(
                            soundTitle(slot.uriIn(uiState.settings)),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    Icon(Icons.Default.Vibration, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text("Vibration", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                    Switch(
                        checked = uiState.settings.beaconVibrate,
                        onCheckedChange = viewModel::onBeaconVibrateChanged,
                        enabled = feedbackEnabled,
                    )
                }
            }


            CollapsibleSettingsCard(
                title = "Maps",
                icon = Icons.Default.Map,
                isExpanded = mapsExpanded,
                onExpandedChange = { mapsExpanded = it },
            ) {
                Text("Bot map URL", style = MaterialTheme.typography.bodyMedium)
                OutlinedTextField(
                    value = uiState.text(SettingField.BOT_MAP_URL, uiState.settings.botMapUrl),
                    onValueChange = { v -> viewModel.onFieldChanged(SettingField.BOT_MAP_URL, v) },
                    isError = SettingField.BOT_MAP_URL in uiState.errors,
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("http://host:5000") },
                    singleLine = true,
                    supportingText = errorOr(uiState.errors[SettingField.BOT_MAP_URL]) {
                        Text(
                            "Base URL of the wardrive map server. Leave blank to disable the signal overlay.",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    },
                )

                MapStylePicker(
                    url = uiState.text(SettingField.MAP_STYLE_URL, uiState.settings.mapStyleUrl),
                    onUrlChanged = { v -> viewModel.onFieldChanged(SettingField.MAP_STYLE_URL, v) },
                    error = uiState.errors[SettingField.MAP_STYLE_URL],
                )
                OfflineMapsSection(onOpen = onOpenOfflineMaps)
            }

            SectionLabel("Theme")
            listOf(ThemeMode.SYSTEM, ThemeMode.LIGHT, ThemeMode.DARK).forEach { mode ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    RadioButton(
                        selected = uiState.settings.themeMode == mode,
                        onClick = { viewModel.onThemeModeChanged(mode) },
                    )
                    Text(
                        text = when (mode) {
                            ThemeMode.LIGHT -> "Light"
                            ThemeMode.DARK -> "Dark"
                            ThemeMode.SYSTEM -> "System default"
                        },
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
        }
    }

    soundPickerFor?.let { slot ->
        SoundPickerDialog(
            title = slot.label,
            builtIn = slot.builtIn,
            sounds = notificationSounds,
            selectedUri = slot.uriIn(uiState.settings),
            onSelect = { uri ->
                when (slot) {
                    SoundSlot.OUTGOING -> viewModel.onBeaconSoundUriChanged(uri)
                    SoundSlot.INCOMING -> viewModel.onReplySoundUriChanged(uri)
                    SoundSlot.NO_REPLY -> viewModel.onNoReplySoundUriChanged(uri)
                }
                soundPickerFor = null
            },
            onDismiss = { soundPickerFor = null },
            context = context,
        )
    }
}

/** The sounds a session can make, so a probe going out, a reply coming in and a probe nobody answered are told apart by ear. */
private enum class SoundSlot(val label: String, val builtIn: String) {
    OUTGOING("Outgoing sound", BuiltInBeeps.OUTGOING),
    INCOMING("Incoming sound", BuiltInBeeps.INCOMING),
    NO_REPLY("No-reply sound", BuiltInBeeps.NO_REPLY);

    fun uriIn(settings: WardriveSettings) = when (this) {
        OUTGOING -> settings.beaconSoundUri
        INCOMING -> settings.replySoundUri
        NO_REPLY -> settings.noReplySoundUri
    }
}

@Composable
private fun SoundPickerDialog(
    title: String,
    builtIn: String,
    sounds: List<NotificationSound>,
    selectedUri: String,
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit,
    context: android.content.Context,
) {
    var localSelectedUri by remember { mutableStateOf(selectedUri) }
    var previewRingtone by remember { mutableStateOf<android.media.Ringtone?>(null) }
    val beeps = remember { BeepPlayer(context) }
    DisposableEffect(Unit) { onDispose { beeps.release() } }

    fun preview(uri: Uri?) {
        previewRingtone?.stop()
        previewRingtone = uri?.let { RingtoneManager.getRingtone(context, it)?.also { r -> r.play() } }
    }

    AlertDialog(
        onDismissRequest = {
            previewRingtone?.stop()
            onDismiss()
        },
        title = { Text(title) },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth().clickable {
                        localSelectedUri = ""
                        preview(null)
                    },
                ) {
                    RadioButton(selected = localSelectedUri.isEmpty(), onClick = { localSelectedUri = ""; preview(null) })
                    Text("None", style = MaterialTheme.typography.bodyMedium)
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth().clickable {
                        localSelectedUri = builtIn
                        preview(null)
                        beeps.play(builtIn)
                    },
                ) {
                    RadioButton(selected = localSelectedUri == builtIn, onClick = { localSelectedUri = builtIn; preview(null); beeps.play(builtIn) })
                    Text("App Default", style = MaterialTheme.typography.bodyMedium)
                }
                sounds.forEach { sound ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth().clickable {
                            localSelectedUri = sound.uri.toString()
                            preview(sound.uri)
                        },
                    ) {
                        RadioButton(
                            selected = localSelectedUri == sound.uri.toString(),
                            onClick = { localSelectedUri = sound.uri.toString(); preview(sound.uri) },
                        )
                        Text(sound.title, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                previewRingtone?.stop()
                onSelect(localSelectedUri)
            }) { Text("OK") }
        },
        dismissButton = {
            TextButton(onClick = {
                previewRingtone?.stop()
                onDismiss()
            }) { Text("Cancel") }
        },
    )
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
    )
}

@Composable
private fun PermissionStatusRow(
    label: String,
    description: String,
    granted: Boolean,
    onGrant: () -> Unit,
    grantEnabled: Boolean = true,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(
            imageVector = if (granted) Icons.Default.Check else Icons.Default.Error,
            contentDescription = if (granted) "Granted" else "Not granted",
            tint = if (granted) Color(0xFF4CAF50) else MaterialTheme.colorScheme.error,
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.bodyMedium)
            Text(
                description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f),
            )
        }
        if (!granted) {
            Button(onClick = onGrant, enabled = grantEnabled) {
                Text("Grant")
            }
        }
    }
}

/** The text under a field: the reason its value is not stored when there is one, else the usual hint. */
@Composable
private fun errorOr(error: String?, normal: (@Composable () -> Unit)?): (@Composable () -> Unit)? =
    if (error != null) {
        { Text(error, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
    } else normal
