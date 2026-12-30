package net.reticulum.wardrive.service

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SentCounterTest {
    @Test fun theFirstTotalIsOnlyABaseline() {
        val c = SentCounter()
        assertFalse(c.advance(0))
        assertFalse(c.advance(0))
    }

    @Test fun signalsEachIncrease() {
        val c = SentCounter()
        c.advance(0)
        assertTrue(c.advance(1))
        assertFalse(c.advance(1))
        assertTrue(c.advance(3))
    }

    @Test fun anAlreadyRunningSessionDoesNotBeepOnAttach() {
        val c = SentCounter()
        assertFalse(c.advance(42))
        assertTrue(c.advance(43))
    }

    @Test fun aNewSessionStartingFromZeroIsNotASignalThenCountsAgain() {
        val c = SentCounter()
        c.advance(10)
        assertFalse(c.advance(0))
        assertTrue(c.advance(1))
    }
}
