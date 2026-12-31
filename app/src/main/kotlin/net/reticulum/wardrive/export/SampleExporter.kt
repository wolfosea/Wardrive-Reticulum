package net.reticulum.wardrive.export

import net.reticulum.wardrive.data.model.WardriveSample
import java.time.Instant
import java.util.Locale

enum class ExportFormat(val extension: String, val mimeType: String, val label: String) {
    GEOJSON("geojson", "application/geo+json", "GeoJSON"),
    CSV("csv", "text/csv", "CSV"),
    GPX("gpx", "application/gpx+xml", "GPX"),
}

/**
 * Writes wardrive samples in formats other tools understand, so the data can leave the phone with no
 * server involved. All writers stream into an [Appendable], so a large database does not have to be
 * held in memory as one string, and all numbers use [Locale.ROOT] so a decimal-comma phone locale
 * cannot corrupt the files.
 *
 * Probes nobody answered are exported too (replied = false, signal fields empty): they are the
 * coverage holes. Unconfirmed link tests are left out, because other tools (and older versions of this
 * app) would read them as coverage holes too. Timestamps are when the probe was sent, in UTC.
 *
 * Uplink is `ul_rssi_dbm` in CSV and GPX but plain `rssi` in GeoJSON, the name map layers and the
 * community server expect. Downlink is always marked `dl_`.
 */
object SampleExporter {
    fun write(format: ExportFormat, all: Iterable<WardriveSample>, out: Appendable) {
        val samples = all.filterNot { it.unconfirmed }
        when (format) {
            ExportFormat.GEOJSON -> writeGeoJson(samples, out)
            ExportFormat.CSV -> writeCsv(samples, out)
            ExportFormat.GPX -> writeGpx(samples, out)
        }
    }

    /** What to tell the user after [write]. */
    fun summary(format: ExportFormat, all: Collection<WardriveSample>): String {
        val left = all.count { it.unconfirmed }
        return "Exported ${all.size - left} samples as ${format.label}" + if (left > 0) ", $left unconfirmed left out" else ""
    }

    fun fileName(format: ExportFormat, nowMs: Long): String {
        val t = Instant.ofEpochMilli(nowMs).toString()            // 2026-10-05T16:42:01.123Z
            .substringBefore('.').removeSuffix("Z").replace("-", "").replace(":", "").replace('T', '-')
        return "wardrive-$t.${format.extension}"
    }

    // ── CSV ────────────────────────────────────────────────────────────────

    private val CSV_HEADER = listOf(
        "time_utc", "time_ms", "lat", "lon", "accuracy_m", "provider", "session", "seq", "responder_id",
        "replied", "ul_rssi_dbm", "ul_snr_db", "tx_power_dbm", "rtt_ms", "dl_rssi_dbm", "dl_snr_db",
    ).joinToString(",")

    fun writeCsv(samples: Iterable<WardriveSample>, out: Appendable) {
        out.append(CSV_HEADER).append("\r\n")
        for (s in samples) {
            val cells = listOf(
                Instant.ofEpochMilli(s.timestampMs).toString(),
                s.timestampMs.toString(),
                num(s.lat, 7),
                num(s.lon, 7),
                s.accuracyM?.let { num(it.toDouble(), 1) },
                s.provider,
                hex(s.session),
                s.seq.toString(),
                s.responderId?.let(::hex),
                s.replied.toString(),
                s.ulRssiDbm?.toString(),
                s.ulSnrDb?.let { num(it, 2) },
                s.txPowerDbm?.toString(),
                s.rttMs?.toString(),
                s.dlRssiDbm?.toString(),
                s.dlSnrDb?.let { num(it, 2) },
            )
            out.append(cells.joinToString(",") { csvCell(it) }).append("\r\n")
        }
    }

    /** RFC 4180: quote a cell that contains a comma, quote or line break; null is an empty cell. */
    private fun csvCell(v: String?): String {
        if (v == null) return ""
        return if (v.any { it == ',' || it == '"' || it == '\n' || it == '\r' }) "\"" + v.replace("\"", "\"\"") + "\"" else v
    }

    // ── GeoJSON ────────────────────────────────────────────────────────────

    fun writeGeoJson(samples: Iterable<WardriveSample>, out: Appendable) {
        out.append("{\"type\":\"FeatureCollection\",\"features\":[")
        var first = true
        for (s in samples) {
            if (!first) out.append(',')
            first = false
            out.append("{\"type\":\"Feature\",\"geometry\":{\"type\":\"Point\",\"coordinates\":[")
                .append(num(s.lon, 7)).append(',').append(num(s.lat, 7))
                .append("]},\"properties\":{")
                .append("\"time\":").append(jsonString(Instant.ofEpochMilli(s.timestampMs).toString()))
                .append(",\"time_ms\":").append(s.timestampMs.toString())
                .append(",\"accuracy_m\":").append(s.accuracyM?.let { num(it.toDouble(), 1) } ?: "null")
                .append(",\"provider\":").append(s.provider?.let(::jsonString) ?: "null")
                .append(",\"session\":").append(jsonString(hex(s.session)))
                .append(",\"seq\":").append(s.seq.toString())
                .append(",\"responder_id\":").append(s.responderId?.let { jsonString(hex(it)) } ?: "null")
                .append(",\"replied\":").append(s.replied.toString())
                .append(",\"rssi\":").append(s.ulRssiDbm?.toString() ?: "null")    // same name the heatmap layers read
                .append(",\"snr\":").append(s.ulSnrDb?.let { num(it, 2) } ?: "null")
                .append(",\"tx_power_dbm\":").append(s.txPowerDbm?.toString() ?: "null")
                .append(",\"rtt_ms\":").append(s.rttMs?.toString() ?: "null")
                .append(",\"dl_rssi\":").append(s.dlRssiDbm?.toString() ?: "null")
                .append(",\"dl_snr\":").append(s.dlSnrDb?.let { num(it, 2) } ?: "null")
                .append("}}")
        }
        out.append("]}")
    }

    private fun jsonString(v: String): String {
        val sb = StringBuilder(v.length + 2).append('"')
        for (c in v) when {
            c == '"' -> sb.append("\\\"")
            c == '\\' -> sb.append("\\\\")
            c == '\n' -> sb.append("\\n")
            c == '\r' -> sb.append("\\r")
            c == '\t' -> sb.append("\\t")
            c < ' ' -> sb.append(String.format(Locale.ROOT, "\\u%04x", c.code))
            else -> sb.append(c)
        }
        return sb.append('"').toString()
    }

    // ── GPX ────────────────────────────────────────────────────────────────

    /** One track per session, points in time order, signal data under a `wd:` extension namespace. */
    fun writeGpx(samples: Iterable<WardriveSample>, out: Appendable) {
        out.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
        out.append("<gpx version=\"1.1\" creator=\"rns-wardrive\" xmlns=\"http://www.topografix.com/GPX/1/1\" ")
            .append("xmlns:wd=\"https://rns.moscow/wardrive/1\">\n")
        for ((session, group) in samples.groupBy { it.session }) {
            out.append("  <trk>\n    <name>Wardrive session ").append(hex(session)).append("</name>\n    <trkseg>\n")
            for (s in group.sortedBy { it.timestampMs }) {
                out.append("      <trkpt lat=\"").append(num(s.lat, 7)).append("\" lon=\"").append(num(s.lon, 7)).append("\">\n")
                out.append("        <time>").append(Instant.ofEpochMilli(s.timestampMs).toString()).append("</time>\n")
                out.append("        <extensions>\n")
                out.append("          <wd:seq>").append(s.seq.toString()).append("</wd:seq>\n")
                s.accuracyM?.let { out.append("          <wd:accuracy_m>").append(num(it.toDouble(), 1)).append("</wd:accuracy_m>\n") }
                s.provider?.let { out.append("          <wd:provider>").append(xmlText(it)).append("</wd:provider>\n") }
                out.append("          <wd:replied>").append(s.replied.toString()).append("</wd:replied>\n")
                s.responderId?.let { out.append("          <wd:responder>").append(hex(it)).append("</wd:responder>\n") }
                s.ulRssiDbm?.let { out.append("          <wd:ul_rssi_dbm>").append(it.toString()).append("</wd:ul_rssi_dbm>\n") }
                s.ulSnrDb?.let { out.append("          <wd:ul_snr_db>").append(num(it, 2)).append("</wd:ul_snr_db>\n") }
                s.txPowerDbm?.let { out.append("          <wd:tx_power_dbm>").append(it.toString()).append("</wd:tx_power_dbm>\n") }
                s.rttMs?.let { out.append("          <wd:rtt_ms>").append(it.toString()).append("</wd:rtt_ms>\n") }
                s.dlRssiDbm?.let { out.append("          <wd:dl_rssi_dbm>").append(it.toString()).append("</wd:dl_rssi_dbm>\n") }
                s.dlSnrDb?.let { out.append("          <wd:dl_snr_db>").append(num(it, 2)).append("</wd:dl_snr_db>\n") }
                out.append("        </extensions>\n      </trkpt>\n")
            }
            out.append("    </trkseg>\n  </trk>\n")
        }
        out.append("</gpx>\n")
    }

    private fun xmlText(v: String) = v.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")

    private fun num(v: Double, decimals: Int) = String.format(Locale.ROOT, "%.${decimals}f", v)
    private fun hex(v: Int) = String.format(Locale.ROOT, "%08x", v)
}
