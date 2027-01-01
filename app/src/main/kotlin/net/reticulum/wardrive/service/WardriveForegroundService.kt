package net.reticulum.wardrive.service

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.IBinder
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.core.app.NotificationCompat
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import net.reticulum.wardrive.R
import net.reticulum.wardrive.data.SettingsRepository
import net.reticulum.wardrive.data.model.SendMode
import net.reticulum.wardrive.data.model.WardriveSettings
import net.reticulum.wardrive.location.WardriveLocationTracker
import net.reticulum.wardrive.location.WardriveLocationTrackerFactory
import net.reticulum.wardrive.data.model.label
import net.reticulum.wardrive.rns.FirmwareResponderManager
import net.reticulum.wardrive.rns.RnsEvent
import net.reticulum.wardrive.rns.WardriveLxmfManager
import net.reticulum.wardrive.rns.WardriveRnsManager
import net.reticulum.wardrive.session.DeviceState
import javax.inject.Inject

@AndroidEntryPoint
class WardriveForegroundService : Service() {

    @Inject lateinit var rnsManager: WardriveRnsManager
    @Inject lateinit var lxmfManager: WardriveLxmfManager
    @Inject lateinit var responderManager: FirmwareResponderManager
    @Inject lateinit var settingsRepository: SettingsRepository
    @Inject lateinit var deviceState: DeviceState

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private lateinit var locationTracker: WardriveLocationTracker
    private var currentSettings: WardriveSettings = WardriveSettings()
    private var pointsSent: Int = 0
    private var pointsReceived: Int = 0
    private lateinit var beepPlayer: BeepPlayer
    private var beaconRingtone: android.media.Ringtone? = null
    private var replyRingtone: android.media.Ringtone? = null
    private var noReplyRingtone: android.media.Ringtone? = null

    @javax.inject.Inject lateinit var nodePinger: net.reticulum.wardrive.nodeping.NodePinger
    @javax.inject.Inject lateinit var liveUploader: net.reticulum.wardrive.nodeping.LiveUploader
    @javax.inject.Inject lateinit var nodeSettings: net.reticulum.wardrive.nodeping.NodeSettingsRepository

    companion object {
        const val NOTIF_CHANNEL_ID = SessionNotifications.CHANNEL_ID
        const val NOTIF_ID = SessionNotifications.ID
        const val ACTION_STOP = SessionNotifications.ACTION_STOP
        const val ACTION_TOGGLE_PAUSE = SessionNotifications.ACTION_TOGGLE_PAUSE
        private const val ACTION_SINGLE_PING = "net.reticulum.wardrive.SINGLE_PING"

        private val _isRunning = MutableStateFlow(false)

        // Reflects whether the service is actually alive — observed by MapViewModel so the
        // in-app session toggle stays in sync whether the session is stopped from the app's
        // own button or from the notification's "Stop session" action.
        val isRunning: StateFlow<Boolean> = _isRunning.asStateFlow()

        private val _isPaused = MutableStateFlow(false)

        // A paused session keeps GPS and the shared-instance connection but transmits nothing, so
        // resuming is instant. Held here (like isRunning) so the map and the notification agree.
        val isPaused: StateFlow<Boolean> = _isPaused.asStateFlow()

        // Shutting Reticulum down writes the known-destinations table to disk and closes the
        // interfaces, which is slow enough on a phone to trip the "app not responding" dialog if it
        // runs on the main thread (onDestroy does). It runs here instead, in a scope the service
        // does not own, and the next session start waits for it so the two never overlap.
        private val teardownScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        @Volatile private var teardown: Job? = null

        /** Pause a running session, or resume a paused one. Does nothing when no session runs. */
        fun togglePause(context: Context) {
            context.startService(Intent(context, WardriveForegroundService::class.java).apply { action = ACTION_TOGGLE_PAUSE })
        }

        /** One ping with no session: connect, ping, publish, stop. Does nothing while a session runs. */
        fun singlePing(context: Context) {
            context.startForegroundService(
                Intent(context, WardriveForegroundService::class.java).apply { action = ACTION_SINGLE_PING },
            )
        }

        fun start(context: Context) {
            context.startForegroundService(Intent(context, WardriveForegroundService::class.java))
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, WardriveForegroundService::class.java))
        }
    }

    override fun onCreate() {
        super.onCreate()
        locationTracker = WardriveLocationTrackerFactory.create(this)
        beepPlayer = BeepPlayer(this)
        SessionNotifications.createChannel(this)
    }

    /** True while the service is only up for one ping. */
    private var singleOnly = false

    private fun startSinglePing() {
        singleOnly = true
        serviceScope.launch {
            val node = nodeSettings.settings.first()
            if (!node.internetOff) {
                nodePinger.tell("Turn internet off in your radio app, then tap the red button")
                stopSelf()
                return@launch
            }
            teardown?.join()
            currentSettings = settingsRepository.settings.first()
            rnsManager.start(currentSettings)
            nodePinger.tell("Getting your position")
            val fix = kotlinx.coroutines.CompletableDeferred<Pair<Double, Double>>()
            try {
                locationTracker.requestLocationUpdates(
                    highAccuracy = true, intervalMs = 1_000L, minUpdateIntervalMs = 500L,
                ) { lat, lon ->
                    // Kept up to date after the first fix, for a link test retry.
                    nodePinger.position(lat, lon)
                    fix.complete(lat to lon)
                }
            } catch (e: SecurityException) {
                stopSelf()
                return@launch
            }
            val here = kotlinx.coroutines.withTimeoutOrNull(20_000L) { fix.await() }
            if (here == null) {
                nodePinger.tell("No position, so no ping was sent")
            } else {
                val before = nodePinger.status.value.sent
                // A fresh connection has to learn the way to a node first, so give it a few goes.
                var tries = 0
                while (nodePinger.status.value.sent == before && tries++ < 8) {
                    kotlinx.coroutines.delay(2_500L)
                    nodePinger.ping(here.first, here.second, 10, 0, force = true, manualTap = true)
                }
                if (nodePinger.status.value.sent > before) {
                    playBeaconSound()
                    liveUploader.uploadPending()
                    // An unanswered link test is tried once more, so stay up for it.
                    val tested = nodePinger.status.value.sent
                    nodePinger.awaitRetry()
                    if (nodePinger.status.value.sent > tested) {
                        playBeaconSound()
                        liveUploader.uploadPending()
                    }
                }
                kotlinx.coroutines.delay(1_500L)
            }
            locationTracker.removeLocationUpdates()
            stopSelf()
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }

        if (intent?.action == ACTION_TOGGLE_PAUSE) {
            // Handled on its own: falling through would run the whole startup again (second set of
            // collectors, a second location request) for what is only a state flip.
            if (_isRunning.value) setPaused(!_isPaused.value)
            return START_STICKY
        }

        val single = intent?.action == ACTION_SINGLE_PING
        if (single && _isRunning.value) return START_STICKY
        startForeground(NOTIF_ID, buildNotification())
        _isRunning.value = true
        _isPaused.value = false
        nodePinger.paused = false
        if (single) {
            startSinglePing()
            return START_NOT_STICKY
        }
        singleOnly = false

        // Flight mode ends the session at once, without asking: the phone gets no position fix with it on and
        // the RNode's Bluetooth link drops, so a running session would only record nothing.
        serviceScope.launch {
            deviceState.airplaneMode.collect { on ->
                if (on) {
                    android.os.Handler(android.os.Looper.getMainLooper()).post {
                        android.widget.Toast.makeText(applicationContext, "Session stopped: Flight mode was turned on", android.widget.Toast.LENGTH_LONG).show()
                    }
                    stopSelf()
                }
            }
        }

        // Keep currentSettings live — changes (Smart Location, interval, etc.) take effect immediately
        serviceScope.launch {
            settingsRepository.settings.collect { settings ->
                currentSettings = settings
                updateNotification()
            }
        }

        serviceScope.launch {
            teardown?.join()
            val initSettings = settingsRepository.settings.first()
            rnsManager.start(initSettings)
            lxmfManager.start()
            if (initSettings.sendMode == SendMode.NODE) {
                nodePinger.newSession()
                nodePinger.listening = true
                launchNodeMirror()
            }
            if (initSettings.sendMode == SendMode.RESPONDER) {
                // No bot and no path to wait for: probes are PLAIN broadcasts answered by the RNode itself.
                responderManager.start(initSettings)
                launchResponderStatusMirror()
            } else if (initSettings.effectiveBotHashes().isNotEmpty() &&
                initSettings.sendMode != SendMode.ANNOUNCE && initSettings.sendMode != SendMode.NODE) {
                rnsManager.waitForPath(initSettings, timeoutSecs = initSettings.pathRequestTimeoutSecs)
            }
            startLocationUpdates()
        }

        serviceScope.launch {
            rnsManager.logEntries.collect { entries ->
                pointsSent = entries.size
                updateNotification()
            }
        }

        serviceScope.launch {
            rnsManager.events.collect { event ->
                when (event) {
                    is RnsEvent.BeaconSent -> {
                        playBeaconSound()
                        playBeaconVibration()
                    }
                    is RnsEvent.ProbeReply -> {
                        playReplySound()
                        playReplyVibration()
                        pointsReceived++
                        updateNotification()
                    }
                    else -> Unit
                }
            }
        }

        return START_STICKY
    }

    private fun setPaused(paused: Boolean) {
        _isPaused.value = paused
        nodePinger.paused = paused
        responderManager.setPaused(paused)
        updateNotification()
    }

    override fun onDestroy() {
        _isRunning.value = false
        _isPaused.value = false
        nodePinger.cancelRetry()
        locationTracker.removeLocationUpdates()
        serviceScope.cancel()
        beaconRingtone?.stop()
        beaconRingtone = null
        replyRingtone?.stop()
        replyRingtone = null
        noReplyRingtone?.stop()
        noReplyRingtone = null
        beepPlayer.release()
        teardown = teardownScope.launch {
            // Asked for again before the next drive, so a forgotten tick cannot colour points wrongly.
            // A single ping is not a drive, so it leaves the tick alone.
            if (!singleOnly) nodeSettings.setInternetOff(false)
            nodePinger.nextPingAt(0)
            nodePinger.listening = false
            nodePinger.waitingToMove(false)
            liveUploader.uploadPending()
            lxmfManager.stop()
            responderManager.stop()
            rnsManager.stop()
        }
        // Detach (not remove) — the notification stays visible as a plain, dismissible
        // notification offering a "Start session" action, instead of disappearing entirely.
        stopForeground(STOP_FOREGROUND_DETACH)
        SessionNotifications.showInactive(this)
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    /** Mirrors the responder's counters into the notification (sent / replied). */
    private fun launchResponderStatusMirror() {
        serviceScope.launch {
            // The responder never raises RnsEvent.BeaconSent, so the beep and vibration follow its sent counter.
            val sentCounter = SentCounter()
            val repliedCounter = SentCounter()
            val lostCounter = SentCounter()
            responderManager.status.collect { status ->
                if (sentCounter.advance(status.sent)) {
                    playBeaconSound()
                    playBeaconVibration()
                }
                if (lostCounter.advance(status.lost)) playNoReplySound()
                if (repliedCounter.advance(status.replied)) {
                    playReplySound()
                    playReplyVibration()
                }
                pointsSent = status.sent
                pointsReceived = status.replied
                updateNotification()
            }
        }
    }

    /** Beeps and counters for node pings, and the loop that feeds the shared map. */
    private fun launchNodeMirror() {
        serviceScope.launch {
            val sent = SentCounter()
            val replied = SentCounter()
            val lost = SentCounter()
            nodePinger.status.collect { status ->
                if (sent.advance(status.sent)) { playBeaconSound(); playBeaconVibration() }
                if (lost.advance(status.lost)) playNoReplySound()
                if (replied.advance(status.replied)) { playReplySound(); playReplyVibration() }
                pointsSent = status.sent
                pointsReceived = status.replied
                updateNotification()
            }
        }
        serviceScope.launch {
            while (true) {
                liveUploader.uploadPending()?.let { android.util.Log.w("WardriveService", it) }
                kotlinx.coroutines.delay(15_000L)
            }
        }
    }

    private var lastAutoPingMs = 0L

    /** Pings when the chosen number of seconds has passed, moving or not. */
    private suspend fun autoPing(lat: Double, lon: Double, timeoutSecs: Int) {
        val node = nodeSettings.settings.first()
        nodePinger.position(lat, lon)
        if (!node.autoPing) {
            // Listen only.
            nodePinger.waitingToMove(false)
            return nodePinger.nextPingAt(0)
        }
        val now = android.os.SystemClock.elapsedRealtime()
        // Half a second of slack, or a fix arriving a little early waits a whole extra round.
        if (now - lastAutoPingMs < node.everySecs * 1000L - 500L) return
        if (nodePinger.near(lat, lon)) {
            nodePinger.waitingToMove(true)
            return nodePinger.nextPingAt(0)
        }
        nodePinger.waitingToMove(false)
        if (nodePinger.covered(lat, lon)) {
            nodePinger.tell("This square was answered in the last 7 days, so no ping")
            return nodePinger.nextPingAt(0)
        }
        lastAutoPingMs = now
        nodePinger.nextPingAt(now + node.everySecs * 1000L)
        val wait = net.reticulum.wardrive.nodeping.NodePingRules.replyWait(timeoutSecs, node.everySecs)
        nodePinger.ping(lat, lon, wait, 0, force = true)
    }

    private fun startLocationUpdates() {
        if (currentSettings.sendMode == SendMode.RESPONDER) {
            // The probe engine paces itself (~1 s) and needs fix accuracy, provider and time to
            // reject bad positions, so it gets full fixes at 1 Hz instead of the beacon interval.
            try {
                locationTracker.requestFixUpdates(
                    highAccuracy = true,
                    intervalMs = 1_000L,
                    minUpdateIntervalMs = 500L,
                ) { fix -> responderManager.onFix(fix) }
            } catch (e: SecurityException) {
                stopSelf()
            }
            return
        }
        // Node pings run on their own timer, fed by frequent fixes so it keeps going with the screen off.
        val intervalMs = if (currentSettings.sendMode == SendMode.NODE) 2_000L
        else (currentSettings.announceIntervalSecs * 1000L).coerceAtLeast(10_000L)
        try {
            locationTracker.requestLocationUpdates(
                highAccuracy = true,
                intervalMs = intervalMs,
                minUpdateIntervalMs = intervalMs / 2,
            ) { lat, lon ->
                if (_isPaused.value) return@requestLocationUpdates
                serviceScope.launch {
                    val settings = currentSettings
                    if (settings.sendMode == SendMode.NODE) {
                        autoPing(lat, lon, settings.pingTimeoutSecs)
                    } else {
                        rnsManager.sendBeacon(lat, lon, settings)
                    }
                }
            }
        } catch (e: SecurityException) {
            stopSelf()
        }
    }

    private fun playBeaconSound() {
        if (!currentSettings.beaconFeedbackEnabled) return
        val uri = currentSettings.beaconSoundUri.takeIf { it.isNotEmpty() } ?: return
        if (beepPlayer.play(uri)) return
        runCatching {
            // Kept in a field: a Ringtone nobody references can be collected, which cuts the sound off.
            beaconRingtone = RingtoneManager.getRingtone(applicationContext, Uri.parse(uri))?.also { it.play() }
        }
    }

    /** The sound for a probe that timed out unanswered. */
    private fun playNoReplySound() {
        if (!currentSettings.beaconFeedbackEnabled) return
        val uri = currentSettings.noReplySoundUri.takeIf { it.isNotEmpty() } ?: return
        if (beepPlayer.play(uri)) return
        runCatching {
            noReplyRingtone = RingtoneManager.getRingtone(applicationContext, Uri.parse(uri))?.also { it.play() }
        }
    }

    /** The sound for an incoming reply; separate from the outgoing one so the two can be told apart. */
    private fun playReplySound() {
        if (!currentSettings.beaconFeedbackEnabled) return
        val uri = currentSettings.replySoundUri.takeIf { it.isNotEmpty() } ?: return
        if (beepPlayer.play(uri)) return
        runCatching {
            replyRingtone = RingtoneManager.getRingtone(applicationContext, Uri.parse(uri))?.also { it.play() }
        }
    }

    private fun playBeaconVibration() = vibrate(VibrationPatterns.OUTGOING)

    private fun playReplyVibration() = vibrate(VibrationPatterns.INCOMING)

    private fun vibrate(pattern: LongArray) {
        if (!currentSettings.beaconFeedbackEnabled || !currentSettings.beaconVibrate) return
        val effect = VibrationEffect.createWaveform(pattern, -1)
        // Failures are logged, not swallowed: a missing VIBRATE permission once made this silently do nothing.
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                (getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)
                    ?.defaultVibrator?.vibrate(effect)
            } else {
                @Suppress("DEPRECATION")
                (getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator)?.vibrate(effect)
            }
        }.onFailure { android.util.Log.w("WardriveService", "vibration failed", it) }
    }

    private fun updateNotification() {
        getSystemService(NotificationManager::class.java).notify(NOTIF_ID, buildNotification())
    }

    private fun buildNotification(): Notification {
        val modeLabel = currentSettings.sendMode.label
        val text = if (currentSettings.sendMode == SendMode.PROBE || currentSettings.sendMode == SendMode.RESPONDER ||
            currentSettings.sendMode == SendMode.NODE) {
            getString(R.string.notif_text_sent_received_format, pointsSent, pointsReceived)
        } else {
            getString(R.string.notif_text_sent_format, pointsSent)
        }

        val paused = _isPaused.value
        val pauseIntent = Intent(this, WardriveForegroundService::class.java).apply { action = ACTION_TOGGLE_PAUSE }
        val pausePendingIntent = PendingIntent.getService(
            this, 2, pauseIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val stopIntent = Intent(this, WardriveForegroundService::class.java).apply { action = ACTION_STOP }
        val stopPendingIntent = PendingIntent.getService(
            this, 0, stopIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        return NotificationCompat.Builder(this, NOTIF_CHANNEL_ID)
            .setContentTitle(getString(if (paused) R.string.notif_title_paused_format else R.string.notif_title_format, modeLabel))
            .setContentText(if (paused) getString(R.string.notif_text_paused) else text)
            .setSmallIcon(net.reticulum.wardrive.R.drawable.ic_stat_warrigal)
            .setOngoing(true)
            .addAction(
                if (paused) android.R.drawable.ic_media_play else android.R.drawable.ic_media_pause,
                getString(if (paused) R.string.notif_action_resume else R.string.notif_action_pause),
                pausePendingIntent,
            )
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, getString(R.string.notif_action_stop), stopPendingIntent)
            .build()
    }
}
