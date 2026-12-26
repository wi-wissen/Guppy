// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.wi_wissen.goldfish.config

import java.security.MessageDigest
import java.util.Base64

/**
 * The school's key of the classroom management: an OpenSSH Ed25519 private key without passphrase. Only
 * the structure is checked, nothing is computed.
 */
public class SchoolKey private constructor(
    /** The key file as text, with "\n" line ends. */
    public val privateKeyPem: String,
    private val blob: ByteArray,
    private val secret: ByteArray,
) {
    /** The 32 secret bytes of the key. */
    public val seed: ByteArray get() = secret.copyOf(32)

    /** The 32 bytes of the public key. */
    public val publicKey: ByteArray get() = secret.copyOfRange(32, 64)

    /** The public key in the SSH wire format. */
    public val publicBlob: ByteArray get() = blob.copyOf()

    public fun publicKeyLine(comment: String = "goldfish-classroom"): String =
        "ssh-ed25519 ${Base64.getEncoder().encodeToString(blob)} $comment"

    /** As `ssh-keygen -l` shows it. */
    public fun fingerprint(): String =
        "SHA256:" + Base64.getEncoder().withoutPadding()
            .encodeToString(MessageDigest.getInstance("SHA-256").digest(blob))

    override fun toString(): String = "SchoolKey(${fingerprint()}, <hidden>)"

    internal class FormatException(val en: String, val de: String) : Exception()

    /** Reads strings of the SSH wire format (RFC 4251): uint32 length, bytes. */
    private class Reader(val data: ByteArray, var pos: Int = 0) {
        fun bytes(count: Int): ByteArray {
            if (count < 0 || count > data.size - pos) {
                throw FormatException("the key is cut off.", "der Schlüssel ist abgeschnitten.")
            }
            return data.copyOfRange(pos, pos + count).also { pos += count }
        }

        fun uint32(): Int = bytes(4).fold(0) { sum, byte -> (sum shl 8) or (byte.toInt() and 0xff) }

        fun string(): ByteArray = bytes(uint32())
    }

    public companion object {
        private const val BEGIN = "-----BEGIN OPENSSH PRIVATE KEY-----"
        private const val END = "-----END OPENSSH PRIVATE KEY-----"
        private val BASE64 = Regex("[A-Za-z0-9+/]+={0,2}")
        private val MAGIC = "openssh-key-v1\u0000".toByteArray(Charsets.US_ASCII)
        private val TYPE = "ssh-ed25519".toByteArray(Charsets.US_ASCII)
        private val NONE = "none".toByteArray(Charsets.US_ASCII)

        /** The key, or null if it is not usable. */
        public fun parse(text: String): SchoolKey? =
            try {
                parseOrThrow(text)
            } catch (_: FormatException) {
                null
            }

        private fun damaged() = FormatException("the key is damaged.", "der Schlüssel ist beschädigt.")

        internal fun parseOrThrow(text: String): SchoolKey {
            val lines = text.replace("\r\n", "\n").pyStrip().split("\n").map { it.pyStrip() }
            if (lines.size < 3 || lines.first() != BEGIN || lines.last() != END) {
                throw FormatException(
                    "the key must start with $BEGIN and end with $END.",
                    "der Schlüssel muss mit $BEGIN beginnen und mit $END enden.",
                )
            }
            val body = lines.subList(1, lines.size - 1).joinToString("")
            val foreign = FormatException(
                "the key contains characters that do not belong to it (copied completely?).",
                "der Schlüssel enthält Zeichen, die nicht dazugehören (vollständig kopiert?).",
            )
            if (!BASE64.matches(body) || body.length % 4 != 0) throw foreign
            val data = try {
                Base64.getDecoder().decode(body)
            } catch (_: IllegalArgumentException) {
                throw foreign
            }
            if (data.size < MAGIC.size || !data.copyOf(MAGIC.size).contentEquals(MAGIC)) {
                throw FormatException("this is not an OpenSSH private key.", "das ist kein privater OpenSSH-Schlüssel.")
            }
            val outer = Reader(data, MAGIC.size)
            val cipher = outer.string()
            val kdf = outer.string()
            outer.string()
            if (!cipher.contentEquals(NONE) || !kdf.contentEquals(NONE)) {
                throw FormatException(
                    "the key is protected with a passphrase. Create it without one (the configuration editor " +
                        "does, or ssh-keygen -N \"\").",
                    "der Schlüssel ist mit einer Passphrase geschützt. Bitte ohne erzeugen (der " +
                        "Konfigurationseditor tut das, oder ssh-keygen -N \"\").",
                )
            }
            if (data.size - outer.pos < 4 || outer.uint32() != 1) {
                throw FormatException(
                    "the file must hold exactly one key.", "die Datei muss genau einen Schlüssel enthalten.",
                )
            }
            val blob = outer.string()
            val private = outer.string()
            val public = Reader(blob)
            if (!public.string().contentEquals(TYPE)) {
                throw FormatException(
                    "the key is not an Ed25519 key (ssh-keygen -t ed25519).",
                    "der Schlüssel ist kein Ed25519-Schlüssel (ssh-keygen -t ed25519).",
                )
            }
            val point = public.string()
            if (point.size != 32 || outer.pos != data.size) throw damaged()
            if (private.size < 8 || !private.copyOf(4).contentEquals(private.copyOfRange(4, 8))) throw damaged()
            val inner = Reader(private, 8)
            val type = inner.string()
            val innerPoint = inner.string()
            val secret = inner.string()
            if (!type.contentEquals(TYPE) || !innerPoint.contentEquals(point) || secret.size != 64 ||
                !secret.copyOfRange(32, 64).contentEquals(point)
            ) {
                throw damaged()
            }
            return SchoolKey(lines.joinToString("\n") + "\n", blob, secret)
        }
    }
}
