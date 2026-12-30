package net.reticulum.wardrive.session

import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.provider.Settings
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

/** Live Flight mode and Bluetooth state of the phone, updated as the user toggles them. */
@Singleton
class DeviceState @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private val _airplaneMode = MutableStateFlow(readAirplane())
    val airplaneMode: StateFlow<Boolean> = _airplaneMode.asStateFlow()

    private val _bluetoothOn = MutableStateFlow(readBluetooth())
    val bluetoothOn: StateFlow<Boolean> = _bluetoothOn.asStateFlow()

    init {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context?, intent: Intent?) {
                refresh()
            }
        }
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_AIRPLANE_MODE_CHANGED)
            addAction(BluetoothAdapter.ACTION_STATE_CHANGED)
        }
        context.registerReceiver(receiver, filter)
    }

    /** Re-reads both now (the broadcasts can lag a moment behind the toggle). */
    fun refresh() {
        val air = readAirplane()
        val bt = readBluetooth()
        if (air != _airplaneMode.value || bt != _bluetoothOn.value) android.util.Log.d(TAG, "airplane=$air bluetooth=$bt")
        _airplaneMode.value = air
        _bluetoothOn.value = bt
    }

    private companion object { const val TAG = "SessionState" }

    private fun readAirplane(): Boolean =
        Settings.Global.getInt(context.contentResolver, Settings.Global.AIRPLANE_MODE_ON, 0) != 0

    private fun readBluetooth(): Boolean =
        (context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter?.isEnabled == true
}
