package io.github.wi_wissen.goldfish

import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.wi_wissen.goldfish.ApkFiles.apk
import io.github.wi_wissen.goldfish.ApkFiles.zip
import io.github.wi_wissen.goldfish.apps.ApkManifest
import io.github.wi_wissen.goldfish.apps.AppArchive
import io.github.wi_wissen.goldfish.apps.ArchiveProblem
import io.github.wi_wissen.goldfish.apps.DeviceTraits
import io.github.wi_wissen.goldfish.apps.ExtraFile
import io.github.wi_wissen.goldfish.apps.ExtraFiles
import io.github.wi_wissen.goldfish.apps.ExtraFolder
import io.github.wi_wissen.goldfish.apps.HandInstall
import io.github.wi_wissen.goldfish.apps.HandProblem
import io.github.wi_wissen.goldfish.apps.HandState
import io.github.wi_wissen.goldfish.apps.InstallException
import io.github.wi_wissen.goldfish.apps.PackageFacts
import io.github.wi_wissen.goldfish.apps.Packages
import io.github.wi_wissen.goldfish.config.AndroidApp
import io.github.wi_wissen.goldfish.config.AppSource
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.util.zip.ZipFile

@RunWith(AndroidJUnit4::class)
class HandInstallTest {
    @get:Rule val folder = TemporaryFolder()
    private var signer = "ab"
    private var refuse = false
    private var list = emptyList<AndroidApp>()
    private val present = mutableMapOf<String, PackageFacts>()
    private val installs = mutableListOf<Pair<String, Int>>()
    private val kept = mutableListOf<String>()
    private val removed = mutableListOf<String>()

    private val packages = object : Packages {
        override fun installed(packageName: String) = present[packageName]
        override fun inspect(apk: File) = ZipFile(apk).use { zip -> ApkManifest.parse(zip.getInputStream(zip.getEntry("AndroidManifest.xml"))) }
            .let { PackageFacts(it.packageName, it.versionCode, it.versionName, setOf(signer)) }
        override suspend fun install(apk: File, facts: PackageFacts, parts: List<File>) {
            if (refuse) throw InstallException(1)
            assertTrue((parts + apk).all { it.isFile })
            installs += facts.packageName to parts.size
        }
        override fun installedByUs() = emptySet<String>()
        override suspend fun remove(packageName: String) { removed += packageName }
    }
    private var mayPlace = false
    private var placeFails = false
    private val obb by lazy { File(folder.root, "obb") }
    private val extras = object : ExtraFiles {
        override suspend fun canPlace(packageName: String, bytes: Long) = mayPlace && ExtraFolder(obb).canPlace(packageName, bytes)
        override suspend fun place(packageName: String, extras: List<ExtraFile>) = if (placeFails) throw IOException() else ExtraFolder(obb).place(packageName, extras)
    }
    private val work get() = File(folder.root, "by-hand")
    private val hand by lazy {
        HandInstall(
            packages, AppArchive(DeviceTraits(34, listOf("arm64-v8a"), 320, setOf("de"))),
            extras,
            work, "io.github.wi_wissen.goldfish", { list }, { "Beispiel" }, { kept += it }, {},
        )
    }

    private suspend fun read(bytes: ByteArray, name: String = "app.xapk") = hand.read(name) { ByteArrayInputStream(bytes) }.let { hand.state.value }
    private fun failed(problem: ArchiveProblem) = HandState.Failed(HandProblem.File(problem))
    private val parts = zip("a.apk" to apk(), "b.apk" to apk(split = "config.de"), "c.apk" to apk(split = "config.fr"))

    @Test
    fun `an admin sees what is in the file and installs it`() = runTest {
        val ready = read(parts) as HandState.Ready
        assertEquals(listOf("Beispiel", "org.example.app", 1, false), listOf(ready.label, ready.facts.packageName, ready.parts, ready.known))
        assertTrue("nothing happens before", installs.isEmpty() && kept.isEmpty())
        hand.install()
        assertEquals(HandState.Done("Beispiel", "1.7"), hand.state.value)
        assertEquals(listOf("org.example.app" to 1), installs)
        assertEquals("a reset does not remove it", listOf("org.example.app"), kept)
        assertFalse("nothing is left of the file", work.exists())
        hand.dismiss()
        assertNull(hand.state.value)
    }

    @Test
    fun `a single APK works too`() = runTest {
        assertEquals(0, (read(apk(), "app.apk") as HandState.Ready).parts)
        hand.install()
        assertEquals(listOf("org.example.app" to 0), installs)
    }

    @Test
    fun `who signed it must fit what is known`() = runTest {
        list = listOf(AndroidApp("org.example.app", AppSource.SchoolServer, "cd", emptyMap()))
        assertEquals(HandState.Failed(HandProblem.OtherSigner), read(parts))
        signer = "cd"
        assertTrue((read(parts) as HandState.Ready).known)
        list = emptyList()
        present["org.example.app"] = PackageFacts("org.example.app", 6, "1.6", setOf("ef"))
        assertEquals(HandState.Failed(HandProblem.OtherSigner), read(parts))
        signer = "ef"
        assertEquals("1.6", (read(parts) as HandState.Ready).installed)
        present["org.example.app"] = PackageFacts("org.example.app", 8, "1.8", setOf("ef"))
        assertEquals(HandState.Failed(HandProblem.Older), read(parts))
        hand.install()
        assertTrue("a refused file cannot be installed", installs.isEmpty())
    }

    @Test
    fun `what cannot be installed says why`() = runTest {
        assertEquals(failed(ArchiveProblem.DAMAGED), read("no app".toByteArray()))
        assertEquals(failed(ArchiveProblem.ENCRYPTED), read("no app".toByteArray(), "x.apkm"))
        assertEquals(HandState.Failed(HandProblem.Guppy), read(apk("io.github.wi_wissen.goldfish")))
        assertEquals("extra files, but no right to put them there", HandState.Failed(HandProblem.NoExtraFiles), read(zip("a.apk" to apk(), "main.1.org.example.app.obb" to ByteArray(9))))
        hand.read("x") { throw IOException() }
        assertEquals("the stick was pulled out", failed(ArchiveProblem.DAMAGED), hand.state.value)
        hand.read("x") { throw SecurityException() }
        assertEquals(failed(ArchiveProblem.DAMAGED), hand.state.value)
        refuse = true
        read(parts)
        hand.install()
        assertEquals(HandState.Failed(HandProblem.Refused), hand.state.value)
        assertFalse(work.exists())
    }

    @Test
    fun `extra files are put where the app looks for them`() = runTest {
        val name = "main.7.org.example.app.obb"
        val file = zip("a.apk" to apk(), "Android/obb/org.example.app/$name" to ByteArray(9) { 3 })
        mayPlace = true
        assertEquals(1, (read(file) as HandState.Ready).extras)
        assertFalse("nothing is left of the question", File(obb, "org.example.app").exists())
        File(obb, "org.example.app").mkdirs()
        File(obb, "org.example.app/main.6.org.example.app.obb").writeText("old")
        hand.install()
        assertEquals(HandState.Done("Beispiel", "1.7"), hand.state.value)
        assertEquals(listOf(name), File(obb, "org.example.app").list()!!.toList())
        assertArrayEquals(ByteArray(9) { 3 }, File(obb, "org.example.app/$name").readBytes())
        placeFails = true
        read(file)
        hand.install()
        assertEquals(HandState.Failed(HandProblem.NoExtraFiles), hand.state.value)
        assertEquals("an app that would not work does not stay", listOf("org.example.app"), removed)
    }
}
