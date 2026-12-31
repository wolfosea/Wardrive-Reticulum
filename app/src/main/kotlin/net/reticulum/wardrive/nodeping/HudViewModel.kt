package net.reticulum.wardrive.nodeping

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import net.reticulum.wardrive.data.local.WardriveSampleDao
import net.reticulum.wardrive.data.local.WardriveSampleEntity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import net.reticulum.wardrive.community.CommunityUrl
import net.reticulum.wardrive.data.SettingsRepository
import net.reticulum.wardrive.rns.SharedInstanceRpcClient
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import javax.inject.Inject

/** A node from rmap.world, as the shared map passes it on. */
data class RmapNode(val lat: Double, val lon: Double, val name: String, val radio: Boolean, val kind: String, val info: List<String> = emptyList())

/** One ping on the public map. */
data class PublicPing(val lat: Double, val lon: Double, val day: String, val result: String, val who: String, val node: String, val rtt: Long?)

/** Something on the map that was tapped. [dotId] is set for your own dot, which can be deleted. */
data class MapDetail(val title: String, val lines: List<String>, val dotId: Long? = null)

private const val RMAP_EVERY_MS = 600_000L
private const val STATS_EVERY_MS = 10_000L

/** The extras on the map screen: node positions, the radio's battery and the upload count. */
@HiltViewModel
class HudViewModel @Inject constructor(
    private val nodeSettings: NodeSettingsRepository,
    private val appSettings: SettingsRepository,
    uploader: LiveUploader,
    private val dao: WardriveSampleDao,
) : ViewModel() {
    private var mine: List<WardriveSampleEntity> = emptyList()
    private val shared = MutableStateFlow<List<PublicPing>>(emptyList())

    private val _pingGeoJson = MutableStateFlow<String?>(null)
    /** Your dots over the public squares. Deleting your dots leaves the public squares alone. */
    val pingGeoJson: StateFlow<String?> = _pingGeoJson.asStateFlow()

    fun deleteDot(id: Long) {
        viewModelScope.launch(Dispatchers.IO) { dao.deleteById(id) }
    }

    /** Your dot or a repeater, whichever is nearer the tap; failing those, the square under it. */
    fun detailAt(lat: Double, lon: Double, within: Double, showNodes: Boolean): MapDetail? {
        fun away(a: Double, b: Double) = NodePingRules.distanceMeters(lat, lon, a, b)
        val dot = mine.minByOrNull { away(it.lat, it.lon) }?.takeIf { away(it.lat, it.lon) <= within }
        val node = if (!showNodes) null else {
            _nodes.value.minByOrNull { away(it.lat, it.lon) }?.takeIf { away(it.lat, it.lon) <= within * 1.5 }
        }
        if (node != null && (dot == null || away(node.lat, node.lon) < away(dot.lat, dot.lon))) {
            return MapDetail(
                node.name.ifBlank { "Unnamed node" },
                listOf(node.kind.ifBlank { "Node" }) + node.info +
                    "%.5f, %.5f".format(Locale.ROOT, node.lat, node.lon) + "Listed on rmap.world",
            )
        }
        if (dot != null) return dotDetail(dot)
        return squareDetail(lat, lon)
    }

    private fun dotDetail(row: WardriveSampleEntity): MapDetail {
        val radios = HeardRadio.decode(row.radios)
        return MapDetail(
            NodePingRules.resultOf(row.net, row.responderId != null).words,
            listOfNotNull(
                SimpleDateFormat("d MMM yyyy, HH:mm:ss", Locale.getDefault()).format(Date(row.timestampMs)),
                "%.5f, %.5f".format(Locale.ROOT, row.lat, row.lon),
                row.rttMs?.let { "Reply in $it ms" },
                "Only a link test was tried, and nobody answered. That does not mean there is no coverage here."
                    .takeIf { row.net == NET_UNCONFIRMED },
                row.ulRssiDbm?.let {
                    "Uplink, as reported by %08x (unsigned): RSSI $it dBm, SNR ${row.ulSnrDb ?: "?"} dB".format(Locale.ROOT, row.responderId)
                },
            ) + radios.map { it.describe() }.ifEmpty {
                listOfNotNull(row.dlRssiDbm?.let { "Downlink RSSI $it dBm" }, row.dlSnrDb?.let { "Downlink SNR $it dB" })
            } + when {
                row.net == NET_UNCONFIRMED -> "Not published: unconfirmed"
                row.shared == SHARE_SENT -> "On the public map"
                row.shared == SHARE_WITHHELD -> "Kept private: near home"
                else -> "Not published yet"
            },
            row.id,
        )
    }

    private fun squareDetail(lat: Double, lon: Double): MapDetail? {
        val cell = NodePingRules.square(lat, lon)
        val public = shared.value.filter { NodePingRules.square(it.lat, it.lon) == cell }
        val private = mine.filter { it.shared != SHARE_SENT && NodePingRules.square(it.lat, it.lon) == cell }
        if (public.isEmpty() && private.isEmpty()) return null
        val results = public.map { p -> PingResult.entries.firstOrNull { it.id == p.result } ?: PingResult.NONE } +
            private.map { NodePingRules.resultOf(it.net, it.responderId != null) }
        val nodes = public.map { it.node }.filter { it.isNotBlank() }.distinct()
        val names = public.map { it.who }.distinct()
        return MapDetail(
            "Square: ${NodePingRules.best(results).words}",
            listOfNotNull(
                NodePingRules.tally(results),
                public.maxOfOrNull { it.day }?.let { "Last published ping: $it" },
                nodes.takeIf { it.isNotEmpty() }?.let { "Radios: " + it.take(10).joinToString(", ") },
                names.takeIf { it.isNotEmpty() }?.let { "Pinged by: " + it.take(10).joinToString(", ") },
            ),
        )
    }

    private suspend fun followPublicMap() {
        var after = 0L
        while (true) {
            var more = false
            val base = CommunityUrl.normalize(nodeSettings.settings.first().mapUrl)
            if (base != null) {
                var conn: HttpURLConnection? = null
                runCatching {
                    conn = (URL("$base/api/points?after=$after").openConnection() as HttpURLConnection).apply {
                        connectTimeout = 15_000
                        readTimeout = 30_000
                        instanceFollowRedirects = false
                    }
                    val rows = JSONObject(conn!!.inputStream.bufferedReader().use { it.readText() }).getJSONArray("points")
                    val got = (0 until rows.length()).map { i ->
                        val r = rows.getJSONObject(i)
                        after = maxOf(after, r.getLong("seq"))
                        PublicPing(
                            r.getDouble("lat"), r.getDouble("lon"), r.optString("day"), r.getString("result"),
                            r.optString("who"), r.optString("node"), if (r.isNull("rtt")) null else r.optLong("rtt"),
                        )
                    }
                    if (got.isNotEmpty()) shared.value = shared.value + got
                    more = got.size == 5000
                }
                conn?.disconnect()
            }
            if (!more) delay(60_000L)
        }
    }
    val uploaded = uploader.uploaded
    val uploadNote = uploader.note

    private val _nodes = MutableStateFlow<List<RmapNode>>(emptyList())
    val nodes: StateFlow<List<RmapNode>> = _nodes.asStateFlow()

    private val _geoJson = MutableStateFlow<String?>(null)
    val geoJson: StateFlow<String?> = _geoJson.asStateFlow()

    /** Percent, or null when unknown: it needs Columba's RPC key and a radio that reports it. */
    private val _battery = MutableStateFlow<Int?>(null)
    val battery: StateFlow<Int?> = _battery.asStateFlow()

    private val _internetOn = MutableStateFlow<String?>(null)
    /** The internet link Columba itself reports as up, if any. Only known when its RPC key is set. */
    val internetOn: StateFlow<String?> = _internetOn.asStateFlow()

    init {
        viewModelScope.launch(Dispatchers.IO) { followPublicMap() }
        viewModelScope.launch(Dispatchers.Default) {
            combine(dao.observeNodePings(), shared) { rows, public -> rows to public }.collect { (rows, public) ->
                mine = rows
                _pingGeoJson.value = NodePingGeoJson.build(rows, public)
            }
        }
        viewModelScope.launch(Dispatchers.IO) {
            while (true) {
                val got = fetchNodes()
                if (got != null) {
                    _nodes.value = got
                    _geoJson.value = toGeoJson(got)
                }
                delay(if (got == null) 30_000L else RMAP_EVERY_MS)
            }
        }
        viewModelScope.launch(Dispatchers.IO) {
            while (true) {
                val stats = readStats()
                val interfaces = (stats as? Map<*, *>)?.get("interfaces") as? List<*>
                _battery.value = interfaces?.firstNotNullOfOrNull {
                    ((it as? Map<*, *>)?.get("battery_percent") as? Number)?.toInt()
                }
                _internetOn.value = NodePingRules.internetInterfaces(stats).firstOrNull()
                delay(STATS_EVERY_MS)
            }
        }
    }

    private suspend fun readStats(): Any? {
        val settings = appSettings.settings.first()
        val key = settings.sharedInstanceRpcKey.trim().takeIf { it.isNotEmpty() } ?: return null
        return runCatching {
            SharedInstanceRpcClient.queryInterfaceStats("127.0.0.1", settings.sharedInstanceRpcPort, key.hexToByteArray())
        }.getOrNull()
    }

    private suspend fun fetchNodes(): List<RmapNode>? {
        val base = CommunityUrl.normalize(nodeSettings.settings.first().mapUrl) ?: return null
        var conn: HttpURLConnection? = null
        return runCatching {
            conn = (URL("$base/api/rmap").openConnection() as HttpURLConnection).apply {
                connectTimeout = 15_000
                readTimeout = 30_000
                instanceFollowRedirects = false
            }
            val rows = JSONObject(conn!!.inputStream.bufferedReader().use { it.readText() }).getJSONArray("nodes")
            (0 until rows.length()).map { i ->
                val r: JSONArray = rows.getJSONArray(i)
                val info = r.optJSONArray(5)
                RmapNode(
                    r.getDouble(0), r.getDouble(1), r.getString(2), r.getInt(3) == 1, r.getString(4),
                    (0 until (info?.length() ?: 0)).map { info!!.getString(it) },
                )
            }
        }.also { conn?.disconnect() }.getOrNull()
    }

    private fun toGeoJson(nodes: List<RmapNode>): String =
        nodes.joinToString(",", "{\"type\":\"FeatureCollection\",\"features\":[", "]}") { n ->
            "{\"type\":\"Feature\",\"geometry\":{\"type\":\"Point\",\"coordinates\":[%.5f,%.5f]},\"properties\":{\"radio\":%d}}"
                .format(Locale.ROOT, n.lon, n.lat, if (n.radio) 1 else 0)
        }
}
