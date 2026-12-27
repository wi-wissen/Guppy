// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.wi_wissen.goldfish.classroom

import io.github.wi_wissen.goldfish.config.SchoolKey
import org.apache.sshd.client.ClientBuilder
import org.apache.sshd.client.SshClient
import org.apache.sshd.client.channel.ClientChannel
import org.apache.sshd.client.config.hosts.HostConfigEntry
import org.apache.sshd.client.config.hosts.HostConfigEntryResolver
import org.apache.sshd.client.future.ConnectFuture
import org.apache.sshd.client.keyverifier.ServerKeyVerifier
import org.apache.sshd.client.auth.pubkey.UserAuthPublicKeyFactory
import org.apache.sshd.client.session.ClientSession
import org.apache.sshd.common.AttributeRepository
import org.apache.sshd.common.config.keys.FilePasswordProvider
import org.apache.sshd.common.config.keys.OpenSshCertificate
import org.apache.sshd.common.keyprovider.KeyIdentityProvider
import org.apache.sshd.common.signature.BuiltinSignatures
import org.apache.sshd.core.CoreModuleProperties
import org.apache.sshd.server.forward.RejectAllForwardingFilter
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.Inet6Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.SocketAddress
import java.security.KeyPair
import java.security.PublicKey
import java.time.Duration
import java.time.Instant
import javax.net.SocketFactory

/** What a teacher tablet signs in with at the devices. */
public sealed interface TeacherPermission {
    /** A fixed teacher tablet ("role": "teacher"). */
    public class WithSchoolKey(internal val schoolKey: SchoolKey) : TeacherPermission

    /**
     * After the sign-in at the school server: a key of this tablet and the certificate the server signed for it.
     * Throws IllegalArgumentException for a certificate that does not fit the key or the school, or has expired.
     */
    public class WithCertificate(internal val key: DeviceKey, certificate: String, schoolPublicKey: String) : TeacherPermission {
        internal val school: PublicKey = requireNotNull(parsePublicKey(schoolPublicKey)) { "not an Ed25519 public key" }
        internal val certificate: OpenSshCertificate = requireNotNull(parseCertificate(certificate)) { "not a certificate" }

        /** The end of the permission: midnight. */
        public val validUntil: Instant

        init {
            val problem = certificateProblem(this.certificate, OpenSshCertificate.Type.USER, school, CERT_PRINCIPAL)
            require(problem == null) { "the certificate: $problem" }
            require(org.apache.sshd.common.config.keys.KeyUtils.compareKeys(this.certificate.certPubKey, key.keyPair.public)) {
                "the certificate is for another key"
            }
            validUntil = requireNotNull(this.certificate.validUntil()) { "the certificate has no end" }
        }
    }
}

/** An SSH connection to a device with one channel. */
internal class Outgoing(private val session: ClientSession, private val channel: ClientChannel) : AutoCloseable {
    val input: InputStream = channel.invertedOut
    val output: OutputStream = channel.invertedIn
    val closed: Boolean get() = !channel.isOpen

    override fun close() {
        channel.close(true)
        session.close(true)
    }
}

/**
 * The SSH client of a teacher tablet, for all devices. A device must show a host certificate for its name,
 * signed with the school's key. [sockets] make the connections, if something has to be done to them first.
 */
internal class TeacherSsh(permission: TeacherPermission, sockets: SocketFactory? = null) : AutoCloseable {
    private val identity: KeyPair
    private val school: PublicKey
    private val client: SshClient = ClientBuilder.builder().factory { NamingClient() }.build() as SshClient

    init {
        ClassroomCrypto.install()
        when (permission) {
            is TeacherPermission.WithSchoolKey -> {
                identity = permission.schoolKey.keyPair()
                school = identity.public
            }
            is TeacherPermission.WithCertificate -> {
                identity = KeyPair(permission.certificate, permission.key.keyPair.private)
                school = permission.school
            }
        }
        sockets?.let { client.ioServiceFactoryFactory = SocketServiceFactoryFactory(it) }
        client.hostConfigEntryResolver = HostConfigEntryResolver.EMPTY
        client.keyIdentityProvider = KeyIdentityProvider.EMPTY_KEYS_PROVIDER
        client.filePasswordProvider = FilePasswordProvider.EMPTY
        client.agentFactory = null
        client.forwardingFilter = RejectAllForwardingFilter.INSTANCE
        client.signatureFactories = listOf(BuiltinSignatures.ed25519_cert, BuiltinSignatures.ed25519)
        client.compressionFactories = listOf(org.apache.sshd.common.compression.BuiltinCompressions.none)
        client.userAuthFactories = listOf(UserAuthPublicKeyFactory.INSTANCE)
        client.serverKeyVerifier = ServerKeyVerifier { session, _, key -> trusted(session, key) }
        CoreModuleProperties.ABORT_ON_INVALID_CERTIFICATE.set(client, true)
        CoreModuleProperties.AUTH_TIMEOUT.set(client, TIMEOUT)
        CoreModuleProperties.IO_CONNECT_TIMEOUT.set(client, TIMEOUT)
        CoreModuleProperties.IDLE_TIMEOUT.set(client, Duration.ZERO)
        CoreModuleProperties.HEARTBEAT_INTERVAL.set(client, Duration.ofSeconds(5))
        CoreModuleProperties.HEARTBEAT_NO_REPLY_MAX.set(client, 3)
        CoreModuleProperties.WINDOW_SIZE.set(client, 1024L * 1024)
        CoreModuleProperties.WAIT_FOR_SPACE_TIMEOUT.set(client, Duration.ofSeconds(20))
        CoreModuleProperties.CLIENT_IDENTIFICATION.set(client, "goldfish-classroom")
        CoreModuleProperties.TCP_NODELAY.set(client, true)
        client.start()
    }

    private fun trusted(session: ClientSession, key: PublicKey?): Boolean {
        val name = (session.connectAddress as? InetSocketAddress)?.hostString ?: return false
        return key is OpenSshCertificate &&
            certificateProblem(key, OpenSshCertificate.Type.HOST, school, name) == null
    }

    /** Connects to the device [name] at [address]; blocks up to about 15 seconds. [command] null: the control channel. */
    fun connect(name: String, address: InetAddress, port: Int, command: String?): Outgoing {
        val context = AttributeRepository.ofKeyValuePair(DEVICE, named(name, address, port))
        val session = client.connect(PupilSsh.SSH_USER, address.hostAddress, port, context).verify(TIMEOUT).session
        try {
            session.addPublicKeyIdentity(identity)
            session.auth().verify(TIMEOUT)
            val channel = if (command == null) {
                session.createShellChannel().apply { isUsePty = false; isAgentForwarding = false }
            } else {
                session.createExecChannel(command)
            }
            channel.open().verify(TIMEOUT)
            return Outgoing(session, channel)
        } catch (error: Exception) {
            session.close(true)
            throw error as? IOException ?: IOException(error)
        }
    }

    override fun close() {
        client.close(true)
    }

    /**
     * The library looks host names up again. This one connects to the address it is given, which carries the
     * device's name, so that the certificate is checked against the name (what HostKeyAlias does for ssh).
     */
    private class NamingClient : SshClient() {
        override fun doConnect(
            username: String?, targetAddress: SocketAddress?, context: AttributeRepository?, localAddress: SocketAddress?,
            identities: KeyIdentityProvider?, hostConfig: HostConfigEntry?,
        ): ConnectFuture =
            super.doConnect(username, context!!.getAttribute(DEVICE)!!, context, localAddress, identities, hostConfig)
    }

    companion object {
        private val DEVICE = AttributeRepository.AttributeKey<InetSocketAddress>()
        private val TIMEOUT: Duration = Duration.ofSeconds(5)

        /**
         * [address] with the device's name as its host name, without any lookup.
         */
        fun named(name: String, address: InetAddress, port: Int): InetSocketAddress {
            val named = if (address is Inet6Address) {
                Inet6Address.getByAddress(name, address.address, address.scopeId)
            } else {
                InetAddress.getByAddress(name, address.address)
            }
            return InetSocketAddress(named, port)
        }
    }
}
