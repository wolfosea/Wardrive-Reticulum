package net.reticulum.wardrive.ui.bots

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import net.reticulum.wardrive.data.SettingsRepository
import net.reticulum.wardrive.data.model.BotAddressMode
import net.reticulum.wardrive.data.model.BotNode
import net.reticulum.wardrive.rns.PingStatus
import net.reticulum.wardrive.rns.WardriveRnsManager
import javax.inject.Inject

sealed class BotPingPhase {
    data object Idle : BotPingPhase()
    data object Connecting : BotPingPhase()
    data object SendingAnnounce : BotPingPhase()
    data class FindingPath(val secondsRemaining: Int) : BotPingPhase()
    data class WaitingReply(val secondsRemaining: Int) : BotPingPhase()
    data class Success(val rttMs: Long) : BotPingPhase()
    data object Failure : BotPingPhase()
}

private fun PingStatus.toBotPingPhase(): BotPingPhase = when (this) {
    PingStatus.Idle -> BotPingPhase.Idle
    PingStatus.Connecting -> BotPingPhase.Connecting
    PingStatus.SendingAnnounce -> BotPingPhase.SendingAnnounce
    is PingStatus.FindingPath -> BotPingPhase.FindingPath(secondsRemaining)
    is PingStatus.WaitingReply -> BotPingPhase.WaitingReply(secondsRemaining)
    is PingStatus.Success -> BotPingPhase.Success(rttMs)
    is PingStatus.Failure -> BotPingPhase.Failure
}

data class BotsUiState(
    val nodes: List<BotNode> = emptyList(),
    val activeBotHash: String = "",
    val botAddressMode: BotAddressMode = BotAddressMode.MANUAL,
    val rnsConnected: Boolean = false,
    val rnsSharedInstance: Boolean = false,
    val pingingHash: String? = null,
    val pingPhase: BotPingPhase = BotPingPhase.Idle,
    val processStartMs: Long = 0L,
)

@HiltViewModel
class BotsViewModel @Inject constructor(
    private val rnsManager: WardriveRnsManager,
    private val settingsRepository: SettingsRepository,
) : ViewModel() {

    private val _uiState = MutableStateFlow(BotsUiState(processStartMs = rnsManager.processStartMs))
    val uiState: StateFlow<BotsUiState> = _uiState.asStateFlow()

    init {
        rnsManager.botNodes
            .onEach { nodes -> _uiState.update { it.copy(nodes = nodes) } }
            .launchIn(viewModelScope)

        settingsRepository.settings
            .onEach { settings ->
                _uiState.update {
                    it.copy(activeBotHash = settings.activeBotHash, botAddressMode = settings.botAddressMode)
                }
            }
            .launchIn(viewModelScope)

        rnsManager.connected
            .onEach { connected -> _uiState.update { it.copy(rnsConnected = connected) } }
            .launchIn(viewModelScope)

        rnsManager.sharedInstance
            .onEach { shared -> _uiState.update { it.copy(rnsSharedInstance = shared) } }
            .launchIn(viewModelScope)

        // Shared with the Map screen — pinging a bot from either screen updates both.
        rnsManager.pingSession
            .onEach { session ->
                _uiState.update { it.copy(pingingHash = session.hash, pingPhase = session.status.toBotPingPhase()) }
            }
            .launchIn(viewModelScope)

        // Listening for bot announces shouldn't require the user to start a wardrive
        // session first — kick off the RNS connection as soon as this screen is opened.
        // No-op if already started (e.g. by the foreground service or a ping).
        viewModelScope.launch {
            rnsManager.start(settingsRepository.settings.first())
        }
    }

    /** Manually retries the RNS shared-instance connection right away, rather than waiting for the background retry. */
    fun reconnect() {
        viewModelScope.launch {
            rnsManager.reconnect(settingsRepository.settings.first())
        }
    }

    /** Selecting a node from the stream makes it the active bot and switches to Automatic mode. */
    fun setActive(hash: String) {
        viewModelScope.launch {
            val current = settingsRepository.settings.first()
            settingsRepository.updateSettings(
                current.copy(botAddressMode = BotAddressMode.AUTOMATIC, activeBotHash = hash)
            )
        }
    }

    fun clearActive() {
        viewModelScope.launch {
            val current = settingsRepository.settings.first()
            settingsRepository.updateSettings(current.copy(activeBotHash = ""))
        }
    }

    /** Removes a bot from the stream. It reappears the next time it announces. */
    fun deleteNode(hash: String) {
        rnsManager.removeBotNode(hash)
    }

    /**
     * Pings a bot directly from the announce stream, without needing to go through
     * Settings/Map. Delegates to [WardriveRnsManager.pingBot] — the shared [BotsUiState]
     * fields above are just a reactive view of [WardriveRnsManager.pingSession], so this
     * ping (and its result) is visible on the Map screen too, and no-ops if a ping
     * initiated from there is already in flight.
     */
    fun pingNode(hash: String) {
        viewModelScope.launch {
            val settings = settingsRepository.settings.first()
            rnsManager.pingBot(settings, hash)
        }
    }
}
