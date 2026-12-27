package io.github.wi_wissen.goldfish

import android.database.Cursor
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import android.provider.DocumentsContract.Root
import androidx.compose.runtime.Composable
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import com.github.takahirom.roborazzi.captureScreenRoboImage
import io.github.wi_wissen.goldfish.classroom.Block
import io.github.wi_wissen.goldfish.config.ConfigFile
import io.github.wi_wissen.goldfish.config.Style
import io.github.wi_wissen.goldfish.drives.Drive
import io.github.wi_wissen.goldfish.drives.DriveEntry
import io.github.wi_wissen.goldfish.drives.DriveException
import io.github.wi_wissen.goldfish.drives.DriveFactory
import io.github.wi_wissen.goldfish.drives.DriveFile
import io.github.wi_wissen.goldfish.drives.DrivePath
import io.github.wi_wissen.goldfish.drives.DriveProblem
import io.github.wi_wissen.goldfish.files.DriveDocumentsProvider
import io.github.wi_wissen.goldfish.files.SignInAnswer
import io.github.wi_wissen.goldfish.files.Uploads
import io.github.wi_wissen.goldfish.ui.FileRow
import io.github.wi_wissen.goldfish.ui.FolderActions
import io.github.wi_wissen.goldfish.ui.FolderScreen
import io.github.wi_wissen.goldfish.ui.FolderState
import io.github.wi_wissen.goldfish.ui.GuppyTheme
import io.github.wi_wissen.goldfish.ui.ServiceChoice
import io.github.wi_wissen.goldfish.ui.SignInScreen
import io.github.wi_wissen.goldfish.ui.SignInState
import io.github.wi_wissen.goldfish.ui.SignedOutDialog
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.FileNotFoundException

/** A server in memory: address without scheme -> path -> content; null is a folder. */
class FakeServer : DriveFactory {
    val files = sortedMapOf<String, ByteArray?>()
    var tries = 0

    override fun create(url: String, credentials: io.github.wi_wissen.goldfish.drives.Credentials): Drive = FakeDrive(url.replace("{user}", credentials.user))

    /** The password itself is a matter of :drives; here every sign-in counts. */
    var accept = true

    private inner class FakeDrive(private val url: String) : Drive {
        private fun key(path: DrivePath) = "$url/$path"
        private fun entry(path: DrivePath): DriveEntry {
            val key = key(path)
            if (!path.isRoot && key !in files) throw DriveException(DriveProblem.NOT_FOUND)
            val content = files[key]
            return DriveEntry(path, path.isRoot || content == null, content?.size?.toLong() ?: 0, null, content?.contentHashCode()?.toString())
        }
        override fun connect() {
            tries++
            if (!accept) throw DriveException(DriveProblem.SIGN_IN)
            if ("off" in url) throw DriveException(DriveProblem.UNREACHABLE)
        }
        override fun stat(path: DrivePath) = entry(path)
        override fun list(folder: DrivePath): List<DriveEntry> {
            entry(folder)
            val prefix = if (folder.isRoot) "$url/" else key(folder) + "/"
            return files.keys.filter { it.startsWith(prefix) && '/' !in it.removePrefix(prefix) }.map { entry(folder.child(it.removePrefix(prefix))) }
        }
        override fun open(path: DrivePath): DriveFile {
            val found = entry(path)
            val content = files[key(path)]!!
            return object : DriveFile {
                override val entry = found
                override fun read(position: Long, buffer: ByteArray, offset: Int, length: Int): Int {
                    val count = minOf(length, content.size - position.toInt()).coerceAtLeast(0)
                    content.copyInto(buffer, offset, position.toInt(), position.toInt() + count)
                    return count
                }
                override fun close() = Unit
            }
        }
        override fun write(path: DrivePath, source: File, replacing: DriveEntry?): DriveEntry {
            val key = key(path)
            if (replacing == null && key in files) throw DriveException(DriveProblem.EXISTS)
            if (replacing != null && files[key]?.contentHashCode()?.toString() != replacing.version) throw DriveException(DriveProblem.CHANGED)
            files[key] = source.readBytes()
            return entry(path)
        }
        override fun createFolder(path: DrivePath) { files[key(path)] = null }
        override fun delete(path: DrivePath) { files.keys.filter { it == key(path) || it.startsWith(key(path) + "/") }.forEach(files::remove) }
        override fun move(from: DrivePath, to: DrivePath) { files[key(to)] = files.remove(key(from)) }
        override fun close() = Unit
    }
}

class TestApp : GoldfishApp() {
    val server = FakeServer()
    val device = FakeDevice()
    override val graph: AppGraph by lazy { AppGraph(this, device, testBox(), server) }
    override fun onCreate() = Unit
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "de-w1280dp-h800dp-land-mdpi", application = TestApp::class)
class FilesTest {
    @get:Rule val compose = createComposeRule()
    private val app get() = ApplicationProvider.getApplicationContext<TestApp>()
    private val graph get() = app.graph
    private val own = "smb://srv/mia"

    private fun setUp() {
        graph.config.fill(
            ConfigFile.DEVICE to DEVICE_JSON,
            ConfigFile.NETDRIVES to """{"version": 1, "services": [{"name": "Schulserver", "drives": [
                {"name": "Eigene Dateien", "url": "smb://srv/{user}", "personal": true}, {"name": "Tausch", "url": "smb://off/tausch"}]}]}""",
        )
        app.server.files["$own/Aufsatz.txt"] = "alt".toByteArray()
        app.server.files["$own/Physik"] = null
        app.server.files["$own/Physik/Messung.csv"] = "1;2".toByteArray()
        app.server.files["$own/.goldfish.json"] = """{"style": "dark", "wallpaper": "../../evil"}""".toByteArray()
    }

    /** The text of the refusal, null: signed in. */
    private fun signIn(): Int? = runBlocking {
        val answer = graph.files.signIn(graph.files.services[0], "mia", "right".toCharArray())
        if (answer == SignInAnswer.Done) null else (answer as SignInAnswer.Refused).text
    }

    private val provider by lazy { Robolectric.buildContentProvider(DriveDocumentsProvider::class.java).create(
            app.packageManager.resolveContentProvider(DriveDocumentsProvider.AUTHORITY, 0),
        ).get() }

    private fun <T> Cursor.all(column: String, read: Cursor.(Int) -> T): List<T> = use {
        buildList { while (it.moveToNext()) add(it.read(it.getColumnIndexOrThrow(column))) }
    }

    @Test
    fun `signing in and out`() {
        setUp()
        app.server.accept = false
        assertEquals(R.string.drive_sign_in, signIn())
        assertNull(graph.files.session.value)
        assertEquals("the refused password is tried on no further drive", 1, app.server.tries)
        app.server.accept = true
        assertNull(signIn())
        val session = graph.files.session.value!!
        assertEquals("mia", session.user)
        assertEquals(listOf(null, DriveProblem.UNREACHABLE), session.drives.map { it.problem })
        assertEquals(Style.DARK, graph.files.look.value?.style)
        assertNull("a path is no wallpaper", graph.files.look.value?.wallpaper)
        assertTrue(runBlocking { graph.files.signOut() })
        assertNull(graph.files.session.value)
        assertNull(graph.files.look.value)
        assertEquals(0, provider.queryRoots(null).count)
    }

    @Test
    fun `the person's wallpaper, then the school's`() {
        setUp()
        assertNull(graph.wallpaper())
        app.server.files["$own/.goldfish.json"] = """{"wallpaper": "beach"}""".toByteArray()
        assertNull(signIn())
        assertEquals("wallpaper-beach.webp", graph.wallpaper()?.name)
        assertTrue(graph.wallpaper()!!.length() > 50_000)
        graph.files.end()
        assertNull(graph.wallpaper())
        assertEquals("all are there", io.github.wi_wissen.goldfish.files.Wallpapers.IDS, app.assets.list("wallpapers")!!.filter { it.endsWith(".webp") }.map { it.removeSuffix(".webp") }.toSet())
    }

    @Test
    fun `locked drives`() {
        setUp()
        assertNull(signIn())
        graph.blocks.set(Block.DRIVES, true, null)
        val end = System.currentTimeMillis() + 5_000
        while (graph.files.session.value != null && System.currentTimeMillis() < end) Thread.sleep(20)
        assertNull("the teacher disconnects them", graph.files.session.value)
        assertEquals(R.string.files_locked, signIn())
        graph.blocks.set(Block.DRIVES, false, null)
        assertNull(signIn())
    }

    @Test
    fun `the file dialog of Android sees the drives`() {
        setUp()
        assertEquals(0, provider.queryRoots(null).count)
        assertThrows(FileNotFoundException::class.java) { provider.queryDocument("0:Aufsatz.txt", null) }
        assertNull(signIn())
        assertEquals("only connected ones", listOf("Eigene Dateien"), provider.queryRoots(null).all(Root.COLUMN_TITLE) { getString(it) })
        assertEquals(
            "no hidden files", listOf("Aufsatz.txt", "Physik"),
            provider.queryChildDocuments("0:", null, null as String?).all(Document.COLUMN_DISPLAY_NAME) { getString(it) }.sorted(),
        )
        assertEquals("text/plain", provider.getDocumentType("0:Aufsatz.txt"))
        assertEquals(Document.MIME_TYPE_DIR, provider.getDocumentType("0:Physik"))
        assertTrue(provider.isChildDocument("0:Physik", "0:Physik/Messung.csv"))
        assertTrue(!provider.isChildDocument("0:Physik", "0:Physikalisch"))
        listOf("", "nothing", "0:../x", "9:a").forEach {
            assertThrows(it, FileNotFoundException::class.java) { provider.queryDocument(it, null) }
        }
    }

    @Test
    fun `create, write, rename and delete`() {
        setUp()
        assertNull(signIn())
        val id = provider.createDocument("0:Physik", "application/pdf", "Bericht")
        assertEquals("0:Physik/Bericht.pdf", id)
        assertEquals("a second one gets another name", "0:Physik/Bericht (2).pdf", provider.createDocument("0:Physik", "application/pdf", "Bericht.pdf"))
        write(id, "neu")
        assertEquals("neu", app.server.files["$own/Physik/Bericht.pdf"]!!.decodeToString())
        assertEquals("0:Physik/Fertig.pdf", provider.renameDocument(id, "Fertig.pdf"))
        provider.deleteDocument("0:Physik/Fertig.pdf")
        assertTrue("$own/Physik/Fertig.pdf" !in app.server.files)
        assertEquals("0:Physik/Neu", provider.createDocument("0:Physik", Document.MIME_TYPE_DIR, "Neu"))
        assertTrue("nothing is left on the tablet", File(app.cacheDir, "drives").listFiles().orEmpty().isEmpty())
    }

    private fun write(id: String, text: String, meanwhile: () -> Unit = {}) {
        android.os.ParcelFileDescriptor.AutoCloseOutputStream(provider.openDocument(id, "wt", null)).use {
            meanwhile()
            it.write(text.toByteArray())
        }
        // The upload begins when the app closes the file.
        org.robolectric.shadows.ShadowLooper.idleMainLooper()
        Thread.sleep(300)
        assertTrue(runBlocking { graph.files.uploads.awaitAll(5_000) })
    }

    @Test
    fun `somebody else saved meanwhile, so both stay`() {
        setUp()
        assertNull(signIn())
        write("0:Aufsatz.txt", "von mir") { app.server.files["$own/Aufsatz.txt"] = "von ihr".toByteArray() }
        assertEquals("von ihr", app.server.files["$own/Aufsatz.txt"]!!.decodeToString())
        assertEquals("von mir", app.server.files["$own/Aufsatz (2).txt"]!!.decodeToString())
    }

    @Test
    fun names() {
        assertEquals(listOf("a.b.txt", "a.b (2).txt", "a.b (3).txt"), Uploads.names("a.b.txt").take(3).toList())
        assertEquals(listOf(".x", ".x (2)"), Uploads.names(".x").take(2).toList())
        assertEquals("x.pdf", DriveDocumentsProvider.named("x.pdf", "application/pdf"))
        assertEquals(Uri.parse("content://${DriveDocumentsProvider.AUTHORITY}/document/0%3AA%2FB"), DriveDocumentsProvider.uri("0", DrivePath.parse("A/B")))
        assertEquals("0:A/B", DocumentsContract.getDocumentId(DriveDocumentsProvider.uri("0", DrivePath.parse("A/B"))))
    }

    private fun shot(name: String, content: @Composable () -> Unit) {
        compose.setContent { GuppyTheme(content = content) }
        compose.waitForIdle()
        captureScreenRoboImage("build/outputs/screenshots/$name.png")
    }

    private val services = listOf(ServiceChoice("Schulserver", false), ServiceChoice("LernSax", true))

    @Test fun signInScreen() = shot("files-sign-in") { SignInScreen(SignInState(services), {}) { _, _, _ -> } }

    @Test
    @Config(qualifiers = "de-w600dp-h960dp-port-night-mdpi", application = TestApp::class)
    fun signInProblem() = shot("files-sign-in-problem-dark") {
        SignInScreen(SignInState(services.drop(1), problem = "Benutzername oder Passwort ist falsch."), {}) { _, _, _ -> }
    }

    @Test fun drives() = shot("files-drives") {
        FolderScreen(
            FolderState(null, "mia.muster", listOf(FileRow("0", "Eigene Dateien", true), FileRow("1", "Klasse 7b", true), FileRow("2", "Tausch", true, "Der Server ist nicht erreichbar. Prüfe die Netzwerkverbindung.", true))),
            object : FolderActions {},
        )
    }

    @Test fun folder() = shot("files-folder") {
        FolderScreen(
            FolderState("Eigene Dateien", "mia.muster", listOf(FileRow("a", "Physik", true, "18.12.2026, 10:12"), FileRow("b", "Aufsatz.odt", false, "24 kB · 20.12.2026, 09:30"), FileRow("c", "Plakat.pdf", false, "1,8 MB · 21.12.2026, 11:05"))),
            object : FolderActions {},
        )
    }

    @Test fun signedOut() = shot("files-signed-out") { SignedOutDialog({}, {}) }

    @Test
    fun signInSendsWhatWasTyped() {
        var sent = ""
        compose.setContent { GuppyTheme { SignInScreen(SignInState(services.take(1)), {}) { index, user, password -> sent = "$index $user ${password.concatToString()}" } } }
        compose.onNodeWithText("Benutzername").performTextInput(" mia ")
        compose.onNodeWithText("Passwort").performTextInput("geheim")
        compose.onNodeWithText("Anmelden").performClick()
        assertEquals("0 mia geheim", sent)
    }
}
