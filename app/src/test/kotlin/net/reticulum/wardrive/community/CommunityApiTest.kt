package net.reticulum.wardrive.community

import com.sun.net.httpserver.HttpServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.net.InetAddress
import java.net.InetSocketAddress

class CommunityApiTest {
    private lateinit var server: HttpServer
    private lateinit var api: CommunityApi
    private var seenAuth: String? = null
    private var seenPath: String? = null
    private var seenBody: String = ""
    private var seenContentType: String? = null

    private fun route(path: String, status: Int, body: String, bytes: Int = -1) {
        server.createContext(path) { ex ->
            seenAuth = ex.requestHeaders.getFirst("Authorization")
            seenPath = ex.requestURI.toString()
            seenContentType = ex.requestHeaders.getFirst("Content-Type")
            seenBody = ex.requestBody.readBytes().toString(Charsets.UTF_8)
            val out = if (bytes >= 0) ByteArray(bytes) { 'a'.code.toByte() } else body.toByteArray()
            ex.sendResponseHeaders(status, out.size.toLong())
            ex.responseBody.use { it.write(out) }
        }
    }

    @Before fun start() {
        server = HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0)
        server.start()
        api = CommunityApi("http://127.0.0.1:${server.address.port}", connectTimeoutMs = 2000, readTimeoutMs = 2000)
    }

    @After fun stop() = server.stop(0)

    @Test fun redeemSendsJsonAndReturnsTheToken() {
        route("/api/overlay/redeem", 200, """{"token":"wd_abc"}""")
        val r = api.redeem(" inv_x ", " alice ")
        assertEquals(ApiResult.Ok("wd_abc"), r)
        assertEquals("application/json", seenContentType)
        assertEquals("""{"code":"inv_x","name":"alice"}""", seenBody)
        assertEquals(null, seenAuth)
    }

    @Test fun badInviteIsAServerErrorWithItsCode() {
        route("/api/overlay/redeem", 403, """{"error":"bad_invite"}""")
        val r = api.redeem("inv_x", "alice") as ApiResult.ServerError
        assertEquals(403, r.http)
        assertEquals("bad_invite", r.code)
    }

    @Test fun meParsesTheQuota() {
        route("/api/overlay/me", 200, """{"name":"alice","rows_left_today":19980,"batches_left_today":9,"invites_left":2,"max_rows_per_file":20000}""")
        val r = api.me("wd_tok") as ApiResult.Ok
        assertEquals(MeInfo("alice", 19980, 9, 2, 20000), r.value)
        assertEquals("Bearer wd_tok", seenAuth)
    }

    @Test fun uploadSendsTheRawBodyWithTheTokenAndAnEncodedName() {
        route("/api/overlay/upload", 200, """{"accepted":118,"batch":3,"duplicates":2,"error":null,"rejected":{"speed":1}}""")
        val r = api.upload("wd_tok", "wardrive 1&2.geojson", """{"type":"FeatureCollection"}""".toByteArray()) as ApiResult.Ok
        assertEquals(UploadOutcome(3, 118, 2, mapOf("speed" to 1), null), r.value)
        assertEquals("Bearer wd_tok", seenAuth)
        assertEquals("""{"type":"FeatureCollection"}""", seenBody)
        assertEquals("/api/overlay/upload?name=wardrive+1%262.geojson", seenPath)
    }

    @Test fun aBatchTheChecksRejectedIsStillAnOutcome() {
        route("/api/overlay/upload", 422, """{"accepted":0,"batch":4,"duplicates":0,"error":"too_many_invalid","rejected":{"bad_signal":104}}""")
        val r = api.upload("wd_tok", "x.geojson", ByteArray(10)) as ApiResult.Ok
        assertEquals("too_many_invalid", r.value.error)
        assertEquals(104, r.value.rejected["bad_signal"])
    }

    @Test fun errorStatusesCarryTheirCode() {
        route("/api/overlay/upload", 429, """{"error":"quota_rows"}""")
        val r = api.upload("wd_tok", "x.geojson", ByteArray(10)) as ApiResult.ServerError
        assertEquals("quota_rows", r.code)
        assertTrue(r.message.contains("tomorrow"))
    }

    @Test fun notFoundWithoutJsonStillMakesSense() {
        route("/api/overlay/me", 404, "<html>nope</html>")
        val r = api.me("wd_tok") as ApiResult.ServerError
        assertEquals(404, r.http)
        assertEquals(null, r.code)
    }

    @Test fun anOversizedAnswerIsRefused() {
        route("/api/overlay/me", 200, "", bytes = CommunityApi.MAX_RESPONSE_BYTES + 10)
        assertTrue(api.me("wd_tok") is ApiResult.NetworkError)
    }

    @Test fun anAnswerThatIsNotWhatWeExpectIsANetworkError() {
        route("/api/overlay/me", 200, """{"unexpected":true}""")
        assertTrue(api.me("wd_tok") is ApiResult.NetworkError)
    }

    @Test fun anUnreachableServerIsANetworkError() {
        val dead = CommunityApi("http://127.0.0.1:1", connectTimeoutMs = 500, readTimeoutMs = 500)
        assertTrue(dead.me("wd_tok") is ApiResult.NetworkError)
    }
}
