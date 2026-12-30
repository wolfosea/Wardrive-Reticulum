package net.reticulum.wardrive.rns

import java.io.ByteArrayOutputStream

/**
 * Just enough of Python's pickle protocol 4 to build the one request shape RNS's shared-
 * instance RPC server understands (`{"get": <command>, "packet_hash": <bytes>}`) and decode
 * its replies (`None`, a small int, or a float) — not a general pickle implementation.
 *
 * Verified byte-for-byte against CPython 3.11's `pickletools.dis()` output for these exact
 * shapes. The FRAME opcode (protocol 4's buffered-read length hint) is optional for a
 * conforming unpickler — confirmed by stripping it from real output and re-parsing with
 * `pickle.loads()` — so neither direction here bothers emitting or requires it.
 */
internal object MiniPickle {
    private const val PROTO = 0x80
    private const val PROTO_VERSION = 0x04
    private const val EMPTY_DICT = '}'.code
    private const val MARK = '('.code
    private const val MEMOIZE = 0x94
    private const val SHORT_BINUNICODE = 0x8c
    private const val SHORT_BINBYTES = 0x43
    private const val SETITEMS = 'u'.code
    private const val STOP = '.'.code
    private const val FRAME = 0x95

    private const val OP_NONE = 0x4e
    private const val OP_BININT1 = 0x4b
    private const val OP_BININT2 = 0x4d
    private const val OP_BININT = 0x4a
    private const val OP_BINFLOAT = 0x47

    fun encodeGetRequest(command: String, packetHash: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(PROTO); out.write(PROTO_VERSION)
        out.write(EMPTY_DICT)
        out.write(MEMOIZE)
        out.write(MARK)
        writeShortUnicode(out, "get")
        writeShortUnicode(out, command)
        writeShortUnicode(out, "packet_hash")
        writeShortBytes(out, packetHash)
        out.write(SETITEMS)
        out.write(STOP)
        return out.toByteArray()
    }

    private fun writeShortUnicode(out: ByteArrayOutputStream, s: String) {
        val bytes = s.toByteArray(Charsets.UTF_8)
        require(bytes.size < 256) { "string too long for SHORT_BINUNICODE: $s" }
        out.write(SHORT_BINUNICODE)
        out.write(bytes.size)
        out.write(bytes)
        out.write(MEMOIZE)
    }

    private fun writeShortBytes(out: ByteArrayOutputStream, bytes: ByteArray) {
        require(bytes.size < 256) { "byte string too long for SHORT_BINBYTES" }
        out.write(SHORT_BINBYTES)
        out.write(bytes.size)
        out.write(bytes)
        out.write(MEMOIZE)
    }

    /** Decodes a `None` / int / float response — the only shapes packet_rssi/snr/q return. */
    fun decodeScalar(data: ByteArray): Any? {
        require(data.size >= 3 && data[0].toInt() and 0xFF == PROTO) { "not a pickle stream we understand" }
        var i = 2
        if (data[i].toInt() and 0xFF == FRAME) {
            i += 1 + 8 // skip FRAME opcode + 8-byte little-endian frame length
        }
        return when (val opcode = data[i].toInt() and 0xFF) {
            OP_NONE -> null
            OP_BININT1 -> data[i + 1].toInt() and 0xFF
            OP_BININT2 -> (data[i + 1].toInt() and 0xFF) or ((data[i + 2].toInt() and 0xFF) shl 8)
            OP_BININT -> {
                (data[i + 1].toInt() and 0xFF) or
                    ((data[i + 2].toInt() and 0xFF) shl 8) or
                    ((data[i + 3].toInt() and 0xFF) shl 16) or
                    ((data[i + 4].toInt() and 0xFF) shl 24)
            }
            OP_BINFLOAT -> {
                var bits = 0L
                for (b in 1..8) bits = (bits shl 8) or (data[i + b].toLong() and 0xFF)
                Double.fromBits(bits)
            }
            else -> throw IllegalStateException("unsupported pickle opcode: 0x${opcode.toString(16)}")
        }
    }
}
