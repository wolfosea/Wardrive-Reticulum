package net.reticulum.wardrive.nodeping

import net.reticulum.wardrive.community.PrivacyOptions
import net.reticulum.wardrive.community.UploadPlanner
import net.reticulum.wardrive.data.model.WardriveSample
import net.reticulum.wardrive.export.ExportFormat
import net.reticulum.wardrive.export.SampleExporter
import net.reticulum.wardrive.heatmap.HeatDirection
import net.reticulum.wardrive.heatmap.HeatmapGeoJson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** An unanswered link test says nothing about coverage, so it must not show up as a loss anywhere. */
class UnconfirmedTest {
    private val now = 1_800_000_000_000L

    private fun sample(i: Int, unconfirmed: Boolean = false, answered: Boolean = false) = WardriveSample(
        timestampMs = now - 3_600_000 + i * 10_000L, lat = -33.87 + i * 0.001, lon = 151.21, accuracyM = null, provider = "node",
        session = 1, seq = i, responderId = if (answered) 5 else null, ulRssiDbm = null, ulSnrDb = null, txPowerDbm = null,
        rttMs = null, dlRssiDbm = if (answered) -80 else null, unconfirmed = unconfirmed,
    )

    @Test fun onlyAnAnswerOutranksUnconfirmed() {
        assertEquals(PingResult.UNCONFIRMED, NodePingRules.result(false, false, linkTestOnly = true))
        assertEquals(PingResult.UNCONFIRMED, NodePingRules.result(false, false, nodeHeard = true, linkTestOnly = true))
        assertEquals(PingResult.RF, NodePingRules.result(true, false, linkTestOnly = true))
        assertEquals(PingResult.NONE, NodePingRules.result(false, false))
        assertEquals(PingResult.UNCONFIRMED, NodePingRules.resultOf(NET_UNCONFIRMED, replied = false))
    }

    @Test fun theCountersKeepItOutOfLosses() {
        // First try and retry both unanswered, then a real loss and an answer.
        val s = listOf(PingResult.UNCONFIRMED, PingResult.UNCONFIRMED, PingResult.NONE, PingResult.RF)
            .fold(NodePingStatus()) { status, r -> status.counted(r) }
        assertEquals(4, s.sent)
        assertEquals(1, s.lost)
        assertEquals(1, s.none)
        assertEquals(1, s.replied)
        assertEquals(2, s.unconfirmed)
        assertEquals("1 replies of 2 pings, 2 unconfirmed", s.totals())
        assertEquals("2 pings, 1 answered, 2 unconfirmed", NodePingRules.tally(listOf(PingResult.UNCONFIRMED, PingResult.UNCONFIRMED, PingResult.NONE, PingResult.RF)))
    }

    @Test fun itNeverCoversUpARealResultInASquare() {
        assertEquals(PingResult.NONE, NodePingRules.best(listOf(PingResult.UNCONFIRMED, PingResult.NONE)))
        assertEquals(PingResult.UNCONFIRMED, NodePingRules.best(listOf(PingResult.UNCONFIRMED)))
    }

    @Test fun thePhoneMapGivesItItsOwnResult() {
        val row = PingRow.build(-33.87, 151.21, now, 1, 0, PingResult.UNCONFIRMED, null, emptyList())
        val json = NodePingGeoJson.build(listOf(row))
        assertTrue(json.contains("\"result\":\"unconfirmed\""))
        assertFalse(json.contains("\"result\":\"none\""))
    }

    @Test fun theHeatmapDrawsNoDeadSpot() {
        assertEquals(0, HeatmapGeoJson.build(listOf(sample(0, unconfirmed = true)), HeatDirection.UPLINK).cellCount)
        assertEquals(1, HeatmapGeoJson.build(listOf(sample(0)), HeatDirection.UPLINK).cellCount)
    }

    @Test fun exportsLeaveItOut() {
        val all = listOf(sample(0, unconfirmed = true), sample(1), sample(2, answered = true))
        val csv = StringBuilder().also { SampleExporter.write(ExportFormat.CSV, all, it) }.trimEnd().split("\r\n")
        assertEquals(3, csv.size)   // header, the loss and the answer
        val geo = StringBuilder().also { SampleExporter.write(ExportFormat.GEOJSON, all, it) }.toString()
        assertFalse(geo.contains("\"seq\":0,"))
        val gpx = StringBuilder().also { SampleExporter.write(ExportFormat.GPX, all, it) }.toString()
        assertEquals(2, Regex("<trkpt ").findAll(gpx).count())
        assertEquals("Exported 2 samples as CSV, 1 unconfirmed left out", SampleExporter.summary(ExportFormat.CSV, all))
    }

    @Test fun communityUploadsLeaveItOut() {
        val plan = UploadPlanner.plan((0 until 30).map { sample(it, unconfirmed = it % 3 == 0, answered = it % 3 == 1) }, PrivacyOptions(0), now)
        assertEquals(20, plan.rows)
        assertEquals(mapOf("unconfirmed" to 10), plan.dropped)
    }

    @Test fun itStillAnchorsThePrivacyZone() {
        // The drive starts at home with an unconfirmed point. Points are 111 m apart, so 500 m from the
        // first covers 0 to 4; were it dropped first, the zone would move and a different set would go.
        val drive = (0 until 40).map { sample(it, unconfirmed = it == 0 || it == 39, answered = it != 0 && it != 39) }
        val plan = UploadPlanner.plan(drive, PrivacyOptions(500), now)
        assertEquals(10, plan.trimmed)
        assertEquals(30, plan.rows)
    }
}
