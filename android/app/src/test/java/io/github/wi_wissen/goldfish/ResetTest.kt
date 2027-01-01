package io.github.wi_wissen.goldfish

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.wi_wissen.goldfish.admin.DeviceControl
import io.github.wi_wissen.goldfish.config.ConfigFile
import io.github.wi_wissen.goldfish.reset.ResetController
import io.github.wi_wissen.goldfish.reset.ResetReport
import io.github.wi_wissen.goldfish.reset.ResetRunner
import io.github.wi_wissen.goldfish.reset.ResetState
import io.github.wi_wissen.goldfish.reset.ResetStep
import io.github.wi_wissen.goldfish.reset.ResetStepId
import io.github.wi_wissen.goldfish.reset.ResetSteps
import io.github.wi_wissen.goldfish.reset.SharedStorage
import io.github.wi_wissen.goldfish.reset.StepResult
import io.github.wi_wissen.goldfish.store.ConfigStore
import io.github.wi_wissen.goldfish.store.LocalState
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import java.io.File
import java.io.IOException
import java.nio.file.AccessDeniedException
import java.nio.file.FileSystemException
import java.nio.file.Files
import kotlin.concurrent.thread

@RunWith(AndroidJUnit4::class)
class ResetTest {
    @get:Rule val folder = TemporaryFolder()
    private val state = LocalState(ApplicationProvider.getApplicationContext<Context>())
    private val device = FakeDevice()
    private var boot = 5

    @Test
    fun `a failing or hanging step never stops the next one`() = runTest {
        val report = ResetRunner(
            listOf(
                ResetStep(ResetStepId.APPS, 1000) { awaitCancellation() },
                ResetStep(ResetStepId.STORAGE, 1000) { throw IOException("secret name") },
                ResetStep(ResetStepId.WIFI, 1000) { emptyList() },
            ),
            now = { 42 },
        ).run()
        assertEquals(listOf("timeout"), report.steps[0].failures)
        assertEquals(listOf("IOException"), report.steps[1].failures)
        assertTrue(report.steps[2].ok)
        assertFalse(report.ok)
        assertEquals(report, ResetReport.parse(report.toJson()))
        assertNull(ResetReport.parse("{}"))
    }

    @Test
    fun `every start is handled once`() = runTest {
        state.finished = true
        var runs = 0
        val gate = CompletableDeferred<Unit>()
        val controller = ResetController(
            this, state,
            ResetRunner(listOf(ResetStep(ResetStepId.APPS, 60_000) { runs++; gate.await(); emptyList() })),
            { boot },
        )
        controller.ensureBootReset()
        controller.ensureBootReset() // the receiver and the start screen both ask
        runCurrent()
        assertTrue(controller.status.value is ResetState.Running)
        assertTrue("not done yet", controller.isBootResetDue())
        gate.complete(Unit)
        advanceUntilIdle()
        assertEquals(ResetState.Idle, controller.status.value)
        controller.ensureBootReset()
        advanceUntilIdle()
        assertEquals(1, runs)

        boot++
        controller.ensureBootReset()
        advanceUntilIdle()
        assertEquals(2, runs)
        assertTrue(controller.start())
        advanceUntilIdle()
        assertEquals("on demand", 3, runs)
        assertFalse(controller.isBootResetDue())
    }

    @Test
    fun `a tablet without setup is not emptied, one on which somebody was signing out is`() = runTest {
        var runs = 0
        val runner = ResetRunner(listOf(ResetStep(ResetStepId.APPS, 60_000) { runs++; emptyList() }))
        fun again() = ResetController(this, state, runner, { boot })
        assertFalse(again().isBootResetDue())
        state.finished = true
        state.lastResetBoot = boot
        again().ensureBootReset()
        advanceUntilIdle()
        assertEquals(0, runs)

        val controller = again()
        controller.announce()
        controller.withdraw() // "Abbrechen"
        controller.ensureBootReset()
        advanceUntilIdle()
        assertEquals(0, runs)

        controller.announce()
        again().ensureBootReset() // the app has died before the reset began
        advanceUntilIdle()
        assertEquals(1, runs)
        assertFalse(again().isBootResetDue())
    }

    @Test
    fun `the update does not empty a teacher tablet that is in use`() {
        val prefs = ApplicationProvider.getApplicationContext<Context>().createDeviceProtectedStorageContext().getSharedPreferences("state", Context.MODE_PRIVATE)
        state.finished = true
        prefs.edit().putBoolean("resets_at_boot", false).commit()
        state.takeOver(boot)
        assertEquals(boot, state.lastResetBoot)
        state.takeOver(boot + 1)
        assertEquals("only once, from then on it is emptied like every other", boot, state.lastResetBoot)
        state.lastResetBoot = -1
        prefs.edit().putBoolean("resets_at_boot", true).commit()
        state.takeOver(boot)
        assertEquals("a pupil tablet has always been emptied", -1, state.lastResetBoot)
    }

    /** A process that dies in its reset, or a tablet that is switched off. */
    private suspend fun interrupted(ask: (ResetController) -> Unit = ResetController::ensureBootReset) = coroutineScope {
        val life = CoroutineScope(coroutineContext + Job())
        val never = ResetRunner(listOf(ResetStep(ResetStepId.APPS, 60_000) { awaitCancellation() }))
        val controller = ResetController(life, state, never, { boot })
        ask(controller)
        yield()
        assertTrue(controller.status.value is ResetState.Running)
        val left = state.lastResetBoot to state.resetAttempts
        life.cancel()
        yield()
        assertEquals("nothing but the attempt is noted", left, state.lastResetBoot to state.resetAttempts)
    }

    @Test
    fun `switching off in the middle never opens the tablet`() = runTest {
        state.finished = true
        repeat(5) {
            interrupted()
            boot++
        }
        var runs = 0
        val controller = ResetController(this, state, ResetRunner(listOf(ResetStep(ResetStepId.APPS, 1) { runs++; emptyList() })), { boot })
        controller.ensureBootReset()
        advanceUntilIdle()
        assertEquals(1, runs)
        assertEquals(ResetState.Idle, controller.status.value)
        assertFalse(controller.isBootResetDue())
        assertTrue(state.resetReport!!.ok)
    }

    @Test
    fun `after three crashes in one boot the tablet stays closed until a reset works`() = runTest {
        state.finished = true
        repeat(ResetController.MAX_ATTEMPTS) { interrupted() }
        var runs = 0
        fun controller() =
            ResetController(this, state, ResetRunner(listOf(ResetStep(ResetStepId.APPS, 1) { runs++; emptyList() })), { boot })
        val closed = controller()
        repeat(2) { closed.ensureBootReset() }
        advanceUntilIdle()
        assertEquals(0, runs)
        assertEquals(ResetState.Stuck, closed.status.value)
        assertTrue(closed.isBootResetDue())
        assertEquals(listOf("interrupted"), state.resetReport!!.steps.single().failures)
        assertTrue("from Geräte-Einrichtung", closed.start())
        advanceUntilIdle()
        assertEquals(ResetState.Idle, closed.status.value)
        assertEquals(1, runs)
        assertFalse(closed.isBootResetDue())
        assertNull(state.resetAttempts)

        repeat(ResetController.MAX_ATTEMPTS) { interrupted { it.start() } }
        boot++
        val next = controller()
        next.ensureBootReset()
        advanceUntilIdle()
        assertEquals("a restart tries again", 2, runs)
        assertEquals(ResetState.Idle, next.status.value)
    }

    @Test
    fun `a tablet that is no longer managed is not closed`() = runTest {
        state.finished = true
        repeat(ResetController.MAX_ATTEMPTS) { interrupted() }
        val controller = ResetController(this, state, ResetRunner(emptyList()), { boot })
        controller.ensureBootReset()
        assertEquals(ResetState.Stuck, controller.status.value)
        controller.forget()
        assertEquals(ResetState.Idle, controller.status.value)
    }

    @Test
    fun `files that stay keep the tablet closed, an app that stays does not`() = runTest {
        state.finished = true
        var left = listOf("2 files")
        val steps = listOf(ResetStep(ResetStepId.APPS, 1) { listOf("org.example.one") }, ResetStep(ResetStepId.STORAGE, 1) { left })
        val controller = ResetController(this, state, ResetRunner(steps), { boot })
        controller.ensureBootReset()
        advanceUntilIdle()
        assertEquals(ResetState.Stuck, controller.status.value)
        assertTrue(controller.isBootResetDue())
        assertEquals("the reason stays readable", left, state.resetReport!!.steps.last().failures)
        left = emptyList()
        boot++
        val next = ResetController(this, state, ResetRunner(steps), { boot })
        next.ensureBootReset()
        advanceUntilIdle()
        assertEquals(ResetState.Idle, next.status.value)
        assertFalse("still told", state.resetReport!!.ok)
    }

    @Test
    fun `files that stay are tried again until they are gone, and the tablet stays closed so long`() = runTest {
        state.finished = true
        var left = 4
        var runs = 0
        var repairing = false
        val storage = ResetStep(ResetStepId.STORAGE, 1_000) { runs++; if (left-- > 0) listOf("3 left") else emptyList() }
        val controller = ResetController(backgroundScope, state, ResetRunner(listOf(storage)), { 7 }, minimumMs = 0, mayTryAgain = { !repairing })
        val seen = mutableListOf<ResetState>()
        backgroundScope.launch { controller.status.collect(seen::add) }
        controller.ensureBootReset()
        runCurrent()
        assertEquals(ResetState.Stuck, controller.status.value)
        assertTrue("the reset of this start is still due", controller.isBootResetDue())
        advanceTimeBy(ResetController.AGAIN_MS[0] + 1)
        assertEquals(2, runs)
        repairing = true
        advanceTimeBy(ResetController.AGAIN_MS[1] + 1)
        assertEquals("not under the hands of an admin", 2, runs)
        repairing = false
        controller.tryAgain()
        runCurrent()
        assertEquals("somebody takes the tablet", 3, runs)
        advanceTimeBy(ResetController.AGAIN_MS[2] + 1)
        assertFalse("never open in between", ResetState.Idle in seen.drop(1))
        advanceTimeBy(ResetController.AGAIN_MS[3] + 1)
        assertEquals(5, runs)
        assertEquals(ResetState.Idle, controller.status.value)
        assertFalse(controller.isBootResetDue())
        advanceTimeBy(3_600_000)
        assertEquals(5, runs)
    }

    @Test
    fun `files that stay for ever do not keep the tablet busy for ever`() = runTest {
        state.finished = true
        var runs = 0
        val controller = ResetController(backgroundScope, state, ResetRunner(listOf(ResetStep(ResetStepId.STORAGE, 1_000) { runs++; listOf("1 left") })), { 7 }, minimumMs = 0)
        controller.ensureBootReset()
        advanceTimeBy(24 * 3_600_000L)
        assertEquals(1 + ResetController.AGAIN_MS.size, runs)
        assertEquals(ResetState.Stuck, controller.status.value)
        controller.tryAgain()
        runCurrent()
        assertEquals("but whoever takes the tablet starts it once more", 2 + ResetController.AGAIN_MS.size, runs)
    }

    @Test
    fun `a process that does not get to see the storage makes room for a new one, but not for ever`() = runTest {
        state.finished = true
        var runs = 0
        var ended = 0
        val report = ResetReport(0, listOf(StepResult(ResetStepId.STORAGE, listOf("not readable"))))
        assertTrue(report.leavesFiles && report.isOutOfReach)
        assertFalse(ResetReport(0, listOf(StepResult(ResetStepId.STORAGE, listOf("1 left {IOException=1}")))).isOutOfReach)
        fun process() = ResetController(
            backgroundScope, state, ResetRunner(listOf(ResetStep(ResetStepId.STORAGE, 1_000) { runs++; listOf("not readable") })), { boot }, minimumMs = 0, restartApp = { ended++ },
        ).apply { ensureBootReset(); runCurrent() }
        process()
        assertEquals(Pair(1, 1), Pair(runs, ended))
        process()
        val last = process()
        assertEquals("the third one stays", Pair(3, 2), Pair(runs, ended))
        assertEquals(ResetState.Stuck, last.status.value)
        advanceTimeBy(3_600_000)
        assertEquals("and goes on trying without ending itself", 2, ended)
        assertEquals(3 + ResetController.AGAIN_MS.size, runs)
        assertEquals(ResetState.Stuck, last.status.value)
        // After the next start of the tablet it counts anew.
        boot++
        process()
        assertEquals(3, ended)
    }

    @Test
    fun `an app that refuses at first is asked again`() = runTest {
        val config = ConfigStore(folder.root.resolve("config"), testBox())
        val asked = mutableListOf<String>()
        val device = object : DeviceControl by device {
            override fun isInstalled(packageName: String) = true
            override suspend fun clearAppData(packageName: String): Boolean {
                asked += packageName
                return packageName == "good" || packageName == "later" && asked.count { it == "later" } == 2
            }
        }
        val steps = ResetSteps(device, config::settings, { device.setWallpaper(null) }, { listOf("good", "later", "never") }, SharedStorage(folder.root) { true }, { emptyList() }, { true }, "own")
        assertEquals(listOf("never"), steps.clearApps())
        assertEquals(listOf("good", "later", "never", "later", "never", "never"), asked)
    }

    @Test
    fun `an error of the machine is a failed step`() = runTest {
        val report = ResetRunner(listOf(ResetStep(ResetStepId.STORAGE, 1000) { throw StackOverflowError() })).run()
        assertEquals(listOf("StackOverflowError"), report.steps.single().failures)
    }

    @Test
    fun `all steps in the order of the specification`() = runBlocking { // real threads, real time
        val config = ConfigStore(folder.root.resolve("config"), testBox())
        config.fill(
            ConfigFile.DEVICE to DEVICE_JSON,
            ConfigFile.NETWORK to NETWORK_JSON,
            ConfigFile.ANDROID to """{"version": 1, "apps": [
                {"package": "org.example.one", "source": "fdroid"}, {"package": "org.example.gone", "source": "fdroid"}],
                "kiosk": {"enabled": false, "packages": ["org.example.two"]}}""",
        )
        device.installed = mutableSetOf("org.example.one", "org.example.two", "org.example.browser")
        device.notClearable += "org.example.two"
        val steps = ResetSteps(
            device, config::settings, { device.setWallpaper(null) },
            { listOf("org.example.browser", "org.example.one", "own") },
            SharedStorage(folder.newFolder("sdcard")) { true }, { emptyList() }, { true }, "own",
            forgetDeleted = { device.calls += "list" }, wakeKeyboard = { device.calls += "keyboard" },
        )
        val report = ResetRunner(steps.all()).run()
        assertEquals(
            "the one that refuses is asked twice more",
            listOf("org.example.one", "org.example.two", "org.example.browser", "org.example.two", "org.example.two"), device.cleared,
        )
        assertEquals(listOf("org.example.two"), report.steps.first().failures)
        assertEquals(ResetStepId.entries, report.steps.map { it.step })
        assertEquals(listOf("list", "wallpaper null", "brightness 60", "volume 30", "wifi School", "keyboard"), device.calls)
    }

    private val short = List(8) { 20L }

    private fun until(condition: () -> Boolean) {
        repeat(200) { if (condition()) return else Thread.sleep(10) }
        assertTrue(condition())
    }

    private fun pupilsFiles() = folder.newFolder("sdcard").also { root ->
        repeat(20) { File(root, "Pictures/$it").mkdirs(); File(root, "Pictures/$it/a.jpg").writeText("x") }
    }

    @Test
    fun `storage that refuses at first is empty in the end`() = runBlocking {
        val root = pupilsFiles()
        var calls = 0
        val storage = SharedStorage(root, short, remove = { if (++calls <= 70) throw FileSystemException("secret.jpg", null, "I/O error") else Files.delete(it) }) { true }
        assertEquals(emptyList<String>(), storage.empty())
        assertEquals(emptyList<File>(), root.walk().filter { it.isFile }.toList())
    }

    @Test
    fun `storage that never gets empty is reported without names`() = runBlocking {
        val root = pupilsFiles()
        val storage = SharedStorage(root, short, remove = { if (it.endsWith("a.jpg")) throw AccessDeniedException("$it") else Files.delete(it) }) { true }
        assertEquals(listOf("40 left {AccessDeniedException=20}"), storage.empty())
        assertEquals(listOf("not readable"), SharedStorage(File(root, "gone"), short) { true }.empty())
        assertEquals("no access", listOf("no access"), SharedStorage(root, short, mountTimeoutMs = 10) { false }.empty())
    }

    @Test
    fun `nobody believes a deletion that has done nothing`() = runBlocking {
        val root = pupilsFiles()
        assertEquals(listOf("40 left {}"), SharedStorage(root, short, remove = {}) { true }.empty())
        File(root, "Pictures/0/a.jpg").setLastModified(System.currentTimeMillis() + 86_400_000)
        assertEquals("a time in the future proves nothing", listOf("40 left {}"), SharedStorage(root, short, remove = {}) { true }.empty())
    }

    @Test
    fun `a folder with a name of its own counts`() = runBlocking {
        val root = folder.newFolder("sdcard")
        File(root, "Bewerbung Max Muster").mkdirs()
        val storage = SharedStorage(root, short, remove = { throw AccessDeniedException("$it") }) { true }
        assertEquals(listOf("1 left {AccessDeniedException=1}"), storage.empty())
    }

    @Test
    fun `an app that writes its own file again does not close the tablet`() = runBlocking {
        val root = pupilsFiles()
        val log = File(root, "Android/media/org.example/log.txt").apply { parentFile!!.mkdirs(); writeText("x") }
        val storage = SharedStorage(root, short, remove = { Files.delete(it); if (it == log.toPath()) thread { Thread.sleep(3); log.writeText("new") }.let { } }) { true }
        assertEquals(emptyList<String>(), storage.empty())
        until { log.isFile }
    }

    @Test
    fun `shared storage is empty afterwards and links are not followed`() = runBlocking {
        val root = folder.newFolder("sdcard")
        val outside = File(folder.newFolder("outside"), "keep.txt").apply { writeText("x") }
        fun file(path: String) = File(root, path).apply { parentFile!!.mkdirs(); writeText("x") }
        file("Download/a/b/c.pdf")
        file("DCIM/photo.jpg")
        file(".hidden")
        file("Android/media/org.example/voice.ogg")
        val data = file("Android/data/org.example/own.db")
        Files.createSymbolicLink(File(root, "link").toPath(), outside.parentFile!!.toPath())
        assertEquals(emptyList<String>(), SharedStorage(root) { true }.empty())
        val left = root.walk().filter { it.isFile }.toList()
        assertEquals("belongs to the app, which is emptied itself", listOf(data), left)
        assertTrue(outside.isFile)
        assertTrue(File(root, "Download").isDirectory && File(root, "Pictures").isDirectory)
    }
}
