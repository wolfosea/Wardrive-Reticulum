package net.reticulum.wardrive.ui.offline

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import net.reticulum.wardrive.data.SettingsRepository
import net.reticulum.wardrive.offline.OfflineArea
import net.reticulum.wardrive.offline.OfflineDownloadRequest
import net.reticulum.wardrive.offline.OfflineDownloadState
import net.reticulum.wardrive.offline.OfflineMapManager
import javax.inject.Inject

@HiltViewModel
class OfflineMapsViewModel @Inject constructor(
    private val manager: OfflineMapManager,
    settingsRepository: SettingsRepository,
) : ViewModel() {
    val areas: StateFlow<List<OfflineArea>> = manager.areas
    val usedBytes: StateFlow<Long> = manager.usedBytes
    val state: StateFlow<OfflineDownloadState> = manager.state
    val online: StateFlow<Boolean> = manager.online
    val styleUrl: StateFlow<String> = settingsRepository.settings.map { it.mapStyleUrl }
        .stateIn(viewModelScope, SharingStarted.Eagerly, "")

    init { refresh() }

    fun refresh() { viewModelScope.launch { runCatching { manager.refresh() } } }
    fun isMetered(): Boolean = manager.isMetered()
    fun download(request: OfflineDownloadRequest) = manager.download(request)
    fun cancel() = manager.cancel()
    fun pause() = manager.pause()
    fun resume(group: String) = manager.resume(group)
    fun dismissResult() { manager.dismissResult(); refresh() }
    fun delete(group: String) { viewModelScope.launch { manager.deleteArea(group) } }
    fun deleteAll() { viewModelScope.launch { manager.deleteAll() } }

    companion object {
        /** A freshly reset MapLibre database is a few tens of KB; below this there is nothing worth deleting. */
        const val EMPTY_DB_BYTES = 256 * 1024L
    }

    fun hasStoredTiles(): Boolean = areas.value.isNotEmpty() || usedBytes.value > EMPTY_DB_BYTES
}
