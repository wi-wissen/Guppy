// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.wi_wissen.goldfish.config

import java.io.ByteArrayOutputStream
import java.math.BigInteger
import java.security.GeneralSecurityException
import java.security.MessageDigest
import java.util.Base64
import java.util.zip.DataFormatException
import java.util.zip.Inflater
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * The configuration of a QR setup (docs/SETUP-PROTOCOL.md, "QR setup"). [files] are as they came: check them
 * with [GoldfishConfig.parsePackage], together with the `device.json` of [deviceFile].
 */
public class QrSetup private constructor(
    public val room: String,
    public val role: DeviceRole,
    public val files: Map<ConfigFile, ByteArray>,
    private val tablets: List<Run>,
) {
    public data class Tablet(val room: String, val number: String)

    /** Tablets with consecutive numbers; [hashes] holds the first bytes of the SHA-256 of each serial number. */
    private class Run(val room: String, val first: String, val hashes: ByteArray) {
        val size get() = hashes.size / HASH_BYTES
    }

    /** The website brought a list of tablets it knows. */
    public val hasTablets: Boolean get() = tablets.isNotEmpty()

    /** The tablet with this serial number; null if the list does not have it, or has it twice. */
    public fun find(serial: String): Tablet? {
        val clean = serial.trim().uppercase()
        if (clean.isEmpty()) return null
        val hash = MessageDigest.getInstance("SHA-256").digest(clean.toByteArray()).copyOf(HASH_BYTES)
        return tablets.flatMap { run ->
            (0 until run.size).filter { at -> (0 until HASH_BYTES).all { run.hashes[at * HASH_BYTES + it] == hash[it] } }
                .map { Tablet(run.room, numberAfter(run.first, it)) }
        }.singleOrNull()
    }

    /** `device.json` of this tablet. [number] as typed; the check of the package tells whether it is valid. */
    public fun deviceFile(number: String, room: String = this.room): ByteArray {
        fun quoted(text: String) = "\"" + text.map { if (it.isLetterOrDigit()) "$it" else "\\u%04x".format(it.code) }.joinToString("") + "\""
        return """{"version": 1, "room": ${quoted(room)}, "number": ${quoted(number)}, "role": "${role.name.lowercase()}"}"""
            .toByteArray()
    }

    override fun toString(): String = "QrSetup(${files.keys})"

    public sealed interface Result {
        public class Opened(public val setup: QrSetup) : Result

        /** The code does not fit (or the data is damaged, which looks the same). */
        public data object WrongCode : Result

        /** Not made for this version of the app. */
        public data object Unreadable : Result
    }

    public companion object {
        private const val ROUNDS = 600_000
        private const val MAX_BYTES = GoldfishConfig.MAX_JSON_BYTES
        private val LABEL = "guppy-qr-1".toByteArray()
        private val PART = Regex("[A-Za-z0-9_-]+")
        private const val HASH_BYTES = 4
        private const val MAX_TABLETS = 1000
        private const val MAX_NUMBER = 60
        private val NAME_PART = Regex("[a-z0-9]{1,$MAX_NUMBER}")

        /** "09" and 1: "10"; "99" and 1: "100". */
        internal fun numberAfter(first: String, steps: Int): String =
            if (steps == 0) first else (BigInteger(first) + steps.toBigInteger()).toString().padStart(first.length, '0')

        /** [sealed]: the value of "guppy" in the extras. [code] as typed. Slow on purpose: about a second. */
        public fun open(sealed: String, code: String): Result {
            val parts = sealed.split('.')
            if (parts.size != 4 || parts[0] != "1" || !parts.all(PART::matches) || sealed.length > MAX_BYTES) return Result.Unreadable
            val packed = try {
                val (salt, iv, data) = parts.drop(1).map { Base64.getUrlDecoder().decode(it) }
                if (salt.size != 16 || iv.size != 12) return Result.Unreadable
                val normal = normalize(code)
                if (normal.isEmpty()) return Result.WrongCode
                val key = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
                    .generateSecret(PBEKeySpec(normal.toCharArray(), salt, ROUNDS, 256)).encoded
                Cipher.getInstance("AES/GCM/NoPadding").run {
                    init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv))
                    updateAAD(LABEL)
                    doFinal(data)
                }
            } catch (_: GeneralSecurityException) {
                return Result.WrongCode
            } catch (_: IllegalArgumentException) {
                return Result.Unreadable
            }
            return read(inflate(packed) ?: return Result.Unreadable)?.let(Result::Opened) ?: Result.Unreadable
        }

        internal fun normalize(code: String): String =
            code.uppercase().filterNot { it == '-' || it.isWhitespace() }.replace('O', '0').replace('I', '1').replace('L', '1')

        private fun inflate(packed: ByteArray): ByteArray? {
            val inflater = Inflater(true)
            try {
                inflater.setInput(packed)
                val out = ByteArrayOutputStream()
                val buffer = ByteArray(8192)
                while (!inflater.finished()) {
                    val count = inflater.inflate(buffer)
                    if (count == 0 && !inflater.finished()) return null
                    out.write(buffer, 0, count)
                    if (out.size() > MAX_BYTES) return null
                }
                return out.toByteArray()
            } catch (_: DataFormatException) {
                return null
            } finally {
                inflater.end()
            }
        }

        private fun read(json: ByteArray): QrSetup? {
            val root = try {
                JsonParser.parse("qr", json, strict = true) as? Node.Obj
            } catch (_: ProblemException) {
                null
            } ?: return null
            val room = (root.entries["room"] as? Node.Str)?.value ?: return null
            val role = (root.entries["role"] as? Node.Str)?.value
            val files = (root.entries["files"] as? Node.Obj)?.entries ?: return null
            return QrSetup(
                room,
                DeviceRole.entries.firstOrNull { it.name.lowercase() == role } ?: return null,
                files.entries.associate { (name, text) ->
                    val file = ConfigFile.of(name)?.takeIf { it != ConfigFile.DEVICE } ?: return null
                    file to ((text as? Node.Str)?.value ?: return null).toByteArray()
                },
                root.entries["tablets"]?.let { readTablets(it) ?: return null }.orEmpty(),
            )
        }

        /** Null if it is not a list as the website writes it. */
        private fun readTablets(node: Node): List<Run>? {
            val runs = (node as? Node.Arr)?.items?.map { item ->
                val (room, first, hashes) = (item as? Node.Arr)?.items?.takeIf { it.size == 3 }
                    ?.map { (it as? Node.Str)?.value ?: return null } ?: return null
                if (!NAME_PART.matches(room) || !NAME_PART.matches(first)) return null
                val bytes = try {
                    Base64.getUrlDecoder().decode(hashes)
                } catch (_: IllegalArgumentException) {
                    return null
                }
                if (bytes.isEmpty() || bytes.size % HASH_BYTES != 0) return null
                if (bytes.size > HASH_BYTES && !first.all(Char::isDigit)) return null
                Run(room, first, bytes)
            } ?: return null
            return runs.takeIf { it.sumOf(Run::size) <= MAX_TABLETS }
        }
    }
}
