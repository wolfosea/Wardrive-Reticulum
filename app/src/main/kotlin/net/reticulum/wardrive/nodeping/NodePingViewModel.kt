package net.reticulum.wardrive.nodeping

import android.annotation.SuppressLint
import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class NodePingViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    val repository: NodeSettingsRepository,
) : ViewModel() {
    val settings = repository.settings.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    fun save(block: suspend NodeSettingsRepository.() -> Unit) {
        viewModelScope.launch { repository.block() }
    }

    @SuppressLint("MissingPermission")
    fun setHomeHere(onDone: (String) -> Unit) {
        try {
            LocationServices.getFusedLocationProviderClient(context)
                .getCurrentLocation(Priority.PRIORITY_HIGH_ACCURACY, null)
                .addOnSuccessListener { loc ->
                    if (loc == null) {
                        onDone("No position yet, try again outside")
                    } else {
                        save { setHome(loc.latitude, loc.longitude) }
                        onDone("Home set")
                    }
                }
                .addOnFailureListener { onDone("Could not get a position") }
        } catch (e: SecurityException) {
            onDone("Allow location first")
        }
    }
}
