package io.github.wi_wissen.goldfish

import android.app.NotificationManager
import android.database.ContentObserver
import android.database.Cursor
import android.net.Uri
import android.os.Looper
import android.os.StrictMode
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import android.provider.DocumentsContract.Root
import androidx.compose.runtime.Composable
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import io.github.wi_wissen.goldfish.apps.HttpDownloads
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
import io.github.wi_wissen.goldfish.files.FilesController
import io.github.wi_wissen.goldfish.files.SignInAnswer
import io.github.wi_wissen.goldfish.files.Unsaved
import io.github.wi_wissen.goldfish.files.Uploads
import io.github.wi_wissen.goldfish.files.settled
import io.github.wi_wissen.goldfish.reset.ResetState
import io.github.wi_wissen.goldfish.ui.FileRow
import io.github.wi_wissen.goldfish.ui.FolderActions
import io.github.wi_wissen.goldfish.ui.FolderScreen
import io.github.wi_wissen.goldfish.ui.FolderState
import io.github.wi_wissen.goldfish.ui.GuppyTheme
import io.github.wi_wissen.goldfish.ui.ServiceChoice
import io.github.wi_wissen.goldfish.ui.SignInScreen
import io.github.wi_wissen.goldfish.ui.SignInState
import io.github.wi_wissen.goldfish.ui.SignOutDialog
import java.io.File
import java.io.FileNotFoundException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** A server in memory: address without scheme -> path -> content; null is a folder. */
class FakeServer : DriveFactory {
    val files = sortedMapOf<String, ByteArray?>()
    var tries = 0

    override fun create(url: String, credentials: io.github.wi_wissen.goldfish.drives.Credentials): Drive = FakeDrive(url.replace("{user}", credentials.user))

    /** The password itself is a matter of :drives; here every sign-in counts. */
    var accept = true
    var beforeConnect: () -> Unit = {}
    var beforeWrite: () -> Unit = {}
    var beforeStat: () -> Unit = {}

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
            beforeConnect()
            if (!accept) throw DriveException(DriveProblem.SIGN_IN)
            if ("off" in url) throw DriveException(DriveProblem.UNREACHABLE)
        }
        override fun stat(path: DrivePath): DriveEntry {
            beforeStat()
            return entry(path)
        }
        override fun list(folder: DrivePath): List<DriveEntry> {
            beforeStat()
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
            beforeWrite()
            val key = key(path)
            if (replacing == null && key in files) throw DriveException(DriveProblem.EXISTS)
            if (replacing != null && files[key]?.contentHashCode()?.toString() != replacing.version) throw DriveException(DriveProblem.CHANGED)
            files[key] = source.readBytes()
            return entry(path)
        }
        override fun createFolder(path: DrivePath) { files[key(path)] = null }
        override fun delete(path: DrivePath) { files.keys.filter { it == key(path) || it.startsWith(key(path) + "/") }.forEach(files::remove) }
        override fun move(from: DrivePath, to: DrivePath) { files[key(to)] = files.remove(key(from)) }
        override fun close() { closed++ }
    }

    @Volatile var closed = 0
}

class TestApp : GoldfishApp() {
    val server = FakeServer()
    val device = FakeDevice()
    val accounts = FakeAccounts()
    override val graph: AppGraph by lazy { AppGraph(this, device, testBox(), server, classroomPort = 0, accountControl = accounts) }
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

    /** The id of a document in the first drive, for whoever is signed in now. */
    private fun id(path: String) = graph.files.documentId("0", DrivePath.parse(path))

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
        assertEquals(Style.DARK, graph.files.look.value?.account?.style)
        assertNull("a path is no wallpaper", graph.files.look.value?.wallpaper)
        app.device.setFontScale(1.5f)
        app.device.setMagnification(true)
        assertTrue(runBlocking { graph.files.signOut() })
        assertTrue("the aids of a person go too", app.device.fontScale == 1f && !app.device.isMagnificationOn)
        assertNull(graph.files.session.value)
        assertNull(graph.files.look.value)
        assertEquals(0, provider.queryRoots(null).count)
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
        assertThrows(FileNotFoundException::class.java) { provider.queryDocument(id("Aufsatz.txt"), null) }
        assertNull(signIn())
        assertEquals("only connected ones", listOf("Eigene Dateien"), provider.queryRoots(null).all(Root.COLUMN_TITLE) { getString(it) })
        assertEquals(
            "no hidden files", listOf("Aufsatz.txt", "Physik"),
            provider.queryChildDocuments(id(""), null, null as String?).all(Document.COLUMN_DISPLAY_NAME) { getString(it) }.sorted(),
        )
        assertEquals("text/plain", provider.getDocumentType(id("Aufsatz.txt")))
        assertEquals(Document.MIME_TYPE_DIR, provider.getDocumentType(id("Physik")))
        assertTrue(provider.isChildDocument(id("Physik"), id("Physik/Messung.csv")))
        assertTrue(!provider.isChildDocument(id("Physik"), id("Physikalisch")))
        listOf("", "nothing", "0:Aufsatz.txt", id("").replace("0:", "0:../x"), id("a").replace("-0:", "-9:")).forEach {
            assertThrows(it, FileNotFoundException::class.java) { provider.queryDocument(it, null) }
        }
    }

    @Test
    fun `create, write, rename and delete`() {
        setUp()
        assertNull(signIn())
        val id = provider.createDocument(id("Physik"), "application/pdf", "Bericht")
        assertEquals(id("Physik/Bericht.pdf"), id)
        assertEquals("a second one gets another name", id("Physik/Bericht (2).pdf"), provider.createDocument(id("Physik"), "application/pdf", "Bericht.pdf"))
        write(id, "neu")
        assertEquals("neu", app.server.files["$own/Physik/Bericht.pdf"]!!.decodeToString())
        assertEquals(id("Physik/Fertig.pdf"), provider.renameDocument(id, "Fertig.pdf"))
        provider.deleteDocument(id("Physik/Fertig.pdf"))
        assertTrue("$own/Physik/Fertig.pdf" !in app.server.files)
        assertEquals(id("Physik/Neu"), provider.createDocument(id("Physik"), Document.MIME_TYPE_DIR, "Neu"))
        assertTrue("nothing is left on the tablet", File(app.cacheDir, "drives").listFiles().orEmpty().isEmpty())
    }

    @Test
    fun `a list of drives from before the sign-in is told about the new one`() {
        setUp()
        assertNull(signIn())
        fun root() = provider.queryRoots(null).all(Root.COLUMN_ROOT_ID) { getString(it) }.single()
        val before = root() to id("")
        assertNull(signIn())
        assertTrue("a new entry, not the old one with another address", root() != before.first && root() == graph.files.rootId("0"))
        var told = 0
        val list = object : ContentObserver(null) { override fun onChange(selfChange: Boolean) { told++ } }
        app.contentResolver.registerContentObserver(DocumentsContract.buildRootsUri(DriveDocumentsProvider.AUTHORITY), true, list)
        shadowOf(Looper.getMainLooper()).idleFor(3, TimeUnit.SECONDS)
        repeat(3) { assertThrows(FileNotFoundException::class.java) { provider.queryDocument(before.second, null) } }
        assertThrows(FileNotFoundException::class.java) { provider.querySearchDocuments(before.first, "mess", null as Array<String>?) }
        assertEquals("once, not with every question", 1, told)
        app.contentResolver.unregisterContentObserver(list)
    }

    @Test
    fun `search and move`() {
        setUp()
        assertNull(signIn())
        fun search(words: String) = provider.querySearchDocuments(graph.files.rootId("0"), words, null as Array<String>?)
        assertEquals(listOf(id("Physik/Messung.csv")), search("mess").all(Document.COLUMN_DOCUMENT_ID) { getString(it) })
        assertEquals(emptyList<String>(), search("goldfish").all(Document.COLUMN_DISPLAY_NAME) { getString(it) })
        val flags = provider.queryRoots(null).all(Root.COLUMN_FLAGS) { getInt(it) }.single()
        assertTrue("or Android's file app shows no search", flags and Root.FLAG_SUPPORTS_SEARCH != 0)

        assertEquals(id("Physik/Aufsatz.txt"), provider.moveDocument(id("Aufsatz.txt"), id(""), id("Physik")))
        assertEquals("alt", app.server.files["$own/Physik/Aufsatz.txt"]!!.decodeToString())
        assertTrue("$own/Aufsatz.txt" !in app.server.files)
        // Then Android's file app copies it instead, or says so.
        assertThrows(FileNotFoundException::class.java) { provider.moveDocument(id("Physik"), id(""), id("Physik")) }
        assertThrows(FileNotFoundException::class.java) { provider.moveDocument(id(""), id(""), id("Physik")) }
        assertThrows(FileNotFoundException::class.java) {
            provider.moveDocument(id("Physik/Aufsatz.txt"), id("Physik"), graph.files.documentId("1", DrivePath.ROOT))
        }
        provider.openDocument(id("Physik/Aufsatz.txt"), "rw", null).use {
            assertThrows("an app writes it", FileNotFoundException::class.java) { provider.moveDocument(id("Physik/Aufsatz.txt"), id("Physik"), id("")) }
            assertThrows("and its folder", FileNotFoundException::class.java) { provider.moveDocument(id("Physik"), id(""), id("Neu")) }
        }
        graph.files.end()
        assertThrows(FileNotFoundException::class.java) { search("mess") }
    }

    @Test
    fun `the share menu shows the name of a file and not its address`() {
        setUp()
        assertNull(signIn())
        for (path in listOf("Aufsatz.txt", "Physik/Messung.csv")) {
            // As Android does where it may not ask for the name.
            assertEquals(path.substringAfterLast('/'), graph.files.uri("0", DrivePath.parse(path)).path!!.substringAfterLast('/'))
            assertEquals(path.substringAfterLast('/'), provider.queryDocument(id(path), null).all(Document.COLUMN_DISPLAY_NAME) { getString(it) }.single())
        }
    }

    @Test
    fun `a sign-in overtaken by a lock or a reset signs nobody in`() {
        setUp()
        val answered = CountDownLatch(1)
        app.server.beforeConnect = { graph.files.end(); answered.countDown() } // what the reset does
        assertEquals(R.string.drive_closed, signIn())
        assertEquals(0, answered.count)
        assertNull(graph.files.session.value)
        assertNull(graph.files.look.value)
        app.server.beforeConnect = { graph.blocks.set(Block.DRIVES, true, null) }
        assertEquals(R.string.files_locked, signIn())
        assertNull(graph.files.session.value)
        graph.blocks.set(Block.DRIVES, false, null)
        app.server.beforeConnect = {}
        assertNull(signIn())
    }

    @Test
    fun `an address of the person before opens nothing`() {
        setUp()
        assertNull(signIn())
        val old = id("Aufsatz.txt")
        assertEquals("text/plain", provider.getDocumentType(old))
        graph.files.end()
        assertThrows(FileNotFoundException::class.java) { provider.openDocument(old, "r", null) }
        assertNull(signIn())
        assertThrows(FileNotFoundException::class.java) { provider.openDocument(old, "r", null) }
        assertThrows(FileNotFoundException::class.java) { provider.openDocument(old, "wt", null) }
        assertThrows(FileNotFoundException::class.java) { provider.isChildDocument(id(""), old) }
        assertEquals("text/plain", provider.getDocumentType(id("Aufsatz.txt")))
    }

    private fun save(text: String) = android.os.ParcelFileDescriptor.AutoCloseOutputStream(provider.openDocument(id("Aufsatz.txt"), "wt", null))
        .use { it.write(text.toByteArray()) }

    private fun closeArrives() {
        org.robolectric.shadows.ShadowLooper.idleMainLooper()
        Thread.sleep(300)
    }

    @Test
    fun `saving twice quickly keeps one file with the last content`() {
        setUp()
        assertNull(signIn())
        val gate = CountDownLatch(1)
        app.server.beforeWrite = { gate.await() }
        save("eins")
        closeArrives()
        save("zwei")
        closeArrives()
        val read = android.os.ParcelFileDescriptor.AutoCloseInputStream(provider.openDocument(id("Aufsatz.txt"), "r", null)).use { it.readBytes().decodeToString() }
        assertEquals("what was just saved, not what the server still has", "zwei", read)
        gate.countDown()
        assertTrue(runBlocking { graph.files.uploads.awaitAll(5_000) })
        assertEquals("zwei", app.server.files["$own/Aufsatz.txt"]!!.decodeToString())
        assertTrue("no copy", "$own/Aufsatz (2).txt" !in app.server.files)
    }

    private fun notices() = shadowOf(app.getSystemService(NotificationManager::class.java)).allNotifications.map { it.extras.getString("android.text") }

    @Test
    fun `a file that cannot even be opened for writing is told`() {
        setUp()
        shadowOf(app).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
        assertNull(signIn())
        fun refused(mode: String) = assertThrows(FileNotFoundException::class.java) { provider.openDocument(id("Aufsatz.txt"), mode, null) }
        app.server.beforeStat = { throw DriveException(DriveProblem.UNREACHABLE) }
        refused("rw")
        assertEquals("perhaps somebody only wants to look at it", emptyList<String>(), notices())
        refused("wt")
        assertEquals(listOf("Aufsatz.txt"), notices())
        // As on Android 11, which fails over a caller without a name. No app may crash over that and take its text along.
        app.getSystemService(NotificationManager::class.java).cancelAll()
        app.server.beforeStat = { throw NullPointerException() }
        refused("w")
        assertEquals(listOf("Aufsatz.txt"), notices())
        app.server.beforeStat = {}
        save("neu")
        closeArrives()
        assertTrue(runBlocking { graph.files.uploads.awaitAll(5_000) })
        assertEquals("the sign goes when it is there", emptyList<String>(), notices())
        assertEquals("neu", app.server.files["$own/Aufsatz.txt"]!!.decodeToString())
    }

    @Test
    fun `an app may open and save from its main thread`() {
        setUp()
        assertNull(signIn())
        val before = StrictMode.getThreadPolicy()
        val app = StrictMode.ThreadPolicy.Builder().detectNetwork().penaltyDeathOnNetwork().build() // every app has it there
        val allowed = StrictMode.ThreadPolicy.Builder(app).permitNetwork().build().toString()
        assertNotEquals(app.toString(), allowed)
        val seen = mutableSetOf<String>()
        this.app.server.beforeStat = { seen += StrictMode.getThreadPolicy().toString() }
        try {
            StrictMode.setThreadPolicy(app)
            provider.queryDocument(id("Aufsatz.txt"), null).close()
            provider.queryChildDocuments(id(""), null, null as String?).close()
            save("neu")
            assertEquals(setOf(allowed), seen)
            assertEquals("and the app keeps its ban", app.toString(), StrictMode.getThreadPolicy().toString())
        } finally {
            StrictMode.setThreadPolicy(before)
        }
    }

    @Test
    fun `signing out and in goes on or is undone when the page is closed`() {
        setUp()
        fun until(what: String, condition: () -> Boolean) {
            val end = System.nanoTime() + 10_000_000_000
            while (!condition()) { assertTrue(what, System.nanoTime() < end); Thread.sleep(10) }
        }
        // A closed page cancels what it has started.
        fun leaveDuring(work: suspend () -> Unit) = runBlocking { launch(start = CoroutineStart.UNDISPATCHED) { work() }.cancelAndJoin() }

        assertNull(signIn())
        val gate = CountDownLatch(1)
        app.server.beforeWrite = { gate.await() }
        save("neu")
        closeArrives()
        leaveDuring { graph.files.signOut() }
        assertEquals("the upload is not cut off", "mia", graph.files.session.value?.user)
        gate.countDown()
        until("signed out afterwards") { graph.files.session.value == null }
        assertEquals("neu", app.server.files["$own/Aufsatz.txt"]!!.decodeToString())

        assertNull(signIn())
        val never = CountDownLatch(1)
        app.server.beforeWrite = { never.await() }
        graph.files.waitMs = 300
        save("zu spät")
        closeArrives()
        leaveDuring { graph.files.signOut() }
        until("signed out although a transfer hangs") { graph.files.session.value == null }
        never.countDown()

        var asked = false
        val answer = CountDownLatch(1)
        app.server.closed = 0
        app.server.beforeConnect = { asked = true; answer.await() }
        runBlocking {
            val page = CoroutineScope(Dispatchers.Default).launch { graph.files.signIn(graph.files.services[0], "mia", "right".toCharArray()) }
            until("the server is asked") { asked }
            page.cancel()
            answer.countDown()
            page.join()
        }
        assertNull(graph.files.session.value)
        until("the unused connection is closed") { app.server.closed > 0 }
    }

    @Test
    fun `nobody reads the name of a file of the person before`() {
        setUp()
        shadowOf(app).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
        assertNull(signIn())
        app.server.beforeWrite = { throw DriveException(DriveProblem.FULL) }
        save("voll")
        closeArrives()
        assertTrue(runBlocking { graph.files.uploads.awaitAll(5_000) })
        assertEquals("the person is told", listOf("Aufsatz.txt"), notices())
        app.getSystemService(NotificationManager::class.java).cancelAll()
        val page = CoroutineScope(Dispatchers.Default).launch { graph.files.uploads.unsaved.settled().collect {} }
        until("the page is open") { graph.files.uploads.isShown }
        graph.files.uploads.retry()
        until("refused again") { unsaved.failed.isNotEmpty() }
        assertTrue(runBlocking { graph.files.uploads.awaitAll(5_000) })
        assertEquals("the page says it", emptyList<String>(), notices())
        runBlocking { page.cancelAndJoin() }
        val gate = CountDownLatch(1)
        app.server.beforeWrite = { gate.await(); throw DriveException(DriveProblem.CLOSED) }
        save("zu spät")
        closeArrives()
        graph.files.end()
        assertEquals("gone with the person", emptyList<String>(), notices())
        gate.countDown()
        assertTrue(runBlocking { graph.files.uploads.awaitAll(5_000) })
        assertEquals("and none comes later", emptyList<String>(), notices())
    }

    private fun until(what: String, condition: () -> Boolean) {
        val end = System.nanoTime() + 10_000_000_000
        while (!condition()) { assertTrue(what, System.nanoTime() < end); Thread.sleep(10) }
    }

    private val unsaved get() = graph.files.uploads.unsaved.value

    private fun read(path: String) =
        android.os.ParcelFileDescriptor.AutoCloseInputStream(provider.openDocument(id(path), "r", null)).use { it.readBytes().decodeToString() }

    @Test
    fun `a file the drive did not take is kept, shown and sent again`() {
        setUp()
        assertNull(signIn())
        app.server.beforeWrite = { throw DriveException(DriveProblem.UNREACHABLE) }
        save("eins")
        closeArrives()
        until("refused") { unsaved.failed.isNotEmpty() }
        assertEquals(Unsaved(0, listOf("Aufsatz.txt"), DriveProblem.UNREACHABLE), unsaved)
        assertEquals("the app sees what it saved", "eins", read("Aufsatz.txt"))
        assertTrue("no sign-out that loses it", !runBlocking { graph.files.signOut() })
        assertEquals("mia", graph.files.session.value?.user)

        val gate = CountDownLatch(1)
        app.server.beforeWrite = { gate.await() } // back, but slow
        graph.files.uploads.retry()
        assertEquals(Unsaved(waiting = 1), unsaved)
        gate.countDown()
        until("stored") { unsaved == Unsaved() }
        assertEquals("eins", app.server.files["$own/Aufsatz.txt"]!!.decodeToString())
        assertTrue("no copy", "$own/Aufsatz (2).txt" !in app.server.files)

        app.server.beforeWrite = { throw DriveException(DriveProblem.UNREACHABLE) }
        save("zwei")
        closeArrives()
        until("refused again") { unsaved.failed.isNotEmpty() }
        app.server.beforeWrite = {}
        save("drei") // newer than what waits
        closeArrives()
        until("the newer one replaces it") { unsaved == Unsaved() }
        assertEquals("drei", app.server.files["$own/Aufsatz.txt"]!!.decodeToString())
        assertTrue("nothing is left on the tablet", File(app.noBackupFilesDir, "drives").walk().none { it.isFile })
        assertTrue(runBlocking { graph.files.signOut() })
        assertTrue(!graph.files.uploads.lost.value)
    }

    @Test
    fun `the tablet tries again by itself`() {
        setUp()
        shadowOf(app).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
        val uploads = graph.files.uploads
        val connectivity = shadowOf(app.getSystemService(android.net.ConnectivityManager::class.java))
        // Robolectric keeps one list for all tests: another part of the app, or what a test before left running, may be in it.
        fun watching() = connectivity.networkCallbacks.filter { it.javaClass.name.contains(".files.") }
        val seen = java.util.Collections.synchronizedList(mutableListOf<Unsaved>())
        val page = CoroutineScope(Dispatchers.Default).launch(start = CoroutineStart.UNDISPATCHED) { uploads.unsaved.collect(seen::add) }
        assertNull(signIn())
        uploads.firstPauseMs = 20
        val tries = java.util.concurrent.atomic.AtomicInteger()
        app.server.beforeWrite = { if (tries.incrementAndGet() < 4) throw DriveException(DriveProblem.UNREACHABLE) }
        save("eins")
        closeArrives()
        until("stored without a touch") { app.server.files["$own/Aufsatz.txt"]!!.decodeToString() == "eins" && unsaved == Unsaved() }
        assertEquals(4, tries.get())
        assertEquals("the sign stays until then", 1, seen.count { it.failed.isNotEmpty() })
        runBlocking { page.cancelAndJoin() }

        app.server.beforeWrite = { tries.incrementAndGet(); throw DriveException(DriveProblem.UNREACHABLE) }
        save("zwei")
        closeArrives()
        until("several tries") { tries.get() > 7 }
        assertEquals("told once", listOf("Aufsatz.txt"), notices())
        app.server.beforeWrite = {}
        uploads.retry()
        until("by hand it goes on at once") { unsaved == Unsaved() }
        until("the round of tries has ended") { watching().isEmpty() }

        tries.set(0)
        uploads.firstPauseMs = 60_000
        app.server.beforeWrite = { if (tries.incrementAndGet() == 1) throw DriveException(DriveProblem.UNREACHABLE) }
        save("drei")
        closeArrives()
        until("refused") { unsaved.failed.isNotEmpty() }
        until("the tablet watches the network") { watching().isNotEmpty() }
        val network = org.robolectric.shadows.ShadowNetwork.newInstance(7)
        watching().forEach { it.onLost(network); it.onAvailable(network) }
        until("sent as soon as the network is back") { unsaved == Unsaved() }
        assertEquals("drei", app.server.files["$own/Aufsatz.txt"]!!.decodeToString())
        until("nobody watches any more") { watching().isEmpty() }

        val chances = mapOf<String, () -> Unit>(
            "Android gives the network back after a rest" to {
                watching().forEach { it.onBlockedStatusChanged(network, true); it.onBlockedStatusChanged(network, false) }
            },
            "somebody asks for it" to uploads::retry,
            "the screen goes on" to {
                app.sendBroadcast(android.content.Intent(android.content.Intent.ACTION_SCREEN_ON))
                shadowOf(android.os.Looper.getMainLooper()).idle()
            },
        )
        for ((what, happens) in chances) {
            tries.set(0)
            save(what)
            closeArrives()
            until("refused") { unsaved.failed.isNotEmpty() }
            until("the tablet watches the network") { watching().isNotEmpty() }
            Thread.sleep(200)
            assertEquals("it waits", 1, tries.get())
            happens()
            until("sent as soon as $what") { unsaved == Unsaved() }
            until("nobody watches any more") { watching().isEmpty() }
        }

        tries.set(0)
        uploads.firstPauseMs = 20
        app.server.beforeWrite = { tries.incrementAndGet(); throw DriveException(DriveProblem.SIGN_IN) }
        save("vier")
        closeArrives()
        until("refused") { unsaved.failed.isNotEmpty() }
        Thread.sleep(200)
        assertEquals("a refused password is not tried again and again", 1, tries.get())

        app.server.beforeWrite = { tries.incrementAndGet(); throw DriveException(DriveProblem.UNREACHABLE) }
        uploads.retry()
        until("tried again") { tries.get() > 3 }
        graph.files.end()
        assertTrue(runBlocking { uploads.awaitAll(5_000) })
        val last = tries.get()
        Thread.sleep(300)
        assertEquals("nothing after the person has left", last, tries.get())

        assertNull(signIn())
        uploads.firstPauseMs = 60_000
        save("fünf")
        closeArrives()
        until("refused") { unsaved.failed.isNotEmpty() }
        graph.files.end() // while the tablet waits for its next try
        assertNull(signIn())
        uploads.firstPauseMs = 20
        tries.set(0)
        save("sechs")
        closeArrives()
        until("the next person is helped as well") { tries.get() > 3 }
    }

    @Test
    fun `whoever loses the sign-in with the app is told, and only they`() {
        setUp()
        fun again() = FilesController(app, graph, app.server) // as after a crash
        assertTrue("nobody was signed in", !again().cutOff.value)
        assertNull(signIn())
        val next = again()
        assertTrue(next.cutOff.value)
        assertTrue("until they sign in or the tablet is emptied", again().cutOff.value)
        runBlocking { next.leave() }
        assertTrue("a reset forgets it", !next.cutOff.value && !again().cutOff.value)

        assertNull(signIn())
        val names = app.createDeviceProtectedStorageContext().getSharedPreferences("state", android.content.Context.MODE_PRIVATE).all.values.joinToString()
        assertTrue("nobody can read who it was", "mia" !in names)
        graph.blocks.set(Block.DRIVES, true, null)
        until("locked drives end the sign-in") { graph.files.session.value == null }
        assertTrue("and the person is told", graph.files.cutOff.value)
    }

    /** The storage of this test never gets ready, so a reset begins but does not end. */
    private fun emptying(what: String) = until(what) { graph.reset.status.value is ResetState.Running && !graph.state.hasOwner && graph.files.session.value == null }

    private fun signedIn() {
        setUp()
        graph.state.finished = true
        graph.state.lastResetBoot = graph.bootCount()
        assertNull(signIn())
    }

    @Test
    fun `signing out empties the tablet without a further question`() {
        signedIn()
        assertTrue(runBlocking { graph.signOut() })
        emptying("after the sign-out")
        assertTrue(!graph.files.cutOff.value && !graph.files.uploads.lost.value)
    }

    @Test
    fun `a drive that takes too long leaves the person the choice`() {
        signedIn()
        graph.files.waitMs = 300
        val never = CountDownLatch(1)
        app.server.beforeWrite = { never.await() }
        save("zu spät")
        closeArrives()
        assertTrue(!runBlocking { graph.signOut() })
        assertEquals("mia", graph.files.session.value?.user)
        assertTrue("nothing has happened", !graph.reset.isBootResetDue() && graph.reset.status.value is ResetState.Idle)
        graph.signOutAnyway()
        emptying("trotzdem trennen")
        assertTrue("they have read it", !graph.files.uploads.lost.value)
        never.countDown()
    }

    @Test
    fun `whoever closes the page while signing out wants to leave`() {
        signedIn()
        graph.files.waitMs = 300
        val never = CountDownLatch(1)
        app.server.beforeWrite = { never.await() }
        save("zu spät")
        closeArrives()
        runBlocking {
            val page = launch(start = CoroutineStart.UNDISPATCHED) { graph.signOut() }
            assertTrue("if the app dies now, the next start empties the tablet", graph.reset.isBootResetDue())
            page.cancelAndJoin()
        }
        emptying("although the page is closed")
        assertTrue("and what was lost is told", graph.files.uploads.lost.value)
        never.countDown()
    }

    @Test
    fun `nobody signs in on what somebody else has left`() {
        signedIn()
        graph.files.end() // cut off, not signed out
        val again = runBlocking { graph.files.signIn(graph.files.services[0], " SCHULE\\Mia ", "right".toCharArray()) }
        assertEquals("the same person goes on, however they type their name", SignInAnswer.Done, again)
        graph.files.end()
        val answer = runBlocking { graph.files.signIn(graph.files.services[0], "ben", "right".toCharArray()) }
        assertEquals(R.string.files_other_person, (answer as SignInAnswer.Refused).text)
        emptying("for the other person")
    }

    @Test
    fun `a page that was closed keeps what it could not store`() {
        setUp()
        assertNull(signIn())
        val session = graph.files.session.value!!
        app.server.beforeWrite = { throw DriveException(DriveProblem.FULL) }
        fun add(name: String, unseen: Boolean) = assertThrows(DriveException::class.java) {
            graph.files.uploads.add(session, "0", DrivePath.ROOT, name, { unseen }) { it.writeText("x") }
        }
        add("gesehen.txt", unseen = false)
        assertEquals("the page says it itself", Unsaved(), unsaved)
        add("Bild.png", unseen = true)
        assertEquals(listOf("Bild.png"), unsaved.failed)
        app.server.beforeWrite = {}
        graph.files.uploads.retry()
        until("stored") { unsaved == Unsaved() }
        assertEquals("x", app.server.files["$own/Bild.png"]!!.decodeToString())
    }

    @Test
    fun `a reset gives waiting files one more chance and then goes on`() {
        setUp()
        assertNull(signIn())
        app.server.beforeWrite = { throw DriveException(DriveProblem.UNREACHABLE) }
        save("eins")
        closeArrives()
        until("refused") { unsaved.failed.isNotEmpty() }
        app.server.beforeWrite = {}
        runBlocking { graph.files.leave() }
        assertEquals("eins", app.server.files["$own/Aufsatz.txt"]!!.decodeToString())
        assertNull(graph.files.session.value)
        assertTrue("nothing was lost", !graph.files.uploads.lost.value)

        assertNull(signIn())
        val never = CountDownLatch(1)
        app.server.beforeWrite = { never.await() }
        graph.files.waitMs = 300
        save("zu spät")
        closeArrives()
        until("on its way") { unsaved.waiting == 1 }
        runBlocking { graph.files.leave() }
        assertNull(graph.files.session.value)
        assertTrue("the next start screen says it", graph.files.uploads.lost.value)
        assertEquals("without a name", Unsaved(), unsaved)
        assertNull(signIn())
        never.countDown()
        Thread.sleep(200)
        assertEquals("nor to the next person", Unsaved(), unsaved)
    }

    @Test
    fun `what a crash left behind`() {
        shadowOf(app).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
        val dir = File(app.filesDir, "left")
        fun leave(boot: String) = File(dir, "$boot/x").apply { parentFile!!.mkdirs(); writeText("geheim") }
        val uploads = Uploads(app, graph.files, dir, graph.scope)
        leave("4")
        uploads.clearLeftovers(5)
        assertTrue("only opened, perhaps never changed", !uploads.lost.value)
        File(dir, "4/x.saved").apply { parentFile!!.mkdirs() }.writeText("geheim")
        uploads.clearLeftovers(5)
        assertTrue("the start screen says it after a restart", uploads.lost.value)
        assertEquals("another person sits there, perhaps in some app", emptyList<String>(), notices())
        uploads.lostSeen()
        assertTrue(!uploads.lost.value)
        leave("5")
        uploads.clearLeftovers(5)
        assertEquals(listOf(app.getString(R.string.files_lost)), notices())
        assertTrue(!dir.exists())
    }

    @Test
    fun `only the files of others are taken from the share menu`() {
        fun may(uri: String) = mayRead(Uri.parse(uri), app.packageName)
        assertTrue(may("content://com.example.photos/1"))
        listOf(
            "content://${DriveDocumentsProvider.AUTHORITY}/document/0", "content://0@${DriveDocumentsProvider.AUTHORITY}/document/0",
            "content://0@${app.packageName}.setup/status", "content:///x", "file:///data/data/${app.packageName}/x",
        ).forEach { assertTrue(it, !may(it)) }
    }

    @Test
    fun `nothing but a drive of the school may use http`() {
        assertThrows(java.io.IOException::class.java) { runBlocking { HttpDownloads().text("http://127.0.0.1:9/x") } }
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
    fun `half of a copy is not stored, half of what an app wrote is`() {
        setUp()
        assertNull(signIn())
        val session = graph.files.session.value!!
        val drive = id("Aufsatz.txt").substringBefore(":").substringAfter("-")
        lateinit var end: (java.io.IOException?) -> Unit
        graph.files.uploads.openFile = { file, mode, closed ->
            end = closed
            android.os.ParcelFileDescriptor.open(file, mode)
        }
        fun breakOff(name: String, isCopy: Boolean) {
            app.server.files["$own/$name"] = ByteArray(0) // as createDocument leaves it
            val path = io.github.wi_wissen.goldfish.drives.DrivePath.ROOT.child(name)
            val opened = graph.files.uploads.open(session, drive, path, "w", isCopy) { session.use(drive) { it.stat(path) } }
            android.os.ParcelFileDescriptor.AutoCloseOutputStream(opened).use { it.write("halb".toByteArray()) }
            end(java.io.IOException("the other side is dead"))
            assertTrue(runBlocking { graph.files.uploads.awaitAll(5_000) })
        }
        breakOff("Film.mp4", isCopy = true)
        assertNull(app.server.files["$own/Film.mp4"])
        breakOff("Notiz.txt", isCopy = false)
        assertEquals("halb", app.server.files["$own/Notiz.txt"]!!.decodeToString())
    }

    @Test
    fun `somebody else saved meanwhile, so both stay`() {
        setUp()
        assertNull(signIn())
        write(id("Aufsatz.txt"), "von mir") { app.server.files["$own/Aufsatz.txt"] = "von ihr".toByteArray() }
        assertEquals("von ihr", app.server.files["$own/Aufsatz.txt"]!!.decodeToString())
        assertEquals("von mir", app.server.files["$own/Aufsatz (2).txt"]!!.decodeToString())
    }

    @Test
    fun names() {
        assertEquals(listOf("a.b.txt", "a.b (2).txt", "a.b (3).txt"), Uploads.names("a.b.txt").take(3).toList())
        assertEquals(listOf(".x", ".x (2)"), Uploads.names(".x").take(2).toList())
        assertEquals("x.pdf", DriveDocumentsProvider.named("x.pdf", "application/pdf"))
    }

    private fun shot(name: String, content: @Composable () -> Unit) = compose.bothLooks(name.removeSuffix("-dark"), content)

    private val services = listOf(ServiceChoice("Schulserver", false), ServiceChoice("LernSax", true))

    @Test fun signInScreen() = shot("files-sign-in") { SignInScreen(SignInState(services), {}, {}) { _, _, _ -> } }

    @Test
    @Config(qualifiers = "de-w600dp-h960dp-port-night-mdpi", application = TestApp::class)
    fun signInProblem() = shot("files-sign-in-problem-dark") {
        SignInScreen(SignInState(services.drop(1), problem = "Benutzername oder Passwort ist falsch."), {}) { _, _, _ -> }
    }

    @Test fun drives() = shot("files-drives") {
        FolderScreen(
            FolderState(null, "mia.muster", listOf(FileRow("0", "Mein Laufwerk", true), FileRow("1", "Klasse 7b", true), FileRow("2", "Tausch", true, "Der Server ist nicht erreichbar. Prüfe die Netzwerkverbindung.", true), FileRow("tablet", "Dateien auf diesem Tablet", true))),
            object : FolderActions {},
        )
    }

    @Test fun folder() = shot("files-folder") {
        FolderScreen(
            FolderState("Mein Laufwerk", "mia.muster", listOf(FileRow("a", "Physik", true, "18.12.2026, 10:12"), FileRow("b", "Aufsatz.odt", false, "24 kB · 20.12.2026, 09:30"), FileRow("c", "Plakat.pdf", false, "1,8 MB · 21.12.2026, 11:05"))),
            object : FolderActions {},
        )
    }

    @Test fun folderUnsaved() = shot("files-unsaved") {
        FolderScreen(
            FolderState("Mein Laufwerk", "mia.muster", listOf(FileRow("b", "Aufsatz.odt", false, "24 kB · 20.12.2026, 09:30")), unsaved = Unsaved(1, listOf("Aufsatz.odt"), DriveProblem.UNREACHABLE)),
            object : FolderActions {},
        )
    }

    @Test fun signOutAsks() = shot("files-sign-out") { SignOutDialog({}, {}) }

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
