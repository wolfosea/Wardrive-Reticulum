package net.reticulum.wardrive.heatmap

import net.reticulum.wardrive.data.model.WardriveSample
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HeatmapGeoJsonTest {
    private fun sample(
        lat: Double = 55.75, lon: Double = 37.62, ul: Int? = -80, snr: Double? = 9.0, dl: Int? = null,
        responder: Int? = if (ul != null) 1 else null, t: Long = 1_000_000, seq: Int = 0,
    ) = WardriveSample(
        timestampMs = t, lat = lat, lon = lon, accuracyM = 5f, provider = "gps", session = 1, seq = seq,
        responderId = responder, ulRssiDbm = ul, ulSnrDb = snr, txPowerDbm = 17, rttMs = 600, dlRssiDbm = dl,
    )

    // Features are few and the output format is fixed, so a small extractor beats a JSON dependency
    // (org.json is only a stub in Android unit tests).
    private fun props(json: String, key: String): List<String> =
        Regex("\"$key\":(-?[0-9.]+)").findAll(json).map { it.groupValues[1] }.toList()

    @Test
    fun emptyInputGivesAnEmptyCollection() {
        val r = HeatmapGeoJson.build(emptyList(), HeatDirection.UPLINK)
        assertEquals("{\"type\":\"FeatureCollection\",\"features\":[]}", r.geoJson)
        assertEquals(0, r.cellCount)
    }

    @Test
    fun onePointBecomesOneFeatureWithLonLatOrderAndProperties() {
        val r = HeatmapGeoJson.build(listOf(sample(lat = 55.751234, lon = 37.620001, ul = -83, snr = 7.5)), HeatDirection.UPLINK)
        assertEquals(1, r.cellCount)
        assertTrue(r.geoJson.contains("\"coordinates\":[37.620001,55.751234]"))   // GeoJSON is [lon, lat]
        assertEquals(listOf("-83"), props(r.geoJson, "rssi"))
        assertEquals(listOf("7.5"), props(r.geoJson, "snr"))
        assertEquals(listOf("1"), props(r.geoJson, "n"))
        assertEquals(listOf("1000"), props(r.geoJson, "ts"))
        assertTrue(r.geoJson.contains("\"source\":\"fw\""))
    }

    @Test
    fun samplesInTheSameCellAreAveragedSoDensityDoesNotInflateTheColour() {
        // 20 samples within a couple of metres: one cell, mean RSSI, count 20 - not 20 hot points
        val many = (0 until 20).map { sample(lat = 55.75 + it * 1e-7, ul = -90 + (it % 2) * 10, seq = it) }
        val r = HeatmapGeoJson.build(many, HeatDirection.UPLINK)
        assertEquals(1, r.cellCount)
        assertEquals(20, r.sampleCount)
        assertEquals(listOf("-85"), props(r.geoJson, "rssi"))
        assertEquals(listOf("20"), props(r.geoJson, "n"))
    }

    @Test
    fun farApartSamplesStaySeparate() {
        val r = HeatmapGeoJson.build(listOf(sample(lat = 55.7500), sample(lat = 55.7510)), HeatDirection.UPLINK) // ~111 m apart
        assertEquals(2, r.cellCount)
    }

    @Test
    fun cellsStayAboutTenMetresWideAtAnyLatitude() {
        // Walk 100 m due east in 1 m steps. A degree of longitude is much shorter at 60 N than at the
        // equator, so a fixed degree-sized grid would give very different counts; metre-sized cells
        // give ~10 at both.
        fun cellsFor(lat: Double): Int {
            val metresPerDegLon = 111_320.0 * Math.cos(Math.toRadians(lat))
            val pts = (0..100).map { sample(lat = lat, lon = 10.0 + it / metresPerDegLon, seq = it) }
            return HeatmapGeoJson.build(pts, HeatDirection.UPLINK).cellCount
        }
        for (lat in listOf(0.0, 55.0, 60.0)) {
            val n = cellsFor(lat)
            assertTrue("lat $lat gave $n cells", n in 9..12)
        }
    }

    @Test
    fun unansweredProbesShowAsColdSpotsByDefaultAndCanBeExcluded() {
        val s = listOf(sample(ul = null, snr = null))
        val withHoles = HeatmapGeoJson.build(s, HeatDirection.UPLINK)
        assertEquals(listOf("-120"), props(withHoles.geoJson, "rssi"))
        assertFalse(withHoles.geoJson.contains("\"snr\""))
        val without = HeatmapGeoJson.build(s, HeatDirection.UPLINK, HeatmapOptions(includeUnanswered = false))
        assertEquals(0, without.cellCount)
    }

    @Test
    fun downlinkUsesOnlyDownlinkMeasurements() {
        val s = listOf(sample(ul = -80, dl = null), sample(lat = 55.76, ul = -80, dl = -95, seq = 1))
        val r = HeatmapGeoJson.build(s, HeatDirection.DOWNLINK)
        assertEquals(1, r.cellCount)
        assertEquals(listOf("-95"), props(r.geoJson, "rssi"))
    }

    @Test
    fun theNewestTimestampOfACellIsReported() {
        val r = HeatmapGeoJson.build(listOf(sample(t = 5_000_000, seq = 1), sample(t = 9_000_000, seq = 2), sample(t = 7_000_000, seq = 3)), HeatDirection.UPLINK)
        assertEquals(listOf("9000"), props(r.geoJson, "ts"))
    }

    @Test
    fun outputIsLocaleIndependent() {
        val old = java.util.Locale.getDefault()
        try {
            java.util.Locale.setDefault(java.util.Locale.GERMANY)   // decimal comma
            val r = HeatmapGeoJson.build(listOf(sample(lat = 55.5, lon = 37.25, snr = 6.5)), HeatDirection.UPLINK)
            assertTrue(r.geoJson.contains("\"coordinates\":[37.250000,55.500000]"))
            assertTrue(r.geoJson.contains("\"snr\":6.5"))
        } finally {
            java.util.Locale.setDefault(old)
        }
    }
}
