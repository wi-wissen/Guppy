// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.wi_wissen.goldfish.classroom

/** The other side sent something the protocol does not allow; its connection ends. */
internal class ProtocolException(message: String) : java.io.IOException(message)

/**
 * JSON of the messages: Map, List, String, Long, Double, Boolean and null. The parser is strict, limits the
 * nesting, and throws nothing but [ProtocolException]; its input is already limited to one line.
 */
internal object Json {
    private const val MAX_DEPTH = 32

    fun write(value: Any?): String = StringBuilder().also { append(it, value) }.toString()

    private fun append(out: StringBuilder, value: Any?) {
        when (value) {
            null -> out.append("null")
            is Boolean, is Int, is Long -> out.append(value)
            is Double -> if (value.isFinite()) out.append(value) else out.append("0")
            is String -> quote(out, value)
            is Map<*, *> -> {
                out.append('{')
                var first = true
                for ((key, item) in value) {
                    if (!first) out.append(',')
                    first = false
                    quote(out, key as String)
                    out.append(':')
                    append(out, item)
                }
                out.append('}')
            }
            is Iterable<*> -> {
                out.append('[')
                value.forEachIndexed { index, item ->
                    if (index > 0) out.append(',')
                    append(out, item)
                }
                out.append(']')
            }
            else -> throw IllegalArgumentException("no JSON for ${value.javaClass}")
        }
    }

    /** As Python's json: everything outside ASCII as \uXXXX. */
    private fun quote(out: StringBuilder, text: String) {
        out.append('"')
        for (char in text) {
            when {
                char == '"' || char == '\\' -> out.append('\\').append(char)
                char.code in 0x20..0x7e -> out.append(char)
                else -> out.append("\\u").append(char.code.toString(16).padStart(4, '0'))
            }
        }
        out.append('"')
    }

    fun parse(text: String): Any? = Parser(text).run()

    fun parseObject(text: String): Map<String, Any?> {
        @Suppress("UNCHECKED_CAST")
        return parse(text) as? Map<String, Any?> ?: throw ProtocolException("not a JSON object")
    }

    private class Parser(private val text: String) {
        private var pos = 0

        fun run(): Any? {
            val value = value(1)
            space()
            if (pos != text.length) fail()
            return value
        }

        private fun fail(): Nothing = throw ProtocolException("not JSON (column ${pos + 1})")

        private fun space() {
            while (pos < text.length && text[pos] in " \t\r\n") pos++
        }

        private fun take(char: Char): Boolean {
            space()
            return (pos < text.length && text[pos] == char).also { if (it) pos++ }
        }

        private fun value(depth: Int): Any? {
            if (depth > MAX_DEPTH) fail()
            space()
            if (pos >= text.length) fail()
            return when (val char = text[pos]) {
                '{' -> objectAt(depth)
                '[' -> listAt(depth)
                '"' -> string()
                't' -> word("true", true)
                'f' -> word("false", false)
                'n' -> word("null", null)
                else -> if (char == '-' || char in '0'..'9') number() else fail()
            }
        }

        private fun word(word: String, value: Any?): Any? {
            if (!text.startsWith(word, pos)) fail()
            pos += word.length
            return value
        }

        private fun objectAt(depth: Int): Map<String, Any?> {
            pos++
            val result = LinkedHashMap<String, Any?>()
            if (take('}')) return result
            do {
                space()
                if (pos >= text.length || text[pos] != '"') fail()
                val key = string()
                if (!take(':')) fail()
                result[key] = value(depth + 1)
            } while (take(','))
            if (!take('}')) fail()
            return result
        }

        private fun listAt(depth: Int): List<Any?> {
            pos++
            val result = ArrayList<Any?>()
            if (take(']')) return result
            do result.add(value(depth + 1)) while (take(','))
            if (!take(']')) fail()
            return result
        }

        private fun number(): Any {
            val match = NUMBER.matchAt(text, pos) ?: fail()
            pos = match.range.last + 1
            return match.value.toLongOrNull() ?: match.value.toDouble()
        }

        private fun string(): String {
            pos++
            val out = StringBuilder()
            while (true) {
                if (pos >= text.length) fail()
                when (val char = text[pos++]) {
                    '"' -> return out.toString()
                    '\\' -> out.append(escape())
                    else -> if (char.code < 0x20) fail() else out.append(char)
                }
            }
        }

        private fun escape(): Char {
            if (pos >= text.length) fail()
            return when (val char = text[pos++]) {
                '"', '\\', '/' -> char
                'b' -> '\b'
                'f' -> '\u000c'
                'n' -> '\n'
                'r' -> '\r'
                't' -> '\t'
                'u' -> {
                    if (pos + 4 > text.length) fail()
                    val hex = text.substring(pos, pos + 4)
                    if (!hex.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }) fail()
                    pos += 4
                    hex.toInt(16).toChar()
                }
                else -> fail()
            }
        }
    }

    private val NUMBER = Regex("-?(0|[1-9][0-9]{0,30})(\\.[0-9]{1,30})?([eE][+-]?[0-9]{1,4})?")
}
