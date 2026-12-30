package net.reticulum.wardrive.community

import net.reticulum.wardrive.util.MiniJson
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** What the server said about one upload (HTTP 200, or 422 when the checks threw the batch out). */
data class UploadOutcome(
    val batch: Int?,
    val accepted: Int,
    val duplicates: Int,
    val rejected: Map<String, Int>,
    val error: String?,
)

/** The caller's standing: `GET /api/overlay/me`. */
data class MeInfo(
    val name: String,
    val rowsLeftToday: Int,
    val batchesLeftToday: Int,
    val invitesLeft: Int,
    val maxRowsPerFile: Int,
)

sealed interface ApiResult<out T> {
    data class Ok<T>(val value: T) : ApiResult<T>

    /** The server answered with an error. [code] is its short `error` string when it sent one. */
    data class ServerError(val http: Int, val code: String?) : ApiResult<Nothing> {
        val message: String get() = CommunityMessages.forError(code, http)
    }

    /** No usable answer: unreachable, timed out, or not the JSON we expect. */
    data class NetworkError(val message: String) : ApiResult<Nothing>
}

/**
 * Client for the map server's community overlay. Blocking, so callers run it on an IO dispatcher.
 * The token is only ever placed in the Authorization header; nothing here logs, and error text never
 * echoes request data.
 */
class CommunityApi(
    private val baseUrl: String,
    private val connectTimeoutMs: Int = 15_000,
    private val readTimeoutMs: Int = 60_000,
) {
    fun redeem(code: String, name: String): ApiResult<String> {
        val body = MiniJson.toJson(mapOf("code" to code.trim(), "name" to name.trim())).toByteArray(Charsets.UTF_8)
        return call("POST", "/api/overlay/redeem", null, "application/json", body) { json ->
            (json as? Map<*, *>)?.get("token") as? String
        }
    }

    fun me(token: String): ApiResult<MeInfo> = call("GET", "/api/overlay/me", token, null, null) { json ->
        val m = json as? Map<*, *> ?: return@call null
        MeInfo(
            name = m["name"] as? String ?: return@call null,
            rowsLeftToday = (m["rows_left_today"] as? Number)?.toInt() ?: return@call null,
            batchesLeftToday = (m["batches_left_today"] as? Number)?.toInt() ?: return@call null,
            invitesLeft = (m["invites_left"] as? Number)?.toInt() ?: 0,
            maxRowsPerFile = (m["max_rows_per_file"] as? Number)?.toInt() ?: UploadPlanner.MAX_ROWS,
        )
    }

    fun upload(token: String, fileName: String, body: ByteArray): ApiResult<UploadOutcome> {
        val path = "/api/overlay/upload?name=" + URLEncoder.encode(fileName, "UTF-8")
        return call("POST", path, token, "application/octet-stream", body, acceptStatus = setOf(200, 422)) { json ->
            val m = json as? Map<*, *> ?: return@call null
            UploadOutcome(
                batch = (m["batch"] as? Number)?.toInt(),
                accepted = (m["accepted"] as? Number)?.toInt() ?: 0,
                duplicates = (m["duplicates"] as? Number)?.toInt() ?: 0,
                rejected = (m["rejected"] as? Map<*, *>)
                    ?.mapNotNull { (k, v) -> (k as? String)?.let { it to ((v as? Number)?.toInt() ?: 0) } }
                    ?.toMap() ?: emptyMap(),
                error = m["error"] as? String,
            )
        }
    }

    private fun <T> call(
        method: String,
        path: String,
        token: String?,
        contentType: String?,
        body: ByteArray?,
        acceptStatus: Set<Int> = setOf(200),
        parse: (Any?) -> T?,
    ): ApiResult<T> {
        var conn: HttpURLConnection? = null
        try {
            conn = (URL(baseUrl + path).openConnection() as HttpURLConnection).apply {
                requestMethod = method
                connectTimeout = connectTimeoutMs
                readTimeout = readTimeoutMs
                instanceFollowRedirects = false          // a redirect would carry the token somewhere else
                useCaches = false
                setRequestProperty("Accept", "application/json")
                if (token != null) setRequestProperty("Authorization", "Bearer $token")
                if (contentType != null) setRequestProperty("Content-Type", contentType)
                if (body != null) {
                    doOutput = true
                    setFixedLengthStreamingMode(body.size)
                }
            }
            if (body != null) conn.outputStream.use { it.write(body) }
            val http = conn.responseCode
            val stream = if (http in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.let { readCapped(it) }.orEmpty()
            val json = runCatching { MiniJson.parse(text) }.getOrNull()
            if (http in acceptStatus) {
                val value = parse(json) ?: return ApiResult.NetworkError("Unexpected answer from the server")
                return ApiResult.Ok(value)
            }
            return ApiResult.ServerError(http, (json as? Map<*, *>)?.get("error") as? String)
        } catch (e: IOException) {
            return ApiResult.NetworkError(describe(e))
        } finally {
            conn?.disconnect()
        }
    }

    private fun readCapped(stream: InputStream): String = stream.use { s ->
        val out = ByteArrayOutputStream()
        val buf = ByteArray(4096)
        while (true) {
            val n = s.read(buf)
            if (n < 0) break
            out.write(buf, 0, n)
            if (out.size() > MAX_RESPONSE_BYTES) throw IOException("The answer was too large")
        }
        out.toString(Charsets.UTF_8.name())
    }

    private fun describe(e: IOException): String = when (e) {
        is java.net.SocketTimeoutException -> "The server did not answer in time"
        is java.net.UnknownHostException -> "Cannot find the server. Check the address and your connection"
        is java.net.ConnectException -> "Cannot connect to the server"
        is javax.net.ssl.SSLException -> "Secure connection failed"
        else -> e.message?.take(120) ?: "Network error"
    }

    companion object {
        const val MAX_RESPONSE_BYTES = 64 * 1024
    }
}
