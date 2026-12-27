// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.wi_wissen.goldfish.classroom

import java.security.MessageDigest
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * Checks a password against a hash of crypt(3), the form in which a school server hands out the admin password
 * (AdminConfig.Hashes.passwordHash): yescrypt (`$y$`, what Goldfish OS makes), SHA-512 (`$6$`) and SHA-256 (`$5$`).
 * yescrypt takes 16 MiB and a moment: not on the main thread.
 */
public object CryptHash {
    /** False for the other forms (`$gy$`, `$7$`, `$2b$`) and for costs beyond what a tablet can carry. */
    public fun supports(hash: String): Boolean = try {
        when {
            hash.startsWith("$6$") || hash.startsWith("$5$") -> SHA.matches(hash)
            else -> Yescrypt.parse(hash) != null
        }
    } catch (_: IndexOutOfBoundsException) {
        false
    }

    /** Never throws: a hash that is damaged or not supported matches no password. */
    public fun verify(password: String, hash: String): Boolean {
        if (!supports(hash) || password.length > 1024) return false
        val expected = if (hash[1] == 'y') Yescrypt.hash(password.toByteArray(), hash) else sha(password.toByteArray(), hash)
        return MessageDigest.isEqual(expected.toByteArray(), hash.toByteArray())
    }

    private val SHA = Regex("\\$(?:6|5)\\$(?:rounds=([1-9][0-9]{3,6})\\$)?([^$:\\n]{1,16})\\$(?:[./0-9A-Za-z]{86}|[./0-9A-Za-z]{43})")
    private const val ALPHABET = "./0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz"

    /** Ulrich Drepper's SHA-crypt, https://www.akkadia.org/drepper/SHA-crypt.txt */
    private fun sha(password: ByteArray, hash: String): String {
        val (rounds, saltText) = SHA.matchEntire(hash)!!.destructured
        val long = hash[1] == '6'
        val size = if (long) 64 else 32
        val salt = saltText.toByteArray()
        fun fresh() = MessageDigest.getInstance(if (long) "SHA-512" else "SHA-256")
        fun repeated(block: ByteArray, length: Int) = ByteArray(length) { block[it % size] }

        val b = fresh().run { update(password); update(salt); update(password); digest() }
        var a = fresh().run {
            update(password)
            update(salt)
            update(repeated(b, password.size))
            var bits = password.size
            while (bits > 0) { if (bits and 1 != 0) update(b) else update(password); bits = bits shr 1 }
            digest()
        }
        val p = repeated(fresh().run { repeat(password.size) { update(password) }; digest() }, password.size)
        val s = repeated(fresh().run { repeat(16 + (a[0].toInt() and 0xff)) { update(salt) }; digest() }, salt.size)
        val round = fresh()
        repeat(rounds.toIntOrNull() ?: 5000) { index ->
            round.update(if (index and 1 != 0) p else a)
            if (index % 3 != 0) round.update(s)
            if (index % 7 != 0) round.update(p)
            round.update(if (index and 1 != 0) a else p)
            a = round.digest()
        }
        val out = StringBuilder(hash.substring(0, hash.lastIndexOf('$') + 1))
        fun put(high: Int, middle: Int, low: Int, count: Int) {
            fun byte(at: Int) = if (at < 0) 0 else a[at].toInt() and 0xff
            var value = byte(high) shl 16 or (byte(middle) shl 8) or byte(low)
            repeat(count) { out.append(ALPHABET[value and 63]); value = value ushr 6 }
        }
        if (long) {
            var (x, y, z) = Triple(0, 21, 42)
            repeat(21) { put(x, y, z, 4); val next = Triple(y + 1, z + 1, x + 1); x = next.first; y = next.second; z = next.third }
            put(-1, -1, 63, 2)
        } else {
            var (x, y, z) = Triple(0, 10, 20)
            repeat(10) { put(x, y, z, 4); val next = Triple(z + 1, x + 1, y + 1); x = next.first; y = next.second; z = next.third }
            put(-1, 31, 30, 3)
        }
        return out.toString()
    }

    /**
     * yescrypt 1.x, https://www.openwall.com/yescrypt/, in its default flavour (`$y$j…`) for one lane (p = 1),
     * without a ROM, as libxcrypt makes it.
     */
    private object Yescrypt {
        class Setting(val logN: Int, val r: Int, val salt: ByteArray, val prefix: String)

        private const val FLAGS = 0xb6           // YESCRYPT_DEFAULTS: read-write, 6 rounds, 4 x 2, S-boxes of 12 KiB
        private const val SBOX = 512             // 64-bit words of one of the three S-boxes
        private const val MASK = 255 * 16
        private val FORM = Regex("\\\$y\\\$([./0-9A-Za-z]{2,12})\\$([./0-9A-Za-z]{1,86})\\$[./0-9A-Za-z]{43}")

        fun parse(hash: String): Setting? {
            val match = FORM.matchEntire(hash) ?: return null
            val (parameters, salt) = match.destructured
            val reader = object {
                var at = 0
                private fun next() = ALPHABET.indexOf(parameters[at++])

                /** decode64_uint32() */
                fun number(least: Int): Int {
                    var c = next()
                    var result = least
                    var start = 0
                    var end = 47
                    var characters = 1
                    var bits = 0
                    while (c > end) {
                        result += (end + 1 - start) shl bits
                        start = end + 1
                        end = start + (62 - end) / 2
                        characters++
                        bits += 6
                    }
                    result += (c - start) shl bits
                    while (--characters > 0) { c = next(); bits -= 6; result += c shl bits }
                    return result
                }
            }
            val flavour = reader.number(0)
            val logN = reader.number(1)
            val r = reader.number(1)
            // More parameters: lanes, time, ROM. Nobody uses them for a password file.
            if (flavour != 2 + (FLAGS - 2 shr 2) || reader.at != parameters.length) return null
            if (logN !in 10..18 || r !in 1..64 || (1L shl logN) * r > (1L shl 19)) return null
            return Setting(logN, r, decode(salt) ?: return null, hash.substring(0, hash.lastIndexOf('$') + 1))
        }

        /** Groups of 24 bits, the low ones first. */
        private fun decode(text: String): ByteArray? {
            val out = java.io.ByteArrayOutputStream()
            for (group in text.chunked(4)) {
                if (group.length == 1) return null
                val value = group.foldIndexed(0) { index, sum, char -> sum or (ALPHABET.indexOf(char) shl 6 * index) }
                repeat(group.length * 6 / 8) { out.write(value ushr 8 * it) }
            }
            return out.toByteArray()
        }

        private fun encode(data: ByteArray): String = buildString {
            for (group in data.toList().chunked(3)) {
                var value = group.foldIndexed(0) { index, sum, byte -> sum or (byte.toInt() and 0xff shl 8 * index) }
                repeat((group.size * 8 + 5) / 6) { append(ALPHABET[value and 63]); value = value ushr 6 }
            }
        }

        fun hash(password: ByteArray, hash: String): String {
            val setting = parse(hash)!!
            val n = 1 shl setting.logN
            var secret = password
            if (n >= 0x100 && n.toLong() * setting.r >= 0x20000) secret = body(secret, setting.salt, n shr 6, setting.r, prehash = true)
            return setting.prefix + encode(body(secret, setting.salt, n, setting.r, prehash = false))
        }

        private fun hmac(key: ByteArray, vararg data: ByteArray): ByteArray = Mac.getInstance("HmacSHA256").run {
            // An empty key is not allowed here; HMAC fills up with zeros anyway.
            init(SecretKeySpec(if (key.isEmpty()) ByteArray(1) else key, "HmacSHA256"))
            data.forEach(::update)
            doFinal()
        }

        /** PBKDF2 with one iteration. */
        private fun derive(key: ByteArray, salt: ByteArray, size: Int): ByteArray {
            val out = ByteArray(size)
            for (block in 0 until (size + 31) / 32) {
                val number = block + 1
                val part = hmac(key, salt, byteArrayOf((number ushr 24).toByte(), (number ushr 16).toByte(), (number ushr 8).toByte(), number.toByte()))
                part.copyInto(out, block * 32, 0, minOf(32, size - block * 32))
            }
            return out
        }

        /** yescrypt_kdf_body() */
        private fun body(password: ByteArray, salt: ByteArray, n: Int, r: Int, prehash: Boolean): ByteArray {
            var key = hmac((if (prehash) "yescrypt-prehash" else "yescrypt").toByteArray(), password)
            val bytes = derive(key, salt, 128 * r)
            // The first 32 bytes become the new key; smix changes it once more.
            key = bytes.copyOf(32)
            val words = IntArray(32 * r) { at ->
                (0..3).fold(0) { sum, byte -> sum or (bytes[at * 4 + byte].toInt() and 0xff shl 8 * byte) }
            }
            key = smix(words, n, r, key)
            val mixed = ByteArray(128 * r) { (words[it / 4] ushr 8 * (it % 4)).toByte() }
            val result = derive(key, mixed, 32)
            return if (prehash) result else MessageDigest.getInstance("SHA-256").digest(hmac(result, "Client Key".toByteArray()))
        }

        /** The state of pwxform: three S-boxes that change places, and where the next words go. */
        private class Boxes(words: IntArray) {
            var s2 = LongArray(SBOX) { long(words, it) }
            var s1 = LongArray(SBOX) { long(words, SBOX + it) }
            var s0 = LongArray(SBOX) { long(words, 2 * SBOX + it) }
            var w = 0

            private fun long(words: IntArray, at: Int) = words[2 * at].toLong() and 0xffffffffL or (words[2 * at + 1].toLong() shl 32)
        }

        private fun smix(b: IntArray, n: Int, r: Int, key: ByteArray): ByteArray {
            // The S-boxes: 12 KiB out of the first block, with plain scrypt.
            val sbox = IntArray(3 * SBOX * 2)
            val head = b.copyOf(32)
            smix1(head, 1, 96, sbox, null)
            head.copyInto(b)
            val boxes = Boxes(sbox)
            val last = ByteArray(64) { val at = 32 * r - 16 + it / 4; (b[at] ushr 8 * (it % 4)).toByte() }
            val newKey = hmac(last, key)
            val v = IntArray(32 * r * n)
            smix1(b, r, n, v, boxes)
            smix2(b, r, n, ((n + 2) / 3 + 1) and 1.inv(), v, boxes)
            return newKey
        }

        private fun shuffled(b: IntArray, r: Int) = IntArray(32 * r) { b[(it and 15.inv()) + (it and 15) * 5 % 16] }
        private fun unshuffle(x: IntArray, b: IntArray, r: Int) { for (at in 0 until 32 * r) b[(at and 15.inv()) + (at and 15) * 5 % 16] = x[at] }

        private fun smix1(b: IntArray, r: Int, n: Int, v: IntArray, boxes: Boxes?) {
            val size = 32 * r
            val x = shuffled(b, r)
            val scratch = IntArray(size)
            for (i in 0 until n) {
                x.copyInto(v, i * size)
                if (boxes != null && i > 1) {
                    val floor = Integer.highestOneBit(i)
                    val from = ((x[size - 16] and (floor - 1)) + (i - floor)) * size
                    for (at in 0 until size) x[at] = x[at] xor v[from + at]
                }
                if (boxes != null) blockmix(x, r, boxes) else blockmixSalsa(x, scratch, r)
            }
            unshuffle(x, b, r)
        }

        private fun smix2(b: IntArray, r: Int, n: Int, loops: Int, v: IntArray, boxes: Boxes) {
            val size = 32 * r
            val x = shuffled(b, r)
            repeat(loops) {
                val from = (x[size - 16] and (n - 1)) * size
                for (at in 0 until size) x[at] = x[at] xor v[from + at]
                x.copyInto(v, from)
                blockmix(x, r, boxes)
            }
            unshuffle(x, b, r)
        }

        /** scrypt's own, with Salsa20/8. */
        private fun blockmixSalsa(b: IntArray, y: IntArray, r: Int) {
            val x = b.copyOfRange((2 * r - 1) * 16, 2 * r * 16)
            for (i in 0 until 2 * r) {
                for (at in 0..15) x[at] = x[at] xor b[i * 16 + at]
                salsa(x, 0, 8)
                x.copyInto(y, (if (i % 2 == 0) i / 2 else r + i / 2) * 16)
            }
            y.copyInto(b)
        }

        private fun blockmix(b: IntArray, r: Int, boxes: Boxes) {
            val x = LongArray(8)
            fun load(block: Int, at: Int) = b[block * 16 + 2 * at].toLong() and 0xffffffffL or (b[block * 16 + 2 * at + 1].toLong() shl 32)
            for (at in 0..7) x[at] = load(2 * r - 1, at)
            for (i in 0 until 2 * r) {
                for (at in 0..7) x[at] = x[at] xor load(i, at)
                pwxform(x, boxes)
                for (at in 0..7) { b[i * 16 + 2 * at] = x[at].toInt(); b[i * 16 + 2 * at + 1] = (x[at] ushr 32).toInt() }
            }
            salsa(b, (2 * r - 1) * 16, 2)
        }

        private fun pwxform(x: LongArray, boxes: Boxes) {
            val s0 = boxes.s0
            val s1 = boxes.s1
            val s2 = boxes.s2
            var w = boxes.w
            for (round in 0..5) for (j in 0..3) {
                val low = (x[2 * j].toInt() and MASK) / 8
                val high = ((x[2 * j] ushr 32).toInt() and MASK) / 8
                for (k in 0..1) {
                    val at = 2 * j + k
                    val value = ((x[at] ushr 32) * (x[at] and 0xffffffffL) + s0[low + k]) xor s1[high + k]
                    x[at] = value
                    if (round in 1..4) s2[w++] = value
                }
            }
            boxes.s0 = s2
            boxes.s1 = s0
            boxes.s2 = s1
            boxes.w = w and SBOX - 1
        }

        /** Salsa20 on words in the order of [shuffled]. */
        private fun salsa(b: IntArray, from: Int, rounds: Int) {
            val x = IntArray(16)
            for (at in 0..15) x[at * 5 % 16] = b[from + at]
            fun step(a: Int, c: Int, d: Int, by: Int) { x[a] = x[a] xor (x[c] + x[d]).rotateLeft(by) }
            repeat(rounds / 2) {
                step(4, 0, 12, 7); step(8, 4, 0, 9); step(12, 8, 4, 13); step(0, 12, 8, 18)
                step(9, 5, 1, 7); step(13, 9, 5, 9); step(1, 13, 9, 13); step(5, 1, 13, 18)
                step(14, 10, 6, 7); step(2, 14, 10, 9); step(6, 2, 14, 13); step(10, 6, 2, 18)
                step(3, 15, 11, 7); step(7, 3, 15, 9); step(11, 7, 3, 13); step(15, 11, 7, 18)
                step(1, 0, 3, 7); step(2, 1, 0, 9); step(3, 2, 1, 13); step(0, 3, 2, 18)
                step(6, 5, 4, 7); step(7, 6, 5, 9); step(4, 7, 6, 13); step(5, 4, 7, 18)
                step(11, 10, 9, 7); step(8, 11, 10, 9); step(9, 8, 11, 13); step(10, 9, 8, 18)
                step(12, 15, 14, 7); step(13, 12, 15, 9); step(14, 13, 12, 13); step(15, 14, 13, 18)
            }
            for (at in 0..15) b[from + at] += x[at * 5 % 16]
        }
    }
}
