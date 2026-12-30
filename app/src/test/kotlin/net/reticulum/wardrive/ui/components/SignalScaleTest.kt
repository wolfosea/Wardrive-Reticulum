package net.reticulum.wardrive.ui.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SignalScaleTest {
    @Test
    fun rssiRunsFromMinus110ToMinus30() {
        assertEquals(0f, SignalScale.rssiFraction(-110), 0f)
        assertEquals(0.5f, SignalScale.rssiFraction(-70), 0.001f)
        assertEquals(1f, SignalScale.rssiFraction(-30), 0f)
    }

    @Test
    fun rssiBeyondTheRangeIsClamped() {
        assertEquals(0f, SignalScale.rssiFraction(-140), 0f)    // below the noise floor
        assertEquals(1f, SignalScale.rssiFraction(-10), 0f)     // a saturated receiver
        assertEquals(1f, SignalScale.rssiFraction(0), 0f)       // the 0 dBm reading seen when boards sat side by side
    }

    @Test
    fun snrRunsFromMinus20ToPlus10() {
        assertEquals(0f, SignalScale.snrFraction(-20.0), 0f)
        assertEquals(0.5f, SignalScale.snrFraction(-5.0), 0.001f)
        assertEquals(1f, SignalScale.snrFraction(10.0), 0f)
        assertEquals(1f, SignalScale.snrFraction(14.5), 0f)     // LoRa SNR above +10 dB is simply "full"
    }

    @Test
    fun theScalesMatchTheBotsScreenAndTheWebMap() {
        // Bots screen: (rssi + 110) / 80, (snr + 20) / 30 - the same formulas, so the same reading fills the same amount
        for (rssi in listOf(-105, -83, -60, -40)) assertEquals((rssi + 110) / 80f, SignalScale.rssiFraction(rssi), 0.0001f)
        for (snr in listOf(-15.0, -3.5, 4.0, 9.0)) assertEquals(((snr + 20) / 30).toFloat(), SignalScale.snrFraction(snr), 0.0001f)
    }

    @Test
    fun theGradientGoesRedYellowGreen() {
        assertEquals(3, SignalGradient.size)
        assertTrue(SignalGradient[0].red > SignalGradient[0].green)        // red end
        assertTrue(SignalGradient[2].green > SignalGradient[2].red)        // green end
    }
}
