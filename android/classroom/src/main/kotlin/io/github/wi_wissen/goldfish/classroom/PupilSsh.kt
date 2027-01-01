// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.wi_wissen.goldfish.classroom

import org.apache.sshd.common.SshConstants
import org.apache.sshd.common.config.keys.KeyUtils
import org.apache.sshd.common.config.keys.OpenSshCertificate
import org.apache.sshd.common.keyprovider.HostKeyCertificateProvider
import org.apache.sshd.common.keyprovider.KeyPairProvider
import org.apache.sshd.common.session.Session
import org.apache.sshd.common.session.SessionListener
import org.apache.sshd.common.signature.BuiltinSignatures
import org.apache.sshd.core.CoreModuleProperties
import org.apache.sshd.server.Environment
import org.apache.sshd.server.ExitCallback
import org.apache.sshd.server.SshServer
import org.apache.sshd.server.auth.pubkey.UserAuthPublicKeyFactory
import org.apache.sshd.server.channel.ChannelSession
import org.apache.sshd.server.command.Command
import org.apache.sshd.server.forward.RejectAllForwardingFilter
import org.apache.sshd.server.session.ServerSession
import org.apache.sshd.common.AttributeRepository
import org.slf4j.LoggerFactory
import java.io.InputStream
import java.io.OutputStream
import java.net.Inet6Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.security.KeyPair
import java.security.PublicKey
import java.time.Duration
import java.time.Instant
import java.util.Collections
import java.util.concurrent.ScheduledThreadPoolExecutor
import java.util.concurrent.TimeUnit

/** What a signed-in teacher opened. [close] ends the whole SSH connection. */
internal class Incoming(
    val input: InputStream,
    val output: OutputStream,
    /** The sessions's own number, for the log. */
    val id: Long,
    private val closer: () -> Unit,
) {
    fun close() = closer()
}

/** Each function runs on a thread of its own; when it returns, the connection ends. */
internal interface PupilSshHandler {
    fun control(connection: Incoming)
    fun view(connection: Incoming, mode: ViewMode)
    fun show(connection: Incoming)
}

/**
 * The SSH server of a pupil device: port 47100, the user goldfish-classroom, only Ed25519, only the school's
 * key or a certificate it signed for the principal goldfish-classroom. No shell, no terminal, no forwarding,
 * no subsystem: a session without a command is the control channel, "view watch", "view control" and
 * "view show" are the pictures, everything else is refused.
 */
internal class PupilSsh(private val config: PupilConfig, private val handler: PupilSshHandler) : AutoCloseable {
    private val log = LoggerFactory.getLogger(PupilSsh::class.java)
    private val school: PublicKey = config.schoolKey.publicKey()
    private val hostKey: KeyPair = config.hostKey.keyPair
    private val certificate = checkNotNull(parseCertificate(config.certificate))
    private val timer = ScheduledThreadPoolExecutor(1) { Thread(it, "classroom-ssh-timer").apply { isDaemon = true } }
        .apply { removeOnCancelPolicy = true }
    private val sessions: MutableSet<Session> = Collections.synchronizedSet(LinkedHashSet())
    private val server: SshServer = SshServer.setUpDefaultServer()

    val port: Int get() = server.port

    /** Ends all connections and refuses new ones as long as it is true. */
    @Volatile
    var resting = false
        set(value) {
            field = value
            if (value) synchronized(sessions) { sessions.toList() }.forEach { it.close(true) }
        }

    init {
        server.port = config.port
        server.keyPairProvider = KeyPairProvider.wrap(hostKey)
        server.hostKeyCertificateProvider = HostKeyCertificateProvider { listOf(certificate) }
        server.signatureFactories = listOf(BuiltinSignatures.ed25519_cert, BuiltinSignatures.ed25519)
        server.compressionFactories = listOf(org.apache.sshd.common.compression.BuiltinCompressions.none)
        server.userAuthFactories = listOf(UserAuthPublicKeyFactory.INSTANCE)
        server.passwordAuthenticator = null
        server.keyboardInteractiveAuthenticator = null
        server.hostBasedAuthenticator = null
        server.gssAuthenticator = null
        server.forwardingFilter = RejectAllForwardingFilter.INSTANCE
        server.subsystemFactories = emptyList()
        server.setPublickeyAuthenticator { user, key, session -> accepted(user, key, session) }
        server.setShellFactory { _ -> Relay { handler.control(it) } }
        server.setCommandFactory { _, command ->
            when (command) {
                "view watch" -> Relay { handler.view(it, ViewMode.WATCH) }
                "view control" -> Relay { handler.view(it, ViewMode.CONTROL) }
                "view show" -> Relay { handler.show(it) }
                else -> Relay { throw java.io.IOException("command refused") }
            }
        }
        CoreModuleProperties.AUTH_TIMEOUT.set(server, SIGN_IN)
        CoreModuleProperties.MAX_AUTH_REQUESTS.set(server, 4)
        CoreModuleProperties.MAX_CONCURRENT_CHANNELS.set(server, 1)
        CoreModuleProperties.IDLE_TIMEOUT.set(server, Duration.ZERO)
        CoreModuleProperties.HEARTBEAT_INTERVAL.set(server, Duration.ofSeconds(10))
        CoreModuleProperties.HEARTBEAT_NO_REPLY_MAX.set(server, 3)
        CoreModuleProperties.WINDOW_SIZE.set(server, 256L * 1024)
        // A teacher that takes no data for this long is gone.
        CoreModuleProperties.WAIT_FOR_SPACE_TIMEOUT.set(server, Duration.ofSeconds(20))
        CoreModuleProperties.SERVER_IDENTIFICATION.set(server, "goldfish-classroom")
        CoreModuleProperties.TCP_NODELAY.set(server, true)
        CoreModuleProperties.SOCKET_REUSEADDR.set(server, true)
        server.addSessionListener(Doorkeeper())
    }

    fun start() {
        server.start()
    }

    /** Whether [key] may sign in. The library checks the signature that proves its possession. */
    private fun accepted(user: String?, key: PublicKey?, session: ServerSession): Boolean {
        if (user != SSH_USER) return false
        if (key is OpenSshCertificate) {
            val problem = certificateProblem(key, OpenSshCertificate.Type.USER, school, CERT_PRINCIPAL)
            if (problem != null) {
                log.info("certificate refused: {}", problem)
                return false
            }
            session.setAttribute(VALID_UNTIL, key.validUntil() ?: Instant.MAX)
            return true
        }
        session.setAttribute(VALID_UNTIL, Instant.MAX)
        return key != null && KeyUtils.compareKeys(key, school)
    }

    /** Lets in private addresses only, and not more connections than the limits. */
    private inner class Doorkeeper : SessionListener {
        override fun sessionCreated(session: Session) {
            if (resting) {
                session.close(true)
                return
            }
            val remote = (session.ioSession.remoteAddress as? InetSocketAddress)?.address
            if (config.lanOnly && (remote == null || !isPrivate(remote))) {
                log.info("connection from outside the local network refused")
                session.close(true)
                return
            }
            val surplus = synchronized(sessions) {
                sessions += session
                val waiting = sessions.filterNot { it.isAuthenticated }
                // The oldest that has not signed in makes room: nobody can keep the teacher out by just connecting.
                if (waiting.size > MAX_WAITING) waiting.first() else null
            }
            surplus?.close(true)
        }

        override fun sessionEvent(session: Session, event: SessionListener.Event) {
            if (event != SessionListener.Event.Authenticated) return
            val signedIn = synchronized(sessions) { sessions.count { it.isAuthenticated } }
            if (signedIn > MAX_SIGNED_IN) {
                session.disconnect(SshConstants.SSH2_DISCONNECT_TOO_MANY_CONNECTIONS, "too many connections")
                return
            }
            // The permission of a certificate ends with it, also for a connection that is open.
            val left = Duration.between(Instant.now(), session.getAttribute(VALID_UNTIL) ?: Instant.MAX)
            if (left < Duration.ofDays(30)) {
                val end = timer.schedule({ session.close(true) }, left.toMillis().coerceAtLeast(0), TimeUnit.MILLISECONDS)
                session.addCloseFutureListener { end.cancel(false) }
            }
        }

        override fun sessionClosed(session: Session) {
            sessions -= session
        }
    }

    private inner class Relay(private val run: (Incoming) -> Unit) : Command {
        private lateinit var input: InputStream
        private lateinit var output: OutputStream
        private lateinit var exit: ExitCallback
        private var thread: Thread? = null

        override fun setInputStream(value: InputStream) { input = value }
        override fun setOutputStream(value: OutputStream) { output = value }
        override fun setErrorStream(value: OutputStream) = Unit
        override fun setExitCallback(callback: ExitCallback) { exit = callback }

        override fun start(channel: ChannelSession, environment: Environment) {
            val session = channel.session
            val id = COUNTER.incrementAndGet()
            thread = Thread({
                var status = 1
                try {
                    run(Incoming(input, output, id) { session.close(true) })
                    status = 0
                } catch (error: java.io.IOException) {
                    log.info("connection {} ended: {}", id, error.message ?: error.javaClass.simpleName)
                } catch (error: Exception) {
                    log.warn("connection {} ended", id, error)
                } finally {
                    exit.onExit(status)
                    // After the answer to the client; a graceful close would wait for it.
                    channel.close(false).addListener { session.close(false) }
                }
            }, "classroom-$id").apply { isDaemon = true; start() }
        }

        override fun destroy(channel: ChannelSession) {
            thread?.interrupt()
        }
    }

    override fun close() {
        timer.shutdownNow()
        server.close(true)
    }

    companion object {
        const val SSH_USER = "goldfish-classroom"
        const val MAX_WAITING = 8
        const val MAX_SIGNED_IN = 16
        private val SIGN_IN: Duration = Duration.ofSeconds(20)
        private val VALID_UNTIL = AttributeRepository.AttributeKey<Instant>()
        private val COUNTER = java.util.concurrent.atomic.AtomicLong()

        /** RFC 1918, link-local, unique local (IPv6) and this device itself. */
        fun isPrivate(address: InetAddress): Boolean =
            address.isSiteLocalAddress || address.isLinkLocalAddress || address.isLoopbackAddress ||
                address is Inet6Address && address.address[0].toInt() and 0xfe == 0xfc
    }
}
