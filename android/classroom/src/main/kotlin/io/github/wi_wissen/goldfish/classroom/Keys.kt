// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.wi_wissen.goldfish.classroom

import io.github.wi_wissen.goldfish.config.SchoolKey
import java.io.File
import java.security.KeyPair
import java.security.PublicKey
import java.security.SecureRandom
import java.security.Security
import java.time.Instant
import java.util.Base64
import org.apache.sshd.certificate.OpenSshCertificateBuilder
import org.apache.sshd.common.config.keys.KeyUtils
import org.apache.sshd.common.config.keys.OpenSshCertificate
import org.apache.sshd.common.config.keys.PublicKeyEntry
import org.apache.sshd.common.signature.BuiltinSignatures
import org.apache.sshd.common.util.OsUtils
import org.apache.sshd.common.util.buffer.ByteArrayBuffer
import org.apache.sshd.common.util.io.PathUtils
import org.apache.sshd.common.util.security.SecurityUtils
import org.bouncycastle.crypto.params.Ed25519PrivateKeyParameters
import org.bouncycastle.jce.provider.BouncyCastleProvider

/** The cryptography of this module: Bouncy Castle, complete. */
public object ClassroomCrypto {
    /**
     * Call once, before the first [PupilService] or [Classroom]. Android's own provider "BC" is a cut-down
     * one without Ed25519; this puts the complete Bouncy Castle in its place, in this process.
     *
     * [home]: a folder of the app. Android has no home folder, and Apache MINA SSHD does not start without one
     * although nothing is ever read from it. Null keeps the one of the system, for tests on a PC.
     */
    @Synchronized
    @JvmOverloads
    public fun install(home: File? = null) {
        if (home != null) {
            val path = home.toPath()
            OsUtils.setAndroid(true)
            OsUtils.setCurrentUser(ANDROID_USER)
            OsUtils.setCurrentWorkingDirectoryResolver { path }
            PathUtils.setUserHomeFolderResolver { path }
        }
        val present = Security.getProvider(BouncyCastleProvider.PROVIDER_NAME)
        if (present is BouncyCastleProvider) return
        val position = Security.getProviders().indexOf(present) + 1
        if (present != null) Security.removeProvider(BouncyCastleProvider.PROVIDER_NAME)
        if (position > 0) Security.insertProviderAt(BouncyCastleProvider(), position) else Security.addProvider(BouncyCastleProvider())
    }

    private const val ANDROID_USER = "guppy"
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

/** The certificate a device shows: [hostKey] signed with the school's key for the device's [name]. */
internal fun hostCertificate(schoolKey: KeyPair, hostKey: PublicKey, name: String): OpenSshCertificate =
    OpenSshCertificateBuilder.hostCertificate().publicKey(hostKey).id(name).principals(listOf(name)).sign(schoolKey)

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
