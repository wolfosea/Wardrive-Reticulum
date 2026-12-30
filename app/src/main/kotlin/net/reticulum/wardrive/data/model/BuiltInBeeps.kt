package net.reticulum.wardrive.data.model

/**
 * The two beeps that ship with the app, stored in the sound settings in place of a system sound's URI.
 * Outgoing is lower than incoming, and "no reply" is lower and longer than both, so all three can be told
 * apart without looking.
 */
object BuiltInBeeps {
    const val OUTGOING = "builtin:out"
    const val INCOMING = "builtin:in"
    const val NO_REPLY = "builtin:lost"

    fun isBuiltIn(uri: String) = uri == OUTGOING || uri == INCOMING || uri == NO_REPLY
}
