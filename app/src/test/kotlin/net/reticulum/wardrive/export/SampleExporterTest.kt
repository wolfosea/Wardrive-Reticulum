package net.reticulum.wardrive.export

import net.reticulum.wardrive.data.model.WardriveSample
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SampleExporterTest {
    private val t = 1_790_000_000_123L   // 2026-09-21T14:13:20.123Z

    private fun answered(lat: Double = 55.751234, lon: Double = 37.620001, provider: String? = "gps") = WardriveSample(
        timestampMs = t, lat = lat, lon = lon, accuracyM = 6.5f, provider = provider, session = 0x0BADF00D, seq = 7,
        responderId = 0x2d9fc114, ulRssiDbm = -83, ulSnrDb = 9.5, txPowerDbm = 17, rttMs = 612,
    )

    private val unanswered = WardriveSample(
        timestampMs = t + 5_000, lat = 55.75, lon = 37.62, accuracyM = null, provider = null, session = 0x0BADF00D, seq = 8,
        responderId = null, ulRssiDbm = null, ulSnrDb = null, txPowerDbm = null, rttMs = null,
    )

    private fun render(f: ExportFormat, vararg s: WardriveSample) = StringBuilder().also { SampleExporter.write(f, s.toList(), it) }.toString()

    // ── CSV ──

    @Test
    fun csvHasAHeaderAndOneRowPerSample() {
        val lines = render(ExportFormat.CSV, answered(), unanswered).trimEnd().split("\r\n")
        assertEquals(3, lines.size)
        assertTrue(lines[0].startsWith("time_utc,time_ms,lat,lon,"))
        assertEquals(lines[0].split(",").size, lines[1].split(",").size)   // every row has every column
    }

    @Test
    fun csvRowValuesAreFormattedForOtherTools() {
        val row = render(ExportFormat.CSV, answered()).split("\r\n")[1].split(",")
        assertEquals("2026-09-21T14:13:20.123Z", row[0])
        assertEquals("55.7512340", row[2])
        assertEquals("37.6200010", row[3])
        assertEquals("0badf00d", row[6])          // session
        assertEquals("2d9fc114", row[8])          // responder
        assertEquals("true", row[9])
        assertEquals("-83", row[10])
        assertEquals("9.50", row[11])
    }

    @Test
    fun csvLeavesEmptyCellsForMissingValuesAndMarksUnansweredProbes() {
        val row = render(ExportFormat.CSV, unanswered).split("\r\n")[1].split(",")
        assertEquals("false", row[9])
        assertEquals("", row[8])   // no responder
        assertEquals("", row[10])  // no RSSI
        assertEquals("", row[4])   // unknown accuracy
    }

    @Test
    fun csvQuotesCellsThatContainSeparators() {
        val out = render(ExportFormat.CSV, answered(provider = "fused, \"high\""))
        assertTrue(out.contains("\"fused, \"\"high\"\"\""))
    }

    // ── GeoJSON ──

    @Test
    fun geoJsonUsesLonLatOrderAndTheHeatmapPropertyNames() {
        val out = render(ExportFormat.GEOJSON, answered())
        assertTrue(out.startsWith("{\"type\":\"FeatureCollection\""))
        assertTrue(out.contains("\"coordinates\":[37.6200010,55.7512340]"))
        assertTrue(out.contains("\"rssi\":-83"))        // the name the app's own map layers read
        assertTrue(out.contains("\"replied\":true"))
        assertTrue(out.contains("\"responder_id\":\"2d9fc114\""))
    }

    @Test
    fun geoJsonWritesNullForMissingValues() {
        val out = render(ExportFormat.GEOJSON, unanswered)
        assertTrue(out.contains("\"rssi\":null"))
        assertTrue(out.contains("\"responder_id\":null"))
        assertTrue(out.contains("\"replied\":false"))
        assertTrue(out.contains("\"provider\":null"))
    }

    @Test
    fun geoJsonEscapesStrings() {
        val out = render(ExportFormat.GEOJSON, answered(provider = "a\"b\\c\nd"))
        assertTrue(out.contains("\"provider\":\"a\\\"b\\\\c\\nd\""))
    }

    @Test
    fun emptyExportsAreStillWellFormed() {
        assertEquals("{\"type\":\"FeatureCollection\",\"features\":[]}", render(ExportFormat.GEOJSON))
        assertEquals(1, render(ExportFormat.CSV).trimEnd().split("\r\n").size)   // header only
        assertTrue(render(ExportFormat.GPX).contains("</gpx>"))
    }

    // ── GPX ──

    @Test
    fun gpxGroupsPointsIntoOneTrackPerSessionInTimeOrder() {
        val other = answered().copy(session = 1, timestampMs = t - 1_000_000)
        val out = render(ExportFormat.GPX, unanswered, answered(), other)
        assertEquals(2, Regex("<trk>").findAll(out).count())
        assertEquals(3, Regex("<trkpt ").findAll(out).count())
        // within the first session the earlier (answered) point comes before the later (unanswered) one
        assertTrue(out.indexOf("<wd:ul_rssi_dbm>-83") < out.indexOf("<wd:replied>false"))
        assertTrue(out.contains("<trkpt lat=\"55.7512340\" lon=\"37.6200010\">"))
        assertTrue(out.contains("<time>2026-09-21T14:13:20.123Z</time>"))
    }

    @Test
    fun gpxOnlyEmitsExtensionsForValuesThatExist() {
        val out = render(ExportFormat.GPX, unanswered)
        assertTrue(out.contains("<wd:replied>false</wd:replied>"))
        assertFalse(out.contains("ul_rssi_dbm"))
        assertFalse(out.contains("wd:responder"))
    }

    // ── all formats ──

    @Test
    fun outputIsLocaleIndependent() {
        val old = java.util.Locale.getDefault()
        try {
            java.util.Locale.setDefault(java.util.Locale.GERMANY)    // decimal comma
            for (f in ExportFormat.entries) {
                val out = render(f, answered())
                assertTrue("$f lat", out.contains("55.7512340"))
                assertFalse("$f has a decimal comma", out.contains("55,75"))
            }
        } finally {
            java.util.Locale.setDefault(old)
        }
    }

    @Test
    fun fileNamesAreSortableAndCarryTheFormatExtension() {
        assertEquals("wardrive-20260921-141320.geojson", SampleExporter.fileName(ExportFormat.GEOJSON, t))
        assertEquals("wardrive-20260921-141320.csv", SampleExporter.fileName(ExportFormat.CSV, t))
        assertEquals("wardrive-20260921-141320.gpx", SampleExporter.fileName(ExportFormat.GPX, t))
    }
}
