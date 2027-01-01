// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.wi_wissen.goldfish.config

import java.nio.ByteBuffer
import java.security.MessageDigest
import java.util.Base64

/**
 * The school's key of the classroom management: an OpenSSH Ed25519 private key without passphrase. Only
 * the structure is checked, nothing is computed.
 */
public class SchoolKey private constructor(
    /** The key file as text, with "\n" line ends. */
    public val privateKeyPem: String,
    blob: ByteArray,
    private val secret: ByteArray,
) {
    /** The 32 secret bytes of the key. */
    public val seed: ByteArray get() = secret.copyOf(32)

    /** The 32 bytes of the public key. */
    public val publicKey: ByteArray get() = secret.copyOfRange(32, 64)

    /** The half everybody may know. */
    public val public: SchoolPublicKey = SchoolPublicKey(blob)

    override fun toString(): String = "SchoolKey(${public.fingerprint()}, <hidden>)"

    internal class FormatException(val en: String, val de: String) : Exception()

    /** Reads strings of the SSH wire format (RFC 4251): uint32 length, bytes. */
    internal class Reader(val data: ByteArray, var pos: Int = 0) {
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
        internal const val BEGIN = "-----BEGIN OPENSSH PRIVATE KEY-----"
        internal const val END = "-----END OPENSSH PRIVATE KEY-----"
        internal val BASE64 = Regex("[A-Za-z0-9+/]+={0,2}")
        internal val MAGIC = "openssh-key-v1\u0000".toByteArray(Charsets.US_ASCII)
        internal val TYPE = "ssh-ed25519".toByteArray(Charsets.US_ASCII)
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

/** The public half of the school's key: who belongs to the school is checked with it. */
public class SchoolPublicKey internal constructor(private val blob: ByteArray) {
    /** In the SSH wire format. */
    public val publicBlob: ByteArray get() = blob.copyOf()

    /** "ssh-ed25519 AAAA…" */
    public val line: String get() = "ssh-ed25519 ${Base64.getEncoder().encodeToString(blob)}"

    /** As `ssh-keygen -l` shows it. */
    public fun fingerprint(): String =
        "SHA256:" + Base64.getEncoder().withoutPadding()
            .encodeToString(MessageDigest.getInstance("SHA-256").digest(blob))

    override fun equals(other: Any?): Boolean = other is SchoolPublicKey && other.blob.contentEquals(blob)

    override fun hashCode(): Int = blob.contentHashCode()

    override fun toString(): String = line

    internal companion object {
        /** A line "ssh-ed25519 AAAA…", with or without a comment. */
        fun parseOrThrow(text: String): SchoolPublicKey {
            val damaged = SchoolKey.FormatException("this is not a public Ed25519 key.", "das ist kein öffentlicher Ed25519-Schlüssel.")
            val parts = text.pyStrip().split(Regex("\\s+"))
            if (parts.size < 2 || parts[0] != "ssh-ed25519" || !SchoolKey.BASE64.matches(parts[1]) || parts[1].length % 4 != 0) throw damaged
            return try {
                val blob = Base64.getDecoder().decode(parts[1])
                val reader = SchoolKey.Reader(blob)
                if (!reader.string().contentEquals(SchoolKey.TYPE) || reader.string().size != 32 || reader.pos != blob.size) throw damaged
                SchoolPublicKey(blob)
            } catch (_: IllegalArgumentException) {
                throw damaged
            } catch (_: SchoolKey.FormatException) {
                throw damaged
            }
        }
    }
}

/**
 * The school's key encrypted with the admin password of the school, as `ssh-keygen -p` writes it: AES-256 in counter
 * mode, the key for it made with bcrypt. Only its structure is known here; `:classroom` opens it.
 */
public class LockedSchoolKey private constructor(
    /** The key file as text, with "\n" line ends. */
    public val pem: String,
    public val public: SchoolPublicKey,
    private val options: ByteArray,
    private val secret: ByteArray,
) {
    /** Salt and rounds of bcrypt, in the SSH wire format. */
    public val kdfOptions: ByteArray get() = options.copyOf()

    /** What is encrypted. */
    public val encrypted: ByteArray get() = secret.copyOf()

    /** The usable key, if [decrypted] is what was encrypted; null after a wrong password. */
    public fun opened(decrypted: ByteArray): SchoolKey? {
        fun string(bytes: ByteArray) = ByteBuffer.allocate(4 + bytes.size).putInt(bytes.size).put(bytes).array()
        val none = string("none".toByteArray())
        val data = SchoolKey.MAGIC + none + none + string(ByteArray(0)) + byteArrayOf(0, 0, 0, 1) + string(public.publicBlob) + string(decrypted)
        val lines = Base64.getEncoder().encodeToString(data).chunked(70)
        return SchoolKey.parse((listOf(SchoolKey.BEGIN) + lines + SchoolKey.END).joinToString("\n"))
    }

    override fun toString(): String = "LockedSchoolKey(${public.fingerprint()}, <hidden>)"

    internal companion object {
        /** Opening it must not keep the tablet busy for minutes. */
        private val ROUNDS = 16..1000

        fun parseOrThrow(text: String): LockedSchoolKey {
            val damaged = SchoolKey.FormatException("the encrypted key is damaged.", "der verschlüsselte Schlüssel ist beschädigt.")
            val lines = text.replace("\r\n", "\n").pyStrip().split("\n").map { it.pyStrip() }
            if (lines.size < 3 || lines.first() != SchoolKey.BEGIN || lines.last() != SchoolKey.END) throw damaged
            val body = lines.subList(1, lines.size - 1).joinToString("")
            if (!SchoolKey.BASE64.matches(body) || body.length % 4 != 0) throw damaged
            val data = try {
                Base64.getDecoder().decode(body)
            } catch (_: IllegalArgumentException) {
                throw damaged
            }
            if (data.size < SchoolKey.MAGIC.size || !data.copyOf(SchoolKey.MAGIC.size).contentEquals(SchoolKey.MAGIC)) throw damaged
            val outer = SchoolKey.Reader(data, SchoolKey.MAGIC.size)
            val cipher = outer.string().decodeToString()
            val kdf = outer.string().decodeToString()
            val options = outer.string()
            if (cipher != "aes256-ctr" || kdf != "bcrypt") {
                throw SchoolKey.FormatException("the key is not encrypted.", "der Schlüssel ist nicht verschlüsselt.")
            }
            val salted = SchoolKey.Reader(options)
            salted.string()
            if (options.size != salted.pos + 4 || salted.uint32() !in ROUNDS) throw damaged
            if (data.size - outer.pos < 4 || outer.uint32() != 1) throw damaged
            val blob = outer.string()
            val secret = outer.string()
            val public = SchoolKey.Reader(blob)
            if (!public.string().contentEquals(SchoolKey.TYPE) || public.string().size != 32 || outer.pos != data.size) throw damaged
            return LockedSchoolKey(lines.joinToString("\n") + "\n", SchoolPublicKey(blob), options, secret)
        }
    }
}
