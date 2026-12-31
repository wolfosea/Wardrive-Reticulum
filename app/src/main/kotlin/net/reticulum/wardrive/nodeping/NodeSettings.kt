package net.reticulum.wardrive.nodeping

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import net.reticulum.wardrive.BuildConfig
import javax.inject.Inject
import javax.inject.Singleton

/** Which background the phone map uses. */
enum class MapLook(val label: String) { PHONE("Follow phone"), LIGHT("Light"), DARK("Dark") }

data class NodeSettings(
    val nodeHash: String = "",
    val internetNodeHash: String = "",
    /** The user says Columba/Sideband has no internet connection right now. Cleared after every session. */
    val internetOff: Boolean = false,
    val mapUrl: String = "",
    val name: String = "",
    val homeLat: Double? = null,
    val homeLon: Double? = null,
    val homeRadiusM: Int = NodePingRules.DEFAULT_HOME_RADIUS_M,
    val liveShare: Boolean = true,
    val autoPing: Boolean = true,
    val autoPingSecs: Int = NodePingRules.DEFAULT_AUTO_SECS,
    val mapLook: MapLook = MapLook.PHONE,
    /** Probe addresses heard over the radio or fetched from the shared map. */
    val knownNodes: Set<String> = emptySet(),
    /** Nodes that have answered this phone over the radio. */
    val answeredNodes: Set<String> = emptySet(),
    /** The three ways of looking for repeaters. */
    val useAsk: Boolean = true,
    val useProbe: Boolean = true,
    val useAnnounce: Boolean = true,
    /** Experimental, so off until switched on. */
    val useLinkTest: Boolean = false,
    /** The timer sends a link test first, and tries the other methods only when nothing answers it. */
    val linkFirst: Boolean = false,
    /** The full id of the one repeater to link test, or empty for any in range. */
    val linkTarget: String = "",
    /** Repeaters that have answered a link test, as "id|name". */
    val linkRepeaters: Set<String> = emptySet(),
    /** The timer stays quiet in squares that got an answer lately. */
    val skipCovered: Boolean = false,
    /** When the last announce went out, so restarting does not use up a repeater's allowance. */
    val lastAnnounceMs: Long = 0,
    /** Addresses that have had a path request answered over the radio. */
    val anchors: Set<String> = emptySet(),
) {
    /** Seconds between timed pings. Link-test-first keeps to 20 to 30, so a repeater has time to reopen. */
    val everySecs: Int get() = if (useLinkTest && linkFirst) autoPingSecs.coerceIn(20, 30) else autoPingSecs

    // Keep the home position out of logs.
    override fun toString() = "NodeSettings(liveShare=$liveShare)"
}

@Singleton
class NodeSettingsRepository @Inject constructor(private val dataStore: DataStore<Preferences>) {
    private companion object {
        val NODE = stringPreferencesKey("node_hash")
        val INTERNET_NODE = stringPreferencesKey("node_internet_hash")
        val INTERNET_OFF = booleanPreferencesKey("node_internet_off")
        val URL = stringPreferencesKey("node_map_url")
        val NAME = stringPreferencesKey("node_name")
        val HOME_LAT = doublePreferencesKey("node_home_lat")
        val HOME_LON = doublePreferencesKey("node_home_lon")
        val RADIUS = intPreferencesKey("node_home_radius")
        val SHARE = booleanPreferencesKey("node_live_share")
        val KNOWN = stringSetPreferencesKey("node_known")
        val ANSWERED = stringSetPreferencesKey("node_answered")
        val AUTO = booleanPreferencesKey("node_auto_ping")
        val AUTO_SECS = intPreferencesKey("node_auto_ping_secs")
        val LOOK = stringPreferencesKey("node_map_look")
        val USE_ASK = booleanPreferencesKey("node_use_ask")
        val USE_PROBE = booleanPreferencesKey("node_use_probe")
        val USE_ANNOUNCE = booleanPreferencesKey("node_use_announce")
        val USE_LINK = booleanPreferencesKey("node_use_link_test")
        val LINK_FIRST = booleanPreferencesKey("node_link_first")
        val LINK_TARGET = stringPreferencesKey("node_link_target")
        val LINK_REPEATERS = stringSetPreferencesKey("node_link_repeaters")
        val SKIP_COVERED = booleanPreferencesKey("node_skip_covered")
        val LAST_ANNOUNCE = longPreferencesKey("node_last_announce")
        val ANCHORS = stringSetPreferencesKey("node_anchors")
    }

    val settings: Flow<NodeSettings> = dataStore.data.map { p ->
        NodeSettings(
            nodeHash = p[NODE].orEmpty(),
            internetNodeHash = p[INTERNET_NODE].orEmpty(),
            internetOff = p[INTERNET_OFF] ?: false,
            mapUrl = p[URL]?.takeIf { it.isNotBlank() } ?: BuildConfig.DEFAULT_MAP_URL,
            name = p[NAME].orEmpty(),
            homeLat = p[HOME_LAT],
            homeLon = p[HOME_LON],
            homeRadiusM = p[RADIUS] ?: NodePingRules.DEFAULT_HOME_RADIUS_M,
            liveShare = p[SHARE] ?: true,
            knownNodes = p[KNOWN].orEmpty(),
            answeredNodes = p[ANSWERED].orEmpty(),
            useAsk = p[USE_ASK] ?: true,
            useProbe = p[USE_PROBE] ?: true,
            useAnnounce = p[USE_ANNOUNCE] ?: true,
            useLinkTest = p[USE_LINK] ?: false,
            linkFirst = p[LINK_FIRST] ?: false,
            linkTarget = p[LINK_TARGET].orEmpty(),
            linkRepeaters = p[LINK_REPEATERS].orEmpty(),
            skipCovered = p[SKIP_COVERED] ?: false,
            lastAnnounceMs = p[LAST_ANNOUNCE] ?: 0L,
            anchors = p[ANCHORS].orEmpty(),
            autoPing = p[AUTO] ?: true,
            autoPingSecs = p[AUTO_SECS] ?: NodePingRules.DEFAULT_AUTO_SECS,
            mapLook = MapLook.entries.firstOrNull { it.name == p[LOOK] } ?: MapLook.PHONE,
        )
    }

    suspend fun setNodeHash(v: String) = dataStore.edit { it[NODE] = v }
    suspend fun setInternetNodeHash(v: String) = dataStore.edit { it[INTERNET_NODE] = v }
    suspend fun setInternetOff(v: Boolean) = dataStore.edit { it[INTERNET_OFF] = v }
    suspend fun setMapUrl(v: String) = dataStore.edit { it[URL] = v }
    suspend fun setName(v: String) = dataStore.edit { it[NAME] = v.take(24) }
    suspend fun setRadius(v: Int) = dataStore.edit {
        it[RADIUS] = v.coerceIn(NodePingRules.MIN_HOME_RADIUS_M, NodePingRules.MAX_HOME_RADIUS_M)
    }
    suspend fun setHome(lat: Double, lon: Double) = dataStore.edit { it[HOME_LAT] = lat; it[HOME_LON] = lon }
    suspend fun setLiveShare(v: Boolean) = dataStore.edit { it[SHARE] = v }
    suspend fun addKnownNodes(hashes: List<String>) = dataStore.edit { p ->
        val old = p[KNOWN].orEmpty()
        val new = hashes.mapNotNull { NodePingRules.cleanHash(it) }.filter { it !in old }
        // Newly heard nodes are always kept; older ones make room once the list is full.
        if (new.isNotEmpty()) p[KNOWN] = (old.toList() + new).takeLast(NodePingRules.MAX_KNOWN_NODES).toSet()
    }
    suspend fun setAutoPing(v: Boolean) = dataStore.edit { it[AUTO] = v }
    suspend fun setAutoPingSecs(v: Int) = dataStore.edit { it[AUTO_SECS] = v }
    suspend fun setMapLook(v: MapLook) = dataStore.edit { it[LOOK] = v.name }
    suspend fun addAnsweredNodes(hashes: List<String>) = dataStore.edit { p ->
        val new = hashes.mapNotNull { NodePingRules.cleanHash(it) }
        if (new.isNotEmpty()) {
            p[ANSWERED] = (p[ANSWERED].orEmpty().toList() - new.toSet() + new).takeLast(NodePingRules.MAX_KNOWN_NODES).toSet()
        }
    }
    suspend fun setUseAsk(v: Boolean) = dataStore.edit { it[USE_ASK] = v }
    suspend fun setUseProbe(v: Boolean) = dataStore.edit { it[USE_PROBE] = v }
    suspend fun setUseAnnounce(v: Boolean) = dataStore.edit { it[USE_ANNOUNCE] = v }
    suspend fun setUseLinkTest(v: Boolean) = dataStore.edit { it[USE_LINK] = v }
    suspend fun setLinkFirst(v: Boolean) = dataStore.edit { it[LINK_FIRST] = v }
    suspend fun setLinkTarget(v: String) = dataStore.edit { it[LINK_TARGET] = v }
    suspend fun setSkipCovered(v: Boolean) = dataStore.edit { it[SKIP_COVERED] = v }
    /** Keeps the twenty most recent, one entry per id. */
    suspend fun addLinkRepeaters(found: List<Pair<String, String>>) = dataStore.edit { p ->
        if (found.isNotEmpty()) {
            val ids = found.map { it.first }.toSet()
            val old = p[LINK_REPEATERS].orEmpty().filter { it.substringBefore('|') !in ids }
            p[LINK_REPEATERS] = (old + found.map { "${it.first}|${it.second}" }).takeLast(20).toSet()
        }
    }
    suspend fun setLastAnnounce(v: Long) = dataStore.edit { it[LAST_ANNOUNCE] = v }
    suspend fun addAnchors(hashes: List<String>) = dataStore.edit { p ->
        if (hashes.isNotEmpty()) {
            p[ANCHORS] = (p[ANCHORS].orEmpty().toList() - hashes.toSet() + hashes).takeLast(NodePingRules.MAX_KNOWN_NODES).toSet()
        }
    }
    suspend fun forgetKnownNodes() = dataStore.edit { it.remove(KNOWN); it.remove(ANSWERED); it.remove(ANCHORS); it.remove(LINK_REPEATERS); it.remove(LINK_TARGET) }
}
