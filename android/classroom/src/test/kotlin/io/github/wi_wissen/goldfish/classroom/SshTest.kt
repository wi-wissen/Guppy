// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.wi_wissen.goldfish.classroom

import io.github.wi_wissen.goldfish.config.SchoolKey
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.Timeout
import org.junit.runner.RunWith
import org.junit.runners.Parameterized
import java.io.IOException
import java.net.InetAddress
import java.net.Socket
import java.time.Instant
import java.util.concurrent.TimeUnit
import javax.net.SocketFactory
import kotlin.concurrent.thread

/**
 * The SSH server and client of this module against each other, with the channels of the library and with sockets, as
 * on a tablet. OpenSSH: [OpenSshInteropTest].
 */
@RunWith(Parameterized::class)
class SshTest(@Suppress("unused") private val with: String, private val sockets: SocketFactory?) {
    companion object {
        @JvmStatic
        @Parameterized.Parameters(name = "{0}")
        fun ways() = listOf(arrayOf("channels", null), arrayOf("sockets", SocketFactory.getDefault()))
    }

    @get:Rule
    val limit: Timeout = Timeout.seconds(15)

    private val school = TestKeys.school()
    private val open = ArrayList<AutoCloseable>()

    @After
    fun closeAll() = open.asReversed().forEach(AutoCloseable::close)

    private object Echo : PupilSshHandler {
        private fun echo(connection: Incoming, prefix: String) {
            connection.output.write(prefix.toByteArray())
            connection.output.flush()
            val buffer = ByteArray(1024)
            while (true) {
                val count = connection.input.read(buffer)
                if (count < 0) return
                connection.output.write(buffer, 0, count)
                connection.output.flush()
            }
        }

        override fun control(connection: Incoming) = echo(connection, "control:")
        override fun view(connection: Incoming, mode: ViewMode) = echo(connection, "view ${mode.id}:")
        override fun show(connection: Incoming) = echo(connection, "show:")
    }

    private fun server(name: String = "r204-07", key: SchoolKey = school) =
        PupilSsh(PupilConfig(name, "r204", "07", key, DeviceKey.generate(), "1", port = 0), Echo).also { open += it; it.start() }

    private fun client(permission: TeacherPermission) = TeacherSsh(permission, sockets).also(open::add)

    private fun talk(client: TeacherSsh, server: PupilSsh, command: String?, name: String = "r204-07"): String {
        client.connect(name, InetAddress.getByName("127.0.0.1"), server.port, command).use { connection ->
            connection.output.write("hello\n".toByteArray())
            connection.output.flush()
            val out = StringBuilder()
            while (!out.endsWith("\n")) {
                val char = connection.input.read()
                if (char < 0) break
                out.append(char.toChar())
            }
            return out.toString()
        }
    }

    private fun certificate(
        ca: SchoolKey = school,
        principal: String = CERT_PRINCIPAL,
        until: Instant? = Instant.now().plusSeconds(3600),
        host: Boolean = false,
        option: String? = null,
    ): Pair<DeviceKey, String> {
        val key = DeviceKey.generate()
        val builder = if (host) org.apache.sshd.certificate.OpenSshCertificateBuilder.hostCertificate()
        else org.apache.sshd.certificate.OpenSshCertificateBuilder.userCertificate()
        if (option != null) builder.criticalOption(option, "x")
        val certificate = builder.publicKey(key.keyPair.public).id("anna").principals(listOf(principal))
            .validBefore(until).sign(ca.keyPair())
        return key to org.apache.sshd.common.config.keys.PublicKeyEntry.toString(certificate)
    }

    @Test
    fun `the school key opens every channel`() {
        val server = server()
        val client = client(TeacherPermission.WithSchoolKey(school))
        assertEquals("control:hello\n", talk(client, server, null))
        assertEquals("view watch:hello\n", talk(client, server, "view watch"))
        assertEquals("view control:hello\n", talk(client, server, "view control"))
        assertEquals("show:hello\n", talk(client, server, "view show"))
    }

    @Test
    fun `much in both directions at once, and closing ends a wait`() {
        val connection = client(TeacherPermission.WithSchoolKey(school)).connect("r204-07", InetAddress.getByName("127.0.0.1"), server().port, null)
        val sent = kotlin.random.Random(1).nextBytes(5_000_000)
        assertEquals("control:", String(connection.input.readNBytes(8)))
        val writer = thread { connection.output.write(sent); connection.output.flush() }
        org.junit.Assert.assertArrayEquals(sent, connection.input.readNBytes(sent.size))
        writer.join()
        val reader = java.util.concurrent.CompletableFuture.supplyAsync { runCatching { connection.input.read() }.getOrDefault(-1) }
        Thread.sleep(200)
        connection.close()
        assertEquals(-1, reader.get(5, TimeUnit.SECONDS))
    }

    @Test
    fun `nobody there is an error and no wait`() {
        val port = java.net.ServerSocket(0).use { it.localPort }
        assertThrows(IOException::class.java) {
            client(TeacherPermission.WithSchoolKey(school)).connect("r204-07", InetAddress.getByName("127.0.0.1"), port, null)
        }
    }

    @Test
    fun `any other command is refused`() {
        val server = server()
        val client = client(TeacherPermission.WithSchoolKey(school))
        for (command in listOf("sh", "view", "view all", "view watch; id", "scp -t /")) {
            val answer = try { talk(client, server, command) } catch (_: IOException) { "" }
            assertEquals("", answer)
        }
    }

    @Test
    fun `another school's key is refused`() {
        val client = client(TeacherPermission.WithSchoolKey(TestKeys.school()))
        assertThrows(IOException::class.java) { talk(client, server(), null) }
    }

    @Test
    fun `a device with another name or of another school is not trusted`() {
        val client = client(TeacherPermission.WithSchoolKey(school))
        assertThrows(IOException::class.java) { talk(client, server("r204-08"), null) }
        assertThrows(IOException::class.java) { talk(client, server(key = TestKeys.school()), null) }
    }

    @Test
    fun `a certificate of the school opens the channels until it ends`() {
        val server = server()
        val (key, line) = certificate(until = Instant.now().plusSeconds(8))
        val permission = TeacherPermission.WithCertificate(key, line, school.publicKeyLine())
        val client = client(permission)
        assertEquals("control:hello\n", talk(client, server, null))
        client.connect("r204-07", InetAddress.getByName("127.0.0.1"), server.port, null).use { connection ->
            repeat("control:".length) { connection.input.read() }
            val start = System.nanoTime()
            assertEquals("the device ends the connection", -1, connection.input.read())
            assert(TimeUnit.NANOSECONDS.toSeconds(System.nanoTime() - start) < 12)
        }
        assertThrows(IOException::class.java) { talk(client, server, null) }
    }

    @Test
    fun `certificates that do not fit are refused by both sides`() {
        val server = server()
        val hour = Instant.now().plusSeconds(3600)
        val bad = mapOf(
            "another school" to certificate(ca = TestKeys.school()),
            "another principal" to certificate(principal = "goldfish-power"),
            "expired" to certificate(until = Instant.now().minusSeconds(5)),
            "a host certificate" to certificate(host = true),
            "a critical option" to certificate(option = "force-command"),
        )
        for ((what, pair) in bad) {
            assertThrows(what, IllegalArgumentException::class.java) {
                TeacherPermission.WithCertificate(pair.first, pair.second, school.publicKeyLine())
            }
            assertEquals(what, false, signsIn(server, pair.first, pair.second))
        }
        val (key, good) = certificate(until = hour)
        assertEquals(true, signsIn(server, key, good))
        assertThrows(IllegalArgumentException::class.java) {
            TeacherPermission.WithCertificate(DeviceKey.generate(), good, school.publicKeyLine())
        }
    }

    /** Signs in with a certificate our own client would not even try. */
    private fun signsIn(server: PupilSsh, key: DeviceKey, line: String): Boolean {
        val client = org.apache.sshd.client.SshClient.setUpDefaultClient()
        client.setServerKeyVerifier { _, _, _ -> true }
        client.signatureFactories = listOf(
            // The plain host key first: this client is only about its own certificate.
            org.apache.sshd.common.signature.BuiltinSignatures.ed25519, org.apache.sshd.common.signature.BuiltinSignatures.ed25519_cert,
        )
        client.start()
        try {
            val session = client.connect(PupilSsh.SSH_USER, "127.0.0.1", server.port).verify(5000).session
            session.addPublicKeyIdentity(java.security.KeyPair(parseCertificate(line)!!, key.keyPair.private))
            return try { session.auth().verify(5000); true } catch (error: IOException) { assertTrue(error.toString(), "authentication" in error.toString()); false }
        } finally {
            client.close(true)
        }
    }

    @Test
    fun `idle strangers do not keep the teacher out`() {
        val server = server()
        val strangers = List(40) { Socket("127.0.0.1", server.port) }
        try {
            assertEquals("control:hello\n", talk(client(TeacherPermission.WithSchoolKey(school)), server, null))
        } finally {
            strangers.forEach(Socket::close)
        }
    }

    @Test
    fun `lines that are no keys`() {
        for (line in listOf("", "ssh-ed25519", "ssh-ed25519 AAAA", "ssh-rsa " + "A".repeat(68), "ssh-ed25519 " + "A".repeat(68))) {
            assertNull(line, parsePublicKey(line))
        }
        assertNull(parseCertificate("ssh-ed25519-cert-v01@openssh.com " + "A".repeat(400)))
    }

    @Test
    fun `only private addresses`() {
        for (address in listOf("192.168.1.7", "10.0.0.1", "172.31.0.1", "169.254.1.1", "127.0.0.1", "fe80::1", "fd00::1", "::1")) {
            assertEquals(address, true, PupilSsh.isPrivate(InetAddress.getByName(address)))
        }
        for (address in listOf("8.8.8.8", "172.32.0.1", "2001:db8::1", "100.64.0.1")) {
            assertEquals(address, false, PupilSsh.isPrivate(InetAddress.getByName(address)))
        }
    }
}
