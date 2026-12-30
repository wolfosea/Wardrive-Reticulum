package net.reticulum.wardrive.probe

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ProbeConfigTest {
    @Test
    fun theUsersIntervalAndSmartLocationDriveTheConfig() {
        val c = ProbeConfig.forUser(intervalSecs = 10, smartUpdates = true, minDistanceM = 25)
        assertEquals(10_000L, c.baseIntervalMs)
        assertEquals(25.0, c.minDistanceM, 0.0)
    }

    @Test
    fun smartLocationOffMeansNoDistanceGating() {
        assertEquals(0.0, ProbeConfig.forUser(10, smartUpdates = false, minDistanceM = 25).minDistanceM, 0.0)
    }

    @Test
    fun theIntervalCannotBeSetBelowTheMinimum() {
        assertEquals(2_000L, ProbeConfig.forUser(0, true, 20).baseIntervalMs)
        assertEquals(2_000L, ProbeConfig.forUser(-5, true, 20).baseIntervalMs)
    }

    @Test
    fun theBackoffCeilingAlwaysLeavesRoomAboveTheInterval() {
        assertEquals(8_000L, ProbeConfig.forUser(2, true, 20).maxIntervalMs)      // never below the old ceiling
        assertEquals(20_000L, ProbeConfig.forUser(10, true, 20).maxIntervalMs)
        assertTrue(ProbeConfig.forUser(600, true, 20).maxIntervalMs > 600_000L)
    }

    @Test
    fun airtimeEstimateShowsWhyOneProbePerSecondIsTooMuch() {
        assertEquals(31.2, ProbeAirtime.channelBusyPercent(1), 0.05)
        assertEquals(3.12, ProbeAirtime.channelBusyPercent(10), 0.01)
        assertEquals(1.04, ProbeAirtime.channelBusyPercent(30), 0.01)
    }

    @Test
    fun theDefaultSettingIsGentleOnTheChannel() {
        val default = net.reticulum.wardrive.data.model.WardriveSettings().responderIntervalSecs
        assertTrue("default $default s keeps the channel above 5% busy", ProbeAirtime.channelBusyPercent(default) < 5.0)
    }
}
