// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.wi_wissen.goldfish.server

import io.github.wi_wissen.goldfish.config.ClassroomConfig
import io.github.wi_wissen.goldfish.config.ConfigFile
import io.github.wi_wissen.goldfish.config.CryptHash
import io.github.wi_wissen.goldfish.config.GoldfishConfig
import io.github.wi_wissen.goldfish.config.NetworkConfig
import io.github.wi_wissen.goldfish.config.ServerConfig
import io.github.wi_wissen.goldfish.config.UpdateProgress
import io.github.wi_wissen.goldfish.config.Versions
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Base64
import kotlin.random.Random

internal fun problem(work: () -> Unit): ServerProblem = assertThrows(ServerException::class.java) { work() }.problem

internal fun serverConfig(key: String, server: String? = null): ServerConfig = GoldfishConfig.parse(
    "server.json", """{"version": 1, "key": "$key"${server?.let { ", \"server\": \"$it\"" }.orEmpty()}}""".toByteArray(),
).getOrNull() as ServerConfig

/** Against the original code of goldfish-os. */
class SchoolServerTest {
    @get:Rule
    val temporary = TemporaryFolder()

    private val key = Base64.getEncoder().encodeToString(Random.nextBytes(32))
    private val device = DeviceIdentity("abc123", "r204-07")
    private val inventory = Inventory("r204", "07", model = "SM-X210", serial = "R52", version = "Guppy 0.1.0",
        versions = Versions("Guppy 0.1.0", UpdateProgress.CURRENT, "14", LocalDate.parse("2026-11-05"), UpdateProgress.WAITING, LocalDate.parse("2026-12-30")), ipAddresses = listOf("10.0.0.5"))
    private val servers = ArrayList<FoundServer>()
    private val sync = ServerSync(device) { servers }

    @Before
    fun original() = SchoolServerProcess.assumeAvailable()

    private fun password(server: SchoolServerProcess) = server.mainPassword.toCharArray()

    private fun paired(server: SchoolServerProcess) = sync.pair(ServerState.EMPTY, sync.inspect(server.address), password(server))

    @Test
    fun pairsByHandWithTheComparedCertificate() {
        SchoolServerProcess().use { server ->
            val peer = sync.inspect(" ${server.address} ")
            assertEquals(server.fingerprint, peer.fingerprint)
            assertEquals(server.code, peer.code)
            for (wrong in listOf("wrong", server.adminPassword)) {
                assertEquals(ServerProblem.WRONG_PASSWORD, problem { sync.pair(ServerState.EMPTY, peer, wrong.toCharArray()) })
            }
            val typed = password(server)
            val state = sync.pair(ServerState.EMPTY, peer, typed)
            assertTrue(typed.all { it == '\u0000' })
            assertEquals("r12-01", state.pairing?.name)
            assertEquals(server.code, state.pairing?.code)

            // Another certificate than the one whose code was compared:
            val other = Peer(server.address, "0".repeat(64))
            assertEquals(ServerProblem.WRONG_CERTIFICATE, problem { sync.pair(ServerState.EMPTY, other, password(server)) })

            val kept = ServerState.parse(state.toBytes())
            val result = sync.run(kept, null, inventory)
            assertNull(result.problem)
            assertEquals("stable", result.updates)
            assertNull("the server hands out nothing yet", result.settings)
            val listed = File(server.directory, "state/devices.json").readText()
            for (text in listOf("r204-07", "SM-X210", "Guppy 0.1.0", "10.0.0.5")) assertTrue(text, text in listed)
            assertFalse(state.pairing!!.token in listed)
            assertFalse(state.pairing.token in state.toString() + result.state + state.pairing)
        }
    }

    /** The server drops what does not have exactly the form it expects, so every field has to arrive as it was sent. */
    @Test
    fun theInventoryKeepsBothVersions() {
        SchoolServerProcess().use { server ->
            val state = paired(server)
            val installing = Versions("Guppy 0.1.0", UpdateProgress.LOADING, "8.1.0", LocalDate.parse("2026-01-05"), UpdateProgress.INSTALLING,
                LocalDate.parse("2026-12-30"), LocalDate.parse("2026-02-02"))
            val quiet = Versions("Guppy 0.1.0", UpdateProgress.WAITING, "17", androidProgress = UpdateProgress.CURRENT, supportEnd = LocalDate.parse("2029-06-10"))
            for (versions in listOf(inventory.versions, installing, quiet)) {
                assertNull(sync.run(state, null, inventory.copy(versions = versions)).problem)
                val devices = requireNotNull(parseObject(File(server.directory, "state/devices.json").readBytes()))
                val kept = devices.values.map { (it as JsonObject)["inventory"] as JsonObject }.single { it.text("name") == "r204-07" }
                assertEquals(versions.toMap(), kept.keys.filter { it in installing.toMap() }.associateWith { kept.text(it) })
            }
        }
    }

    @Test
    fun manyWrongPasswordsAreRefused() {
        SchoolServerProcess().use { server ->
            val peer = sync.inspect(server.address)
            repeat(5) { assertEquals(ServerProblem.WRONG_PASSWORD, problem { sync.pair(ServerState.EMPTY, peer, "x".toCharArray()) }) }
            assertEquals(ServerProblem.TOO_MANY_ATTEMPTS, problem { sync.pair(ServerState.EMPTY, peer, password(server)) })
        }
    }

    @Test
    fun pairsWithTheKeyOfTheSchool() {
        assertEquals(ServerProblem.NOT_FOUND, sync.run(ServerState.EMPTY, serverConfig(key), inventory).problem?.problem)
        SchoolServerProcess(pairingKey = key).use { server ->
            servers += FoundServer("r12-02", listOf("127.0.0.9"), setOf("cache"))
            servers += server.found.copy(addresses = listOf("127.0.0.8", server.address))
            assertEquals(ServerProblem.NOT_FOUND, sync.run(ServerState.EMPTY, serverConfig(key, "r99-01"), inventory).problem?.problem)
            val wrong = Base64.getEncoder().encodeToString(ByteArray(32))
            assertEquals(ServerProblem.WRONG_KEY, sync.run(ServerState.EMPTY, serverConfig(wrong), inventory).problem?.problem)

            val result = sync.run(ServerState.EMPTY, serverConfig(key, "r12-01"), inventory)
            assertNull(result.problem)
            assertEquals(server.fingerprint, result.state.pairing?.fingerprint)
            assertEquals("without a key and a pairing nothing happens", null, sync.run(ServerState.EMPTY, null, inventory).problem)

            // The certificate is only the server's if the key proof was bound to it; a second server with the key: neither.
            SchoolServerProcess("127.0.0.2", key, name = "r12-09").use { second ->
                servers += second.found
                assertEquals(ServerProblem.TWO_SERVERS, sync.run(ServerState.EMPTY, serverConfig(key), inventory).problem?.problem)
            }
        }
    }

    @Test
    fun aServerWithoutTheKeyIsNotTheSchools() {
        SchoolServerProcess().use { server ->
            servers += server.found
            assertEquals(ServerProblem.WRONG_KEY, sync.run(ServerState.EMPTY, serverConfig(key), inventory).problem?.problem)
        }
    }

    @Test
    fun takesOverChangedSettingsOnly() {
        SchoolServerProcess(schoolKey = SchoolServerProcess.schoolKey(temporary.root)).use { server ->
            var state = paired(server)
            server.config("network.json", """{"version":1,"wifi":{"ssid":"Schüler \"A\"","hidden":false}}""")
            server.config("apps.json", """{"version":1,"add":["org.gnome.Calculator"]}""")
            server.config("rooms.json", """{"version":1,"rooms":[{"name":"r1"}]}""")
            File(server.directory, "wifi").writeText("[wifi-security]\npsk=example\\sWLAN 1\n")
            assertNull(sync.run(state, null, inventory).settings)

            server.state("settings.json", """{"distribute":true,"updates":{"updates":"stable","rooms":{"r204":"testing"}}}""")
            val first = sync.run(state, null, inventory)
            assertNull(first.problem)
            assertEquals("testing", first.updates)
            val update = first.settings!!
            assertTrue(CryptHash.verify(server.adminPassword, update.adminPasswordHash!!))
            assertTrue(CryptHash.verify(server.mainPassword, update.mainPasswordHash!!))
            for (secret in listOf(update.adminPasswordHash, update.mainPasswordHash)) assertFalse(secret in update.toString())
            // Not what tablets do not have.
            assertEquals(setOf(ConfigFile.NETWORK, ConfigFile.CLASSROOM), update.files.keys)
            val network = GoldfishConfig.parse(ConfigFile.NETWORK, update.files.getValue(ConfigFile.NETWORK)).getOrNull() as NetworkConfig
            // The school's key comes locked, never usable.
            val classroom = GoldfishConfig.parse(ConfigFile.CLASSROOM, update.files.getValue(ConfigFile.CLASSROOM)).getOrNull() as ClassroomConfig
            assertEquals(File(temporary.root, "school.pub").readText().split(" ").take(2).joinToString(" "), classroom.publicKey.line)
            assertNull(classroom.privateKey)
            assertEquals(classroom.publicKey, classroom.lockedKey?.public)
            assertEquals("Schüler \"A\"" to "example WLAN 1", network.wifi?.ssid to network.wifi?.password)

            // Not applied: offered again. Applied: nothing more is transferred.
            assertEquals(update.files.keys, sync.run(first.state, null, inventory).settings?.files?.keys)
            state = ServerState.parse(first.state.applied(update).toBytes())
            assertNull(sync.run(state, null, inventory).settings)

            val picture = byteArrayOf(-1, -40, -1, -32) + Random.nextBytes(50_000)
            File(server.directory, "config/wallpaper.jpg").writeBytes(picture)
            server.config("desktop.json", """{"version":1,"wallpaper":"own.jpg"}""")
            val second = sync.run(state, null, inventory).settings!!
            assertNull("the same password is not offered again", second.adminPasswordHash)
            assertNull(second.mainPasswordHash)
            assertEquals(setOf(ConfigFile.DESKTOP), second.files.keys)
            assertArrayEquals(picture, second.wallpaper)
            state = state.applied(second)

            // Only the picture is new.
            File(server.directory, "config/wallpaper.jpg").writeBytes(picture + 1)
            val third = sync.run(state, null, inventory).settings!!
            assertEquals(setOf(ConfigFile.DESKTOP), third.files.keys)
            assertEquals(picture.size + 1, third.wallpaper?.size)

            File(server.directory, "config/wallpaper.jpg").writeText("no picture")
            val broken = sync.run(state, null, inventory)
            assertEquals(ServerProblem.BAD_SETTINGS, broken.problem?.problem)
            assertNull(broken.settings)
        }
    }

    @Test
    fun takesOverChangedPasswordsEachForItself() {
        SchoolServerProcess().use { server ->
            server.state("settings.json", """{"distribute":true}""")
            fun shadow(admin: String, main: String) =
                File(server.directory, "shadow").writeText("admin:$admin:1:0:99999:7:::\nroot:$main:1:0:99999:7:::\n")
            val main = File(server.directory, "shadow").readLines().single { it.startsWith("root:") }.split(":")[1]
            val first = sync.run(paired(server), null, inventory)
            val state = first.state.applied(first.settings!!)

            shadow(YESCRYPT, main)
            val changed = sync.run(state, null, inventory).settings!!
            assertTrue(changed.files.isEmpty())
            assertTrue(CryptHash.verify("geheim-für-alle", changed.adminPasswordHash!!))
            assertNull(changed.mainPasswordHash)
            assertEquals("not applied: offered again", YESCRYPT, sync.run(state, null, inventory).settings?.adminPasswordHash)

            // A kind the tablet cannot check: it keeps the password it has, everything else goes on.
            shadow("\$2b\$12\$" + "a".repeat(53), YESCRYPT)
            server.config("network.json", """{"version":1}""")
            val unknown = sync.run(state.applied(changed), null, inventory)
            assertNull(unknown.problem)
            assertNull(unknown.settings!!.adminPasswordHash)
            assertEquals("the other password is new all the same", YESCRYPT, unknown.settings.mainPasswordHash)
            assertEquals(setOf(ConfigFile.NETWORK), unknown.settings.files.keys)
            val kept = ServerState.parse(unknown.state.applied(unknown.settings).toBytes())
            assertTrue(kept.keepsOldPassword)
            assertFalse(state.applied(changed).keepsOldPassword)

            shadow(YESCRYPT, YESCRYPT)
            val back = sync.run(kept, null, inventory)
            assertEquals(YESCRYPT, back.settings?.adminPasswordHash)
            assertFalse(back.state.applied(back.settings!!).keepsOldPassword)

            shadow(YESCRYPT, "\$2b\$12\$" + "a".repeat(53))
            val other = sync.run(back.state.applied(back.settings), null, inventory)
            assertNull(other.settings!!.mainPasswordHash)
            assertTrue(other.state.applied(other.settings).keepsOldPassword)
        }
    }

    /** The certificate of a pupil tablet: for the name it reported, and only for one tablet at a time. */
    @Test
    fun signsTheKeyOfATabletForItsName() {
        fun shown(text: String): String {
            val file = File(temporary.root, "host-cert.pub").apply { writeText(text) }
            return ProcessBuilder("ssh-keygen", "-L", "-f", file.path).start().inputStream.bufferedReader().readText()
        }
        val own = File(temporary.root, "own")
        check(ProcessBuilder("ssh-keygen", "-q", "-t", "ed25519", "-N", "", "-f", own.path).start().waitFor() == 0)
        val public = File("${own.path}.pub").readText().split(" ").take(2).joinToString(" ")
        val school = SchoolServerProcess.schoolKey(temporary.root)
        SchoolServerProcess(schoolKey = school).use { server ->
            // Nothing was reported yet: the tablet does so and asks again.
            val state = paired(server)
            val first = shown(sync.hostCertificate(state, public, inventory))
            assertTrue(first, "host certificate" in first && "r204-07" in first && "Valid: forever" in first)

            // Renamed: only the report makes the new name known.
            val renamed = ServerSync(DeviceIdentity("abc123", "r204-08")) { servers }
            assertTrue("r204-07" in shown(renamed.hostCertificate(state, public, inventory)))
            val reported = renamed.run(state, null, Inventory("r204", "08"))
            assertNull(reported.problem)
            assertTrue("r204-08" in shown(renamed.hostCertificate(reported.state, public, Inventory("r204", "08"))))

            val second = ServerSync(DeviceIdentity("def456", "r204-08")) { servers }
            val twin = second.pair(ServerState.EMPTY, second.inspect(server.address), password(server))
            assertEquals(ServerProblem.NAME_TAKEN, problem { second.hostCertificate(twin, public, Inventory("r204", "08")) })

            assertEquals(ServerProblem.BAD_ANSWER, problem { sync.hostCertificate(state, "ssh-ed25519 AAAA", inventory) })
            assertEquals(ServerProblem.NOT_PAIRED, problem { sync.hostCertificate(ServerState.EMPTY, public, inventory) })
            val stranger = ServerState(Pairing(server.address, server.fingerprint, "", "x".repeat(43)), null, emptyMap())
            assertEquals(ServerProblem.NOT_PAIRED, problem { sync.hostCertificate(stranger, public, inventory) })
            File(server.directory, "config/classroom.json").delete()
            assertEquals(ServerProblem.NO_SCHOOL_KEY, problem { sync.hostCertificate(state, public, inventory) })
        }
    }

    @Test
    fun findsTheServerAtItsNewAddress() {
        val directory = temporary.newFolder()
        val state = SchoolServerProcess(directory = directory).use(::paired)
        assertEquals(ServerProblem.UNREACHABLE, sync.run(state, null, inventory).problem?.problem)
        // Somebody else at the old address, the same server at another one.
        SchoolServerProcess(name = "r1-1").use { stranger ->
            servers += stranger.found
            assertEquals(ServerProblem.WRONG_CERTIFICATE, sync.run(state, null, inventory).problem?.problem)
            SchoolServerProcess("127.0.0.2", directory = directory).use { server ->
                servers += server.found
                val result = sync.run(state, null, inventory)
                assertNull(result.problem)
                assertEquals("127.0.0.2", result.state.pairing?.address)
            }
            assertFalse("the token never reached the stranger", "/v1/report" in stranger.log)
        }
    }

    @Test
    fun followsAnAnnouncedServerThatKnowsThisTablet() {
        SchoolServerProcess().use { old ->
            SchoolServerProcess("127.0.0.2", name = "r12-09").use { new ->
                val state = paired(old)
                fun announce(address: String, fingerprint: String) =
                    old.state("change.json", """{"address":"$address","fingerprint":"$fingerprint"}""")

                announce(new.address, new.fingerprint)
                val refused = sync.run(state, null, inventory)
                assertEquals("it does not know the token", ServerProblem.NOT_PAIRED, refused.problem?.problem)
                assertEquals(old.fingerprint, refused.state.pairing?.fingerprint)

                announce(new.address, "1".repeat(64))
                assertEquals(ServerProblem.WRONG_CERTIFICATE, sync.run(state, null, inventory).problem?.problem)
            }
            // With the backup of the old one.
            val restored = temporary.newFolder().apply { File(this, "state").mkdir() }
            File(old.directory, "state/devices.json").copyTo(File(restored, "state/devices.json"))
            SchoolServerProcess("127.0.0.2", name = "r12-09", directory = restored).use { new ->
                old.state("change.json", """{"address":"127.0.0.2","fingerprint":"${new.fingerprint}"}""")
                val result = sync.run(paired(old).let { state ->
                    File(old.directory, "state/devices.json").copyTo(File(restored, "state/devices.json"), overwrite = true)
                    state
                }, null, inventory)
                // The running server read its devices at the start: it accepts only what the backup held then.
                assertEquals(ServerProblem.NOT_PAIRED, result.problem?.problem)
            }
            val state = paired(old)
            File(old.directory, "state/devices.json").copyTo(File(restored, "state/devices.json"), overwrite = true)
            SchoolServerProcess("127.0.0.2", name = "r12-09", directory = restored).use { new ->
                val result = sync.run(state, null, inventory)
                assertNull(result.problem)
                assertEquals(new.fingerprint, result.state.pairing?.fingerprint)
                assertEquals("r12-09", result.state.pairing?.name)
                assertNull(sync.run(result.state, null, inventory).problem)
            }
        }
    }

    @Test
    fun signsATeacherIn() {
        val schoolKey = SchoolServerProcess.schoolKey(temporary.root)
        SchoolServerProcess(schoolKey = schoolKey).use { server ->
            val account = SchoolAccount(paired(server).pairing!!)
            val (name, password) = server.person("dora")
            val session = (account.signIn(" $name ", password.copyOf()) as SignIn.Active).session
            assertEquals(Person("dora.lehmann", "Dora Lehmann", Role.TEACHER), session.person)

            val drives = session.drives()
            assertEquals("smb://127.0.0.1/dora.lehmann", drives.drives[0].url)
            assertEquals(listOf(true) + List(drives.drives.size - 1) { false }, drives.drives.map { it.personal })
            assertTrue(drives.drives.any { it.url.endsWith("/schule") })

            // The certificate for a throw-away key, checked by OpenSSH.
            val own = File(temporary.root, "own")
            check(ProcessBuilder("ssh-keygen", "-q", "-t", "ed25519", "-N", "", "-f", own.path).start().waitFor() == 0)
            val public = File("${own.path}.pub").readText().split(" ").take(2).joinToString(" ")
            val certificate = session.teacherCertificate(public)!!
            val midnight = LocalDate.now().plusDays(1).atStartOfDay(ZoneId.systemDefault()).toInstant()
            assertEquals(midnight, certificate.validUntil)
            assertTrue(certificate.validUntil.isAfter(Instant.now()))
            val file = File(temporary.root, "own-cert.pub").apply { writeText(certificate.text) }
            val shown = ProcessBuilder("ssh-keygen", "-L", "-f", file.path).start().inputStream.bufferedReader().readText()
            assertTrue(shown, "goldfish-classroom" in shown && "dora.lehmann on r204-07" in shown)
            assertEquals(ServerProblem.BAD_ANSWER, problem { session.teacherCertificate("ssh-ed25519 AAAA") })

            val pupils = session.pupils()
            assertEquals(listOf("Ben Öztürk", "Mia Neu"), pupils.map { it.displayName })
            assertEquals(listOf("7a"), pupils[0].groups)
            val fresh = session.resetPassword(pupils[0].id)
            assertEquals("Ben Öztürk", fresh.displayName)
            assertTrue(account.signIn(pupils[0].username, fresh.password.toCharArray()) is SignIn.PasswordDue)

            assertEquals(PasswordChange.Wrong, session.changePassword("x".toCharArray(), "example-new 1".toCharArray()))
            assertEquals(PasswordChange.Changed, session.changePassword(password.copyOf(), "example-new 1".toCharArray()))
            assertEquals(SignIn.Wrong, account.signIn(name, password.copyOf()))
            session.signOut()
            session.signOut()
            assertEquals(ServerProblem.SIGNED_OUT, problem { session.drives() })
        }
    }

    @Test
    fun signsAPupilIn() {
        SchoolServerProcess(schoolKey = SchoolServerProcess.schoolKey(temporary.root)).use { server ->
            val pairing = paired(server).pairing!!
            val account = SchoolAccount(pairing)
            val (name, password) = server.person("mia")
            val due = (account.signIn(name, password) as SignIn.PasswordDue).session
            assertEquals(ServerProblem.DENIED, problem { due.drives() })
            assertTrue((due.setPassword("short".toCharArray()) as PasswordChange.Weak).message.isNotEmpty())
            assertEquals(PasswordChange.Changed, due.setPassword("example-mia 1".toCharArray()))
            assertEquals("smb://127.0.0.1/$name", due.drives().drives[0].url)
            assertNull(due.teacherCertificate("ssh-ed25519 AAAA"))
            assertEquals(ServerProblem.DENIED, problem { due.pupils() })

            val (ben, right) = server.person("ben")
            repeat(4) { assertEquals(SignIn.Wrong, account.signIn(ben, "wrong".toCharArray())) }
            val locked = account.signIn(ben, "wrong".toCharArray()) as SignIn.Locked
            assertTrue(locked.seconds in 200..300)
            assertTrue(account.signIn(ben, right) is SignIn.Locked)
            assertEquals(SignIn.Wrong, account.signIn("nobody", "x".toCharArray()))

            // Another tablet's session and token are of no use here.
            val stranger = Pairing(pairing.address, pairing.fingerprint, "", "x".repeat(43))
            assertEquals(ServerProblem.NOT_PAIRED, problem { SchoolAccount(stranger).signIn(ben, "x".toCharArray()) })
            assertFalse("example-mia" in server.log)
            assertNotEquals("", server.log)
        }
    }

    private companion object {
        /** What Goldfish OS writes for the password "geheim-für-alle". */
        const val YESCRYPT = "\$y\$j9T\$F5Jx5fExrKuPp53xLKQ..1\$4D7quCrPOxdI.2Bu2th4xfmTV82Me8DFa2kVxNW4Xn2"
    }
}
