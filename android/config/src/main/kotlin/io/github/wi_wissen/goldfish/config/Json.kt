// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.wi_wissen.goldfish.config

import java.nio.ByteBuffer
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction

/** A JSON value and the line it starts on. */
internal sealed class Node {
    abstract val line: Int

    /** A key that occurs twice counts with its last value, as in Python. */
    class Obj(override val line: Int, val entries: Map<String, Node>) : Node()
    class Arr(override val line: Int, val items: List<Node>) : Node()
    class Str(override val line: Int, val value: String) : Node()
    class Num(override val line: Int, val raw: String, val value: Double) : Node()
    class Bool(override val line: Int, val value: Boolean) : Node()
    class Null(override val line: Int) : Node()
}

internal class ProblemException(val problem: Problem) : Exception()

/**
 * The text of a file's bytes: UTF-8 with or without byte order mark, or UTF-16 with a byte order mark
 * (Notepad's "Unicode").
 */
internal fun decodeText(file: String, raw: ByteArray): String {
    fun starts(vararg bytes: Int) =
        raw.size >= bytes.size && bytes.indices.all { raw[it].toInt() and 0xff == bytes[it] }

    fun fail(line: Int, en: String, de: String): Nothing =
        throw ProblemException(Problem(file, line, ProblemCode.ENCODING, en, de))

    val notUtf8En = "the file is not saved as UTF-8. Save it again with the encoding UTF-8."
    val notUtf8De = "die Datei ist nicht als UTF-8 gespeichert. Bitte mit der Codierung UTF-8 neu speichern."

    if (starts(0xff, 0xfe, 0, 0) || starts(0, 0, 0xfe, 0xff)) fail(0, notUtf8En, notUtf8De)
    if (starts(0xff, 0xfe) || starts(0xfe, 0xff)) {
        val charset = if (starts(0xff, 0xfe)) Charsets.UTF_16LE else Charsets.UTF_16BE
        return strictDecode(raw, 2, charset) { line ->
            fail(
                line,
                "the file is saved as UTF-16 but is damaged. Save it again with the encoding UTF-8.",
                "die Datei ist als UTF-16 gespeichert, aber beschädigt. Bitte mit der Codierung UTF-8 neu speichern.",
            )
        }
    }
    if (raw.any { it == 0.toByte() }) {
        fail(
            0,
            "the file is saved as UTF-16 without a byte order mark. Open it in an editor and save it again " +
                "with the encoding UTF-8.",
            "die Datei ist als UTF-16 ohne Byte-Order-Mark gespeichert. Bitte im Editor öffnen und mit der " +
                "Codierung UTF-8 neu speichern.",
        )
    }
    return strictDecode(raw, if (starts(0xef, 0xbb, 0xbf)) 3 else 0, Charsets.UTF_8) { line ->
        fail(line, notUtf8En, notUtf8De)
    }
}

private inline fun strictDecode(raw: ByteArray, offset: Int, charset: Charset, onError: (line: Int) -> Nothing): String {
    val decoder = charset.newDecoder()
        .onMalformedInput(CodingErrorAction.REPORT)
        .onUnmappableCharacter(CodingErrorAction.REPORT)
    val input = ByteBuffer.wrap(raw, offset, raw.size - offset)
    val output = java.nio.CharBuffer.allocate(raw.size - offset + 1)
    val result = decoder.decode(input, output, true)
    output.flip()
    val text = output.toString()
    if (result.isError) onError(text.count { it == '\n' } + 1)
    return text
}

/**
 * A JSON parser that knows the line of every value and reports the same errors at the same places as
 * Python's json module, which Goldfish OS uses. Recursion is limited by [MAX_DEPTH].
 */
internal class JsonParser private constructor(
    private val file: String,
    private val text: String,
    /** No key twice, no NaN or Infinity. */
    private val strict: Boolean,
) {
    private var pos = 0
    private var lineOfScanned = 1
    private var scanned = 0

    companion object {
        const val MAX_DEPTH = 64

        /** Throws [ProblemException]. */
        fun parse(file: String, raw: ByteArray, strict: Boolean = false): Node {
            val text = decodeText(file, raw).replace("\r\n", "\n")
            if (text.all(::isPythonSpace)) {
                throw ProblemException(
                    Problem(file, 0, ProblemCode.EMPTY_FILE, "the file is empty.", "die Datei ist leer."),
                )
            }
            val parser = JsonParser(file, text, strict)
            parser.skipSpace()
            val root = parser.value(1)
            parser.skipSpace()
            if (parser.pos != text.length) {
                parser.fail(
                    parser.pos,
                    "more text after the end of the JSON (a { or [ too many?)",
                    "weiterer Text nach dem Ende des JSON (ein { oder [ zu viel?)",
                )
            }
            return root
        }
    }

    private fun fail(at: Int, en: String, de: String): Nothing {
        val lineStart = text.lastIndexOf('\n', at - 1) + 1
        val line = text.substring(0, at).count { it == '\n' } + 1
        val column = if (at == 0) 1 else text.codePointCount(lineStart, at) + 1
        throw ProblemException(
            Problem(
                file, line, ProblemCode.SYNTAX,
                "the JSON is not valid in column $column: $en.",
                "das JSON ist in Spalte $column ungültig: $de.",
            ),
        )
    }

    private fun noValue(at: Int): Nothing = fail(
        at,
        "expected a value (a comma too many, or a value missing?)",
        "hier fehlt ein Wert (ein Komma zu viel oder ein fehlender Wert?)",
    )

    private fun noComma(at: Int): Nothing = fail(
        at,
        "expected a comma (a comma or a quotation mark missing?)",
        "hier fehlt ein Komma (ein fehlendes Komma oder Anführungszeichen?)",
    )

    private fun trailingComma(at: Int): Nothing =
        fail(at, "a comma too many before } or ]", "ein Komma zu viel vor } oder ]")

    private fun at(char: Char) = pos < text.length && text[pos] == char

    private fun skipSpace() {
        while (pos < text.length && (text[pos] == ' ' || text[pos] == '\t' || text[pos] == '\n' || text[pos] == '\r')) pos++
    }

    /** The line of [pos]; positions only grow, so the text is counted once. */
    private fun currentLine(): Int {
        while (scanned < pos) if (text[scanned++] == '\n') lineOfScanned++
        return lineOfScanned
    }

    private fun value(depth: Int): Node {
        if (pos >= text.length) noValue(pos)
        val line = currentLine()
        return when (val char = text[pos]) {
            '"' -> Node.Str(line, string())
            '{' -> { checkDepth(depth, line); obj(depth, line) }
            '[' -> { checkDepth(depth, line); arr(depth, line) }
            else -> word(line) ?: if (char == '-' || char in '0'..'9') number(line) else noValue(pos)
        }
    }

    private fun checkDepth(depth: Int, line: Int) {
        if (depth > MAX_DEPTH) {
            throw ProblemException(
                Problem(
                    file, line, ProblemCode.TOO_DEEP,
                    "more than $MAX_DEPTH objects and lists inside each other.",
                    "mehr als $MAX_DEPTH ineinander verschachtelte Objekte und Listen.",
                ),
            )
        }
    }

    private fun obj(depth: Int, line: Int): Node {
        val entries = LinkedHashMap<String, Node>()
        pos++
        skipSpace()
        if (!at('}')) {
            while (true) {
                if (!at('"')) {
                    fail(
                        pos,
                        "expected a name in quotation marks (a comma too many?)",
                        "hier fehlt ein Name in Anführungszeichen (ein Komma zu viel?)",
                    )
                }
                val keyAt = pos
                val key = string()
                if (strict && key in entries) fail(keyAt, "a name twice", "ein Name doppelt")
                skipSpace()
                if (!at(':')) {
                    fail(pos, "expected a colon after the name", "hier fehlt ein Doppelpunkt nach dem Namen")
                }
                pos++
                skipSpace()
                entries[key] = value(depth + 1)
                skipSpace()
                if (at('}')) break
                if (!at(',')) noComma(pos)
                val comma = pos++
                skipSpace()
                if (at('}')) trailingComma(comma)
            }
        }
        pos++
        return Node.Obj(line, entries)
    }

    private fun arr(depth: Int, line: Int): Node {
        val items = ArrayList<Node>()
        pos++
        skipSpace()
        if (!at(']')) {
            while (true) {
                items += value(depth + 1)
                skipSpace()
                if (at(']')) break
                if (!at(',')) noComma(pos)
                val comma = pos++
                skipSpace()
                if (at(']')) trailingComma(comma)
            }
        }
        pos++
        return Node.Arr(line, items)
    }

    private fun word(line: Int): Node? {
        fun take(word: String): Boolean = text.startsWith(word, pos).also { if (it) pos += word.length }
        return when {
            take("true") -> Node.Bool(line, true)
            take("false") -> Node.Bool(line, false)
            take("null") -> Node.Null(line)
            strict -> null
            // Python's json takes these three as numbers too.
            take("NaN") -> Node.Num(line, "nan", Double.NaN)
            take("Infinity") -> Node.Num(line, "inf", Double.POSITIVE_INFINITY)
            take("-Infinity") -> Node.Num(line, "-inf", Double.NEGATIVE_INFINITY)
            else -> null
        }
    }

    private fun digits(from: Int): Int {
        var end = from
        while (end < text.length && text[end] in '0'..'9') end++
        return end
    }

    private fun number(line: Int): Node {
        val start = pos
        var end = if (text[pos] == '-') pos + 1 else pos
        end = if (end < text.length && text[end] == '0') end + 1 else digits(end).also { if (it == end) noValue(start) }
        if (end < text.length && text[end] == '.') {
            val fraction = digits(end + 1)
            if (fraction > end + 1) end = fraction
        }
        if (end < text.length && (text[end] == 'e' || text[end] == 'E')) {
            val sign = if (end + 1 < text.length && (text[end + 1] == '+' || text[end + 1] == '-')) 1 else 0
            val exponent = digits(end + 1 + sign)
            if (exponent > end + 1 + sign) end = exponent
        }
        pos = end
        val raw = text.substring(start, end)
        return Node.Num(line, raw, raw.toDouble())
    }

    private fun hex4(from: Int): Int {
        if (from + 4 >= text.length) return -1
        var value = 0
        for (index in from until from + 4) {
            val digit = when (val char = text[index]) {
                in '0'..'9' -> char - '0'
                in 'a'..'f' -> char - 'a' + 10
                in 'A'..'F' -> char - 'A' + 10
                else -> return -1
            }
            value = value * 16 + digit
        }
        return value
    }

    /** The string that starts at [pos]. */
    private fun string(): String {
        val begin = pos++
        val out = StringBuilder()
        while (true) {
            if (pos >= text.length) unterminated(begin)
            val char = text[pos]
            when {
                char == '"' -> { pos++; return out.toString() }
                char.code <= 0x1f -> fail(
                    pos, "a line break or tab inside a text", "ein Zeilenumbruch oder Tabulator innerhalb eines Textes",
                )
                char != '\\' -> { out.append(char); pos++ }
                else -> out.append(escape(begin))
            }
        }
    }

    private fun unterminated(begin: Int): Nothing =
        fail(begin, "a text without closing quotation mark", "ein Text ohne schließendes Anführungszeichen")

    /** The character or the surrogate pair of the escape at [pos]. */
    private fun escape(begin: Int): String {
        val backslash = pos
        if (pos + 1 >= text.length) unterminated(begin)
        val char = text[pos + 1]
        pos += 2
        when (char) {
            '"', '\\', '/' -> return char.toString()
            'b' -> return "\b"
            'f' -> return "\u000c"
            'n' -> return "\n"
            'r' -> return "\r"
            't' -> return "\t"
            'u' -> Unit
            else -> fail(
                backslash, "a backslash \\ inside a text (write \\\\)",
                "ein Backslash \\ innerhalb eines Textes (\\\\ schreiben)",
            )
        }
        fun unit(from: Int): Char {
            val value = hex4(from)
            if (value < 0) fail(from - 1, "Invalid \\uXXXX escape", "Invalid \\uXXXX escape")
            return value.toChar()
        }
        val first = unit(pos)
        pos += 4
        if (!first.isSurrogate()) return first.toString()
        if (first.isHighSurrogate() && text.startsWith("\\u", pos)) {
            val second = unit(pos + 2)
            if (second.isLowSurrogate()) {
                pos += 6
                return String(charArrayOf(first, second))
            }
        }
        fail(backslash, "half of a \\u character pair", "die Hälfte eines \\u-Zeichenpaars")
    }
}

/** What Python's str.strip() and \s take as white space. */
internal fun isPythonSpace(char: Char): Boolean =
    char in '\t'..'\r' || char in '\u001c'..' ' || char == '\u0085' || Character.isSpaceChar(char)

internal fun String.pyStrip(): String = trim(::isPythonSpace)
