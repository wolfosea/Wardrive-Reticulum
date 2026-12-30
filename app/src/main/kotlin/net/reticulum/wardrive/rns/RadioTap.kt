package net.reticulum.wardrive.rns

import java.security.MessageDigest

/** A copy of every frame Columba hands this app, for the pinger to read. Nothing is changed. */
object RadioTap {
    @Volatile var listener: ((ByteArray) -> Unit)? = null
}

/** An announce as it arrived from Columba. */
class AnnounceFrame(private val raw: ByteArray, private val addressAt: Int) {
    val destination: String = raw.copyOfRange(addressAt, addressAt + 16).joinToString("") { "%02x".format(it) }

    /** True when Columba is passing on something its radio just heard, not answering from memory. */
    val relayed: Boolean get() = raw[addressAt + 16].toInt() == CONTEXT_NONE

    /** The hash Columba filed the signal reading under, had the radio packet carried [context]. */
    fun hashAs(context: Int): ByteArray {
        val part = raw.copyOfRange(addressAt, raw.size)
        part[16] = context.toByte()
        val sha = MessageDigest.getInstance("SHA-256")
        sha.update((raw[0].toInt() and 0x0F).toByte())
        return sha.digest(part)
    }

    companion object {
        const val CONTEXT_NONE = 0x00
        const val CONTEXT_PATH_RESPONSE = 0x0B

        fun parse(raw: ByteArray): AnnounceFrame? {
            if (raw.size < 19 || raw[0].toInt() and 0x03 != 0x01) return null
            // A frame passed on by a transport node carries that node's address before the destination.
            val addressAt = if (raw[0].toInt() and 0x40 != 0) 18 else 2
            return if (raw.size < addressAt + 17) null else AnnounceFrame(raw.copyOf(), addressAt)
        }
    }
}
