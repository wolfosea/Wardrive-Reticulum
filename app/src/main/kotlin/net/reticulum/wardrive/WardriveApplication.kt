package net.reticulum.wardrive

import android.app.Application
import dagger.hilt.android.HiltAndroidApp
import net.reticulum.wardrive.service.SessionNotifications

@HiltAndroidApp
class WardriveApplication : Application() {

    override fun onCreate() {
        super.onCreate()
        // Shown immediately on app start, before any session has ever run, so the persistent
        // session control is always available from the notification shade.
        SessionNotifications.showInactive(this)
    }
}
