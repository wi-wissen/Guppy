// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.wi_wissen.goldfish.server

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpsConfigurator
import com.sun.net.httpserver.HttpsServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.nio.file.Files
import java.security.KeyStore
import javax.net.SocketFactory
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext

/** Whatever answers, the module throws a [ServerException] or ignores it. Needs only a JDK. */
class HostileServerTest {
    private val requests = ArrayList<String>()
    private var answer: (HttpExchange) -> Pair<Int, ByteArray> = { 200 to ByteArray(0) }
    private lateinit var server: HttpsServer
    private lateinit var fingerprint: String
    private val sync = ServerSync(DeviceIdentity("abc", "r1-1")) { listOf(FoundServer("x-1", listOf(ADDRESS), setOf("server"))) }
    private val inventory = Inventory("r1", "1")

    @Before
    fun start() {
        val store = File(Files.createTempDirectory("guppy").toFile(), "key.p12")
        val keytool = File(System.getProperty("java.home"), "bin/keytool").path
        check(
            ProcessBuilder(
                keytool, "-genkeypair", "-keystore", store.path, "-storetype", "PKCS12", "-storepass", "example", "-alias", "a",
                "-keyalg", "EC", "-groupname", "secp256r1", "-dname", "CN=x",
            ).redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start().waitFor() == 0,
        )
        val keys = KeyStore.getInstance("PKCS12").apply { store.inputStream().use { load(it, "example".toCharArray()) } }
        fingerprint = sha256(keys.getCertificate("a").encoded)
        val managers = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm()).apply { init(keys, "example".toCharArray()) }
        server = HttpsServer.create(InetSocketAddress(ADDRESS, PORT), 0).apply {
            httpsConfigurator = HttpsConfigurator(SSLContext.getInstance("TLS").apply { init(managers.keyManagers, null, null) })
            createContext("/") { exchange ->
                requests += "${exchange.requestMethod} ${exchange.requestURI} ${exchange.requestHeaders.getFirst("Authorization")}"
                exchange.requestBody.copyTo(OutputStream.nullOutputStream())
                val (status, body) = answer(exchange)
                try {
                    exchange.sendResponseHeaders(status, if (body.isEmpty()) -1 else body.size.toLong())
                    if (body.isNotEmpty()) exchange.responseBody.write(body)
                } catch (_: IOException) {
                    // The tablet hangs up on an answer that is too long.
                }
                exchange.close()
            }
            start()
        }
    }

    @After
    fun stop() = server.stop(0)

    private fun state(pin: String = fingerprint) = ServerState(Pairing(ADDRESS, pin, "x-1", "t".repeat(43)), null, emptyMap())

    private fun answers(vararg bodies: Pair<String, String>) {
        answer = { exchange -> bodies.firstOrNull { exchange.requestURI.path.endsWith(it.first) }?.let { 200 to it.second.toByteArray() } ?: (404 to ByteArray(0)) }
    }

    @Test
    fun anotherCertificateGetsNoRequest() {
        assertEquals(fingerprint, sync.inspect(ADDRESS).fingerprint)
        assertEquals(ServerProblem.WRONG_CERTIFICATE, sync.run(state("0".repeat(64)), null, inventory).problem?.problem)
        assertEquals(ServerProblem.WRONG_CERTIFICATE, problem { SchoolAccount(state("0".repeat(64)).pairing!!).signIn("a", "b".toCharArray()) })
        assertEquals(emptyList<String>(), requests)
    }

    /** On a tablet they choose the network. One connection beside them would go out over mobile data. */
    @Test
    fun everyConnectionIsMadeByTheGivenSockets() {
        var asked = 0
        val none = object : SocketFactory() {
            override fun createSocket(): Socket { asked++; throw IOException("none") }
            override fun createSocket(host: String, port: Int): Socket = createSocket()
            override fun createSocket(host: String, port: Int, from: InetAddress?, fromPort: Int): Socket = createSocket()
            override fun createSocket(host: InetAddress, port: Int): Socket = createSocket()
            override fun createSocket(host: InetAddress, port: Int, from: InetAddress?, fromPort: Int): Socket = createSocket()
        }
        val sync = ServerSync(DeviceIdentity("abc", "r1-1"), Connections(none)) { listOf(FoundServer("x-1", listOf(ADDRESS), setOf("server"))) }
        assertEquals(ServerProblem.UNREACHABLE, problem { sync.inspect(ADDRESS) })
        assertEquals(1, asked)
        assertEquals(ServerProblem.UNREACHABLE, sync.run(state(), null, inventory).problem?.problem)
        assertTrue(asked > 1)
        val before = asked
        assertEquals(ServerProblem.UNREACHABLE, problem { SchoolAccount(state().pairing!!, Connections(none)).signIn("a", "b".toCharArray()) })
        val apps = SchoolApps(state().pairing!!, Connections(none)) { emptyList() }
        assertEquals(ServerProblem.UNREACHABLE, problem { apps.caches() })
        assertEquals(emptyList<AppCache>(), apps.reach(listOf(KnownCache("x-1", ADDRESS, "0".repeat(64), "x")), "x"))
        assertTrue(asked > before)
        assertEquals(emptyList<String>(), requests)
    }

    @Test
    fun namesAreLookedUpWhereTheAppSays() {
        val names = ArrayList<String>()
        val school = Connections(lookup = { names += it; listOf(InetAddress.getByName(ADDRESS)) })
        assertEquals(fingerprint, ServerSync(DeviceIdentity("abc", "r1-1"), school) { emptyList() }.inspect("server.schule.test").fingerprint)
        val pairing = Pairing("server.schule.test", fingerprint, "x-1", "t".repeat(43))
        problem { SchoolAccount(pairing, school).signIn("a", "b".toCharArray()) }
        assertEquals(listOf("server.schule.test", "server.schule.test"), names)
        assertEquals(1, requests.size)
    }

    @Test
    fun oddAnswersAreNoSettings() {
        val report = "report" to "{\"ok\":true,\"updates\":\"2026.12.20.1\"}"
        val bodies = listOf(
            "" to ServerProblem.BAD_ANSWER, "[]" to ServerProblem.BAD_ANSWER, "{\"files\":[]}" to ServerProblem.BAD_ANSWER,
            "[".repeat(100_000) to ServerProblem.BAD_ANSWER, "{\"files\":{\"network\":{\"version\":2}}}" to ServerProblem.NEWER_SETTINGS,
            "{\"files\":{\"network\":{\"version\":1},\"android\":{\"version\":1,\"home\":{\"pages\":[]}}}}" to ServerProblem.NEWER_SETTINGS,
            "{\"files\":{\"network\":{\"version\":1},\"classroom\":{\"version\":1,\"private_key\":\"x\"}}}" to ServerProblem.BAD_SETTINGS,
            "{\"files\":{\"desktop\":{\"version\":1,\"wallpaper\":\"../../x\"}}}" to ServerProblem.BAD_SETTINGS,
            "{\"files\":{\"network\":{\"version\":1,\"wifi\":{\"ssid\":x}}}}" to ServerProblem.BAD_SETTINGS,
            "{\"files\":{\"network\":{\"version\":1},\"admin\":{\"version\":1,\"password_hash\":\"x:y\"}}}" to ServerProblem.BAD_SETTINGS,
            " ".repeat(1024 * 1024 + 1) to ServerProblem.BAD_ANSWER,
        )
        for ((body, expected) in bodies) {
            answers(report, "settings" to body)
            val result = sync.run(state(), null, inventory)
            assertEquals(body.take(60), expected, result.problem?.problem)
            assertNull("a version of Goldfish OS is no channel", result.updates)
            assertNull(result.settings)
            assertNull("asked for again the next time", result.state.etag)
        }
        answers(report, "settings" to "{\"files\":{\"admin\":{\"version\":1,\"password\":\"example\"},\"server\":{},\"device\":{},\"../x\":{},\"android\":{\"version\":1}}}")
        val taken = sync.run(state(), null, inventory).settings!!
        assertEquals(setOf("android.json"), taken.files.keys.map { it.fileName }.toSet())
        assertNull("a plain password is no hash", taken.adminPasswordHash)
    }

    @Test
    fun neverLeavesTheServer() {
        answer = { exchange -> exchange.responseHeaders.add("Location", "https://$ADDRESS:$PORT/other"); 302 to ByteArray(0) }
        assertEquals(ServerProblem.BAD_ANSWER, sync.run(state(), null, inventory).problem?.problem)
        assertEquals(1, requests.size)
        requests.clear()
        for (change in listOf("{\"address\":\"evil/x\",\"fingerprint\":\"${"0".repeat(64)}\"}", "{\"address\":\"127.0.0.1\"}", "{}")) {
            answers("report" to "{\"ok\":true,\"change\":$change}")
            val result = sync.run(state(), null, inventory)
            assertEquals(change, ServerProblem.BAD_ANSWER, result.problem?.problem)
            assertEquals(fingerprint, result.state.pairing?.fingerprint)
        }
    }

    /** It passes on the challenge, but cannot answer it. */
    @Test
    fun aServerWithoutTheKeyLearnsNothing() {
        for (body in listOf("{}", "{\"server_nonce\":\"a\",\"proof\":\"${"0".repeat(64)}\"}")) {
            answers("start" to body)
            assertEquals(ServerProblem.WRONG_KEY, sync.run(ServerState.EMPTY, serverConfig("A".repeat(43) + "="), inventory).problem?.problem)
        }
        assertTrue(requests.all { it == "POST /v1/key/start null" })
    }

    @Test
    fun oddAccountsStayHarmless() {
        val account = SchoolAccount(state().pairing!!)
        fun signIn() = account.signIn("mia", "x".toCharArray())
        answers("signin" to "{}")
        assertEquals(ServerProblem.BAD_ANSWER, problem { signIn() })
        answers(
            "signin" to "{\"session\":\"s\",\"username\":\"mia\\n\\u202e\",\"role\":\"king\"}",
            "drives" to """{"drives":[{"name":"a","share":"../b"},{"share":"a/b"},{"share":"a b#{user}"},{"name":"{user}\n","share":"Fach Ü?"},7,{"name":"x"}]}""",
            "certificate" to """{"certificate":"-oProxyCommand=x","valid_before":"x"}""",
        )
        val session = (signIn() as SignIn.Active).session
        assertEquals(Person("mia", "", Role.OTHER), session.person)
        assertEquals(listOf("(user)" to "smb://127.0.0.7/Fach%20%C3%9C%3F"), session.drives().drives.map { it.name to it.url })
        answers("signin" to "{\"session\":\"s\",\"role\":\"teacher\"}", "certificate" to """{"certificate":"-oProxyCommand=x","valid_before":"x"}""")
        assertEquals(ServerProblem.BAD_ANSWER, problem { (signIn() as SignIn.Active).session.teacherCertificate("k") })
        answer = { 423 to "{\"seconds\":-5}".toByteArray() }
        assertEquals(SignIn.Locked(1), signIn())
    }

    @Test
    fun badAddressesAreUnreachable() {
        for (address in listOf("", "a b", "http://x", "127.0.0.250", "[::1")) assertEquals(address, ServerProblem.UNREACHABLE, problem { sync.inspect(address) })
    }

    @Test
    fun keepsItsState() {
        val state = ServerState(Pairing("a", "0".repeat(64), "n", "t"), "\"e\"", mapOf("network.json" to "h"))
        val read = ServerState.parse(state.toBytes())
        assertEquals("a|n|t|\"e\"|{network.json=h}", listOf(read.pairing!!.address, read.pairing.name, read.pairing.token, read.etag, read.applied).joinToString("|"))
        for (bytes in listOf("", "{}", "x", "{\"address\":\"a\",\"token\":\"t\",\"fingerprint\":\"zz\"}")) assertNull(ServerState.parse(bytes.toByteArray()).pairing)
        // A new server: its ETag is unknown, what is applied is not.
        val moved = state.with(Pairing("b", "1".repeat(64), "", "t"))
        assertNull(moved.etag)
        assertEquals(state.applied, moved.applied)
    }

    private companion object {
        const val ADDRESS = "127.0.0.7"
    }
}
