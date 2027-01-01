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
 * The settings of a QR setup (docs/SETUP-PROTOCOL.md, "QR setup"). What is missing of [room] and [number] the tablet
 * asks for. [admin] holds the hashes of the admin password and the main password, which themselves are in no code.
 * [files] are as they came: check them with [GoldfishConfig.parsePackage], together with the hashes and the
 * `device.json` of [deviceFile].
 */
public class QrSetup private constructor(
    public val room: String?,
    /** Never without a room. */
    public val number: String?,
    public val role: DeviceRole,
    public val admin: AdminConfig.Hashes,
    public val files: Map<ConfigFile, ByteArray>,
    /** Somebody has chosen the test version: the tablet stays on that channel. */
    public val testing: Boolean,
) {
    /** `device.json` of this tablet, with both as typed; the check of the package tells whether they are valid. */
    public fun deviceFile(room: String, number: String): ByteArray {
        fun quoted(text: String) = "\"" + text.map { if (it.isLetterOrDigit()) "$it" else "\\u%04x".format(it.code) }.joinToString("") + "\""
        return """{"version": 1, "room": ${quoted(room)}, "number": ${quoted(number)}, "role": "${role.name.lowercase()}"${if (testing) ", \"updates\": \"testing\"" else ""}}"""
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
        private const val OPEN = "0"
        private const val SEALED = "1"

        /** As the app stores it: rounds, 16 bytes of salt, 32 bytes, in base64 without "=". */
        private val HASH = Regex("pbkdf2-sha256\\$[1-9][0-9]{3,6}\\$[A-Za-z0-9+/]{22}\\$[A-Za-z0-9+/]{43}")
        private val PART = Regex("[A-Za-z0-9_-]+")

        /** A setup code is needed for these settings. */
        public fun isSealed(settings: String): Boolean = settings.startsWith("$SEALED.")

        /**
         * [settings]: the value of "guppy" in the extras. [code] as typed, without a meaning for open ones. Slow on
         * purpose for sealed ones: about a second.
         */
        public fun open(settings: String, code: String = ""): Result {
            val parts = settings.split('.')
            if (!parts.all(PART::matches) || settings.length > MAX_BYTES) return Result.Unreadable
            val packed = try {
                val values = parts.drop(1).map { Base64.getUrlDecoder().decode(it) }
                when {
                    parts[0] == OPEN && values.size == 1 -> values.single()
                    parts[0] == SEALED && values.size == 3 && values[0].size == 16 && values[1].size == 12 -> {
                        val normal = normalize(code)
                        if (normal.isEmpty()) return Result.WrongCode
                        unseal(normal, values[0], values[1], values[2])
                    }
                    else -> return Result.Unreadable
                }
            } catch (_: GeneralSecurityException) {
                return Result.WrongCode
            } catch (_: IllegalArgumentException) {
                return Result.Unreadable
            }
            return read(inflate(packed) ?: return Result.Unreadable)?.let(Result::Opened) ?: Result.Unreadable
        }

        private fun unseal(code: String, salt: ByteArray, iv: ByteArray, data: ByteArray): ByteArray {
            val key = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
                .generateSecret(PBEKeySpec(code.toCharArray(), salt, ROUNDS, 256)).encoded
            return Cipher.getInstance("AES/GCM/NoPadding").run {
                init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv))
                updateAAD(LABEL)
                doFinal(data)
            }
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
            fun text(key: String) = (root.entries[key] as? Node.Str)?.value
            val room = text("room")
            val number = text("number")
            if ("room" in root.entries && room == null || "number" in root.entries && number == null || room == null && number != null) return null
            val role = text("role")
            val (admin, main) = listOf("admin", "main").map { key -> text(key)?.takeIf(HASH::matches) ?: return null }
            val files = (root.entries["files"] as? Node.Obj)?.entries ?: return null
            val setup = QrSetup(
                room,
                number,
                DeviceRole.entries.firstOrNull { it.name.lowercase() == role } ?: return null,
                AdminConfig.Hashes(admin, main),
                files.entries.associate { (name, text) ->
                    val file = ConfigFile.of(name)?.takeIf { it != ConfigFile.DEVICE && it != ConfigFile.ADMIN } ?: return null
                    file to ((text as? Node.Str)?.value ?: return null).toByteArray()
                },
                text("updates") == "testing",
            )
            val named = GoldfishConfig.parse(ConfigFile.DEVICE, setup.deviceFile(room ?: "a", number ?: "1"))
            return setup.takeIf { named is ConfigResult.Ok }
        }
    }
}
