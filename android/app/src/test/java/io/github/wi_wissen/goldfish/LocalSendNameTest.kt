package io.github.wi_wissen.goldfish

import io.github.wi_wissen.goldfish.localsend.LocalSendNamer
import io.github.wi_wissen.goldfish.localsend.LocalSendNamer.Outcome
import io.github.wi_wissen.goldfish.localsend.LocalSendPage
import io.github.wi_wissen.goldfish.localsend.LocalSendScreen
import io.github.wi_wissen.goldfish.localsend.UiNode
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The name of the tablet in LocalSend (docs/LOCALSEND.md). The pages here have the build of those of LocalSend 1.19.1. */
@OptIn(ExperimentalCoroutinesApi::class)
class LocalSendNameTest {
    private class Memory(override var given: String? = null) : LocalSendNamer.Memory

    /** LocalSend in a language nobody knows. */
    private class Fake(private val scope: TestScope, var stored: String = "Big Blueberry", private val drawnAfter: Long = 5_000) : LocalSendScreen {
        var server = stored
        var tab = 0
        var typed: String? = null // a dialog is open
        var scrolled = false
        var isTransferring = false
        var isAway = false
        var ignoredRestarts = 0
        var isOnline = true
        var settingsDrawnAt = 0L
        val pressed = mutableListOf<String>()

        fun page(): LocalSendPage {
            val nodes = mutableListOf(UiNode(0, -1))
            fun add(parent: Int, label: String = "", button: Boolean = false, clicks: Boolean = button, selected: Boolean = false, edits: Boolean = false, scrolls: Boolean = false, dismisses: Boolean = false, does: String = "") {
                nodes += UiNode(nodes.size, parent, label, button, clicks, selected, edits, scrolls, dismisses, does)
            }
            if (scope.currentTime < drawnAfter) return LocalSendPage(nodes)
            val open = typed
            when {
                isTransferring -> {
                    add(0, "Prenos")
                    add(0, "Prekini", button = true)
                }
                open != null -> {
                    add(0, "Ime")
                    add(0, button = true, does = "dice")
                    add(0, button = true, does = "system")
                    add(0, open, clicks = true, edits = true, does = "field")
                    add(0, "Ne", button = true, does = "cancel")
                    add(0, "Da", button = true, does = "confirm")
                    add(0, "Zapri", clicks = true, dismisses = true, does = "dismiss")
                }
                else -> {
                    listOf("Prejmi", "Pošlji", "Nastavitve").forEachIndexed { at, name -> add(0, "$name\nZavihek", clicks = true, selected = tab == at, does = "tab $at") }
                    if (tab == 0) add(0, server)
                    if (tab == 0) add(0, if (isOnline) "#16 #15" else "Brez povezave")
                    if (tab == 0) add(0, "Povezava", button = true)
                    if (tab == 2 && scope.currentTime >= settingsDrawnAt) add(0, scrolls = true)
                    if (tab == 2 && scrolled) {
                        add(4, button = true, does = "restart")
                        add(4, button = true, does = "stop")
                        add(4, stored, button = true, does = "name")
                    }
                }
            }
            return LocalSendPage(nodes)
        }

        override suspend fun look() = if (isAway) null else page()
        override suspend fun press(node: UiNode): Boolean {
            val what = node.handle as String
            pressed += what
            delay(200) // a page needs a moment
            when (what) {
                "restart" -> if (ignoredRestarts > 0) ignoredRestarts-- else server = stored
                "name" -> typed = stored
                "confirm" -> { stored = typed!!; typed = null }
                "tab 0", "tab 1", "tab 2" -> {
                    tab = what.last().digitToInt()
                    settingsDrawnAt = scope.currentTime + 500
                }
                else -> error(what)
            }
            return true
        }
        override suspend fun type(node: UiNode, text: String) = true.also { typed = text }
        override suspend fun scroll(node: UiNode, down: Boolean) = (scrolled != down).also { scrolled = down }
        override suspend fun dismiss(node: UiNode) = true.also { typed = null }
    }

    private val memory = Memory()
    private var wanted: String? = "r204-07"
    private val namer = LocalSendNamer(memory, clock = { 0 }) { wanted }

    @Test
    fun `the name is as on Goldfish OS`() {
        assertEquals("r204-07", LocalSendNamer.nameOf("r204-07", null))
        assertEquals("mia.muster (r204-07)", LocalSendNamer.nameOf("r204-07", "mia.muster"))
    }

    @Test
    fun `a made-up name becomes that of the tablet, and the receive page is open again`() = runTest {
        val app = Fake(this)
        assertEquals(Outcome.DONE, namer.run(namer.next()!!, app))
        assertEquals(listOf("r204-07", "r204-07", 0), listOf(app.stored, app.server, app.tab))
        assertEquals(listOf("tab 2", "name", "confirm", "restart", "tab 0"), app.pressed)
        assertNull("once is enough: what a person makes of it later is theirs", namer.next())
        wanted = "mia (r204-07)"
        assertEquals("mia (r204-07)", namer.next())
    }

    @Test
    fun `after LocalSend was emptied it is due again`() = runTest {
        namer.run("r204-07", Fake(this))
        namer.forget()
        assertEquals("r204-07", namer.next())
    }

    @Test
    fun `a name that is right already costs no tap`() = runTest {
        val app = Fake(this, stored = "r204-07")
        assertEquals(Outcome.DONE, namer.run("r204-07", app))
        assertEquals(emptyList<String>(), app.pressed)
    }

    @Test
    fun `shared files and a transfer are left alone, and it is tried the next time`() = runTest {
        val app = Fake(this)
        app.tab = 1
        assertEquals(Outcome.NOT_NOW, namer.run("r204-07", app))
        app.tab = 0
        app.isTransferring = true
        repeat(5) { assertEquals(Outcome.NOT_NOW, namer.run("r204-07", app)) }
        assertEquals(emptyList<String>(), app.pressed)
        assertEquals("r204-07", namer.next())
    }

    @Test
    fun `files shared a moment after the start are left alone too`() = runTest {
        val app = Fake(this, drawnAfter = 0)
        launch { delay(100); app.tab = 1 }
        assertEquals(Outcome.NOT_NOW, namer.run("r204-07", app))
        assertEquals(emptyList<String>(), app.pressed)
    }

    @Test
    fun `at a cold start shared files come only after the server`() = runTest {
        val app = Fake(this, drawnAfter = 1_000)
        app.isOnline = false
        launch { delay(2_500); app.isOnline = true; delay(700); app.tab = 1 }
        assertEquals(Outcome.NOT_NOW, namer.run("r204-07", app))
        assertEquals(emptyList<String>(), app.pressed)
    }

    @Test
    fun `files shared while it works end it, and nobody is led away from them`() = runTest {
        val app = Fake(this)
        launch {
            while ("tab 2" !in app.pressed) delay(50)
            delay(300)
            app.tab = 1
        }
        assertEquals(Outcome.NOT_NOW, namer.run("r204-07", app))
        assertEquals(1, app.tab)
    }

    @Test
    fun `without a network it waits for the next time`() = runTest {
        val app = Fake(this, stored = "r204-07")
        app.isOnline = false
        assertEquals("the page shows the name although nobody can see it", Outcome.NOT_NOW, namer.run("r204-07", app))
        assertEquals("r204-07", namer.next())
    }

    @Test
    fun `a new start of the server that came to nothing is asked for again`() = runTest {
        val app = Fake(this)
        app.ignoredRestarts = 1
        assertEquals(Outcome.DONE, namer.run("r204-07", app))
        assertEquals("r204-07", app.server)
    }

    @Test
    fun `it never takes long, and is not tried for ever`() = runTest {
        val app = Fake(this)
        app.ignoredRestarts = Int.MAX_VALUE
        repeat(LocalSendNamer.TRIES) {
            val began = currentTime
            assertEquals(Outcome.FAILED, namer.run(namer.next()!!, app))
            assertTrue(currentTime - began <= LocalSendNamer.MOST_MS)
            assertEquals(0, app.tab)
        }
        assertNull(namer.next())
        wanted = "mia (r204-07)"
        assertEquals("another person is another matter", "mia (r204-07)", namer.next())
        wanted = "r204-07"
        namer.forget()
        assertEquals("so is the time after a reset", "r204-07", namer.next())
    }

    @Test
    fun `an app that never draws anything is given up`() = runTest {
        assertEquals(Outcome.FAILED, namer.run("r204-07", Fake(this, drawnAfter = Long.MAX_VALUE)))
        assertTrue(currentTime <= LocalSendNamer.MOST_MS)
    }

    @Test
    fun `who leaves in the middle finds no open dialog the next time`() = runTest {
        val app = Fake(this)
        val work = launch { namer.run("r204-07", app) }
        withTimeout(20_000) { while ("name" !in app.pressed) delay(50) }
        delay(200)
        app.isAway = true
        work.cancel()
        work.join()
        assertEquals(2, app.tab)
        app.isAway = false
        assertEquals(Outcome.DONE, namer.run(namer.next()!!, app))
        assertEquals(listOf("r204-07", 0), listOf(app.server, app.tab))
    }

    @Test
    fun `without a name there is nothing to do`() {
        wanted = null
        assertNull(namer.next())
    }
}
