package net.reticulum.wardrive.permissions

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat

/**
 * Single source of truth for what the app needs and why, so the startup gate
 * ([net.reticulum.wardrive.ui.permissions.PermissionsGate]) and any other call site
 * (e.g. the Start Session button) check/request the same things the same way.
 */
object RequiredPermissions {

    /** Needed to attach coordinates to a beacon/ping/probe at all — the app can't do
     *  anything useful without at least one of these. */
    val location = arrayOf(
        Manifest.permission.ACCESS_FINE_LOCATION,
        Manifest.permission.ACCESS_COARSE_LOCATION,
    )

    /** Optional: only controls whether the session notification (status, Pause/Stop actions)
     *  shows in the shade — the location foreground service runs without it.
     *  Only exists as a runtime permission from API 33 (TIRAMISU) — on earlier versions
     *  the foreground service's notification just shows without asking. */
    val notifications: Array<String> =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU)
            arrayOf(Manifest.permission.POST_NOTIFICATIONS)
        else emptyArray()

    /** Optional/secondary: the location foreground service already covers tracking
     *  while the app is actively running, so this isn't required for core function.
     *  Must be requested in its own separate system prompt *after* [location] is
     *  already granted — the OS silently drops it if bundled into the same
     *  RequestMultiplePermissions() call on API 30+. */
    const val backgroundLocation = Manifest.permission.ACCESS_BACKGROUND_LOCATION

    private fun granted(context: Context, permission: String): Boolean =
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

    fun hasLocation(context: Context): Boolean = location.any { granted(context, it) }

    fun hasNotifications(context: Context): Boolean =
        notifications.isEmpty() || granted(context, notifications[0])

    fun hasBackgroundLocation(context: Context): Boolean = granted(context, backgroundLocation)

    /** Blocks normal use until granted — checked on every app start/resume. */
    fun missingRequired(context: Context): List<String> = buildList {
        if (!hasLocation(context)) addAll(location)
    }
}
