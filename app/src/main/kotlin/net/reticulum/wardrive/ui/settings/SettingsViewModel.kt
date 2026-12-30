package net.reticulum.wardrive.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import net.reticulum.wardrive.data.SettingsRepository
import net.reticulum.wardrive.probe.ProbeConfig
import net.reticulum.wardrive.data.model.BotAddressMode
import net.reticulum.wardrive.data.model.SendMode
import net.reticulum.wardrive.data.model.ThemeMode
import net.reticulum.wardrive.data.model.WardriveSettings
import net.reticulum.wardrive.rns.SharedInstanceRpcClient
import javax.inject.Inject

data class SettingsUiState(
    val settings: WardriveSettings = WardriveSettings(),
    /** Text as typed into the hand-entered fields, shown even while it is not (yet) valid. */
    val drafts: Map<SettingField, String> = emptyMap(),
    /** Why the typed text of a field is not stored; the stored value is still the last valid one. */
    val errors: Map<SettingField, String> = emptyMap(),
    val rpcKeyTestResult: RpcKeyTestResult = RpcKeyTestResult.Idle,
)

sealed class RpcKeyTestResult {
    data object Idle : RpcKeyTestResult()
    data object Testing : RpcKeyTestResult()
    data object Success : RpcKeyTestResult()
    data class Failure(val message: String) : RpcKeyTestResult()
}

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val settingsRepository: SettingsRepository,
) : ViewModel() {

    private var pendingWrites = 0
    private var lastWritten: WardriveSettings? = null

    private val _uiState = MutableStateFlow(SettingsUiState())
    val uiState: StateFlow<SettingsUiState> = _uiState.asStateFlow()

    init {
        settingsRepository.settings
            .onEach { settings ->
                // Our own writes echo back through this flow, possibly older than what is on screen now:
                // taking them would undo what the user just typed. Only a change made elsewhere (the Bots
                // screen's active bot) is taken over.
                if (pendingWrites > 0 || settings == lastWritten) return@onEach
                _uiState.update {
                    it.copy(
                        settings = settings,
                    )
                }
            }
            .launchIn(viewModelScope)

    }

    // ── typed fields: checked first, stored only when valid ──────────────────

    /**
     * Takes what the user typed into [field]. The text always stays on screen as typed; it is stored
     * only when it passes [SettingsValidation], otherwise the stored value stays as it was and the
     * field shows why. Leaving the screen drops text that was never valid.
     */
    fun onFieldChanged(field: SettingField, text: String) {
        val drafted = { it: SettingsUiState -> it.copy(drafts = it.drafts + (field to text)) }
        val settings = _uiState.value.settings
        val result: Checked<WardriveSettings> = when (field) {
            SettingField.BOT_HASHES -> SettingsValidation.botHashes(text).map { settings.copy(botHashes = it) }
            SettingField.SMART_DISTANCE -> SettingsValidation.smartDistance(text).map { settings.copy(smartUpdatesMinDistanceMeters = it) }
            SettingField.RESPONDER_INTERVAL -> SettingsValidation.probeInterval(text).map { settings.copy(responderIntervalSecs = it) }
            SettingField.PING_TIMEOUT -> SettingsValidation.pingTimeout(text).map { settings.copy(pingTimeoutSecs = it) }
            SettingField.PATH_TIMEOUT -> SettingsValidation.pathTimeout(text).map { settings.copy(pathRequestTimeoutSecs = it) }
            SettingField.BEACON_INTERVAL -> SettingsValidation.beaconInterval(text).map { settings.copy(announceIntervalSecs = it) }
            SettingField.SHARED_INSTANCE_PORT -> SettingsValidation.port(text).map { settings.copy(sharedInstancePort = it) }
            SettingField.RPC_PORT -> SettingsValidation.port(text).map { settings.copy(sharedInstanceRpcPort = it) }
            SettingField.RPC_KEY -> SettingsValidation.rpcKey(extractRpcKey(text)).map { key ->
                val fallbackMode = if (key.isBlank() && settings.sendMode == SendMode.PROBE) SendMode.PACKET else settings.sendMode
                settings.copy(sharedInstanceRpcKey = key, sendMode = fallbackMode)
            }
            SettingField.BOT_MAP_URL -> SettingsValidation.httpUrl(text, allowBlank = true).map { settings.copy(botMapUrl = it) }
            SettingField.MAP_STYLE_URL -> SettingsValidation.httpUrl(text, allowBlank = false).map { settings.copy(mapStyleUrl = it) }
        }
        val resetRpcTest = field == SettingField.RPC_KEY || field == SettingField.RPC_PORT
        when (result) {
            is Checked.Ok -> edit {
                drafted(it).copy(
                    settings = result.value,
                    errors = it.errors - field,
                    rpcKeyTestResult = if (resetRpcTest) RpcKeyTestResult.Idle else it.rpcKeyTestResult,
                )
            }
            is Checked.Bad -> _uiState.update {
                drafted(it).copy(
                    errors = it.errors + (field to result.message),
                    rpcKeyTestResult = if (resetRpcTest) RpcKeyTestResult.Idle else it.rpcKeyTestResult,
                )
            }
        }
    }

    // ── choices and switches: always valid, stored at once ───────────────────

    fun onBotAddressModeChanged(mode: BotAddressMode) {
        edit { it.copy(settings = it.settings.copy(botAddressMode = mode)) }
    }

    fun onSendModeChanged(mode: SendMode) {
        edit { it.copy(settings = it.settings.copy(sendMode = mode)) }
    }

    fun onSmartUpdatesChanged(enabled: Boolean) {
        edit { it.copy(settings = it.settings.copy(smartUpdates = enabled)) }
    }

    fun onThemeModeChanged(mode: ThemeMode) {
        edit { it.copy(settings = it.settings.copy(themeMode = mode)) }
    }

    fun onBeaconFeedbackEnabledChanged(enabled: Boolean) {
        edit { it.copy(settings = it.settings.copy(beaconFeedbackEnabled = enabled)) }
    }

    fun onBeaconSoundUriChanged(uri: String) {
        edit { it.copy(settings = it.settings.copy(beaconSoundUri = uri)) }
    }

    fun onReplySoundUriChanged(uri: String) {
        edit { it.copy(settings = it.settings.copy(replySoundUri = uri)) }
    }

    fun onNoReplySoundUriChanged(uri: String) {
        edit { it.copy(settings = it.settings.copy(noReplySoundUri = uri)) }
    }

    fun onBeaconVibrateChanged(enabled: Boolean) {
        edit { it.copy(settings = it.settings.copy(beaconVibrate = enabled)) }
    }

    fun testRpcKey() {
        val settings = _uiState.value.settings
        val keyHex = settings.sharedInstanceRpcKey.trim()
        if (keyHex.isBlank()) {
            _uiState.update { it.copy(rpcKeyTestResult = RpcKeyTestResult.Failure("No RPC key entered")) }
            return
        }
        val keyBytes = runCatching { keyHex.hexToByteArray() }.getOrNull()
        if (keyBytes == null) {
            _uiState.update { it.copy(rpcKeyTestResult = RpcKeyTestResult.Failure("Not a valid hex string")) }
            return
        }
        _uiState.update { it.copy(rpcKeyTestResult = RpcKeyTestResult.Testing) }
        viewModelScope.launch(Dispatchers.IO) {
            val result = runCatching {
                SharedInstanceRpcClient.testConnection("127.0.0.1", settings.sharedInstanceRpcPort, keyBytes)
            }
            _uiState.update {
                it.copy(
                    rpcKeyTestResult = result.fold(
                        onSuccess = { RpcKeyTestResult.Success },
                        onFailure = { e -> RpcKeyTestResult.Failure(e.message ?: "Connection failed") },
                    ),
                )
            }
        }
    }

    private fun String.hexToByteArray(): ByteArray {
        require(length % 2 == 0) { "odd-length hex string" }
        return ByteArray(length / 2) { i -> ((this[i * 2].digitToInt(16) shl 4) or this[i * 2 + 1].digitToInt(16)).toByte() }
    }

    /** Applies an edit to the screen and stores it at once: there is no Save button, every change is kept as made. */
    private fun edit(transform: (SettingsUiState) -> SettingsUiState) {
        _uiState.update(transform)
        val state = _uiState.value
        val snapshot = state.settings
        lastWritten = snapshot
        pendingWrites++
        viewModelScope.launch {
            try {
                settingsRepository.updateSettings(snapshot)
            } finally {
                pendingWrites--
            }
        }
    }

    /**
     * Sideband's "Copy RPC Config To Clipboard" (and a hand-edited reticulum config file) both
     * paste as `rpc_key = <hex>` amid other config lines (e.g. `shared_instance_type = tcp`).
     * Extract just the hex key so users can paste the whole snippet directly into this field.
     */
    private fun extractRpcKey(input: String): String {
        val match = RPC_KEY_LINE_REGEX.find(input)
        return match?.groupValues?.get(1) ?: input.trim()
    }

    private companion object {
        val RPC_KEY_LINE_REGEX = Regex("""rpc_key\s*=\s*([0-9a-fA-F]+)""", RegexOption.IGNORE_CASE)
    }
}

/** The text to show in [field]: what the user typed, else the stored value as [stored] formats it. */
fun SettingsUiState.text(field: SettingField, stored: String): String = drafts[field] ?: stored

private inline fun <T, R> Checked<T>.map(transform: (T) -> R): Checked<R> = when (this) {
    is Checked.Ok -> Checked.Ok(transform(value))
    is Checked.Bad -> this
}
