package net.reticulum.wardrive.community

import net.reticulum.wardrive.data.model.WardriveSample
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UploadPlannerTest {
    private val now = 1_800_000_000_000L
    private val mPerDegLat = 111_195.0

    /** A drive north at 10 m/s, one probe every 10 s, 100 m apart, starting an hour ago. */
    private fun drive(n: Int, startMs: Long = now - 3_600_000, session: Int = 0x1234abcd, change: (Int, WardriveSample) -> WardriveSample = { _, s -> s }) =
        (0 until n).map { i ->
            change(i, WardriveSample(
                timestampMs = startMs + i * 10_000L, lat = 55.75 + i * 100.0 / mPerDegLat, lon = 37.62,
                accuracyM = 5f, provider = "gps", session = session, seq = i, responderId = 0x0badf00d,
                ulRssiDbm = -90 - i % 7, ulSnrDb = 5.5, txPowerDbm = 14, rttMs = 800, dlRssiDbm = -95, dlSnrDb = 4.0,
            ))
        }

    private fun plan(samples: List<WardriveSample>, trim: Int = 250) = UploadPlanner.plan(samples, PrivacyOptions(trim), now)

    @Test fun aNormalSessionBecomesOneGeoJsonFile() {
        val p = plan(drive(120))
        assertNull(p.skippedReason)
        assertEquals(1, p.batches.size)
        assertTrue(p.batches[0].fileName.endsWith(".geojson"))
        assertTrue(String(p.batches[0].body).contains("FeatureCollection"))
        assertEquals(p.batches[0].rows, p.rows)
    }

    @Test fun trimsTheStartAndTheEndOfTheRouteOnly() {
        val all = drive(120)                          // 100 m between points: a 250 m radius is 3 points at each end
        val p = plan(all, trim = 250)
        assertEquals(6, p.trimmed)
        assertEquals(114, p.rows)
        val body = String(p.batches[0].body)
        assertTrue("start must be gone", !body.contains("\"seq\":0,") && !body.contains("\"seq\":1,"))
        assertTrue("the middle must stay", body.contains("\"seq\":60,"))
    }

    @Test fun theZoneIsOnByDefault() {
        assertEquals(500, PrivacyOptions().trimRadiusM)
        // 100 m between points, so 500 m takes a handful from each end.
        assertTrue(UploadPlanner.plan(drive(120), PrivacyOptions(), now).trimmed >= 10)
    }

    @Test fun radiusZeroTrimsNothing() {
        val p = plan(drive(120), trim = 0)
        assertEquals(0, p.trimmed)
        assertEquals(120, p.rows)
    }

    @Test fun dropsRowsTheServerWouldRefuse() {
        val p = plan(drive(100) { i, s ->
            when (i) {
                40 -> s.copy(accuracyM = 80f)
                41 -> s.copy(timestampMs = now + 3_600_000)
                42 -> s.copy(timestampMs = now - 400L * 86_400_000)
                else -> s
            }
        }, trim = 0)
        assertEquals(mapOf("accuracy" to 1, "time_future" to 1, "time_old" to 1), p.dropped)
        assertEquals(97, p.rows)
    }

    @Test fun aTinySessionIsSkippedWithAReason() {
        val p = plan(drive(4), trim = 0)
        assertTrue(p.batches.isEmpty())
        assertEquals("Only 4 usable entries; at least 5 are needed to share a session", p.skippedReason)
    }

    @Test fun theSkipReasonSaysHowManyEntriesWereLeftOut() {
        val p = plan(drive(8), trim = 250)
        assertTrue(p.skippedReason!!.contains("left out)"))
        assertTrue(p.skippedReason!!.contains("of 8"))
    }

    @Test fun aSessionThatTrimmingEmptiesIsSkipped() {
        val p = plan(drive(8), trim = 250)            // 700 m long: everything is within 250 m of an end... except the middle two
        assertTrue(p.rows < UploadPlanner.MIN_ROWS)
        assertNotNull(p.skippedReason)
    }

    @Test fun emptyInputIsNotAnError() {
        val p = plan(emptyList())
        assertTrue(p.batches.isEmpty())
        assertNotNull(p.skippedReason)
    }

    @Test fun splitsAFileThatSpansMoreThanSixtyDays() {
        val samples = drive(60, startMs = now - 100L * 86_400_000) + drive(60, startMs = now - 10L * 86_400_000).map { it.copy(seq = it.seq + 1000) }
        val p = plan(samples, trim = 0)
        assertEquals(2, p.batches.size)
        assertEquals(120, p.rows)
        assertEquals(2, p.batches.map { it.fileName }.toSet().size)
    }

    @Test fun neverExceedsTheServersRowAndByteLimits() {
        // 21 000 rows, three sessions' worth of days apart is not needed: rows alone force a split.
        val big = drive(UploadPlanner.MAX_ROWS + 1000, startMs = now - 400_000_000L, change = { i, s -> s.copy(lat = 55.0 + (i % 2000) * 0.0005) })
        val p = plan(big, trim = 0)
        assertTrue(p.batches.size >= 2)
        for (b in p.batches) {
            assertTrue("rows ${b.rows}", b.rows <= UploadPlanner.MAX_ROWS)
            assertTrue("bytes ${b.body.size}", b.body.size <= UploadPlanner.MAX_BODY_BYTES)
        }
        assertEquals(big.size, p.rows)
        assertEquals(p.batches.size, p.batches.map { it.fileName }.toSet().size)
    }

    @Test fun unansweredProbesAreKept() {
        val p = plan(drive(60) { i, s -> if (i % 5 == 0) s.copy(responderId = null, ulRssiDbm = null, ulSnrDb = null, dlRssiDbm = null, dlSnrDb = null) else s }, trim = 0)
        assertEquals(60, p.rows)
    }

    /**
     * Writes what the planner produces under build/ so the real server validator can be pointed at it
     * (see "Contract check" in the README). Not an assertion about the server, just the hand-off.
     */
    @Test fun writesFilesForTheServerContractCheck() {
        val dir = java.io.File("build/planner-contract").apply { mkdirs() }
        val now = System.currentTimeMillis()
        val samples = drive(300, startMs = now - 3_600_000) { i, s ->
            if (i % 9 == 0) s.copy(responderId = null, ulRssiDbm = null, ulSnrDb = null, dlRssiDbm = null, dlSnrDb = null) else s
        }
        val real = UploadPlanner.plan(samples, PrivacyOptions(250), now)
        real.batches.forEach { java.io.File(dir, it.fileName).writeBytes(it.body) }
        assertTrue(real.batches.isNotEmpty())
    }
}
