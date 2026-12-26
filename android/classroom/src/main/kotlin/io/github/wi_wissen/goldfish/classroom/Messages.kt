// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.wi_wissen.goldfish.classroom

import java.io.DataInputStream
import java.io.EOFException
import java.io.InputStream

/** The control channel: a JSON object on one line, followed by "size" bytes of data if it has "size". */
internal class Message(val header: Map<String, Any?>, val payload: ByteArray? = null) {
    fun encode(): ByteArray {
        val line = Json.write(if (payload == null) header else header + ("size" to payload.size)) + "\n"
        val head = line.toByteArray(Charsets.US_ASCII)
        return if (payload == null) head else head + payload
    }
}

internal const val MAX_HEADER = 64 * 1024
internal const val MAX_PAYLOAD = 8 * 1024 * 1024

/**
 * Reads messages from [input]. Data above [keepPayload] bytes is read and dropped: the message then has
 * no payload.
 */
internal class MessageReader(private val input: InputStream, private val keepPayload: Int) {
    private val chunk = ByteArray(16 * 1024)
    private var start = 0
    private var end = 0

    /** The next message, or null at the end of the connection. */
    fun next(): Message? {
        val line = line() ?: return null
        val header = Json.parseObject(line)
        val size = header["size"] ?: return Message(header)
        if (size !is Long || size !in 0..MAX_PAYLOAD) throw ProtocolException("bad size")
        return Message(header, payload(size.toInt()))
    }

    private fun fill(): Boolean {
        start = 0
        end = input.read(chunk).coerceAtLeast(0)
        return end > 0
    }

    private fun line(): String? {
        var collected: ByteArray? = null
        while (true) {
            if (start == end && !fill()) return null
            var at = start
            while (at < end && chunk[at] != '\n'.code.toByte()) at++
            val part = chunk.copyOfRange(start, at)
            val all = collected?.plus(part) ?: part
            if (all.size > MAX_HEADER) throw ProtocolException("header too long")
            if (at < end) {
                start = at + 1
                return String(all, Charsets.UTF_8)
            }
            start = end
            collected = all
        }
    }

    private fun payload(size: Int): ByteArray? {
        // Memory grows with what has really come, not with what was announced.
        val keep = size <= keepPayload
        var result = ByteArray(if (keep) minOf(size, 64 * 1024) else 0)
        var got = 0
        while (got < size) {
            if (start == end && !fill()) throw EOFException()
            val count = minOf(end - start, size - got)
            if (keep) {
                if (got + count > result.size) result = result.copyOf(minOf(size, maxOf(result.size * 2, got + count)))
                chunk.copyInto(result, got, start, start + count)
            }
            start += count
            got += count
        }
        return if (keep) result.copyOf(size) else null
    }
}

/** Reads exactly what the caller asks for, in pieces, so that an announced length reserves no memory. */
internal fun DataInputStream.readLimited(size: Int, limit: Int, what: String): ByteArray {
    if (size !in 0..limit) throw ProtocolException("$what of $size bytes")
    var result = ByteArray(minOf(size, 64 * 1024))
    var got = 0
    while (got < size) {
        if (got == result.size) result = result.copyOf(minOf(size, result.size * 2))
        val count = read(result, got, result.size - got)
        if (count < 0) throw EOFException()
        got += count
    }
    return result
}
