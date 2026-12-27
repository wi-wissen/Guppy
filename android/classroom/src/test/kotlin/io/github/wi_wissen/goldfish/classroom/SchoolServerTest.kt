// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.wi_wissen.goldfish.classroom

import io.github.wi_wissen.goldfish.config.AdminConfig
import io.github.wi_wissen.goldfish.config.ConfigFile
import io.github.wi_wissen.goldfish.config.GoldfishConfig
import org.junit.AfterClass
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.FixMethodOrder
import org.junit.Rule
import org.junit.Test
import org.junit.rules.Timeout
import org.junit.runners.MethodSorters
import java.io.BufferedReader
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Base64

/** The client against the original school server, server/goldfish-server, found through Avahi. */
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
class SchoolServerTest {
    @get:Rule
    val limit: Timeout = Timeout.seconds(40)

    private val tablet = report("tablet1", "r204-07")

    private fun report(id: String, name: String) =
        TabletReport(id, name, "r204", "07", teacher = false, vendor = "Lenovo", model = "Tab M11", version = "0.1.0")

    private fun client(tablet: TabletReport = this.tablet) = SchoolServer(tablet, loopback = true, port = 47110)

    private fun problem(what: ServerException.Code, block: () -> Unit) {
        assertEquals(what, assertThrows(ServerException::class.java) { block() }.code)
    }

    @Test
    fun `1 pairing proves the school's key on both sides`() {
        problem(ServerException.Code.NOT_FOUND) { client().pair(Base64.getEncoder().encodeToString(ByteArray(32))) }
        problem(ServerException.Code.NOT_FOUND) { client().pair(KEY, "r12-02") }
        val new = client().pair(KEY, "r12-01")
        assertEquals(hello["fingerprint"], new.fingerprint)
        assertEquals(hello["code"], new.code)
        assertTrue("$new", new.token !in new.toString())
        pairing = ServerPairing.parse(new.toJson())!!
        assertNull(ServerPairing.parse("{}"))
        val result = client().report(pairing)
        assertEquals(pairing.toJson(), result.pairing.toJson())
        val listed = ask("{}")["devices"] as Map<*, *>
        val mine = listed["tablet1"] as Map<*, *>
        assertEquals(listOf("r204-07", "r204", "07", "Tab M11", "0.1.0", ""), listOf("name", "room", "number", "model", "image_version", "roles").map(mine::get))
    }

    @Test
    fun `2 nothing goes to a server with another certificate`() {
        val other = ServerPairing(pairing.name, pairing.address, "0".repeat(64), pairing.token)
        problem(ServerException.Code.WRONG_SERVER) { client().signIn(other, "konrad.beispiel", "x") }
        problem(ServerException.Code.UNREACHABLE) { client().signIn(ServerPairing("x", "127.0.0.1", pairing.fingerprint, "x", 1), "a", "b") }
        // At another address: found again by the certificate.
        val moved = client().report(ServerPairing("r12-01", "127.0.0.9", pairing.fingerprint, pairing.token, 47110))
        assertTrue(moved.pairing.address.startsWith("127.0.0."))
        problem(ServerException.Code.NOT_PAIRED) { client().report(ServerPairing("r12-01", "127.0.0.1", pairing.fingerprint, "wrong")) }
    }

    @Test
    fun `3 an announced change is followed only to the right server`() {
        ask("""{"change":{"address":"127.0.0.1","fingerprint":"${"1".repeat(64)}"}}""")
        val stays = client().report(pairing)
        assertEquals(pairing.fingerprint, stays.pairing.fingerprint)
        assertEquals(ServerException.Code.WRONG_SERVER, stays.changeProblem?.code)
        ask("""{"change":{}}""")
        assertNull(client().report(pairing).changeProblem)
    }

    @Test
    fun `4 settings come once, checked, and only what changed`() {
        assertEquals(SettingsResult.NotDistributed, client().settings(pairing))
        val picture = Pictures.encode(IntArray(64 * 64) { it }, 64, 64, 80)
        File(folder, "picture.jpg").writeBytes(picture)
        ask(
            Json.write(mapOf(
                "distribute" to true, "wallpaper" to "$folder/picture.jpg",
                "settings" to mapOf(
                    "network" to mapOf("version" to 1, "wifi" to mapOf("ssid" to "Schule", "password" to "geheimgeheim")),
                    "desktop" to mapOf("version" to 1, "wallpaper" to "x.jpg", "bookmarks" to listOf(mapOf("title" to "Übung", "url" to "https://example.org"))),
                ),
            )),
        )
        val first = client().settings(pairing) as SettingsResult.Changed
        assertEquals(setOf(ConfigFile.NETWORK, ConfigFile.DESKTOP, ConfigFile.CLASSROOM, ConfigFile.ADMIN), first.files.keys)
        assertArrayEquals(picture, first.wallpaper)
        val admin = GoldfishConfig.parse(ConfigFile.ADMIN, first.files.getValue(ConfigFile.ADMIN)).getOrNull()
        assertTrue((admin as AdminConfig.Hashes).passwordHash.startsWith("$6$"))
        assertTrue("no secret in the state", "geheim" !in first.state && "OPENSSH" !in first.state)
        assertEquals(SettingsResult.Unchanged, client().settings(pairing, first.state))
        ask("""{"settings":{"netdrives":{"version":1,"services":[{"name":"Cloud","drives":[{"name":"Dateien","url":"davs://cloud.example.org/{user}"}]}]}}}""")
        val second = client().settings(pairing, first.state) as SettingsResult.Changed
        assertEquals(setOf(ConfigFile.NETDRIVES), second.files.keys)
        assertNull(second.wallpaper)
        // Damaged: nothing is applied, and the sentence names the file.
        ask("""{"settings":{"netdrives":{"version":1,"services":[{"name":"Cloud","drives":[{"name":"x","url":"file:///etc"}]}]}}}""")
        val error = assertThrows(ServerException::class.java) { client().settings(pairing, second.state) }
        assertTrue(error.de, error.code == ServerException.Code.BAD_ANSWER && "netdrives.json" in error.de)
    }

    @Test
    fun `5 a teacher signs in and gets the classroom until midnight`() {
        val client = client()
        val first = passwords.getValue("konrad.beispiel")
        val due = client.signIn(pairing, "konrad.beispiel", first) as SignInResult.PasswordDue
        problem(ServerException.Code.REFUSED) { client.classroomPermission(pairing, due.session, school.publicKeyLine()) }
        val weak = assertThrows(ServerException::class.java) { client.setPassword(pairing, due.session, "kurz") }
        assertTrue(weak.de, weak.de.isNotEmpty())
        val session = client.setPassword(pairing, due.session, "ein langes Passwort 1")
        assertEquals(PersonRole.TEACHER, session.role)
        assertTrue(session.drives.toString(), ServerDrive("Persönlicher Ordner", "konrad.beispiel") in session.drives)
        assertTrue("$session", session.token !in session.toString())
        val again = client.signIn(pairing, "konrad.beispiel", "ein langes Passwort 1") as SignInResult.SignedIn
        val permission = client.classroomPermission(pairing, again.session, school.publicKeyLine())
        val midnight = LocalDate.now().plusDays(1).atStartOfDay(ZoneId.systemDefault()).toInstant()
        assertEquals(midnight, permission.validUntil)
        assertTrue(permission.validUntil > Instant.now())
        // It opens a tablet of the school …
        val device = FakeDevice()
        PupilService(pupilConfig(school, "s1-07"), device, Pictures, loopback = true).use { pupil ->
            pupil.start()
            TeacherSsh(permission).use { ssh -> ssh.connect("s1-07", java.net.InetAddress.getByName("127.0.0.1"), pupil.port, null).close() }
        }
        // … and fits no other school.
        problem(ServerException.Code.BAD_ANSWER) { client.classroomPermission(pairing, again.session, TestKeys.school().publicKeyLine()) }
        client.signOut(pairing, again.session)
        problem(ServerException.Code.SIGNED_OUT) { client.classroomPermission(pairing, again.session, school.publicKeyLine()) }
    }

    @Test
    fun `6 a pupil gets no classroom, and wrong passwords lock`() {
        val client = client()
        val due = client.signIn(pairing, "paula.beispiel", passwords.getValue("paula.beispiel")) as SignInResult.PasswordDue
        val session = client.setPassword(pairing, due.session, "ein langes Passwort 2")
        assertEquals(PersonRole.PUPIL, session.role)
        problem(ServerException.Code.REFUSED) { client.classroomPermission(pairing, session, school.publicKeyLine()) }
        assertEquals(SignInResult.Wrong, client.signIn(pairing, "nobody", "x"))
        var last: SignInResult = SignInResult.Wrong
        repeat(5) { if (last == SignInResult.Wrong) last = client.signIn(pairing, "paula.beispiel", "falsch") }
        assertTrue("$last", (last as SignInResult.Locked).seconds in 200..301)
    }

    companion object {
        private val KEY = Base64.getEncoder().encodeToString(DeviceKey.generate().seed)
        private lateinit var folder: File
        private lateinit var server: Process
        private lateinit var lines: BufferedReader
        private lateinit var hello: Map<*, *>
        private lateinit var pairing: ServerPairing
        private lateinit var school: io.github.wi_wissen.goldfish.config.SchoolKey
        private var announcement: Process? = null
        private val passwords: Map<String, String> by lazy { (hello["passwords"] as Map<*, *>).entries.associate { "${it.key}" to "${it.value}" } }

        private fun ask(line: String): Map<*, *> {
            server.outputStream.write((line + "\n").toByteArray())
            server.outputStream.flush()
            return Json.parse(lines.readLine()) as Map<*, *>
        }

        @BeforeClass
        @JvmStatic
        fun start() {
            Goldfish.need()
            Goldfish.need(Goldfish.has("avahi-publish") && Goldfish.has("openssl") && Goldfish.has("ssh-keygen"), "avahi-utils, openssl, OpenSSH")
            folder = Goldfish.folder()
            val pem = TestKeys.pem()
            school = TestKeys.school(pem)
            File(folder, "school").writeText(pem)
            server = Goldfish.script("server_peer.py", folder.path, "$folder/school", KEY)
                .redirectError(File(folder, "server.log")).start()
            lines = server.inputStream.bufferedReader()
            val line = lines.readLine()
            hello = Json.parse(checkNotNull(line) { File(folder, "server.log").readText() }) as Map<*, *>
            announcement = ProcessBuilder("avahi-publish", "-s", "goldfish on r12-01", "_goldfish-server._tcp", "47110", "v=1", "name=r12-01", "roles=server", "room=r12").start()
        }

        @AfterClass
        @JvmStatic
        fun stop() {
            announcement?.destroy()
            if (::server.isInitialized) server.destroy()
            if (::folder.isInitialized) folder.deleteRecursively()
        }
    }
}
