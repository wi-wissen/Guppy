// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.wi_wissen.goldfish.config

import java.io.ByteArrayOutputStream
import java.security.GeneralSecurityException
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
) {
    /** `device.json` of this tablet. [number] as typed; the check of the package tells whether it is valid. */
    public fun deviceFile(number: String): ByteArray {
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
            )
        }
    }
}
