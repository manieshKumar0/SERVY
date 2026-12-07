package com.example.server

/**
 * Tiny zero-dependency JSON serializer & parser for SteelDrop's REST API,
 * keeping [LocalHttpServer] 100% pure-Kotlin/JVM testable without Android framework stubs.
 */
internal object MiniJson {

    fun escape(value: String): String {
        val sb = StringBuilder(value.length + 8)
        for (ch in value) {
            when (ch) {
                '\\' -> sb.append("\\\\")
                '"' -> sb.append("\\\"")
                '\b' -> sb.append("\\b")
                '\u000C' -> sb.append("\\f")
                '\n' -> sb.append("\\n")
                '\r' -> sb.append("\\r")
                '\t' -> sb.append("\\t")
                else -> if (ch.code < 0x20) {
                    sb.append("\\u%04x".format(ch.code))
                } else {
                    sb.append(ch)
                }
            }
        }
        return sb.toString()
    }

    fun obj(vararg pairs: Pair<String, Any?>): String = buildString {
        append('{')
        pairs.forEachIndexed { idx, (k, v) ->
            if (idx > 0) append(',')
            append('"').append(escape(k)).append("\":")
            appendValue(this, v)
        }
        append('}')
    }

    fun arr(items: List<String>): String = buildString {
        append('[')
        items.forEachIndexed { idx, rawJson ->
            if (idx > 0) append(',')
            append(rawJson)
        }
        append(']')
    }

    data class RawJson(val json: String)

    private fun appendValue(sb: StringBuilder, v: Any?) {
        when (v) {
            null -> sb.append("null")
            is RawJson -> sb.append(v.json)
            is Boolean -> sb.append(v)
            is Number -> sb.append(v)
            is String -> sb.append('"').append(escape(v)).append('"')
            else -> sb.append('"').append(escape(v.toString())).append('"')
        }
    }

    fun parseObject(json: String): Map<String, Any?> {
        val parser = Parser(json)
        val result = parser.readObject()
        return result
    }

    private class Parser(private val src: String) {
        private var pos = 0

        fun readObject(): Map<String, Any?> {
            skipWs()
            if (peek() != '{') return emptyMap()
            pos++
            val map = LinkedHashMap<String, Any?>()
            skipWs()
            if (peek() == '}') {
                pos++
                return map
            }
            while (pos < src.length) {
                skipWs()
                val key = readString() ?: break
                skipWs()
                if (peek() == ':') pos++
                skipWs()
                val value = readValue()
                map[key] = value
                skipWs()
                when (peek()) {
                    ',' -> pos++
                    '}' -> {
                        pos++
                        break
                    }
                    else -> break
                }
            }
            return map
        }

        private fun readArray(): List<Any?> {
            pos++ // '['
            val list = mutableListOf<Any?>()
            skipWs()
            if (peek() == ']') {
                pos++
                return list
            }
            while (pos < src.length) {
                skipWs()
                list.add(readValue())
                skipWs()
                when (peek()) {
                    ',' -> pos++
                    ']' -> {
                        pos++
                        break
                    }
                    else -> break
                }
            }
            return list
        }

        private fun readValue(): Any? {
            skipWs()
            return when (peek()) {
                '"' -> readString()
                '{' -> readObject()
                '[' -> readArray()
                't' -> {
                    if (src.startsWith("true", pos)) { pos += 4; true } else null
                }
                'f' -> {
                    if (src.startsWith("false", pos)) { pos += 5; false } else null
                }
                'n' -> {
                    if (src.startsWith("null", pos)) { pos += 4; null } else null
                }
                else -> readNumberOrLiteral()
            }
        }

        private fun readString(): String? {
            skipWs()
            if (peek() != '"') return null
            pos++
            val sb = StringBuilder()
            while (pos < src.length) {
                val c = src[pos++]
                when (c) {
                    '"' -> return sb.toString()
                    '\\' -> if (pos < src.length) {
                        when (val esc = src[pos++]) {
                            '"', '\\', '/' -> sb.append(esc)
                            'b' -> sb.append('\b')
                            'f' -> sb.append('\u000C')
                            'n' -> sb.append('\n')
                            'r' -> sb.append('\r')
                            't' -> sb.append('\t')
                            'u' -> if (pos + 4 <= src.length) {
                                val hex = src.substring(pos, pos + 4)
                                pos += 4
                                hex.toIntOrNull(16)?.let { sb.append(it.toChar()) }
                            }
                            else -> sb.append(esc)
                        }
                    }
                    else -> sb.append(c)
                }
            }
            return sb.toString()
        }

        private fun readNumberOrLiteral(): Any? {
            val start = pos
            while (pos < src.length && src[pos] !in charArrayOf(',', '}', ']', ' ', '\t', '\r', '\n')) {
                pos++
            }
            val token = src.substring(start, pos)
            return token.toLongOrNull() ?: token.toDoubleOrNull() ?: token
        }

        private fun skipWs() {
            while (pos < src.length && src[pos].isWhitespace()) pos++
        }

        private fun peek(): Char? = if (pos < src.length) src[pos] else null
    }
}
