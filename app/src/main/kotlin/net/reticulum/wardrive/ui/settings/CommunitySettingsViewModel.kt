package net.reticulum.wardrive.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import net.reticulum.wardrive.community.ApiResult
import net.reticulum.wardrive.community.CommunityApi
import net.reticulum.wardrive.community.CommunityRepository
import net.reticulum.wardrive.community.CommunityToken
import net.reticulum.wardrive.community.CommunityUrl
import net.reticulum.wardrive.community.MeInfo
import net.reticulum.wardrive.community.PrivacyOptions
import javax.inject.Inject

sealed interface ConnectionCheck {
    data object Idle : ConnectionCheck
    data object Checking : ConnectionCheck
    data class Ok(val me: MeInfo) : ConnectionCheck
    data class Failed(val message: String) : ConnectionCheck
}

data class CommunityUiState(
    /** What is typed in the fields. A value is stored only once it is valid, as with the other Settings fields. */
    val urlDraft: String = "",
    val tokenDraft: String = "",
    val trimDraft: String = PrivacyOptions.DEFAULT_TRIM_M.toString(),
    val urlError: String? = null,
    val tokenError: String? = null,
    val trimError: String? = null,
    val inviteCode: String = "",
    val inviteName: String = "",
    val redeeming: Boolean = false,
    val redeemError: String? = null,
    val check: ConnectionCheck = ConnectionCheck.Idle,
    val loaded: Boolean = false,
)

@HiltViewModel
class CommunitySettingsViewModel @Inject constructor(
    private val repository: CommunityRepository,
) : ViewModel() {

    private val _uiState = MutableStateFlow(CommunityUiState())
    val uiState: StateFlow<CommunityUiState> = _uiState.asStateFlow()

    init {
        // Read once to fill the fields. After that the fields are the source of truth while the screen is
        // open; re-reading on every write would fight the keyboard.
        viewModelScope.launch {
            val s = repository.settings.first()
            _uiState.update {
                it.copy(urlDraft = s.serverUrl, tokenDraft = s.token, trimDraft = s.trimRadiusM.toString(), loaded = true)
            }
        }
    }

    fun onUrlChanged(text: String) {
        val normalized = CommunityUrl.normalize(text)
        _uiState.update {
            it.copy(
                urlDraft = text,
                urlError = if (text.isBlank() || normalized != null) null else "Use an https:// address, for example https://your-map.workers.dev",
                check = ConnectionCheck.Idle,
            )
        }
        if (text.isBlank()) viewModelScope.launch { repository.saveServerUrl("") }
        else if (normalized != null) viewModelScope.launch { repository.saveServerUrl(normalized) }
    }

    fun onTokenChanged(text: String) {
        val trimmed = text.trim()
        _uiState.update {
            it.copy(
                tokenDraft = text,
                tokenError = if (trimmed.isEmpty() || CommunityToken.isWellFormed(trimmed)) null else "That does not look like a token (no spaces, 8 to 200 characters)",
                check = ConnectionCheck.Idle,
            )
        }
        if (trimmed.isEmpty()) viewModelScope.launch { repository.saveToken("") }
        else if (CommunityToken.isWellFormed(trimmed)) viewModelScope.launch { repository.saveToken(trimmed) }
    }

    fun onTrimChanged(text: String) {
        when (val r = SettingsValidation.int(text, 0, PrivacyOptions.MAX_TRIM_M)) {
            is Checked.Ok -> {
                _uiState.update { it.copy(trimDraft = text, trimError = null) }
                viewModelScope.launch { repository.saveTrimRadius(r.value) }
            }
            is Checked.Bad -> _uiState.update { it.copy(trimDraft = text, trimError = r.message) }
        }
    }

    fun onInviteCodeChanged(text: String) = _uiState.update { it.copy(inviteCode = text, redeemError = null) }
    fun onInviteNameChanged(text: String) = _uiState.update { it.copy(inviteName = text, redeemError = null) }

    fun forgetToken() {
        _uiState.update { it.copy(tokenDraft = "", tokenError = null, check = ConnectionCheck.Idle) }
        viewModelScope.launch { repository.forgetToken() }
    }

    /** Asks the server who the token belongs to and what is left today. */
    fun checkConnection() {
        val url = CommunityUrl.normalize(_uiState.value.urlDraft)
        val token = _uiState.value.tokenDraft.trim()
        if (url == null) return _uiState.update { it.copy(check = ConnectionCheck.Failed("Enter the server address first")) }
        if (!CommunityToken.isWellFormed(token)) return _uiState.update { it.copy(check = ConnectionCheck.Failed("Enter your token first")) }
        _uiState.update { it.copy(check = ConnectionCheck.Checking) }
        viewModelScope.launch {
            val r = withContext(Dispatchers.IO) { CommunityApi(url).me(token) }
            _uiState.update {
                it.copy(
                    check = when (r) {
                        is ApiResult.Ok -> ConnectionCheck.Ok(r.value)
                        is ApiResult.ServerError -> ConnectionCheck.Failed(r.message)
                        is ApiResult.NetworkError -> ConnectionCheck.Failed(r.message)
                    },
                )
            }
        }
    }

    /** Optional convenience: turns an invite code into a token and stores it, instead of pasting one. */
    fun redeemInvite() {
        val state = _uiState.value
        val url = CommunityUrl.normalize(state.urlDraft)
            ?: return _uiState.update { it.copy(redeemError = "Enter the server address first") }
        if (state.inviteCode.isBlank() || state.inviteName.isBlank()) {
            return _uiState.update { it.copy(redeemError = "Enter the invite code and the name you want to appear as") }
        }
        _uiState.update { it.copy(redeeming = true, redeemError = null) }
        viewModelScope.launch {
            val r = withContext(Dispatchers.IO) { CommunityApi(url).redeem(state.inviteCode, state.inviteName) }
            when (r) {
                is ApiResult.Ok -> {
                    repository.saveToken(r.value)
                    _uiState.update {
                        it.copy(tokenDraft = r.value, tokenError = null, inviteCode = "", redeeming = false, check = ConnectionCheck.Idle)
                    }
                    checkConnection()
                }
                is ApiResult.ServerError -> _uiState.update { it.copy(redeeming = false, redeemError = r.message) }
                is ApiResult.NetworkError -> _uiState.update { it.copy(redeeming = false, redeemError = r.message) }
            }
        }
    }
}
