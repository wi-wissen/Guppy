package io.github.wi_wissen.goldfish.localsend

import android.os.SystemClock
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** LocalSend on the screen, for whoever may look and tap there. */
interface LocalSendScreen {
    /** Null: LocalSend is not there, or nobody answers. */
    suspend fun look(): LocalSendPage?

    /** False: refused. */
    suspend fun press(node: UiNode): Boolean
    suspend fun type(node: UiNode, text: String): Boolean
    suspend fun scroll(node: UiNode, down: Boolean): Boolean
    suspend fun dismiss(node: UiNode): Boolean
}

/**
 * Gives LocalSend the name of the tablet, as on Goldfish OS. LocalSend itself makes one up after every reset, keeps it to
 * itself, and offers no other way to set it than its own page of settings (docs/LOCALSEND.md).
 */
class LocalSendNamer(
    private val memory: Memory,
    private val clock: () -> Long = SystemClock::uptimeMillis,
    /** Null: not now. */
    private val wanted: () -> String?,
) {
    interface Memory {
        /** The name LocalSend has got from here since it was emptied. What a person makes of it later is theirs. */
        var given: String?
    }

    enum class Outcome { DONE, NOT_NOW, FAILED }

    private var failed: Pair<String, Int>? = null

    /** Something of this is still open in LocalSend. */
    private var midway = false

    /** The steps of the last try, each with the milliseconds since the beginning, for the log. */
    var steps = ""
        private set
    private var began = 0L

    private fun step(name: String) {
        steps += "$name ${clock() - began} "
    }

    /** The name to set, null: nothing to do, or it has gone wrong too often. */
    fun next(): String? = wanted()?.takeIf { name -> name != memory.given && failed?.takeIf { it.first == name }.let { (it?.second ?: 0) < TRIES } }

    /** LocalSend was emptied and makes up a new name. */
    fun forget() {
        memory.given = null
        failed = null
    }

    suspend fun run(name: String, screen: LocalSendScreen): Outcome {
        steps = ""
        began = clock()
        val outcome = withTimeoutOrNull(MOST_MS) {
            try {
                work(name, screen)
            } catch (_: Shared) {
                Outcome.NOT_NOW
            } finally {
                withContext(NonCancellable) { withTimeoutOrNull(TIDY_MS) { tidy(screen) } }
            }
        } ?: Outcome.FAILED
        step("end")
        when (outcome) {
            Outcome.DONE -> memory.given = name
            Outcome.FAILED -> failed = name to (failed?.takeIf { it.first == name }?.second ?: 0) + 1
            Outcome.NOT_NOW -> Unit
        }
        return outcome
    }

    /** Something was shared to LocalSend, so it has gone to its page for sending. */
    private class Shared : Exception()

    private suspend fun work(name: String, screen: LocalSendScreen): Outcome {
        step("start")
        val wasThere = screen.look()?.isOnline == true
        screen.until(START_MS) { !it.isEmpty } ?: return Outcome.FAILED
        if (midway) tidy(screen)
        step("tabs") // a transfer has a page of its own without them
        val page = screen.until(PAGE_MS) { it.hasTabs } ?: return Outcome.NOT_NOW
        if (page.receive?.selected == true) {
            step("network") // LocalSend looks for shared files only when its server runs
            screen.until(SERVER_MS) { it.isOnline } ?: return Outcome.NOT_NOW
            delay(if (wasThere) STILL_MS else SHARE_MS)
            if ((screen.until(PAGE_MS) { it.hasTabs } ?: return Outcome.NOT_NOW).answersAs(name)) return Outcome.DONE
        }
        midway = true
        // A new start of the server, asked for right after the dialog, sometimes comes to nothing.
        repeat(SERVER_TRIES) { if (enter(name, screen)) return Outcome.DONE }
        return Outcome.FAILED
    }

    /** From wherever to the receive page. True: others see the name. */
    private suspend fun enter(name: String, screen: LocalSendScreen): Boolean {
        step("settings")
        val page = screen.until(PAGE_MS) { it.hasTabs } ?: return false
        if (page.settings?.selected != true && !screen.press(page.settings!!)) return false
        step("name")
        val found = find(screen) ?: return false
        if (found.name!!.label != name) {
            step("dialog")
            if (!screen.press(found.name)) return false
            val dialog = screen.until(PAGE_MS) { it.field != null } ?: return false
            step("typing")
            if (!screen.type(dialog.field!!, name)) return false
            val typed = screen.until(PAGE_MS) { it.field?.label == name && it.confirm != null } ?: return false
            if (!screen.press(typed.confirm!!)) return false
        }
        step("stored") // a server that runs keeps the old name
        screen.until(PAGE_MS) { it.field == null && it.name?.label == name } ?: return false
        delay(STILL_MS)
        val stored = screen.until(PAGE_MS) { it.name?.label == name } ?: return false
        if (!screen.press(stored.restart!!)) return false
        step("server")
        val back = screen.until(PAGE_MS) { it.receive != null } ?: return false
        step("back")
        if (!screen.press(back.receive!!)) return false
        return screen.until(SERVER_MS) { it.answersAs(name) } != null
    }

    /** Somebody may have left the page of settings anywhere, and it needs a moment to be drawn. */
    private suspend fun find(screen: LocalSendScreen): LocalSendPage? {
        for (down in listOf(true, false)) {
            for (at in 0..MOST_STEPS) {
                val page = screen.until(PAGE_MS) { it.settings?.selected == true && (it.name != null || it.scroller != null) } ?: return null
                if (page.name != null) return page
                screen.scroll(page.scroller!!, down) // LocalSend says yes also at the end
                step("scrolled")
                val moved = screen.until(SCROLL_MS) { it.name != null || it.labels != page.labels } ?: break
                if (moved.name == null) delay(LOOK_MS) // it may still be on its way
            }
        }
        return null
    }

    /** Whatever has gone wrong: neither the dialog nor the settings stay open. */
    private suspend fun tidy(screen: LocalSendScreen) {
        if (!midway) return
        val page = screen.look() ?: return // it is no longer in front: the next time
        page.dismiss?.let { screen.dismiss(it) }
        val last = if (page.dismiss == null) page else screen.wait(PAGE_MS) { it.hasTabs } ?: return
        if (last.settings?.selected == true && !screen.press(last.receive!!)) return
        midway = false
    }

    /** Ends everything as soon as something was shared. */
    private suspend fun LocalSendScreen.until(millis: Long, test: (LocalSendPage) -> Boolean): LocalSendPage? =
        wait(millis) { if (it.isSending) throw Shared() else test(it) }

    private suspend fun LocalSendScreen.wait(millis: Long, test: (LocalSendPage) -> Boolean): LocalSendPage? = withTimeoutOrNull(millis) {
        var page = look()
        while (page == null || !test(page)) {
            delay(LOOK_MS)
            page = look()
        }
        page
    }

    companion object {
        /** After that LocalSend opens as it is. */
        const val MOST_MS = 15_000L
        const val TRIES = 3
        private const val START_MS = 8_000L
        private const val PAGE_MS = 2_000L
        private const val SERVER_MS = 3_000L
        private const val SERVER_TRIES = 2
        private const val STILL_MS = 300L

        /** After a start of LocalSend, until it has looked for shared files. */
        private const val SHARE_MS = 700L
        private const val SCROLL_MS = 700L
        private const val LOOK_MS = 100L
        private const val TIDY_MS = 2_500L
        private const val MOST_STEPS = 8

        /** As on Goldfish OS. */
        fun nameOf(device: String, person: String?): String = if (person.isNullOrBlank()) device else "$person ($device)"
    }
}
