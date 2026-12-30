package net.reticulum.wardrive.community

import java.net.URI

/** Rules for the two strings a contributor pastes into Settings: the server address and the token. */
object CommunityUrl {
    /**
     * `https://host[:port]` with no path, query, credentials or trailing slash, or null if [raw] is not an
     * address the app will send a token to. Plain http is refused: the token is a bearer secret.
     */
    fun normalize(raw: String): String? {
        val text = raw.trim()
        if (text.isEmpty() || text.any { it.isWhitespace() || it.isISOControl() }) return null
        val uri = runCatching { URI(text) }.getOrNull() ?: return null
        if (uri.scheme?.lowercase() != "https") return null
        val host = uri.host?.lowercase()?.takeIf { it.isNotEmpty() } ?: return null
        if (uri.userInfo != null || uri.query != null || uri.fragment != null) return null
        if (!uri.path.isNullOrEmpty() && uri.path != "/") return null
        val port = uri.port
        return if (port == -1 || port == 443) "https://$host" else "https://$host:$port"
    }
}

object CommunityToken {
    /**
     * A token goes into an HTTP header, so it must be one short run of printable ASCII: no spaces, and above
     * all no line break that could add a header of its own. Whether the server knows it is another matter.
     */
    fun isWellFormed(token: String): Boolean =
        token.length in 8..200 && token.all { it.code in 0x21..0x7e }
}
