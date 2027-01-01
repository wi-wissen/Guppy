// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.wi_wissen.goldfish.classroom

import io.github.wi_wissen.goldfish.config.LockedSchoolKey
import io.github.wi_wissen.goldfish.config.SchoolKey
import io.github.wi_wissen.goldfish.config.SchoolPublicKey
import java.io.IOException
import java.nio.file.Paths
import java.security.GeneralSecurityException
import java.security.KeyPair
import java.security.PublicKey
import java.security.SecureRandom
import java.security.Security
import java.time.Instant
import java.util.Base64
import org.apache.sshd.certificate.OpenSshCertificateBuilder
import org.apache.sshd.common.NamedResource
import org.apache.sshd.common.cipher.BuiltinCiphers
import org.apache.sshd.common.config.keys.KeyUtils
import org.apache.sshd.common.config.keys.OpenSshCertificate
import org.apache.sshd.common.config.keys.PublicKeyEntry
import org.apache.sshd.common.config.keys.loader.openssh.kdf.BCryptKdfOptions
import org.apache.sshd.common.signature.BuiltinSignatures
import org.apache.sshd.common.util.buffer.ByteArrayBuffer
import org.apache.sshd.common.util.io.PathUtils
import org.apache.sshd.common.util.security.SecurityUtils
import org.bouncycastle.crypto.params.Ed25519PrivateKeyParameters
import org.bouncycastle.jce.provider.BouncyCastleProvider

/** The cryptography of this module: Bouncy Castle, complete. */
public object ClassroomCrypto {
    /**
     * Call once, before the first [PupilService] or [Classroom]. Android's own provider "BC" is a cut-down
     * one without Ed25519; this puts the complete Bouncy Castle in its place, in this process. On Android from
     * Application.attachBaseContext: the content providers start before onCreate, and one that uses TLS during the
     * exchange fails with "BKS not found".
     */
    @Synchronized
    public fun install() {
        // MINA wants a home directory as soon as its classes load, and Android has none ("user.home" is empty).
        // Nothing is read there: keys and host names come from this module only.
        PathUtils.setUserHomeFolderResolver { NO_HOME }
        val present = Security.getProvider(BouncyCastleProvider.PROVIDER_NAME)
        if (present is BouncyCastleProvider) return
        val position = Security.getProviders().indexOf(present) + 1
        // Made first: between the next two calls the process has no "BC" at all, and Java cannot swap two providers.
        val complete = BouncyCastleProvider()
        if (present != null) Security.removeProvider(BouncyCastleProvider.PROVIDER_NAME)
        if (position > 0) Security.insertProviderAt(complete, position) else Security.addProvider(complete)
    }

    private val NO_HOME = Paths.get("/nonexistent")
}

/** An Ed25519 key of this tablet. Make it once and keep [seed] encrypted. */
public class DeviceKey(seed: ByteArray) {
    private val secret = seed.copyOf()

    init {
        require(secret.size == 32) { "an Ed25519 key has 32 bytes" }
    }

    /** The 32 secret bytes (a copy). */
    public val seed: ByteArray get() = secret.copyOf()

    /** "ssh-ed25519 AAAA…" */
    public val publicKeyLine: String get() = PublicKeyEntry.toString(keyPair.public)

    internal val keyPair: KeyPair by lazy {
        ClassroomCrypto.install()
        val public = Ed25519PrivateKeyParameters(secret, 0).generatePublicKey().encoded
        KeyPair(ed25519(public), SecurityUtils.generateEDDSAPrivateKey(ED25519, secret))
    }

    override fun toString(): String = "DeviceKey(<hidden>)"

    public companion object {
        public fun generate(): DeviceKey = DeviceKey(ByteArray(32).also(SecureRandom()::nextBytes))
    }
}

internal const val ED25519 = "ssh-ed25519"
internal const val CERT_PRINCIPAL = "goldfish-classroom"

internal fun ed25519(public: ByteArray): PublicKey = SecurityUtils.generateEDDSAPublicKey(ED25519, public)

internal fun SchoolKey.keyPair(): KeyPair {
    ClassroomCrypto.install()
    return DeviceKey(seed).keyPair
}

internal fun SchoolPublicKey.publicKey(): PublicKey {
    ClassroomCrypto.install()
    return ed25519(publicBlob.takeLast(32).toByteArray())
}

/**
 * The usable key, or null: another [password]. bcrypt is slow on purpose, so call it off the main thread. The bytes of
 * the password count as they were typed, in UTF-8, as for ssh-keygen.
 */
public fun LockedSchoolKey.open(password: String): SchoolKey? {
    if (password.isEmpty()) return null
    ClassroomCrypto.install()
    return try {
        synchronized(BCryptKdfOptions::class.java) {
            // The library stops at 255. How many a file may ask for was checked when it was read.
            BCryptKdfOptions.setMaxAllowedRounds(MAX_ROUNDS)
            val kdf = BCryptKdfOptions().apply { initialize(BCryptKdfOptions.NAME, kdfOptions) }
            opened(kdf.decodePrivateKeyBytes(null, NamedResource.ofName("school key"), BuiltinCiphers.aes256ctr, encrypted, password))
        }
    } catch (_: IOException) {
        null
    } catch (_: GeneralSecurityException) {
        null
    }
}

private const val MAX_ROUNDS = 1000

/** The certificate with which a tablet proves its name: its [DeviceKey], signed with the school's key. */
public object HostCertificate {
    /** "ssh-ed25519-cert-v01@openssh.com AAAA…" for [name], without an end. */
    public fun sign(school: SchoolKey, hostKey: DeviceKey, name: String): String = PublicKeyEntry.toString(
        OpenSshCertificateBuilder.hostCertificate().publicKey(hostKey.keyPair.public).id(name).principals(listOf(name)).sign(school.keyPair()),
    )

    /** Whether [certificate] is for exactly this key and [name], signed by the [school] and without an end. */
    public fun isValid(certificate: String, school: SchoolPublicKey, hostKey: DeviceKey, name: String): Boolean {
        val parsed = parseCertificate(certificate) ?: return false
        return certificateProblem(parsed, OpenSshCertificate.Type.HOST, school.publicKey(), name) == null &&
            parsed.principals.toList() == listOf(name) && parsed.validUntil() == null &&
            KeyUtils.compareKeys(parsed.certPubKey, hostKey.keyPair.public)
    }
}

/**
 * Why [certificate] is not good for [principal], or null. Everything is checked here again, whatever the SSH
 * library has checked: type, issuer, signature, validity, principal, critical options.
 */
internal fun certificateProblem(
    certificate: OpenSshCertificate,
    type: OpenSshCertificate.Type,
    school: PublicKey,
    principal: String,
    now: Instant = Instant.now(),
): String? = when {
    certificate.type != type -> "a certificate of the wrong kind"
    !KeyUtils.compareKeys(certificate.caPubKey, school) -> "not signed with the school's key"
    KeyUtils.getKeyType(certificate.certPubKey) != ED25519 -> "not for an Ed25519 key"
    certificate.signatureAlgorithm != ED25519 -> "not an Ed25519 signature"
    !signatureFits(certificate, school) -> "a wrong signature"
    !validAt(certificate, now) -> "expired or not valid yet"
    principal !in certificate.principals.orEmpty() -> "issued for somebody else"
    certificate.criticalOptionsMap.orEmpty().isNotEmpty() -> "critical options"
    else -> null
}

private fun signatureFits(certificate: OpenSshCertificate, school: PublicKey): Boolean {
    val verifier = BuiltinSignatures.ed25519.create()
    verifier.initVerifier(null, school)
    verifier.update(null, certificate.message)
    return verifier.verify(null, certificate.signature)
}

private fun validAt(certificate: OpenSshCertificate, now: Instant): Boolean {
    val seconds = now.epochSecond.toULong()
    return certificate.validAfter.toULong() <= seconds && seconds < certificate.validBefore.toULong()
}

/** The end of the validity, or null for a certificate without one. */
internal fun OpenSshCertificate.validUntil(): Instant? =
    validBefore.takeIf { it >= 0 && it < Instant.MAX.epochSecond }?.let(Instant::ofEpochSecond)

private val CERTIFICATE_LINE = Regex("ssh-ed25519-cert-v01@openssh\\.com ([A-Za-z0-9+/=]{100,4000})( .*)?")
private val PUBLIC_LINE = Regex("ssh-ed25519 ([A-Za-z0-9+/]{68})( .*)?")

/** A line "ssh-ed25519-cert-v01@openssh.com AAAA…"; null if it is none. */
internal fun parseCertificate(line: String): OpenSshCertificate? {
    val body = CERTIFICATE_LINE.matchEntire(line.trim())?.groupValues?.get(1) ?: return null
    return try {
        ClassroomCrypto.install()
        ByteArrayBuffer(Base64.getDecoder().decode(body)).rawPublicKey as? OpenSshCertificate
    } catch (_: Exception) {
        null
    }
}

/** A line "ssh-ed25519 AAAA…"; null if it is none. */
internal fun parsePublicKey(line: String): PublicKey? {
    val body = PUBLIC_LINE.matchEntire(line.trim())?.groupValues?.get(1) ?: return null
    return try {
        ClassroomCrypto.install()
        ByteArrayBuffer(Base64.getDecoder().decode(body)).rawPublicKey
    } catch (_: Exception) {
        null
    }
}
