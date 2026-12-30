package net.reticulum.wardrive.rns

import java.io.EOFException
import java.io.InputStream
import java.io.OutputStream
import java.net.Socket
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Minimal client for Python's `multiprocessing.connection` protocol, used by RNS's shared
 * instance to expose a physical-layer-stats query (`get_packet_rssi`/`get_packet_snr`/
 * `get_packet_q`) that the ordinary shared-instance packet-forwarding link never carries —
 * that link only ever moves raw HDLC-framed packet bytes, on both the reticulum-kt and
 * Python RNS sides, and per-packet RF stats are only ever attached at the interface that
 * physically received it (Columba's own RNode, not our LocalClientInterface).
 *
 * This is deliberately NOT a general-purpose multiprocessing.connection or pickle
 * implementation — just enough of both to authenticate and make the three `packet_rssi`/
 * `packet_snr`/`packet_q` "get" calls, and decode the None/int/float responses they return.
 * Requires the shared instance's `rpc_key` (see docs/RPC_KEY.md for how to obtain it) since
 * that channel is authenticated and not meant for arbitrary local clients — there's no way
 * around that requirement, by design of the upstream protocol.
 */
object SharedInstanceRpcClient {

    private val CHALLENGE = "#CHALLENGE#".toByteArray(Charsets.US_ASCII)
    private val WELCOME = "#WELCOME#".toByteArray(Charsets.US_ASCII)
    private val FAILURE = "#FAILURE#".toByteArray(Charsets.US_ASCII)
    private const val LEGACY_MESSAGE_LENGTH = 20

    class RpcAuthException(message: String) : Exception(message)

    /** The two RPC payload formats Reticulum has used: msgpack in current versions, pickle in old ones. */
    private enum class Wire { MSGPACK, PICKLE }

    /** Which format last worked, so only the first call against an old instance pays for the retry. */
    @Volatile private var preferred = Wire.MSGPACK

    /**
     * Opens one connection, authenticates, sends a single `{"get": kind, "packet_hash": hash}`
     * request, and returns the decoded response (null, Int, or Float) - matching how the
     * server itself is written: one request per connection, then it closes.
     *
     * Current Reticulum decodes the request as msgpack; older versions used pickle. A server that cannot
     * parse the format it was sent just closes the connection without a reply, so on that signal the
     * other format is tried once and remembered. A wrong key is never retried.
     */
    fun queryPacketStat(host: String, port: Int, rpcKey: ByteArray, kind: String, packetHash: ByteArray, timeoutMs: Int = 5000): Any? {
        val order = if (preferred == Wire.MSGPACK) listOf(Wire.MSGPACK, Wire.PICKLE) else listOf(Wire.PICKLE, Wire.MSGPACK)
        var failure: Exception? = null
        for (wire in order) {
            try {
                val result = queryOnce(wire, host, port, rpcKey, kind, packetHash, timeoutMs)
                preferred = wire
                return result
            } catch (e: RpcAuthException) {
                throw e
            } catch (e: java.io.IOException) {
                failure = e                 // closed without a reply: probably the other wire format
            }
        }
        throw failure ?: java.io.IOException("RPC query failed")
    }

    private fun queryOnce(wire: Wire, host: String, port: Int, rpcKey: ByteArray, kind: String, packetHash: ByteArray, timeoutMs: Int): Any? {
        Socket().use { socket ->
            socket.connect(java.net.InetSocketAddress(host, port), timeoutMs)
            socket.soTimeout = timeoutMs
            val input = socket.getInputStream()
            val output = socket.getOutputStream()

            authenticate(input, output, rpcKey)

            val request = if (wire == Wire.MSGPACK) MiniMsgPack.encodeGetRequest(kind, packetHash) else MiniPickle.encodeGetRequest(kind, packetHash)
            sendBytes(output, request)
            val response = recvBytes(input)
            return if (wire == Wire.MSGPACK) MiniMsgPack.decodeScalar(response) else MiniPickle.decodeScalar(response)
        }
    }

    /** The shared instance's path table. Read only, like the other queries. */
    fun queryPathTable(host: String, port: Int, rpcKey: ByteArray, timeoutMs: Int = 4000): Any? {
        Socket().use { socket ->
            socket.connect(java.net.InetSocketAddress(host, port), timeoutMs)
            socket.soTimeout = timeoutMs
            val input = socket.getInputStream()
            val output = socket.getOutputStream()
            authenticate(input, output, rpcKey)
            sendBytes(output, MiniMsgPack.encodePathTableRequest())
            return MiniMsgPack.decodeValue(recvBytes(input))
        }
    }

    /** Makes the shared instance forget its route to [destinationHash], so the next request goes on air. */
    fun dropPath(host: String, port: Int, rpcKey: ByteArray, destinationHash: ByteArray, timeoutMs: Int = 4000) {
        Socket().use { socket ->
            socket.connect(java.net.InetSocketAddress(host, port), timeoutMs)
            socket.soTimeout = timeoutMs
            val input = socket.getInputStream()
            val output = socket.getOutputStream()
            authenticate(input, output, rpcKey)
            sendBytes(output, MiniMsgPack.encodeDropPath(destinationHash))
            recvBytes(input)
        }
    }

    /**
     * Asks the shared instance for its `interface_stats` (msgpack only; an older pickle-speaking
     * instance raises an [java.io.IOException], which callers treat as "unknown"). Returns the decoded
     * reply, normally a map with an `interfaces` list.
     */
    fun queryInterfaceStats(host: String, port: Int, rpcKey: ByteArray, timeoutMs: Int = 4000): Any? {
        Socket().use { socket ->
            socket.connect(java.net.InetSocketAddress(host, port), timeoutMs)
            socket.soTimeout = timeoutMs
            val input = socket.getInputStream()
            val output = socket.getOutputStream()
            authenticate(input, output, rpcKey)
            sendBytes(output, MiniMsgPack.encodeSimpleGet("interface_stats"))
            return MiniMsgPack.decodeValue(recvBytes(input))
        }
    }

    /**
     * Opens a connection and runs just the auth handshake — no actual get request — to verify
     * the host/port is a reachable RPC listener and the rpc_key is correct. Throws
     * [RpcAuthException] on a wrong key, or any other [java.io.IOException] if unreachable.
     */
    fun testConnection(host: String, port: Int, rpcKey: ByteArray, timeoutMs: Int = 5000) {
        Socket().use { socket ->
            socket.connect(java.net.InetSocketAddress(host, port), timeoutMs)
            socket.soTimeout = timeoutMs
            authenticate(socket.getInputStream(), socket.getOutputStream(), rpcKey)
        }
    }

    // multiprocessing.connection.Client() does BOTH directions of the challenge: it first
    // answers the server's challenge, then issues its own and expects the server to answer.
    //
    // Python <= 3.11 uses a bare 20-byte challenge answered with a raw 16-byte HMAC-MD5. Python 3.12+
    // prefixes the challenge with the digest name ("{sha256}" + 40 bytes) and expects the answer
    // prefixed the same way, with the MAC covering the whole message including the prefix. Servers
    // of both kinds are in use (Sideband and Columba embed different Pythons), so both are handled.
    private fun authenticate(input: InputStream, output: OutputStream, rpcKey: ByteArray) {
        // answer_challenge(): server sent CHALLENGE+message first
        val challengeMsg = recvBytes(input)
        require(challengeMsg.size > CHALLENGE.size && challengeMsg.copyOfRange(0, CHALLENGE.size).contentEquals(CHALLENGE)) {
            "unexpected challenge from server"
        }
        val serverMessage = challengeMsg.copyOfRange(CHALLENGE.size, challengeMsg.size)
        val legacyServer = serverMessage.size == LEGACY_MESSAGE_LENGTH
        sendBytes(output, AuthMath.answer(rpcKey, serverMessage))
        val welcomeResponse = recvBytes(input)
        if (!welcomeResponse.contentEquals(WELCOME)) {
            throw RpcAuthException("server rejected our digest - wrong rpc_key")
        }

        // deliver_challenge(): now we challenge the server back, in the same style it used on us
        val ourMessage = AuthMath.newChallengeMessage(legacyServer)
        sendBytes(output, CHALLENGE + ourMessage)
        val serverDigest = recvBytes(input)
        if (AuthMath.verify(rpcKey, ourMessage, serverDigest)) {
            sendBytes(output, WELCOME)
        } else {
            sendBytes(output, FAILURE)
            throw RpcAuthException("server's digest didn't match - wrong rpc_key")
        }
    }

    // multiprocessing.connection's wire framing: a 4-byte big-endian length header, then
    // that many raw bytes. Used for both the auth handshake and the pickled payloads.
    private fun sendBytes(output: OutputStream, data: ByteArray) {
        val header = ByteBuffer.allocate(4).order(ByteOrder.BIG_ENDIAN).putInt(data.size).array()
        output.write(header)
        output.write(data)
        output.flush()
    }

    private fun recvBytes(input: InputStream): ByteArray {
        val header = ByteArray(4)
        readFully(input, header)
        val length = ByteBuffer.wrap(header).order(ByteOrder.BIG_ENDIAN).int
        val body = ByteArray(length)
        readFully(input, body)
        return body
    }

    private fun readFully(input: InputStream, buf: ByteArray) {
        var offset = 0
        while (offset < buf.size) {
            val n = input.read(buf, offset, buf.size - offset)
            if (n < 0) throw EOFException("connection closed mid-message")
            offset += n
        }
    }
}
