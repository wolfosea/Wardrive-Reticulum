package net.reticulum.wardrive.nodeping

import kotlinx.coroutines.flow.first
import net.reticulum.wardrive.community.CommunityUrl
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import javax.inject.Inject
import javax.inject.Singleton

/** Radios listed on the public map, so there is something to ping in a place never visited before. */
@Singleton
class MapAddresses @Inject constructor(private val settingsRepository: NodeSettingsRepository) {
    @Volatile private var radios: List<NodePingRules.MapRadio> = emptyList()
    @Volatile private var nextFetchMs = 0L

    suspend fun near(lat: Double, lon: Double): List<String> {
        if (System.currentTimeMillis() >= nextFetchMs) {
            // A failed fetch is tried again in a minute; a good list is kept for six hours.
            nextFetchMs = System.currentTimeMillis() + 60_000L
            fetch()?.let {
                radios = it
                nextFetchMs = System.currentTimeMillis() + 6 * 3_600_000L
            }
        }
        return NodePingRules.nearbyAddresses(radios, lat, lon)
    }

    private suspend fun fetch(): List<NodePingRules.MapRadio>? {
        val base = CommunityUrl.normalize(settingsRepository.settings.first().mapUrl) ?: return null
        var conn: HttpURLConnection? = null
        return runCatching {
            conn = (URL("$base/api/rmap").openConnection() as HttpURLConnection).apply {
                connectTimeout = 8_000
                readTimeout = 15_000
                instanceFollowRedirects = false
            }
            val rows = JSONObject(conn!!.inputStream.bufferedReader().use { it.readText() }).getJSONArray("nodes")
            (0 until rows.length()).mapNotNull { i ->
                val r = rows.getJSONArray(i)
                val a = r.optJSONArray(6)
                if (a == null || a.length() < 2) null else NodePingRules.MapRadio(
                    r.getDouble(0), r.getDouble(1),
                    a.getString(0).takeIf { it.isNotEmpty() }, a.getString(1).takeIf { it.isNotEmpty() },
                )
            }
        }.also { conn?.disconnect() }.getOrNull()
    }
}
