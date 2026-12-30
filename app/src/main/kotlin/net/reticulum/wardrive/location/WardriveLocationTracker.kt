package net.reticulum.wardrive.location

import android.content.Context
import android.location.LocationListener
import android.location.LocationManager
import android.os.Looper
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.GoogleApiAvailability
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import net.reticulum.wardrive.probe.Fix

fun interface LocationUpdateListener {
    fun onLocation(lat: Double, lon: Double)
}

/** Like [LocationUpdateListener] but with what the probe engine needs to judge a fix: accuracy, provider and fix time. */
fun interface FixUpdateListener {
    fun onFix(fix: Fix)
}

private fun android.location.Location.toFix() = Fix(
    lat = latitude,
    lon = longitude,
    accuracyM = if (hasAccuracy()) accuracy else null,
    provider = provider,
    timeMs = time,
)

interface WardriveLocationTracker {
    fun requestLocationUpdates(
        highAccuracy: Boolean,
        intervalMs: Long,
        minUpdateIntervalMs: Long,
        listener: LocationUpdateListener,
    )

    /** Same as [requestLocationUpdates] but delivers full [Fix]es. Replaces any previous request. */
    fun requestFixUpdates(
        highAccuracy: Boolean,
        intervalMs: Long,
        minUpdateIntervalMs: Long,
        listener: FixUpdateListener,
    )

    fun removeLocationUpdates()

    fun getLastLocation(onResult: (lat: Double, lon: Double) -> Unit)
}

class FusedWardriveLocationTracker(context: Context) : WardriveLocationTracker {
    private val client = LocationServices.getFusedLocationProviderClient(context)
    private var callback: LocationCallback? = null

    override fun requestLocationUpdates(
        highAccuracy: Boolean,
        intervalMs: Long,
        minUpdateIntervalMs: Long,
        listener: LocationUpdateListener,
    ) {
        val priority = if (highAccuracy) Priority.PRIORITY_HIGH_ACCURACY else Priority.PRIORITY_BALANCED_POWER_ACCURACY
        val request = LocationRequest.Builder(priority, intervalMs)
            .setMinUpdateIntervalMillis(minUpdateIntervalMs)
            .build()
        val cb = object : LocationCallback() {
            override fun onLocationResult(result: LocationResult) {
                result.lastLocation?.let { listener.onLocation(it.latitude, it.longitude) }
            }
        }
        client.requestLocationUpdates(request, cb, Looper.getMainLooper())
        callback = cb
    }

    override fun requestFixUpdates(
        highAccuracy: Boolean,
        intervalMs: Long,
        minUpdateIntervalMs: Long,
        listener: FixUpdateListener,
    ) {
        removeLocationUpdates()
        val priority = if (highAccuracy) Priority.PRIORITY_HIGH_ACCURACY else Priority.PRIORITY_BALANCED_POWER_ACCURACY
        val request = LocationRequest.Builder(priority, intervalMs)
            .setMinUpdateIntervalMillis(minUpdateIntervalMs)
            .build()
        val cb = object : LocationCallback() {
            override fun onLocationResult(result: LocationResult) {
                result.lastLocation?.let { listener.onFix(it.toFix()) }
            }
        }
        client.requestLocationUpdates(request, cb, Looper.getMainLooper())
        callback = cb
    }

    override fun removeLocationUpdates() {
        callback?.let { client.removeLocationUpdates(it) }
        callback = null
    }

    override fun getLastLocation(onResult: (lat: Double, lon: Double) -> Unit) {
        client.lastLocation.addOnSuccessListener { location ->
            location?.let { onResult(it.latitude, it.longitude) }
        }
    }
}

class SystemWardriveLocationTracker(context: Context) : WardriveLocationTracker {
    private val locationManager = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager
    private var listener: LocationListener? = null

    private fun pickProvider(highAccuracy: Boolean): String {
        val preferred = if (highAccuracy) LocationManager.GPS_PROVIDER else LocationManager.NETWORK_PROVIDER
        val fallback = if (highAccuracy) LocationManager.NETWORK_PROVIDER else LocationManager.GPS_PROVIDER
        return if (runCatching { locationManager.isProviderEnabled(preferred) }.getOrDefault(false)) {
            preferred
        } else {
            fallback
        }
    }

    override fun requestLocationUpdates(
        highAccuracy: Boolean,
        intervalMs: Long,
        minUpdateIntervalMs: Long,
        listener: LocationUpdateListener,
    ) {
        val provider = pickProvider(highAccuracy)
        val androidListener = LocationListener { location -> listener.onLocation(location.latitude, location.longitude) }
        this.listener = androidListener
        locationManager.requestLocationUpdates(provider, intervalMs, 0f, androidListener, Looper.getMainLooper())
    }

    override fun requestFixUpdates(
        highAccuracy: Boolean,
        intervalMs: Long,
        minUpdateIntervalMs: Long,
        listener: FixUpdateListener,
    ) {
        removeLocationUpdates()
        val provider = pickProvider(highAccuracy)
        val androidListener = LocationListener { location -> listener.onFix(location.toFix()) }
        this.listener = androidListener
        locationManager.requestLocationUpdates(provider, intervalMs, 0f, androidListener, Looper.getMainLooper())
    }

    override fun removeLocationUpdates() {
        listener?.let { locationManager.removeUpdates(it) }
        listener = null
    }

    override fun getLastLocation(onResult: (lat: Double, lon: Double) -> Unit) {
        listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)
            .mapNotNull { runCatching { locationManager.getLastKnownLocation(it) }.getOrNull() }
            .maxByOrNull { it.time }
            ?.let { onResult(it.latitude, it.longitude) }
    }
}

object WardriveLocationTrackerFactory {
    fun create(context: Context): WardriveLocationTracker =
        if (GoogleApiAvailability.getInstance().isGooglePlayServicesAvailable(context) == ConnectionResult.SUCCESS) {
            FusedWardriveLocationTracker(context)
        } else {
            SystemWardriveLocationTracker(context)
        }
}
