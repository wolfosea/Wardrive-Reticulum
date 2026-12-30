package net.reticulum.wardrive.ui.settings

import net.reticulum.wardrive.probe.ProbeConfig
import java.net.URI

/** The settings typed in by hand, each checked before it is stored. */
enum class SettingField {
    BOT_HASHES, SMART_DISTANCE, RESPONDER_INTERVAL, PING_TIMEOUT, PATH_TIMEOUT, BEACON_INTERVAL,
    SHARED_INSTANCE_PORT, RPC_PORT, RPC_KEY, BOT_MAP_URL, MAP_STYLE_URL,
}

/** What checking a typed value gave: the value to store, or the reason it cannot be. */
sealed interface Checked<out T> {
    data class Ok<T>(val value: T) : Checked<T>
    data class Bad(val message: String) : Checked<Nothing>
}

/** Rules for text the user types into Settings. Only a value that passes is stored; the screen shows the message for one that does not. */
object SettingsValidation {
    /** A Reticulum destination hash: 16 bytes, written as 32 hex digits. */
    const val HASH_HEX_LENGTH = 32

    private val HEX = Regex("[0-9a-fA-F]+")

    fun int(text: String, min: Int, max: Int): Checked<Int> {
        val n = text.trim().toIntOrNull() ?: return Checked.Bad("Enter a whole number")
        return if (n in min..max) Checked.Ok(n) else Checked.Bad("Must be between $min and $max")
    }

    fun port(text: String): Checked<Int> = int(text, 1, 65_535)

    fun smartDistance(text: String) = int(text, 1, 1_000)
    fun probeInterval(text: String) = int(text, ProbeConfig.MIN_INTERVAL_SECS, 3_600)
    fun pingTimeout(text: String) = int(text, 1, 600)
    fun pathTimeout(text: String) = int(text, 1, 600)
    fun beaconInterval(text: String) = int(text, 10, 86_400)

    /** One collector hash per line; blank lines are ignored. An empty list is fine (nothing configured). */
    fun botHashes(text: String): Checked<List<String>> {
        val hashes = ArrayList<String>()
        text.lines().forEachIndexed { i, raw ->
            val line = raw.trim()
            if (line.isEmpty()) return@forEachIndexed
            if (line.length != HASH_HEX_LENGTH || !HEX.matches(line)) {
                return Checked.Bad("Line ${i + 1}: a hash is $HASH_HEX_LENGTH hex digits (0-9, a-f), this has ${line.length} characters")
            }
            hashes.add(line.lowercase())
        }
        return Checked.Ok(hashes.distinct())
    }

    /** The RPC key as hex; empty switches the feature off. */
    fun rpcKey(key: String): Checked<String> = when {
        key.isEmpty() -> Checked.Ok(key)
        !HEX.matches(key) -> Checked.Bad("The key is hex digits only (0-9, a-f)")
        key.length % 2 != 0 -> Checked.Bad("The key needs an even number of hex digits")
        else -> Checked.Ok(key)
    }

    /** An http(s) address with a host. A trailing slash is dropped because the app appends paths to it. */
    fun httpUrl(text: String, allowBlank: Boolean): Checked<String> {
        val url = text.trim()
        if (url.isEmpty()) return if (allowBlank) Checked.Ok("") else Checked.Bad("Enter a URL")
        val uri = runCatching { URI(url) }.getOrNull()
        if (uri == null || url.any { it.isWhitespace() }) return Checked.Bad("Not a valid URL")
        if (uri.scheme?.lowercase() !in listOf("http", "https")) return Checked.Bad("Must start with http:// or https://")
        if (uri.host.isNullOrBlank()) return Checked.Bad("The address has no host")
        if (uri.port != -1 && uri.port !in 1..65_535) return Checked.Bad("The port must be between 1 and 65535")
        return Checked.Ok(url.trimEnd('/'))
    }
}
