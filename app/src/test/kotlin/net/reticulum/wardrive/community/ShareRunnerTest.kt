package net.reticulum.wardrive.community

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ShareRunnerTest {
    private fun plan(n: Int) = UploadPlan(List(n) { PlannedBatch("f$it.geojson", ByteArray(3), 10) }, 0, emptyMap(), null)
    private fun ok(accepted: Int, duplicates: Int = 0, error: String? = null, rejected: Map<String, Int> = emptyMap()) =
        ApiResult.Ok(UploadOutcome(1, accepted, duplicates, rejected, error))

    @Test fun everyFileAcceptedIsComplete() {
        val r = ShareRunner.run(plan(2)) { _, _ -> ok(10) }
        assertTrue(r.complete); assertFalse(r.stopAll)
        assertEquals(20, r.accepted)
    }

    @Test fun aRepeatedFileCountsAsDone() {
        val r = ShareRunner.run(plan(1)) { _, _ -> ApiResult.ServerError(409, "duplicate_file") }
        assertTrue(r.complete); assertFalse(r.stopAll)
        assertEquals("Already shared", r.message)
    }

    @Test fun aQuotaStopsTheWholeRunAndKeepsWhatWasSent() {
        var calls = 0
        val r = ShareRunner.run(plan(3)) { _, _ -> if (calls++ == 0) ok(10) else ApiResult.ServerError(429, "quota_rows") }
        assertEquals(2, calls)
        assertFalse(r.complete); assertTrue(r.stopAll)
        assertEquals(10, r.accepted)
        assertTrue(r.message.contains("tomorrow"))
    }

    @Test fun anInvalidTokenStopsEverything() {
        val r = ShareRunner.run(plan(2)) { _, _ -> ApiResult.ServerError(401, "unauthorized") }
        assertFalse(r.complete); assertTrue(r.stopAll)
    }

    @Test fun aBatchTheChecksRejectedEndsThatSessionButNotTheRun() {
        var calls = 0
        val r = ShareRunner.run(plan(3)) { _, _ -> calls++; ok(0, error = "too_many_invalid", rejected = mapOf("bad_signal" to 5)) }
        assertEquals(1, calls)
        assertFalse(r.complete); assertFalse(r.stopAll)
        assertTrue(r.message.contains("signal value out of range 5"))
    }

    @Test fun aDeadNetworkStopsEverything() {
        val r = ShareRunner.run(plan(2)) { _, _ -> ApiResult.NetworkError("Cannot connect to the server") }
        assertFalse(r.complete); assertTrue(r.stopAll)
        assertTrue(r.message.contains("Cannot connect"))
    }
}
