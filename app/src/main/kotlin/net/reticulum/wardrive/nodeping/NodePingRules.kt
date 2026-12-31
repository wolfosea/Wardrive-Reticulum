package net.reticulum.wardrive.nodeping

import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/** How a node ping went. [id] is stored in the database and understood by the map server. */
enum class PingResult(val id: String, val net: Int) {
    NONE("none", NET_PINGED),
    RF("rf", NET_PINGED),
    /** A node was heard but the ping got no answer. */
    HEARD("rx", NET_HEARD),
    INTERNET("net", NET_INTERNET),
    /**
     * Only a link test was tried and nobody answered. The responder may be off or have just answered
     * someone else, so this says nothing about coverage. Never sent to the map server.
     */
    UNCONFIRMED("unconfirmed", NET_UNCONFIRMED),
}

/** Values of the `net` column: 0 is any other kind of sample. */
const val NET_PINGED = 1
const val NET_INTERNET = 2
const val NET_HEARD = 3
const val NET_UNCONFIRMED = 4

/** The radio id stored when a repeat was heard: the repeat does not say who sent it. */
const val REPEATER_ID = 0
const val REPEATER = "repeater"

/** Values of the `shared` column. */
const val SHARE_PENDING = 0
const val SHARE_SENT = 1
const val SHARE_WITHHELD = 2

object NodePingRules {
    const val DEFAULT_HOME_RADIUS_M = 500
    const val MIN_HOME_RADIUS_M = 200
    const val MAX_HOME_RADIUS_M = 5_000

    /** A destination hash is 16 bytes, written as 32 hex characters. */
    fun cleanHash(text: String): String? =
        text.filterNot { it.isWhitespace() || it in "<>:" }.lowercase()
            .takeIf { h -> h.length == 32 && h.all { it in "0123456789abcdef" } }

    fun result(
        nodeReplied: Boolean,
        internetReplied: Boolean,
        nodeHeard: Boolean = false,
        /** No other way of finding repeaters was tried. */
        linkTestOnly: Boolean = false,
    ): PingResult = when {
        internetReplied -> PingResult.INTERNET
        nodeReplied -> PingResult.RF
        linkTestOnly -> PingResult.UNCONFIRMED
        nodeHeard -> PingResult.HEARD
        else -> PingResult.NONE
    }

    fun resultOf(net: Int, replied: Boolean): PingResult = when {
        net == NET_INTERNET -> PingResult.INTERNET
        replied -> PingResult.RF
        net == NET_HEARD -> PingResult.HEARD
        net == NET_UNCONFIRMED -> PingResult.UNCONFIRMED
        else -> PingResult.NONE
    }

    fun distanceMeters(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val a = sin(dLat / 2) * sin(dLat / 2) +
            cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLon / 2) * sin(dLon / 2)
        return 2 * 6_371_000.0 * asin(min(1.0, sqrt(a)))
    }

    val AUTO_CHOICES = listOf(10, 15, 20, 30, 45, 60)
    const val DEFAULT_AUTO_SECS = 30
    const val SQUARE_METERS = 300.0

    /** How long to wait for a reply, kept short enough that the next auto-ping is not skipped. */
    fun replyWait(timeoutSecs: Int, everySecs: Int): Int = min(timeoutSecs, everySecs - 3).coerceAtLeast(5)

    /** Best first: a square takes the colour of the best thing that happened in it. */
    private val BEST_FIRST =
        // Unconfirmed comes last: it is no evidence at all, so it must not cover up a real result.
        listOf(PingResult.INTERNET, PingResult.RF, PingResult.HEARD, PingResult.NONE, PingResult.UNCONFIRMED)

    fun best(results: Collection<PingResult>): PingResult = BEST_FIRST.first { it in results }

    /** "5 pings, 3 answered", with unconfirmed link tests counted apart. */
    fun tally(results: Collection<PingResult>): String {
        val unconfirmed = results.count { it == PingResult.UNCONFIRMED }
        val answered = results.count { it == PingResult.RF || it == PingResult.INTERNET }
        return "${results.size - unconfirmed} pings, $answered answered" + if (unconfirmed > 0) ", $unconfirmed unconfirmed" else ""
    }

    /** The grid square holding a point, the same grid the web map draws: row and column. */
    fun square(lat: Double, lon: Double): Pair<Long, Long> {
        val row = floor(lat / (SQUARE_METERS / 111_320.0)).toLong()
        return row to floor(lon / squareWidth(row)).toLong()
    }

    fun squareHeight(): Double = SQUARE_METERS / 111_320.0

    fun squareWidth(row: Long): Double = squareHeight() / cos(Math.toRadians((row + 0.5) * squareHeight()))

    const val MAX_KNOWN_NODES = 100
    const val TARGETS_PER_PING = 3
    const val PATHS_PER_PING = 3

    /** Every node worth trying: the typed one first, then recent repliers, never the internet one. */
    fun candidates(
        manual: String?,
        known: Set<String>,
        internet: String?,
        lastReply: Map<String, Long>,
    ): List<String> =
        (listOfNotNull(manual) + known.mapNotNull { cleanHash(it) }.sortedByDescending { lastReply[it] ?: 0L })
            .distinct()
            .filter { it != internet }

    /** [count] items from [items], starting further along on each [turn]. */
    fun <T> takeTurns(items: List<T>, turn: Int, count: Int): List<T> {
        if (items.size <= count) return items
        val start = Math.floorMod(turn * count, items.size)
        return List(count) { items[(start + it) % items.size] }
    }

    /**
     * The nodes to ping now. The typed one and ones that have answered before always come first;
     * the spare slots go to the nearest (fewest hops) of the rest, and every third time to any of
     * them, so a long list of far-off nodes can't crowd out the ones in radio range.
     */
    fun targets(
        ready: List<String>,
        lastReply: Map<String, Long>,
        turn: Int,
        manual: String? = null,
        hops: (String) -> Int = { 0 },
    ): List<String> {
        if (ready.size <= TARGETS_PER_PING) return ready
        val first = listOfNotNull(manual?.takeIf { it in ready })
        val best = (first + ready.filter { it in lastReply }.sortedByDescending { lastReply[it] })
            .distinct()
            .take(TARGETS_PER_PING - 1)
        val rest = ready - best.toSet()
        val spare = TARGETS_PER_PING - best.size
        val closest = rest.minOf(hops)
        val near = rest.filter { hops(it) == closest }
        val pool = if (turn % 3 == 2 || near.size < spare) rest else near
        return best + takeTurns(pool, turn, spare)
    }

    /** Interface kinds that reach the internet or a local network, so replies would not be radio. */
    fun isInternetInterface(type: String): Boolean =
        listOf("TCPClient", "TCPInterface", "Backbone", "AutoInterface", "UDP", "I2P").any { type.contains(it, ignoreCase = true) }

    /** The shared instance link apps on this phone use to reach Columba. It never leaves the phone. */
    private fun isLocalLink(label: String): Boolean =
        listOf("Shared Instance", "SharedInstance", "LocalInterface", "127.0.0.1", "localhost")
            .any { label.contains(it, ignoreCase = true) }

    /** The names of Columba's internet-capable interfaces that are on and connected. */
    fun internetInterfaces(stats: Any?): List<String> =
        ((stats as? Map<*, *>)?.get("interfaces") as? List<*>).orEmpty().mapNotNull {
            val row = it as? Map<*, *>
            val type = row?.get("type")?.toString().orEmpty()
            val label = "${row?.get("name")} ${row?.get("short_name")} $type"
            if (row?.get("status") != true || !isInternetInterface(type) || isLocalLink(label)) null
            else (row["name"] ?: row["short_name"] ?: type).toString().take(48)
        }

    fun hasInternetOn(stats: Any?): Boolean = internetInterfaces(stats).isNotEmpty()

    /** The address a transport node answers pings on, worked out from its identity hash. */
    fun probeHashFor(identityHash: ByteArray): String {
        fun sha(b: ByteArray) = java.security.MessageDigest.getInstance("SHA-256").digest(b)
        val name = sha("rnstransport.probe".toByteArray(Charsets.UTF_8)).copyOf(10)
        return sha(name + identityHash).copyOf(16).joinToString("") { "%02x".format(it) }
    }

    /** Identity hashes of the repeaters that have passed something to Columba's radio. */
    fun radioRepeaters(pathTable: Any?): List<ByteArray> =
        (pathTable as? List<*>).orEmpty().mapNotNull {
            val row = it as? Map<*, *> ?: return@mapNotNull null
            val via = row["via"] as? ByteArray ?: return@mapNotNull null
            val dest = row["hash"] as? ByteArray
            val radio = row["interface"]?.toString().orEmpty().contains("RNode", ignoreCase = true)
            // A direct neighbour's "via" is the destination itself, which says nothing about a repeater.
            via.takeIf { radio && via.size == 16 && !via.contentEquals(dest) }
        }.distinctBy { it.toList() }

    /** One route Columba holds: the node that would carry it, and how many hops away it is. */
    class Route(val via: ByteArray?, val hops: Int?, val radio: Boolean)

    private fun hex(bytes: ByteArray) = bytes.joinToString("") { "%02x".format(it) }

    /** Columba's routes by destination address, marking those learned over its radio. */
    fun routes(pathTable: Any?): Map<String, Route> =
        (pathTable as? List<*>).orEmpty().mapNotNull {
            val row = it as? Map<*, *> ?: return@mapNotNull null
            val dest = row["hash"] as? ByteArray ?: return@mapNotNull null
            val radio = row["interface"]?.toString().orEmpty().contains("RNode", ignoreCase = true)
            hex(dest) to Route(row["via"] as? ByteArray, (row["hops"] as? Number)?.toInt(), radio)
        }.toMap()

    /** Who answered a path request: the repeater on the route, or the destination itself if it is direct. */
    fun answerer(destination: String, via: ByteArray?): String =
        if (via == null || via.size != 16 || hex(via) == destination) destination else probeHashFor(via)

    /** The addresses to ask about: up to two that worked before, then others in turn. */
    fun askAbout(worked: List<String>, others: List<String>, turn: Int): List<String> {
        val good = takeTurns(worked.sorted(), turn, 2)
        return good + takeTurns((others - worked.toSet()).distinct().sorted(), turn, ASKS_PER_PING - good.size)
    }

    const val ASKS_PER_PING = 3

    /** A radio on the public map: where it is, its listed address and its transport node's identity. */
    class MapRadio(val lat: Double, val lon: Double, val destination: String?, val transportId: String?)

    const val MAP_RANGE_M = 60_000.0

    /**
     * Addresses worth trying here, nearest radio first: each listed address, and the ping address of
     * the transport node behind it.
     */
    fun nearbyAddresses(radios: List<MapRadio>, lat: Double, lon: Double): List<String> =
        radios.map { it to distanceMeters(lat, lon, it.lat, it.lon) }
            .filter { it.second <= MAP_RANGE_M }
            .sortedBy { it.second }
            .take(12)
            .flatMap { (radio, _) ->
                listOfNotNull(
                    radio.transportId?.let { id -> cleanHash(id)?.let { probeHashFor(it.hexBytes()) } },
                    radio.destination?.let { cleanHash(it) },
                )
            }
            .distinct()

    private fun String.hexBytes() = ByteArray(length / 2) { substring(it * 2, it * 2 + 2).toInt(16).toByte() }
    const val ANNOUNCE_GAP_MS = 3_600_000L

    /** True when a point must stay on the phone. With no home set, everything stays on the phone. */
    fun withheld(lat: Double, lon: Double, homeLat: Double?, homeLon: Double?, radiusM: Int): Boolean =
        homeLat == null || homeLon == null ||
            distanceMeters(lat, lon, homeLat, homeLon) <= radiusM.coerceAtLeast(MIN_HOME_RADIUS_M)
}
