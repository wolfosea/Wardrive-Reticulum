package net.reticulum.wardrive.heatmap

import net.reticulum.wardrive.data.local.SOURCE_IMPORTED
import net.reticulum.wardrive.data.local.SOURCE_RECORDED
import net.reticulum.wardrive.data.local.WardriveSampleEntity
import org.junit.Assert.assertEquals
import org.junit.Test

class SessionVisibilityTest {
    private fun sample(session: Int, source: Int, seq: Int = 0) = WardriveSampleEntity(
        timestampMs = 0, lat = 0.0, lon = 0.0, accuracyM = null, provider = null, session = session, seq = seq,
        responderId = 1, ulRssiDbm = -80, ulSnrDb = null, txPowerDbm = null, rttMs = null, dlRssiDbm = null, dlSnrDb = null,
        source = source,
    )

    private val all = listOf(
        sample(1, SOURCE_RECORDED, 0), sample(1, SOURCE_RECORDED, 1),
        sample(1, SOURCE_IMPORTED), sample(2, SOURCE_RECORDED),
    )

    @Test fun nothingHiddenKeepsEverything() {
        assertEquals(all, SessionVisibility.visible(all, emptySet()))
    }

    @Test fun hidingASessionDropsOnlyItsSamples() {
        val out = SessionVisibility.visible(all, setOf(SessionVisibility.key(1, SOURCE_RECORDED)))
        assertEquals(listOf(all[2], all[3]), out)
    }

    @Test fun anImportedSessionWithTheSameIdIsHiddenSeparately() {
        val out = SessionVisibility.visible(all, setOf(SessionVisibility.key(1, SOURCE_IMPORTED)))
        assertEquals(listOf(all[0], all[1], all[3]), out)
    }

    @Test fun hidingEverythingLeavesNothing() {
        val hidden = all.map { SessionVisibility.key(it.session, it.source) }.toSet()
        assertEquals(emptyList<WardriveSampleEntity>(), SessionVisibility.visible(all, hidden))
    }
}
