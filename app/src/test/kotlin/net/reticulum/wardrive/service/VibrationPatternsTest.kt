package net.reticulum.wardrive.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VibrationPatternsTest {
    private fun pulses(p: LongArray) = p.indices.count { it % 2 == 1 }

    @Test fun outgoingIsOnePulseAndIncomingIsTwo() {
        assertEquals(1, pulses(VibrationPatterns.OUTGOING))
        assertEquals(2, pulses(VibrationPatterns.INCOMING))
    }

    @Test fun pulsesAreShortAndStartWithoutADelay() {
        for (p in listOf(VibrationPatterns.OUTGOING, VibrationPatterns.INCOMING)) {
            assertEquals(0L, p[0])
            assertTrue(p.indices.filter { it % 2 == 1 }.all { p[it] in 20..100 })
        }
    }
}
