package net.reticulum.wardrive.rns

import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * The cryptographic half of Python's `multiprocessing.connection` challenge/response, kept free of
 * sockets so it can be unit-tested against vectors produced by Python itself.
 */
internal object AuthMath {
    private const val LEGACY_MESSAGE_LENGTH = 20
    private const val MODERN_PAYLOAD_LENGTH = 40
    private const val DEFAULT_DIGEST = "sha256"

    /** Digest names Python allows, mapped to the JCA names of the ones Android supports. */
    private val MAC_NAMES = mapOf("md5" to "HmacMD5", "sha256" to "HmacSHA256", "sha384" to "HmacSHA384")

    private fun hmac(digest: String, key: ByteArray, message: ByteArray): ByteArray {
        val name = MAC_NAMES[digest] ?: throw IllegalArgumentException("unsupported RPC digest \"$digest\"")
        val mac = Mac.getInstance(name)
        mac.init(SecretKeySpec(key, name))
        return mac.doFinal(message)
    }

    /** "{sha256}payload" -> "sha256" (and the payload); null when the message has no digest prefix. */
    private fun digestPrefix(message: ByteArray): Pair<String, ByteArray>? {
        if (message.isEmpty() || message[0] != '{'.code.toByte()) return null
        val close = message.indexOf('}'.code.toByte())
        if (close < 2 || close > 13) return null
        return String(message, 1, close - 1, Charsets.US_ASCII) to message.copyOfRange(close + 1, message.size)
    }

    /** Our answer to the server's challenge [message] (the bytes after "#CHALLENGE#"). */
    fun answer(key: ByteArray, message: ByteArray): ByteArray {
        if (message.size == LEGACY_MESSAGE_LENGTH) return hmac("md5", key, message)       // old Python: raw HMAC-MD5
        val (digest, _) = digestPrefix(message) ?: throw IllegalArgumentException("challenge has no digest prefix")
        // The MAC covers the whole message, prefix included, and the answer carries the same prefix.
        return "{$digest}".toByteArray(Charsets.US_ASCII) + hmac(digest, key, message)
    }

    /** The challenge we send the server, in the same style as the one it sent us. */
    fun newChallengeMessage(legacyServer: Boolean): ByteArray {
        val rnd = SecureRandom()
        return if (legacyServer) {
            ByteArray(LEGACY_MESSAGE_LENGTH).also { rnd.nextBytes(it) }
        } else {
            "{$DEFAULT_DIGEST}".toByteArray(Charsets.US_ASCII) + ByteArray(MODERN_PAYLOAD_LENGTH).also { rnd.nextBytes(it) }
        }
    }

    /** True when [response] is the correct answer to our challenge [message]. */
    fun verify(key: ByteArray, message: ByteArray, response: ByteArray): Boolean {
        val (digest, mac) = digestPrefix(response) ?: ("md5" to response)            // an unprefixed answer is a raw HMAC-MD5
        val expected = runCatching { hmac(digest, key, message) }.getOrNull() ?: return false
        return MessageDigest.isEqual(expected, mac)
    }
}
