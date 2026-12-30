package net.reticulum.wardrive.nodeping

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import net.reticulum.wardrive.community.CommunityUrl
import net.reticulum.wardrive.data.local.WardriveSampleDao
import net.reticulum.wardrive.data.local.WardriveSampleEntity
import net.reticulum.wardrive.util.MiniJson
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

/** Sends finished pings to the shared map. Points that cannot be sent wait in the database. */
@Singleton
class LiveUploader @Inject constructor(
    private val dao: WardriveSampleDao,
    private val settingsRepository: NodeSettingsRepository,
) {
    private val busy = Mutex()

    private var nextSyncMs = 0L

    private val _note = MutableStateFlow<String?>(null)
    /** Why pings are not reaching the public map, when they aren't. */
    val note: StateFlow<String?> = _note.asStateFlow()
    private var keptHome = 0

    private val _uploaded = MutableStateFlow(0)
    /** Pings the public map has accepted since the app started. */
    val uploaded: StateFlow<Int> = _uploaded.asStateFlow()

    /** Swaps node addresses with the map, so one tester's find helps everyone. */
    private suspend fun syncNodes(base: String, settings: NodeSettings) {
        if (System.currentTimeMillis() < nextSyncMs) return
        nextSyncMs = System.currentTimeMillis() + SYNC_EVERY_MS
        var conn: HttpURLConnection? = null
        try {
            conn = (URL("$base/api/nodes?v=2").openConnection() as HttpURLConnection).apply {
                connectTimeout = 15_000
                readTimeout = 20_000
                instanceFollowRedirects = false
                if (settings.answeredNodes.isNotEmpty()) {
                    requestMethod = "POST"
                    doOutput = true
                    setRequestProperty("Content-Type", "application/json")
                }
            }
            if (settings.answeredNodes.isNotEmpty()) {
                val body = MiniJson.toJson(mapOf("nodes" to settings.answeredNodes.toList())).toByteArray(Charsets.UTF_8)
                conn.outputStream.use { it.write(body) }
            }
            if (conn.responseCode == 200) {
                val text = conn.inputStream.bufferedReader().use { it.readText() }.take(MAX_REPLY)
                settingsRepository.addAnsweredNodes(Regex("[0-9a-f]{32}").findAll(text).map { it.value }.toList())
            }
        } catch (e: java.io.IOException) {
            nextSyncMs = 0L
        } catch (e: IllegalArgumentException) {
            nextSyncMs = 0L
        } finally {
            conn?.disconnect()
        }
    }

    /** Returns a short note when something needs the user's attention, otherwise null. */
    suspend fun uploadPending(): String? = withContext(Dispatchers.IO) {
        busy.withLock {
            val settings = settingsRepository.settings.first()
            if (!settings.liveShare) return@withLock null.also { _note.value = "Offline: pings stay on this phone" }
            val base = CommunityUrl.normalize(settings.mapUrl) ?: return@withLock "Map address is missing"
            syncNodes(base, settings)
            if (settings.homeLat == null) {
                _note.value = "Not publishing: set your home zone in Settings"
                return@withLock _note.value
            }

            val pending = dao.unshared(BATCH)
            val (held, send) = pending.partition {
                NodePingRules.withheld(it.lat, it.lon, settings.homeLat, settings.homeLon, settings.homeRadiusM)
            }
            if (held.isNotEmpty()) {
                dao.setShared(held.map { it.id }, SHARE_WITHHELD)
                keptHome += held.size
                _note.value = "$keptHome near home kept private (${settings.homeRadiusM} m)"
            }
            if (send.isEmpty()) return@withLock null

            when (val code = post(base, settings, send)) {
                200 -> {
                    dao.setShared(send.map { it.id }, SHARE_SENT)
                    _uploaded.value += send.size
                    if (held.isEmpty()) _note.value = null
                    null
                }
                429 -> "The shared map is full for today"
                null -> "Map unreachable, will retry"
                else -> "Map error $code, will retry"
            }
        }
    }

    private fun post(base: String, settings: NodeSettings, rows: List<WardriveSampleEntity>): Int? {
        val body = MiniJson.toJson(
            mapOf(
                "points" to rows.map { r ->
                    mapOf(
                        "id" to "%08x-%d-%d".format(Locale.ROOT, r.session, r.seq, r.timestampMs),
                        // Four decimals is about 10 m.
                        "lat" to Math.round(r.lat * 10_000) / 10_000.0,
                        "lon" to Math.round(r.lon * 10_000) / 10_000.0,
                        "t" to r.timestampMs,
                        "result" to NodePingRules.resultOf(r.net, r.responderId != null).id,
                        "who" to settings.name,
                        "node" to r.responderId?.takeIf { it != REPEATER_ID }?.let { "%08x".format(Locale.ROOT, it) },
                        "rtt" to r.rttMs,
                    )
                },
            ),
        ).toByteArray(Charsets.UTF_8)
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL("$base/api/points").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 15_000
                readTimeout = 20_000
                instanceFollowRedirects = false
                doOutput = true
                setRequestProperty("Content-Type", "application/json")
                setFixedLengthStreamingMode(body.size)
            }
            conn.outputStream.use { it.write(body) }
            conn.responseCode
        } catch (e: java.io.IOException) {
            null
        } catch (e: IllegalArgumentException) {
            null
        } finally {
            conn?.disconnect()
        }
    }

    private companion object {
        const val BATCH = 100
        const val SYNC_EVERY_MS = 120_000L
        const val MAX_REPLY = 64 * 1024
    }
}
