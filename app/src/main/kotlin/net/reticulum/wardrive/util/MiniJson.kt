package net.reticulum.wardrive.util

/**
 * A small JSON reader for the files this app imports (its own GeoJSON exports and the bot map server's
 * overlay). Pure Kotlin, so it runs in JVM unit tests where `org.json` is only a stub. Objects become
 * [Map]s, arrays [List]s, numbers [Double], and JSON null is Kotlin null.
 */
object MiniJson {
    class ParseException(message: String) : Exception(message)

    fun parse(text: String): Any? {
        val p = Parser(text)
        p.skipWs()
        val v = p.value()
        p.skipWs()
        if (p.pos != text.length) throw ParseException("unexpected data after the JSON value at ${p.pos}")
        return v
    }

    /** Writes a value parsed by [parse] back out as compact JSON. Whole numbers lose the ".0" a Double would add. */
    fun toJson(v: Any?): String = StringBuilder().also { write(v, it) }.toString()

    private fun write(v: Any?, out: StringBuilder) {
        when (v) {
            null -> out.append("null")
            is Boolean -> out.append(v.toString())
            is Double -> out.append(if (v == Math.rint(v) && Math.abs(v) < 1e15) v.toLong().toString() else v.toString())
            is Number -> out.append(v.toString())
            is String -> {
                out.append('"')
                for (c in v) when {
                    c == '"' -> out.append("\\\"")
                    c == '\\' -> out.append("\\\\")
                    c == '\n' -> out.append("\\n")
                    c == '\r' -> out.append("\\r")
                    c == '\t' -> out.append("\\t")
                    c < ' ' -> out.append(String.format(java.util.Locale.ROOT, "\\u%04x", c.code))
                    else -> out.append(c)
                }
                out.append('"')
            }
            is Map<*, *> -> {
                out.append('{')
                var first = true
                for ((k, x) in v) { if (!first) out.append(','); first = false; write(k.toString(), out); out.append(':'); write(x, out) }
                out.append('}')
            }
            is List<*> -> {
                out.append('[')
                v.forEachIndexed { i, x -> if (i > 0) out.append(','); write(x, out) }
                out.append(']')
            }
            else -> write(v.toString(), out)
        }
    }

    private class Parser(val s: String) {
        var pos = 0

        fun skipWs() { while (pos < s.length && s[pos].isWhitespace()) pos++ }

        fun value(): Any? {
            if (pos >= s.length) throw ParseException("unexpected end of input")
            return when (val c = s[pos]) {
                '{' -> obj()
                '[' -> arr()
                '"' -> str()
                't' -> literal("true", true)
                'f' -> literal("false", false)
                'n' -> literal("null", null)
                else -> if (c == '-' || c.isDigit()) num() else throw ParseException("unexpected '$c' at $pos")
            }
        }

        private fun literal(word: String, v: Any?): Any? {
            if (!s.startsWith(word, pos)) throw ParseException("bad literal at $pos")
            pos += word.length
            return v
        }

        private fun num(): Double {
            val start = pos
            while (pos < s.length && (s[pos].isDigit() || s[pos] in "+-.eE")) pos++
            return s.substring(start, pos).toDoubleOrNull() ?: throw ParseException("bad number at $start")
        }

        private fun str(): String {
            pos++   // opening quote
            val sb = StringBuilder()
            while (true) {
                if (pos >= s.length) throw ParseException("unterminated string")
                val c = s[pos++]
                when (c) {
                    '"' -> return sb.toString()
                    '\\' -> {
                        if (pos >= s.length) throw ParseException("unterminated escape")
                        when (val e = s[pos++]) {
                            '"', '\\', '/' -> sb.append(e)
                            'b' -> sb.append('\b'); 'f' -> sb.append('\u000C')
                            'n' -> sb.append('\n'); 'r' -> sb.append('\r'); 't' -> sb.append('\t')
                            'u' -> {
                                if (pos + 4 > s.length) throw ParseException("bad \\u escape")
                                sb.append(s.substring(pos, pos + 4).toIntOrNull(16)?.toChar() ?: throw ParseException("bad \\u escape"))
                                pos += 4
                            }
                            else -> throw ParseException("bad escape \\$e")
                        }
                    }
                    else -> sb.append(c)
                }
            }
        }

        private fun arr(): List<Any?> {
            pos++
            val out = ArrayList<Any?>()
            skipWs()
            if (pos < s.length && s[pos] == ']') { pos++; return out }
            while (true) {
                skipWs(); out.add(value()); skipWs()
                if (pos >= s.length) throw ParseException("unterminated array")
                when (s[pos++]) { ',' -> continue; ']' -> return out; else -> throw ParseException("expected , or ] at ${pos - 1}") }
            }
        }

        private fun obj(): Map<String, Any?> {
            pos++
            val out = LinkedHashMap<String, Any?>()
            skipWs()
            if (pos < s.length && s[pos] == '}') { pos++; return out }
            while (true) {
                skipWs()
                if (pos >= s.length || s[pos] != '"') throw ParseException("expected a key at $pos")
                val k = str()
                skipWs()
                if (pos >= s.length || s[pos++] != ':') throw ParseException("expected : at ${pos - 1}")
                skipWs(); out[k] = value(); skipWs()
                if (pos >= s.length) throw ParseException("unterminated object")
                when (s[pos++]) { ',' -> continue; '}' -> return out; else -> throw ParseException("expected , or } at ${pos - 1}") }
            }
        }
    }
}
