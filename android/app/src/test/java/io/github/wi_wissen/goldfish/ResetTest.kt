package io.github.wi_wissen.goldfish

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.wi_wissen.goldfish.config.ConfigFile
import io.github.wi_wissen.goldfish.reset.ResetController
import io.github.wi_wissen.goldfish.reset.ResetReport
import io.github.wi_wissen.goldfish.reset.ResetRunner
import io.github.wi_wissen.goldfish.reset.ResetState
import io.github.wi_wissen.goldfish.reset.ResetStep
import io.github.wi_wissen.goldfish.reset.ResetStepId
import io.github.wi_wissen.goldfish.reset.ResetSteps
import io.github.wi_wissen.goldfish.reset.SharedStorage
import io.github.wi_wissen.goldfish.store.ConfigStore
import io.github.wi_wissen.goldfish.store.LocalState
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runBlocking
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
import java.nio.file.Files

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
        state.resetsAtBoot = true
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
    fun `teacher tablets and tablets without setup are not emptied`() = runTest {
        val controller = ResetController(this, state, ResetRunner(emptyList()), { boot })
        assertFalse(controller.isBootResetDue())
        state.finished = true
        assertFalse(controller.isBootResetDue())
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
        state.resetsAtBoot = true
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
        state.resetsAtBoot = true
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
        state.resetsAtBoot = true
        repeat(ResetController.MAX_ATTEMPTS) { interrupted() }
        val controller = ResetController(this, state, ResetRunner(emptyList()), { boot })
        controller.ensureBootReset()
        assertEquals(ResetState.Stuck, controller.status.value)
        controller.forget()
        assertEquals(ResetState.Idle, controller.status.value)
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
            device, config::settings, { null },
            { listOf("org.example.browser", "org.example.one", "own") },
            SharedStorage(folder.newFolder("sdcard")) { true }, { true }, "own",
        )
        val report = ResetRunner(steps.all()).run()
        assertEquals(listOf("org.example.one", "org.example.two", "org.example.browser"), device.cleared)
        assertEquals(listOf("org.example.two"), report.steps.first().failures)
        assertEquals(ResetStepId.entries, report.steps.map { it.step })
        assertEquals(listOf("wallpaper null", "brightness 60", "volume 30", "wifi School"), device.calls)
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
