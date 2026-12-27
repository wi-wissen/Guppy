// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.wi_wissen.goldfish.classroom

import java.net.Inet4Address
import java.net.InetAddress

/** The part of DNS that DNS service discovery needs (RFC 1035, 6762, 6763). Names are lists of labels. */
internal class DnsMessage(
    val id: Int = 0,
    val response: Boolean = false,
    val questions: List<Question> = emptyList(),
    val answers: List<Record> = emptyList(),
    val authorities: List<Record> = emptyList(),
    val additionals: List<Record> = emptyList(),
    /** More known answers follow in another message (the TC bit of a query, RFC 6762, 7.2). */
    val more: Boolean = false,
) {
    /** [unicast]: the asker takes an answer to itself alone. */
    class Question(val name: List<String>, val type: Int, val unicast: Boolean = false)

    /** [flush]: these are all records of this name and type. */
    class Record(val name: List<String>, val type: Int, val data: Data, val ttl: Int, val flush: Boolean = false)

    sealed interface Data
    data class Pointer(val target: List<String>) : Data
    data class Service(val port: Int, val host: List<String>) : Data
    data class Text(val entries: Map<String, String>) : Data
    data class Address(val address: Inet4Address) : Data

    fun encode(): ByteArray {
        val out = Bytes()
        val names = HashMap<List<String>, Int>()
        fun name(labels: List<String>) = name(out, names, labels)
        out.u16(id).u16(if (response) 0x8400 else if (more) 0x0200 else 0)
        out.u16(questions.size).u16(answers.size).u16(authorities.size).u16(additionals.size)
        for (question in questions) name(question.name).u16(question.type).u16(if (question.unicast) 0x8001 else 1)
        for (record in answers + authorities + additionals) {
            name(record.name).u16(record.type).u16(if (record.flush) 0x8001 else 1).s32(record.ttl)
            // The length is known once the data is there.
            val at = out.size()
            out.u16(0)
            when (val value = record.data) {
                is Pointer -> name(value.target)
                is Service -> name(out.u16(0).u16(0).u16(value.port).let { value.host })
                is Address -> out.raw(value.address.address)
                is Text -> {
                    for ((key, text) in value.entries) "$key=$text".toByteArray().copyOfMax(255).let { out.u8(it.size).raw(it) }
                    if (value.entries.isEmpty()) out.u8(0)
                }
            }
            out.setU16(at, out.size() - at - 2)
        }
        return out.toByteArray()
    }

    private fun ByteArray.copyOfMax(size: Int) = if (this.size > size) copyOf(size) else this

    /** A name, or its end as a pointer to where it stands already. */
    private fun name(out: Bytes, names: HashMap<List<String>, Int>, labels: List<String>): Bytes {
        for (index in labels.indices) {
            val rest = labels.subList(index, labels.size)
            names[rest]?.let { return out.u16(0xc000 or it) }
            if (out.size() < 0x3fff) names[rest.toList()] = out.size()
            labels[index].toByteArray().copyOfMax(63).let { out.u8(it.size).raw(it) }
        }
        return out.u8(0)
    }

    companion object {
        const val A = 1
        const val PTR = 12
        const val TXT = 16
        const val SRV = 33
        const val ANY = 255
        private const val MAX_RECORDS = 400

        /** null: not a message we can read. Records of other types are left out. */
        fun decode(data: ByteArray, size: Int): DnsMessage? = try {
            Decoder(data, size).message()
        } catch (_: IndexOutOfBoundsException) {
            null
        }
    }

    private class Decoder(private val data: ByteArray, private val size: Int) {
        private var pos = 0

        private fun u8(): Int {
            if (pos >= size) throw IndexOutOfBoundsException()
            return data[pos++].toInt() and 0xff
        }

        private fun u16() = u8() shl 8 or u8()

        fun message(): DnsMessage? {
            val id = u16()
            val flags = u16()
            if (flags and 0x7800 != 0) return null          // not a standard query
            val counts = IntArray(4) { u16() }
            if (counts.sum() > MAX_RECORDS) return null
            val questions = List(counts[0]) {
                val name = name()
                val type = u16()
                Question(name, type, u16() and 0x8000 != 0)
            }
            val sections = (1..3).map { section -> (0 until counts[section]).mapNotNull { record() } }
            return DnsMessage(id, flags and 0x8000 != 0, questions, sections[0], sections[1], sections[2], flags and 0x0200 != 0)
        }

        private fun record(): Record? {
            val name = name()
            val type = u16()
            val klass = u16()
            val ttl = u16() shl 16 or u16()
            val length = u16()
            val end = pos + length
            if (end > size) throw IndexOutOfBoundsException()
            val value: Data? = when {
                klass and 0x7fff != 1 -> null
                type == PTR -> Pointer(name())
                type == SRV -> { u16(); u16(); val port = u16(); Service(port, name()) }
                type == A && length == 4 ->
                    Address(InetAddress.getByAddress(data.copyOfRange(pos, end)) as Inet4Address)
                type == TXT -> {
                    val entries = LinkedHashMap<String, String>()
                    while (pos < end) {
                        val count = u8()
                        if (pos + count > end) throw IndexOutOfBoundsException()
                        val text = String(data, pos, count, Charsets.UTF_8)
                        pos += count
                        if (entries.size < 32 && '=' in text) entries.putIfAbsent(text.substringBefore('=').lowercase(), text.substringAfter('='))
                    }
                    Text(entries)
                }
                else -> null
            }
            pos = end
            return value?.let { Record(name, type, it, ttl.coerceAtLeast(0), klass and 0x8000 != 0) }
        }

        /** A name, with pointers that only ever lead backwards. */
        private fun name(): List<String> {
            val labels = ArrayList<String>()
            var after = -1
            var limit = pos
            var total = 0
            while (true) {
                val length = u8()
                when {
                    length == 0 -> break
                    length and 0xc0 == 0xc0 -> {
                        val target = length and 0x3f shl 8 or u8()
                        if (target >= limit) throw IndexOutOfBoundsException()
                        if (after < 0) after = pos
                        limit = target
                        pos = target
                    }
                    length and 0xc0 != 0 -> throw IndexOutOfBoundsException()
                    else -> {
                        total += length + 1
                        if (pos + length > size || total > 255) throw IndexOutOfBoundsException()
                        labels += String(data, pos, length, Charsets.UTF_8)
                        pos += length
                    }
                }
            }
            if (after >= 0) pos = after
            return labels
        }
    }
}
