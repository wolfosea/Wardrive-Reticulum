package net.reticulum.wardrive.service

/**
 * Vibration timings (off, on, off, on, ...) in milliseconds. One short pulse when a probe goes out and
 * two when a reply comes in, so they can be told apart by feel as well as the beeps by ear.
 */
object VibrationPatterns {
    private const val PULSE_MS = 50L
    private const val GAP_MS = 90L

    val OUTGOING = longArrayOf(0, PULSE_MS)
    val INCOMING = longArrayOf(0, PULSE_MS, GAP_MS, PULSE_MS)
}
