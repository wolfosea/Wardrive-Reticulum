package net.reticulum.wardrive.rns

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer

/**
 * Just enough MessagePack for the shared instance's RPC calls: encode the `{"get": kind, "packet_hash": hash}`
 * request and decode the scalar (nil, integer or float) reply.
 *
 * Current Reticulum (the 1.x line Sideband and Columba embed) speaks msgpack over its RPC port;
 * [MiniPickle] is the format of older versions. Byte-for-byte compatible with the vendored `umsgpack`
 * that Reticulum uses (see MiniMsgPackTest for vectors taken from it).
 */
object MiniMsgPack {
    fun encodeGetRequest(command: String, packetHash: ByteArray): ByteArray {
        val out = ByteArrayOutputStream(64 + packetHash.size)
        out.write(0x82)                                  // fixmap, 2 entries
        writeShortString(out, "get")
        writeShortString(out, command)
        writeShortString(out, "packet_hash")
        require(packetHash.size <= 255) { "packet hash too long" }
        out.write(0xc4)                                  // bin 8
        out.write(packetHash.size)
        out.write(packetHash)
        return out.toByteArray()
    }

    /** The request `{"get": command}`, for calls that take no argument such as `interface_stats`. */
    fun encodeSimpleGet(command: String): ByteArray {
        val out = ByteArrayOutputStream(32)
        out.write(0x81)                                  // fixmap, 1 entry
        writeShortString(out, "get")
        require(command.toByteArray(Charsets.UTF_8).size <= 31) { "command too long" }
        writeShortString(out, command)
        return out.toByteArray()
    }

    /** `{"get": "path_table", "max_hops": nil}`: every path the shared instance knows. */
    fun encodePathTableRequest(): ByteArray {
        val out = ByteArrayOutputStream(48)
        out.write(0x82)                                  // fixmap, 2 entries
        writeShortString(out, "get")
        writeShortString(out, "path_table")
        writeShortString(out, "max_hops")
        out.write(0xc0)                                  // nil
        return out.toByteArray()
    }

    /** `{"drop": "path", "destination_hash": hash}`: makes the shared instance forget one route. */
    fun encodeDropPath(destinationHash: ByteArray): ByteArray {
        val out = ByteArrayOutputStream(64)
        out.write(0x82)                                  // fixmap, 2 entries
        writeShortString(out, "drop")
        writeShortString(out, "path")
        writeShortString(out, "destination_hash")
        require(destinationHash.size <= 255) { "destination hash too long" }
        out.write(0xc4)                                  // bin 8
        out.write(destinationHash.size)
        out.write(destinationHash)
        return out.toByteArray()
    }

    private fun writeShortString(out: ByteArrayOutputStream, s: String) {
        val bytes = s.toByteArray(Charsets.UTF_8)
        require(bytes.size <= 31) { "string too long for a fixstr" }
        out.write(0xa0 or bytes.size)
        out.write(bytes)
    }

    /**
     * Decodes any msgpack value: nil, booleans, integers, floats, strings, binary ([ByteArray]),
     * arrays ([List]) and maps ([Map]). Extension types are not used by Reticulum's RPC and are rejected.
     */
    fun decodeValue(data: ByteArray): Any? {
        require(data.isNotEmpty()) { "empty msgpack reply" }
        val b = ByteBuffer.wrap(data)
        return readValue(b, 0)
    }

    private fun readValue(b: ByteBuffer, depth: Int): Any? {
        require(depth < 32) { "msgpack nested too deeply" }
        val type = b.get().toInt() and 0xFF
        fun str(n: Int): String = ByteArray(checked(b, n)).also { b.get(it) }.toString(Charsets.UTF_8)
        fun bin(n: Int): ByteArray = ByteArray(checked(b, n)).also { b.get(it) }
        fun arr(n: Int): List<Any?> = List(n) { readValue(b, depth + 1) }
        fun map(n: Int): Map<Any?, Any?> = LinkedHashMap<Any?, Any?>().also { m -> repeat(n) { val k = readValue(b, depth + 1); m[k] = readValue(b, depth + 1) } }
        return when {
            type <= 0x7f -> type
            type in 0x80..0x8f -> map(type and 0x0f)
            type in 0x90..0x9f -> arr(type and 0x0f)
            type in 0xa0..0xbf -> str(type and 0x1f)
            type >= 0xe0 -> type.toByte().toInt()
            type == 0xc0 -> null
            type == 0xc2 -> false
            type == 0xc3 -> true
            type == 0xc4 -> bin(b.get().toInt() and 0xFF)
            type == 0xc5 -> bin(b.short.toInt() and 0xFFFF)
            type == 0xc6 -> bin(b.int)
            type == 0xca -> b.float.toDouble()
            type == 0xcb -> b.double
            type == 0xcc -> b.get().toInt() and 0xFF
            type == 0xcd -> b.short.toInt() and 0xFFFF
            type == 0xce -> b.int.toLong() and 0xFFFFFFFFL
            type == 0xcf -> b.long
            type == 0xd0 -> b.get().toInt()
            type == 0xd1 -> b.short.toInt()
            type == 0xd2 -> b.int
            type == 0xd3 -> b.long
            type == 0xd9 -> str(b.get().toInt() and 0xFF)
            type == 0xda -> str(b.short.toInt() and 0xFFFF)
            type == 0xdb -> str(b.int)
            type == 0xdc -> arr(b.short.toInt() and 0xFFFF)
            type == 0xdd -> arr(b.int)
            type == 0xde -> map(b.short.toInt() and 0xFFFF)
            type == 0xdf -> map(b.int)
            else -> throw IllegalArgumentException("unsupported msgpack type 0x%02x".format(type))
        }
    }

    private fun checked(b: ByteBuffer, n: Int): Int {
        require(n >= 0 && n <= b.remaining()) { "msgpack length $n exceeds the data" }
        return n
    }

    /** Decodes a reply that is a single nil, integer or float; anything else is an error. */
    fun decodeScalar(data: ByteArray): Any? {
        require(data.isNotEmpty()) { "empty msgpack reply" }
        val b = ByteBuffer.wrap(data)
        val type = b.get().toInt() and 0xFF
        val value: Any? = when {
            type == 0xc0 -> null
            type <= 0x7f -> type                                   // positive fixint
            type >= 0xe0 -> type.toByte().toInt()                  // negative fixint
            type == 0xcc -> b.get().toInt() and 0xFF
            type == 0xcd -> b.short.toInt() and 0xFFFF
            type == 0xce -> b.int.toLong() and 0xFFFFFFFFL
            type == 0xcf -> b.long
            type == 0xd0 -> b.get().toInt()
            type == 0xd1 -> b.short.toInt()
            type == 0xd2 -> b.int
            type == 0xd3 -> b.long
            type == 0xca -> b.float.toDouble()
            type == 0xcb -> b.double
            else -> throw IllegalArgumentException("unsupported msgpack type 0x%02x in an RPC reply".format(type))
        }
        return value
    }
}
