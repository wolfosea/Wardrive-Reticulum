package net.reticulum.wardrive.nodeping

/**
 * The radio link test from Rrptr (https://github.com/dkmr27/Rrptr, src/linktest/LinkTest.h, MIT).
 * A ping goes to an open address that needs no prior knowledge of anyone; radios in direct range with
 * a responder answer with their id, their name and how strongly they heard it. Nothing is encrypted
 * or signed, and the format is experimental upstream.
 */
object LinkTest {
    const val APP_NAME = "radiolinktest"
    const val ASPECT = "ping"
    /**
     * The least time between our own pings. A responder ignores pings for 15 seconds after the last one
     * it answered, whoever sent it; the 2 seconds on top keep radio delays from making ours early.
     */
    const val GAP_MS = 17_000L

    private const val VERSION: Byte = 1
    private const val TYPE_PING: Byte = 1
    private const val TYPE_PONG: Byte = 2
    private const val NONCE_LEN = 4
    private const val ID_LEN = 16
    private const val NAME_MAX = 32
    private const val NAME_AT = 2 + NONCE_LEN + ID_LEN + 4

    class Pong(val id: ByteArray, val name: String, val heardUsRssi: Int?, val heardUsSnr: Double?)

    /** A ping for anyone, or for the one node whose 16-byte [target] id is given. */
    fun ping(nonce: ByteArray, target: ByteArray? = null): ByteArray {
        require(nonce.size == NONCE_LEN)
        require(target == null || target.size == ID_LEN)
        return byteArrayOf(VERSION, TYPE_PING) + nonce + (target ?: ByteArray(0))
    }

    /** The nonce of any pong, whoever's ping it answers, or null for anything else. */
    fun nonceOf(data: ByteArray): ByteArray? =
        if (data.size < NAME_AT || data[0] != VERSION || data[1] != TYPE_PONG) null else data.copyOfRange(2, 2 + NONCE_LEN)

    /** The answer to the ping carrying [nonce], or null for anything else. Anyone can send these bytes. */
    fun pong(data: ByteArray, nonce: ByteArray): Pong? {
        if (data.size < NAME_AT || data[0] != VERSION || data[1] != TYPE_PONG) return null
        if (!data.copyOfRange(2, 2 + NONCE_LEN).contentEquals(nonce)) return null
        val nameLen = data[NAME_AT - 1].toInt() and 0xFF
        if (nameLen > NAME_MAX || NAME_AT + nameLen > data.size) return null
        val at = 2 + NONCE_LEN + ID_LEN
        val signal = data[at].toInt() and 0x01 != 0
        return Pong(
            data.copyOfRange(2 + NONCE_LEN, at),
            String(data, NAME_AT, nameLen, Charsets.UTF_8).filter { !it.isISOControl() },
            if (signal) data[at + 1].toInt() else null,
            if (signal) data[at + 2].toInt() / 4.0 else null,
        )
    }
}

/** Keeps our link tests [LinkTest.GAP_MS] apart, whether the timer, a tap or a retry sends them. Times are phone uptime. */
class LinkGate {
    private var lastMs: Long? = null
    private var beforeMs: Long? = null

    @Synchronized fun waitMs(nowMs: Long): Long = lastMs?.let { (it + LinkTest.GAP_MS - nowMs).coerceAtLeast(0) } ?: 0

    /** Takes the next slot, or returns false when it is too soon. Follow with [sent] or [failed]. */
    @Synchronized fun claim(nowMs: Long): Boolean {
        if (waitMs(nowMs) > 0) return false
        beforeMs = lastMs
        lastMs = nowMs
        return true
    }

    /** The ping has left, so the gap runs from now. */
    @Synchronized fun sent(nowMs: Long) { lastMs = nowMs }

    /** Nothing left the phone, so the slot is given back. */
    @Synchronized fun failed() { lastMs = beforeMs }
}
