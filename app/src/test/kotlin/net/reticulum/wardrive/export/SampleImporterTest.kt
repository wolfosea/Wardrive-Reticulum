package net.reticulum.wardrive.export

import net.reticulum.wardrive.data.model.WardriveSample
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.StringReader

class SampleImporterTest {
    private val t = 1_790_000_000_123L

    private val samples = listOf(
        WardriveSample(t, 55.751234, 37.620001, 6.5f, "gps", 0x0BADF00D, 7, 0x2d9fc114, -83, 9.5, 17, 612, -91, 7.25),
        WardriveSample(t + 5_000, 55.75, 37.62, null, null, 0x0BADF00D, 8, null, null, null, null, null),
        // high bit set in both ids: must survive the hex round trip as the same negative Int
        WardriveSample(t + 9_000, -33.8688, 151.2093, 12.0f, "fused, \"net\"", -0x1, 9, -0x2, -120, -12.5, 22, 1900),
    )

    private fun export(f: ExportFormat) = StringBuilder().also { SampleExporter.write(f, samples, it) }.toString()
    private fun import(f: ExportFormat, text: String, fallback: Int = 0) = SampleImporter.parse(f, StringReader(text), fallback)

    private fun assertSame(expected: WardriveSample, actual: WardriveSample) {
        assertEquals(expected.timestampMs, actual.timestampMs)
        assertEquals(expected.lat, actual.lat, 1e-7)
        assertEquals(expected.lon, actual.lon, 1e-7)
        assertEquals(expected.accuracyM, actual.accuracyM)
        assertEquals(expected.provider, actual.provider)
        assertEquals(expected.session, actual.session)
        assertEquals(expected.seq, actual.seq)
        assertEquals(expected.responderId, actual.responderId)
        assertEquals(expected.ulRssiDbm, actual.ulRssiDbm)
        assertEquals(expected.ulSnrDb, actual.ulSnrDb)
        assertEquals(expected.txPowerDbm, actual.txPowerDbm)
        assertEquals(expected.rttMs, actual.rttMs)
        assertEquals(expected.dlRssiDbm, actual.dlRssiDbm)
        assertEquals(expected.dlSnrDb, actual.dlSnrDb)
    }

    @Test
    fun everyFormatRoundTripsLosslessly() {
        for (f in ExportFormat.entries) {
            val r = import(f, export(f))
            assertEquals("$f unreadable", 0, r.unreadable)
            assertEquals("$f count", samples.size, r.samples.size)
            samples.zip(r.samples).forEach { (e, a) -> assertSame(e, a) }
        }
    }

    @Test
    fun csvQuotingAndLineBreaksInsideCellsSurvive() {
        val tricky = samples[2].copy(provider = "a,b\r\nc\"d")
        val sb = StringBuilder().also { SampleExporter.write(ExportFormat.CSV, listOf(tricky), it) }
        assertEquals("a,b\r\nc\"d", import(ExportFormat.CSV, sb.toString()).samples.single().provider)
    }

    @Test
    fun csvColumnsMatchByNameInAnyOrderAndUnknownOnesAreIgnored() {
        val csv = "extra,lon,lat,time_ms,ul_rssi_dbm,replied,responder_id\n1,37.62,55.75,$t,-80,true,0000abcd\n"
        val s = import(ExportFormat.CSV, csv, fallback = 5).samples.single()
        assertEquals(37.62, s.lon, 0.0); assertEquals(55.75, s.lat, 0.0)
        assertEquals(-80, s.ulRssiDbm); assertEquals(0xabcd, s.responderId)
        assertEquals(5, s.session); assertEquals(0, s.seq)       // synthesized: fallback session, row index
    }

    @Test
    fun badRowsAreCountedNotFatal() {
        val csv = "lat,lon,time_ms\n55.75,37.62,$t\nabc,37.62,$t\n95.0,37.62,$t\n55.75,37.62,\n55.75,37.62,$t\n"
        val r = import(ExportFormat.CSV, csv)
        assertEquals(2, r.samples.size)
        assertEquals(3, r.unreadable)
    }

    @Test
    fun reimportingAForeignFileGivesTheSameKeys() {
        val csv = "lat,lon,time_ms,replied\n55.75,37.62,$t,false\n55.76,37.63,${t + 1},false\n"
        val a = import(ExportFormat.CSV, csv, fallback = 42).samples
        val b = import(ExportFormat.CSV, csv, fallback = 42).samples
        assertEquals(a.map { it.session to it.seq }, b.map { it.session to it.seq })
        assertEquals(2, a.map { it.session to it.seq }.toSet().size)
    }

    @Test
    fun anAnsweredRowWithoutAResponderStaysAnswered() {
        val s = import(ExportFormat.CSV, "lat,lon,time_ms,ul_rssi_dbm\n55.75,37.62,$t,-80\n").samples.single()
        assertTrue(s.replied == false)      // no replied/responder columns at all: unanswered
        val r = import(ExportFormat.CSV, "lat,lon,time_ms,replied\n55.75,37.62,$t,true\n").samples.single()
        assertTrue(r.replied)
    }

    @Test
    fun junkAndEmptyInputsDoNotCrash() {
        assertEquals(0, import(ExportFormat.CSV, "").samples.size)
        assertEquals(0, import(ExportFormat.GPX, "<html>nope</html>").samples.size)
        assertEquals(0, import(ExportFormat.GEOJSON, "{\"type\":\"FeatureCollection\",\"features\":[]}").samples.size)
        runCatching { import(ExportFormat.GEOJSON, "not json") }       // a clear exception is acceptable
    }

    @Test
    fun geoJsonFromTheBotMapServerWithoutTimeIsUnreadableButNotFatal() {
        val json = "{\"type\":\"FeatureCollection\",\"features\":[{\"type\":\"Feature\",\"geometry\":{\"type\":\"Point\",\"coordinates\":[37.6,55.7]},\"properties\":{\"rssi\":-90}}]}"
        val r = import(ExportFormat.GEOJSON, json)
        assertEquals(0, r.samples.size); assertEquals(1, r.unreadable)
    }

    @Test
    fun formatIsDetectedFromTheNameOrTheContent() {
        assertEquals(ExportFormat.GPX, SampleImporter.detectFormat("x.GPX", ""))
        assertEquals(ExportFormat.GEOJSON, SampleImporter.detectFormat("x.json", ""))
        assertEquals(ExportFormat.CSV, SampleImporter.detectFormat(null, "time_utc,time_ms,lat"))
        assertEquals(ExportFormat.GEOJSON, SampleImporter.detectFormat("download", " {\"type\""))
        assertEquals(ExportFormat.GPX, SampleImporter.detectFormat("download", "<?xml"))
        assertNull(SampleImporter.detectFormat("notes.txt", "hello"))
    }
}
