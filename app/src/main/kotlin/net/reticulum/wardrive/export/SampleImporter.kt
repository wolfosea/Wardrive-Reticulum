package net.reticulum.wardrive.export

import net.reticulum.wardrive.data.model.WardriveSample
import net.reticulum.wardrive.util.MiniJson
import java.io.Reader
import java.time.Instant

class ImportResult(
    val samples: List<WardriveSample>,
    /** Rows or points that could not be turned into a sample (no position, no time, bad numbers). */
    val unreadable: Int,
)

/**
 * Reads wardrive samples back from the files [SampleExporter] writes, so data can leave the phone and
 * return (or move to another phone). Pure Kotlin, so it is JVM-testable.
 *
 * All three formats are reduced to the same named fields as the CSV export, and one builder
 * ([toSample]) turns them into samples, so they follow identical rules. Files made by other tools
 * work as long as they carry a position and a time: a missing session gets [fallbackSession], a
 * missing seq the row's position in the file, and a re-import of the same file then produces the
 * same keys, so it is deduplicated like our own exports.
 */
object SampleImporter {
    /** Guesses the format from the file name, falling back to the first characters of its content. */
    fun detectFormat(fileName: String?, head: String): ExportFormat? {
        val ext = fileName?.substringAfterLast('.', "")?.lowercase().orEmpty()
        ExportFormat.entries.firstOrNull { it.extension == ext || (it == ExportFormat.GEOJSON && ext == "json") }?.let { return it }
        val t = head.trimStart('\uFEFF', ' ', '\n', '\r', '\t')
        return when {
            t.startsWith("{") -> ExportFormat.GEOJSON
            t.startsWith("<") -> ExportFormat.GPX
            t.startsWith("time_") || t.contains(",lat,") -> ExportFormat.CSV
            else -> null
        }
    }

    fun parse(format: ExportFormat, reader: Reader, fallbackSession: Int = 0): ImportResult {
        val text = reader.readText().removePrefix("\uFEFF")
        val rows = when (format) {
            ExportFormat.CSV -> csvRows(text)
            ExportFormat.GEOJSON -> geoJsonRows(text)
            ExportFormat.GPX -> gpxRows(text)
        }
        val samples = ArrayList<WardriveSample>(rows.size)
        var unreadable = 0
        rows.forEachIndexed { i, row ->
            val s = toSample(row, index = i, fallbackSession = fallbackSession)
            if (s == null) unreadable++ else samples.add(s)
        }
        return ImportResult(samples, unreadable)
    }

    // ── shared builder ─────────────────────────────────────────────────────

    private fun toSample(f: Map<String, String?>, index: Int, fallbackSession: Int): WardriveSample? {
        val lat = f["lat"]?.toDoubleOrNull()?.takeIf { it.isFinite() && it in -90.0..90.0 } ?: return null
        val lon = f["lon"]?.toDoubleOrNull()?.takeIf { it.isFinite() && it in -180.0..180.0 } ?: return null
        val ts = f["time_ms"]?.toLongOrNull()
            ?: (f["time_utc"] ?: f["time"])?.let { runCatching { Instant.parse(it.trim()).toEpochMilli() }.getOrNull() }
            ?: return null
        val responder = f["responder_id"]?.let(::hex32)
        val repliedFlag = f["replied"]?.trim()?.lowercase()
        val replied = when (repliedFlag) { "true" -> true; "false" -> false; else -> responder != null }
        return WardriveSample(
            timestampMs = ts,
            lat = lat,
            lon = lon,
            accuracyM = f["accuracy_m"]?.toFloatOrNull(),
            provider = f["provider"]?.takeIf { it.isNotEmpty() },
            session = f["session"]?.let(::hex32) ?: fallbackSession,
            seq = f["seq"]?.trim()?.toIntOrNull() ?: index,
            // An answered probe from a file with no responder column still counts as answered.
            responderId = if (replied) (responder ?: 0) else null,
            ulRssiDbm = f["ul_rssi_dbm"]?.trim()?.toIntOrNull(),
            ulSnrDb = f["ul_snr_db"]?.toDoubleOrNull(),
            txPowerDbm = f["tx_power_dbm"]?.trim()?.toIntOrNull(),
            rttMs = f["rtt_ms"]?.trim()?.toLongOrNull(),
            dlRssiDbm = f["dl_rssi_dbm"]?.trim()?.toIntOrNull(),
            dlSnrDb = f["dl_snr_db"]?.toDoubleOrNull(),
        )
    }

    /** Unsigned 32-bit hex ("ffffffff" must come back as -1, the same Int the exporter printed). */
    private fun hex32(v: String): Int? = v.trim().takeIf { it.isNotEmpty() }?.toLongOrNull(16)?.takeIf { it in 0..0xFFFFFFFFL }?.toInt()

    // ── CSV ────────────────────────────────────────────────────────────────

    private fun csvRows(text: String): List<Map<String, String?>> {
        val table = csvTable(text)
        if (table.isEmpty()) return emptyList()
        val header = table[0].map { it.trim().lowercase() }
        return table.drop(1).filter { r -> r.any { it.isNotEmpty() } }.map { r ->
            header.indices.associate { i -> header[i] to r.getOrNull(i)?.takeIf { it.isNotEmpty() } }
        }
    }

    /** RFC 4180: quoted cells may hold commas, doubled quotes and line breaks. */
    internal fun csvTable(text: String): List<List<String>> {
        val rows = ArrayList<List<String>>()
        var row = ArrayList<String>()
        val cell = StringBuilder()
        var inQuotes = false
        var i = 0
        fun endCell() { row.add(cell.toString()); cell.setLength(0) }
        fun endRow() { endCell(); rows.add(row); row = ArrayList() }
        while (i < text.length) {
            val c = text[i]
            if (inQuotes) {
                if (c == '"') {
                    if (i + 1 < text.length && text[i + 1] == '"') { cell.append('"'); i++ } else inQuotes = false
                } else cell.append(c)
            } else when (c) {
                '"' -> inQuotes = true
                ',' -> endCell()
                '\r' -> { if (i + 1 < text.length && text[i + 1] == '\n') i++; endRow() }
                '\n' -> endRow()
                else -> cell.append(c)
            }
            i++
        }
        if (cell.isNotEmpty() || row.isNotEmpty()) endRow()
        return rows
    }

    // ── GeoJSON ────────────────────────────────────────────────────────────

    private fun geoJsonRows(text: String): List<Map<String, String?>> {
        val root = MiniJson.parse(text) as? Map<*, *> ?: return emptyList()
        val features = root["features"] as? List<*> ?: return emptyList()
        return features.map { feature ->
            val f = feature as? Map<*, *>
            val coords = (f?.get("geometry") as? Map<*, *>)?.get("coordinates") as? List<*>
            val props = f?.get("properties") as? Map<*, *> ?: emptyMap<Any?, Any?>()
            fun p(k: String): String? = props[k]?.let(::jsonText)
            mapOf(
                "lon" to (coords?.getOrNull(0) as? Double)?.let(::jsonText),
                "lat" to (coords?.getOrNull(1) as? Double)?.let(::jsonText),
                "time_ms" to p("time_ms"), "time_utc" to p("time"),
                "accuracy_m" to p("accuracy_m"), "provider" to p("provider"),
                "session" to p("session"), "seq" to p("seq"),
                "responder_id" to p("responder_id"), "replied" to p("replied"),
                // The GeoJSON export names the uplink values like the heatmap layers do.
                "ul_rssi_dbm" to p("rssi"), "ul_snr_db" to p("snr"),
                "tx_power_dbm" to p("tx_power_dbm"), "rtt_ms" to p("rtt_ms"),
                "dl_rssi_dbm" to p("dl_rssi"), "dl_snr_db" to p("dl_snr"),
            )
        }
    }

    /** A JSON scalar as text; whole numbers lose the ".0" a Double would add. */
    private fun jsonText(v: Any): String = if (v is Double && v == Math.rint(v) && Math.abs(v) < 1e15) v.toLong().toString() else v.toString()

    // ── GPX ────────────────────────────────────────────────────────────────

    private val TRK = Regex("<trk>(.*?)</trk>", RegexOption.DOT_MATCHES_ALL)
    private val TRKPT = Regex("<trkpt\\b([^>]*)>(.*?)</trkpt>", RegexOption.DOT_MATCHES_ALL)
    private val NAME = Regex("<name>\\s*(?:Wardrive session\\s+)?([0-9a-fA-F]{1,8})\\s*</name>")
    private val ATTR = Regex("(\\w+)\\s*=\\s*\"([^\"]*)\"")
    private val ELEMENT = Regex("<(?:wd:)?(\\w+)>([^<]*)</(?:wd:)?\\1>")

    private fun gpxRows(text: String): List<Map<String, String?>> {
        val rows = ArrayList<Map<String, String?>>()
        val tracks = TRK.findAll(text).map { it.groupValues[1] }.toList().ifEmpty { listOf(text) }
        for (trk in tracks) {
            val session = NAME.find(trk)?.groupValues?.get(1)
            for (pt in TRKPT.findAll(trk)) {
                val attrs = ATTR.findAll(pt.groupValues[1]).associate { it.groupValues[1] to it.groupValues[2] }
                val fields = HashMap<String, String?>()
                fields["lat"] = attrs["lat"]; fields["lon"] = attrs["lon"]
                fields["session"] = session
                for (e in ELEMENT.findAll(pt.groupValues[2])) {
                    val v = xmlUnescape(e.groupValues[2].trim())
                    when (val k = e.groupValues[1]) {
                        "time" -> fields["time_utc"] = v
                        "responder" -> fields["responder_id"] = v
                        else -> fields[k] = v      // wd: names equal the CSV column names
                    }
                }
                rows.add(fields)
            }
        }
        return rows
    }

    private fun xmlUnescape(s: String) = s.replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&apos;", "'").replace("&amp;", "&")
}
