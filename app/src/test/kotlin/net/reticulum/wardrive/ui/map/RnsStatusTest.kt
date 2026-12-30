package net.reticulum.wardrive.ui.map

import org.junit.Assert.assertEquals
import org.junit.Test

class RnsStatusTest {
    @Test
    fun aStoppedSessionDoesNotClaimRnsIsOfflineWhileSidebandRuns() {
        // the reported case: session stopped (so the app's own connection is gone), Sideband still up
        val s = rnsStatus(sessionActive = false, connected = false, sharedInstance = false, sharedInstanceAvailable = true)
        assertEquals(RnsStatus("Shared instance ready", RnsDot.GREEN), s)
    }

    @Test
    fun aStoppedSessionSaysSoWhenNoSharedInstanceIsReachable() {
        assertEquals(
            RnsStatus("No shared instance", RnsDot.GRAY),
            rnsStatus(false, false, false, sharedInstanceAvailable = false),
        )
    }

    @Test
    fun beforeTheFirstCheckItSaysCheckingNotOffline() {
        assertEquals("Checking RNS…", rnsStatus(false, false, false, null).label)
    }

    @Test
    fun duringASessionItDescribesTheAppsOwnConnection() {
        assertEquals(RnsStatus("Shared instance connected", RnsDot.GREEN), rnsStatus(true, true, true, null))
        assertEquals(RnsStatus("Shared instance connecting…", RnsDot.ORANGE), rnsStatus(true, true, false, null))
        assertEquals(RnsStatus("Shared instance disconnected", RnsDot.GRAY), rnsStatus(true, false, false, true))
    }

    @Test
    fun everyLabelUsesTheSameSharedInstanceWording() {
        val labels = listOf(
            rnsStatus(false, false, false, true), rnsStatus(false, false, false, false),
            rnsStatus(true, true, true, null), rnsStatus(true, true, false, null), rnsStatus(true, false, false, null),
        ).map { it.label }
        assertEquals(emptyList<String>(), labels.filter { !it.contains("hared instance") })
    }

    @Test
    fun theIdleCheckIsIgnoredOnceASessionIsRunning() {
        // a stale "not available" from before the session must not override a live connection
        assertEquals("Shared instance connected", rnsStatus(true, true, true, false).label)
    }
}
