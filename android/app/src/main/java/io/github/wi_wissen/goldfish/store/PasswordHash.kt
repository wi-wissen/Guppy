package io.github.wi_wissen.goldfish.store

import io.github.wi_wissen.goldfish.config.CryptHash
import java.security.MessageDigest
import java.security.SecureRandom
import java.text.Normalizer
import java.util.Base64
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/**
 * The admin password or the main password as `pbkdf2-sha256$<iterations>$<salt>$<hash>`, or as the school server hands it out, in one
 * of the forms of crypt(3), which begin with a dollar sign.
 */
object PasswordHash {
    const val ITERATIONS = 310_000
    private const val PREFIX = "pbkdf2-sha256"
    private const val SALT_BYTES = 16
    private const val HASH_BITS = 256

    fun create(password: String, iterations: Int = ITERATIONS): String {
        val salt = ByteArray(SALT_BYTES).also(SecureRandom()::nextBytes)
        val encoder = Base64.getEncoder().withoutPadding()
        val hash = derive(password, salt, iterations)
        return "$PREFIX$$iterations$${encoder.encodeToString(salt)}$${encoder.encodeToString(hash)}"
    }

    /** Never throws: a damaged hash matches no password. */
    fun verify(password: String, stored: String): Boolean {
        // The same umlaut can arrive composed or decomposed, depending on the keyboard.
        val normal = Normalizer.normalize(password, Normalizer.Form.NFC)
        if (stored.startsWith('$')) return CryptHash.verify(normal, stored)
        val parts = stored.split('$')
        if (parts.size != 4 || parts[0] != PREFIX) return false
        val iterations = parts[1].toIntOrNull()?.takeIf { it in 1..10_000_000 } ?: return false
        return try {
            val salt = Base64.getDecoder().decode(parts[2])
            val expected = Base64.getDecoder().decode(parts[3])
            expected.size == HASH_BITS / 8 &&
                MessageDigest.isEqual(expected, derive(password, salt, iterations))
        } catch (_: IllegalArgumentException) {
            false
        }
    }

    private fun derive(password: String, salt: ByteArray, iterations: Int): ByteArray {
        val normal = Normalizer.normalize(password, Normalizer.Form.NFC).toCharArray()
        val spec = PBEKeySpec(normal, salt, iterations, HASH_BITS)
        try {
            return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
            normal.fill('\u0000')
        }
    }
}
