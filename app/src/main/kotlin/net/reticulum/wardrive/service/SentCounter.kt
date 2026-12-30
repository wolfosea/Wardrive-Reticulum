package net.reticulum.wardrive.service

/**
 * Turns the responder's running "probes sent" total into one "a probe just went out" signal per probe,
 * which is what drives the beep and vibration. The first total seen is only a baseline (a session that
 * is already under way must not beep on attach), and a total that goes back down means a new session.
 */
class SentCounter {
    private var last: Int? = null

    /** Returns true when [sent] is higher than the previous total. */
    fun advance(sent: Int): Boolean {
        val before = last
        last = sent
        return before != null && sent > before
    }
}
