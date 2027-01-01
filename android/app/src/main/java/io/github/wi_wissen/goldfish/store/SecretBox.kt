package io.github.wi_wissen.goldfish.store

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.GeneralSecurityException
import java.security.KeyStore
import java.security.ProviderException
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Encrypts what must not lie readable on the tablet. */
interface SecretBox {
    fun seal(plain: ByteArray): ByteArray

    /** Throws when the data was changed or belongs to another key. */
    fun open(sealed: ByteArray): ByteArray
}

/** AES-GCM. The IV stands in front of the ciphertext. */
class AesGcmBox(private val pause: (Long) -> Unit = Thread::sleep, private val key: () -> SecretKey) : SecretBox {
    override fun seal(plain: ByteArray): ByteArray {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val iv = cipher.iv
        check(iv.size == IV_BYTES)
        return iv + cipher.doFinal(plain)
    }

    override fun open(sealed: ByteArray): ByteArray {
        require(sealed.size > IV_BYTES)
        for (wait in PAUSES_MS) {
            try {
                return opened(sealed)
            } catch (e: AEADBadTagException) {
                throw e // changed, or of another key: that stays so
            } catch (_: GeneralSecurityException) {
                pause(wait)
            } catch (_: ProviderException) {
                pause(wait)
            }
        }
        return opened(sealed)
    }

    private fun opened(sealed: ByteArray): ByteArray {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(TAG_BITS, sealed, 0, IV_BYTES))
        return cipher.doFinal(sealed, IV_BYTES, sealed.size - IV_BYTES)
    }

    companion object {
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val IV_BYTES = 12
        private const val TAG_BITS = 128

        /** The Keystore of Android can fail for a moment. Whoever cannot read a key for the classroom would make a new one. */
        private val PAUSES_MS = listOf(50L, 200L, 500L)

        /** The key never leaves the Android Keystore. */
        fun androidKeystore(alias: String): SecretBox = AesGcmBox {
            val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
            (store.getKey(alias, null) as? SecretKey) ?: KeyGenerator
                .getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
                .apply {
                    init(
                        KeyGenParameterSpec.Builder(
                            alias,
                            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
                        )
                            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                            .setKeySize(256)
                            .build(),
                    )
                }
                .generateKey()
        }
    }
}
