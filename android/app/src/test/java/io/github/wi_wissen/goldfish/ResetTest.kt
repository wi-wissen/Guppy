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
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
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

    @Test
    fun `after three crashes the tablet opens with a warning`() = runTest {
        state.finished = true
        state.resetsAtBoot = true
        state.resetAttempts = ResetController.MAX_ATTEMPTS
        val controller = ResetController(this, state, ResetRunner(listOf(ResetStep(ResetStepId.APPS, 1) { emptyList() })), { boot })
        controller.ensureBootReset()
        assertEquals(ResetState.Idle, controller.status.value)
        assertFalse(controller.isBootResetDue())
        assertEquals(listOf("interrupted"), state.resetReport!!.steps.single().failures)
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
