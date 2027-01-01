package net.reticulum.wardrive.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import net.reticulum.wardrive.R

/**
 * Shared notification identity/content used by both [WardriveForegroundService] (while a
 * session is active) and [net.reticulum.wardrive.WardriveApplication] (to show the inactive
 * state immediately on app start, before any session has ever been started).
 */
object SessionNotifications {
    const val CHANNEL_ID = "wardrive_session"
    const val ID = 1
    const val ACTION_STOP = "net.reticulum.wardrive.action.STOP_SESSION"
    const val ACTION_TOGGLE_PAUSE = "net.reticulum.wardrive.action.TOGGLE_PAUSE"

    fun createChannel(context: Context) {
        val channel = NotificationChannel(
            CHANNEL_ID,
            context.getString(R.string.notif_channel_name),
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = context.getString(R.string.notif_channel_desc)
        }
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    fun buildInactive(context: Context): Notification {
        val startIntent = Intent(context, WardriveForegroundService::class.java)
        val startPendingIntent = PendingIntent.getForegroundService(
            context, 1, startIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        return NotificationCompat.Builder(context, CHANNEL_ID)
            .setContentTitle(context.getString(R.string.notif_title_inactive))
            .setContentText(context.getString(R.string.notif_text_inactive))
            .setSmallIcon(net.reticulum.wardrive.R.drawable.ic_stat_warrigal)
            .setOngoing(false)
            .addAction(android.R.drawable.ic_media_play, context.getString(R.string.notif_action_start), startPendingIntent)
            .build()
    }

    fun showInactive(context: Context) {
        createChannel(context)
        context.getSystemService(NotificationManager::class.java).notify(ID, buildInactive(context))
    }
}
