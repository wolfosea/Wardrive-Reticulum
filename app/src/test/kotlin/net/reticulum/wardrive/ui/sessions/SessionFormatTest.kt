package net.reticulum.wardrive.ui.sessions

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.ZoneId
import java.util.Locale

class SessionFormatTest {
    @Test fun durationUsesTheLargestSensibleUnit() {
        assertEquals("0 s", SessionFormat.duration(5, 5))
        assertEquals("35 s", SessionFormat.duration(0, 35_000))
        assertEquals("42 min", SessionFormat.duration(0, 42 * 60_000L + 59_000))
        assertEquals("1 h 05 min", SessionFormat.duration(0, 65 * 60_000L))
        assertEquals("0 s", SessionFormat.duration(10_000, 0))
    }

    @Test fun countsSayRepliesAndAgreeWithTheNumber() {
        assertEquals("10 probes, 9 replies", SessionFormat.counts(10, 9))
        assertEquals("1 probe, 1 reply", SessionFormat.counts(1, 1))
        assertEquals("3 probes, 0 replies", SessionFormat.counts(3, 0))
    }

    @Test fun startIsInTheGivenZone() {
        assertEquals("1 Jan 1970, 03:00", SessionFormat.start(0, ZoneId.of("Europe/Moscow"), Locale.ENGLISH))
    }

    @Test fun unconfirmedLinkTestsAreCountedApart() {
        assertEquals("8 probes, 7 replies, 2 unconfirmed", SessionFormat.counts(10, 7, 2))
    }
}
