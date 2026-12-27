// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.wi_wissen.goldfish.drives

import io.github.wi_wissen.goldfish.config.AccountLook
import io.github.wi_wissen.goldfish.config.Netdrive
import io.github.wi_wissen.goldfish.config.NetdriveService
import io.github.wi_wissen.goldfish.config.Style
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.junit.runners.Parameterized
import java.io.File
import java.time.Instant
import java.util.Random

private const val USER = "guppytest"
private const val PASSWORD = "example-Pässwort \"1\""
private val HOST: String = System.getProperty("guppy.drive.servers").orEmpty()

internal fun problem(work: () -> Unit): DriveProblem = assertThrows(DriveException::class.java) { work() }.problem

private fun drive(url: String, typed: String = USER, password: String = PASSWORD, domain: String? = null): Drive =
    Credentials.of(typed, password.toCharArray(), domain, url.startsWith("smb")).use { DriveFactory.network().create(url, it) }

internal fun content(file: DriveFile): ByteArray = file.use {
    val out = java.io.ByteArrayOutputStream()
    val buffer = ByteArray(100_000)
    while (true) {
        val count = file.read(out.size().toLong(), buffer, 0, buffer.size)
        if (count == 0) break
        out.write(buffer, 0, count)
    }
    out.toByteArray()
}

/** The links of drives/test-servers.sh. */
class SymbolicLinksTest {
    @Test
    fun deletingNeverEmptiesTheTarget() {
        assumeTrue("no servers", HOST.isNotEmpty())
        drive("smb://$HOST:1445/tausch").use { drive ->
            drive.connect()
            fun path(text: String) = DrivePath.parse(text)
            for (link in listOf("daneben", "mit Link/tief/fern", "mit Link")) {
                assertEquals(link, DriveProblem.DENIED, problem { drive.delete(path(link)) })
                assertEquals(link, 25, drive.stat(path("Ziel/fremd.txt")).size)
            }
            assertEquals(25, drive.stat(path("daneben/fremd.txt")).size)
        }
    }
}

/** The same behaviour on both kinds of servers (drives/test-servers.sh). */
@RunWith(Parameterized::class)
class ServersTest(private val url: String) {
    @get:Rule
    val temporary = TemporaryFolder()

    private val smb = url.startsWith("smb")
    private lateinit var drive: Drive
    private val folder = DrivePath.ROOT.child("test-${System.nanoTime()} äöü % # + ${if (smb) "!" else "?"}")

    @Before
    fun connect() {
        assumeTrue("no servers", HOST.isNotEmpty())
        drive = drive(url).also { it.connect() }
        drive.createFolder(folder)
    }

    @After
    fun disconnect() {
        if (::drive.isInitialized) {
            drive.delete(folder)
            drive.close()
        }
    }

    private fun local(bytes: ByteArray): File = temporary.newFile().apply { writeBytes(bytes) }

    private fun content(path: DrivePath) = content(drive.open(path))

    @Test
    fun storesAndReadsFiles() {
        val small = folder.child("Übung 1 (50%).txt")
        val stored = drive.write(small, local("Hallo".toByteArray()), null)
        assertEquals(5, stored.size)
        assertFalse(stored.isFolder)
        assertTrue(stored.modified!!.isAfter(Instant.now().minusSeconds(600)))
        assertArrayEquals("Hallo".toByteArray(), content(small))

        val bytes = ByteArray(3_000_017).also { Random(1).nextBytes(it) }
        val large = folder.child("groß.bin")
        drive.write(large, local(bytes), null)
        assertArrayEquals(bytes, content(large))
        drive.write(folder.child("leer"), local(ByteArray(0)), null)
        assertEquals(0, content(folder.child("leer")).size)

        assertEquals(
            setOf("Übung 1 (50%).txt" to 5L, "groß.bin" to bytes.size.toLong(), "leer" to 0L),
            drive.list(folder).map { it.name to it.size }.toSet(),
        )
        drive.list(folder).forEach { assertEquals(it, drive.stat(it.path)) }
    }

    @Test
    fun readsFromAnyPlace() {
        val bytes = ByteArray(1_000_000).also { Random(2).nextBytes(it) }
        val path = folder.child("a.bin")
        drive.write(path, local(bytes), null)
        drive.open(path).use { file ->
            val buffer = ByteArray(1000)
            for (position in listOf(500_000, 500_900, 10, 999_500, 0, 700_000)) {
                val count = file.read(position.toLong(), buffer, 100, 900)
                assertTrue(count in 1..900)
                assertArrayEquals(bytes.copyOfRange(position, position + count), buffer.copyOfRange(100, 100 + count))
            }
            assertEquals(0, file.read(1_000_000, buffer, 0, 1000))
            assertEquals(0, file.read(5_000_000, buffer, 0, 1000))
        }
    }

    @Test
    fun neverReplacesWhatSomebodyElseStored() {
        val path = folder.child("a.txt")
        val first = drive.write(path, local("1".toByteArray()), null)
        assertEquals(DriveProblem.EXISTS, problem { drive.write(path, local("x".toByteArray()), null) })
        val second = drive.write(path, local("22".toByteArray()), first)
        assertEquals(DriveProblem.CHANGED, problem { drive.write(path, local("x".toByteArray()), first) })
        assertEquals("22", content(path).decodeToString())
        drive.write(path, local("333".toByteArray()), second)
        drive.delete(path)
        assertEquals(DriveProblem.CHANGED, problem { drive.write(path, local("x".toByteArray()), second) })
        assertEquals("no rests of uploads", emptyList<DriveEntry>(), drive.list(folder))
    }

    @Test
    fun foldersMoveAndDelete() {
        val inner = folder.child("Ordner")
        drive.createFolder(inner)
        assertEquals(DriveProblem.EXISTS, problem { drive.createFolder(inner) })
        assertTrue(drive.stat(inner).isFolder)
        drive.write(inner.child("a.txt"), local("a".toByteArray()), null)
        val other = folder.child(if (smb) "Neuer Name & (mehr)" else "Neuer Name & <mehr>")
        drive.move(inner, other)
        assertEquals("a", content(other.child("a.txt")).decodeToString())
        assertEquals(DriveProblem.NOT_FOUND, problem { drive.stat(inner) })
        drive.write(folder.child("b.txt"), local("b".toByteArray()), null)
        assertEquals(DriveProblem.EXISTS, problem { drive.move(folder.child("b.txt"), other.child("a.txt")) })
        drive.move(folder.child("b.txt"), other.child("b.txt"))
        assertEquals(setOf("a.txt", "b.txt"), drive.list(other).map { it.name }.toSet())
        drive.delete(other)
        assertEquals(emptyList<DriveEntry>(), drive.list(folder))
    }

    @Test
    fun findsNamesInFolders() {
        val deep = folder.child("Physik").child("Alt & neu")
        drive.createFolder(folder.child("Physik"))
        drive.createFolder(deep)
        for (path in listOf(folder.child("Übung 1.txt"), deep.child("übung 2.txt"), deep.child("Bild.png"))) {
            drive.write(path, local("a".toByteArray()), null)
        }
        val found = DriveSearch().run("übung") { drive.list(it) }
        assertTrue(found.complete)
        assertEquals(setOf(folder.child("Übung 1.txt"), deep.child("übung 2.txt")), found.entries.map { it.path }.filter { it.startsWith(folder) }.toSet())
        // Found and then moved by the server, a whole folder too.
        drive.move(deep, folder.child("Alt & neu"))
        val after = DriveSearch().run("ÜBUNG 2") { drive.list(it) }.entries.map { it.path }.filter { it.startsWith(folder) }
        assertEquals(listOf(folder.child("Alt & neu").child("übung 2.txt")), after)
    }

    @Test
    fun saysWhatIsMissing() {
        val missing = folder.child("nicht da")
        val works = listOf<() -> Unit>(
            { drive.stat(missing) }, { drive.list(missing) }, { drive.open(missing) }, { drive.delete(missing) },
            { drive.move(missing, folder.child("x")) }, { drive.createFolder(missing.child("x")) },
            { drive.write(missing.child("x"), local(ByteArray(1)), null) },
        )
        works.forEachIndexed { index, work -> assertEquals("$index", DriveProblem.NOT_FOUND, problem(work)) }
        assertEquals(DriveProblem.DENIED, problem { drive.delete(DrivePath.ROOT) })
        assertEquals(DriveProblem.DENIED, problem { drive.open(folder) })
    }

    @Test
    fun aClosedDriveAnswersNothing() {
        val other = drive(url).also { it.connect() }
        other.close()
        assertEquals(DriveProblem.CLOSED, problem { other.list(DrivePath.ROOT) })
    }

    @Test
    fun keepsTheLookOfAPerson() {
        val path = folder.child(AccountLook.FILE_NAME)
        val look = AccountLook(style = Style.DARK, wallpaper = "school")
        drive.write(path, local(look.toBytes()), null)
        assertEquals(look, AccountLook.parse(content(path), emptySet()))
        assertTrue(drive.list(folder).any { it.name == AccountLook.FILE_NAME })
    }

    companion object {
        @JvmStatic
        @Parameterized.Parameters(name = "{0}")
        fun urls(): List<String> = HOST.ifEmpty { "-" }.let {
            listOf("smb://$it:1445/{user}", "smb://$it:1445/tausch/Klasse%207a", "dav://$it:8085/{user}/")
        }
    }
}

class SignInTest {
    @Before
    fun servers() = assumeTrue("no servers", HOST.isNotEmpty())

    private fun connect(url: String, typed: String = USER, password: String = PASSWORD, domain: String? = null) =
        drive(url, typed, password, domain).use { it.connect() }

    @Test
    fun takesTheDomainOrLeavesIt() {
        connect("smb://$HOST:1445/tausch", domain = "SCHULE")
        connect("smb://$HOST:1445/tausch", typed = " SCHULE\\$USER ")
        connect("dav://$HOST:8085/$USER")
        connect("dav://$HOST:8085/$USER/")
    }

    @Test
    fun refusesAWrongPassword() {
        for (url in listOf("smb://$HOST:1445/tausch", "dav://$HOST:8085/$USER/")) {
            assertEquals(url, DriveProblem.SIGN_IN, problem { connect(url, password = "wrong") })
            assertEquals(url, DriveProblem.SIGN_IN, problem { connect(url, password = "") })
        }
    }

    /** "map to guest = Bad User" lets an unknown name in, with any password. */
    @Test
    fun isNeverAGuest() {
        assertEquals(DriveProblem.SIGN_IN, problem { connect("smb://$HOST:1445/guest", typed = "nobody-knows-me") })
        assertEquals(DriveProblem.SIGN_IN, problem { connect("smb://$HOST:1445/guest", typed = "nobody-knows-me", password = "") })
    }

    @Test
    fun namesOtherProblems() {
        val expected = listOf(
            "smb://$HOST:1445/nothing" to DriveProblem.NOT_FOUND,
            "smb://$HOST:1445/" to DriveProblem.NOT_FOUND,
            "smb://$HOST:1445/tausch/nothing" to DriveProblem.NOT_FOUND,
            "dav://$HOST:8085/$USER/nothing/" to DriveProblem.NOT_FOUND,
            "smb://$HOST:1/tausch" to DriveProblem.UNREACHABLE,
            "dav://$HOST:1/" to DriveProblem.UNREACHABLE,
            // Another name of the same server: it does not get the password.
            "dav://$HOST:8085/elsewhere/" to DriveProblem.UNREACHABLE,
        )
        assertEquals(expected, expected.map { (url, _) -> url to problem { connect(url) } })
    }

    @Test
    fun mayOnlyReadWhereItMayOnlyRead() {
        drive("smb://$HOST:1445/readonly").use { drive ->
            drive.connect()
            assertEquals(listOf("info.txt"), drive.list(DrivePath.ROOT).map { it.name })
            assertEquals(DriveProblem.DENIED, problem { drive.createFolder(DrivePath.ROOT.child("x")) })
            assertEquals(DriveProblem.DENIED, problem { drive.delete(DrivePath.ROOT.child("info.txt")) })
        }
    }

    @Test
    fun connectsAllDrivesOfAService() {
        val service = NetdriveService(
            "Schule", "SCHULE",
            listOf(
                Netdrive("Ordner von {user}", "smb://$HOST:1445/{user}", true),
                Netdrive("Aus", "smb://$HOST:1/x"),
                Netdrive("Cloud", "dav://$HOST:8085/{user}"),
            ),
        )
        val password = PASSWORD.toCharArray()
        val session = DriveSession.signIn(service, " $USER ", password, DriveFactory.network(), "Netzlaufwerk")
        assertTrue(password.all { it == '\u0000' })
        assertEquals(USER, session.user)
        assertEquals(listOf("Ordner von $USER", "Aus", "Cloud"), session.drives.map { it.name })
        assertEquals(listOf(null, DriveProblem.UNREACHABLE, null), session.drives.map { it.problem })
        assertTrue(session.use("2") { it.stat(DrivePath.ROOT) }.isFolder)
        assertEquals(DriveProblem.UNREACHABLE, problem { session.use("1") { it.stat(DrivePath.ROOT) } })
        assertTrue(session.signOut(1000))
        assertEquals(DriveProblem.CLOSED, problem { session.use("2") { it.stat(DrivePath.ROOT) } })
    }
}
