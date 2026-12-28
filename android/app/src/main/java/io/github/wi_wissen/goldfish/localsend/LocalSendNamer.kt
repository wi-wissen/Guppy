package io.github.wi_wissen.goldfish.localsend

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

    /** How far the last try has come, for the log. */
    var step = ""
        private set

    /** The name to set, null: nothing to do, or it has gone wrong too often. */
    fun next(): String? = wanted()?.takeIf { name -> name != memory.given && failed?.takeIf { it.first == name }.let { (it?.second ?: 0) < TRIES } }

    suspend fun run(name: String, screen: LocalSendScreen): Outcome {
        val outcome = withTimeoutOrNull(MOST_MS) {
            try {
                steps(name, screen)
            } finally {
                withContext(NonCancellable) { withTimeoutOrNull(TIDY_MS) { tidy(screen) } }
            }
        } ?: Outcome.FAILED
        when (outcome) {
            Outcome.DONE -> memory.given = name
            Outcome.FAILED -> failed = name to (failed?.takeIf { it.first == name }?.second ?: 0) + 1
            Outcome.NOT_NOW -> Unit
        }
        return outcome
    }

    private suspend fun steps(name: String, screen: LocalSendScreen): Outcome {
        step = "start"
        val start = screen.until(START_MS) { !it.isEmpty } ?: return Outcome.FAILED
        if (start.answersAs(name)) return Outcome.DONE
        if (midway) tidy(screen)
        // Shared files wait on the page for sending, a transfer has a page of its own without the tabs. They may need a moment for it.
        step = "tabs"
        if (screen.until(PAGE_MS) { it.hasTabs }?.isSending != false) return Outcome.NOT_NOW
        delay(STILL_MS)
        val page = screen.look()?.takeIf { it.hasTabs && !it.isSending } ?: return Outcome.NOT_NOW
        if (page.answersAs(name)) return Outcome.DONE

        midway = true
        step = "settings"
        if (!screen.press(page.settings!!)) return Outcome.FAILED
        screen.until(PAGE_MS) { it.settings?.selected == true } ?: return Outcome.FAILED
        step = "name"
        val found = find(screen) ?: return Outcome.FAILED
        if (found.name!!.label != name) {
            step = "dialog"
            if (!screen.press(found.name)) return Outcome.FAILED
            val dialog = screen.until(PAGE_MS) { it.field != null } ?: return Outcome.FAILED
            if (!screen.type(dialog.field!!, name)) return Outcome.FAILED
            step = "typing"
            val typed = screen.until(PAGE_MS) { it.field?.label == name && it.confirm != null } ?: return Outcome.FAILED
            if (!screen.press(typed.confirm!!)) return Outcome.FAILED
        }
        step = "stored"
        // A server that runs keeps the old name.
        val stored = screen.until(PAGE_MS) { it.field == null && it.name?.label == name } ?: return Outcome.FAILED
        if (!screen.press(stored.restart!!)) return Outcome.FAILED
        if (!screen.press(stored.receive ?: return Outcome.FAILED)) return Outcome.FAILED
        step = "server"
        return if (screen.until(SERVER_MS) { it.answersAs(name) } != null) Outcome.DONE else Outcome.FAILED
    }

    /** Somebody may have left the page of settings anywhere. */
    private suspend fun find(screen: LocalSendScreen): LocalSendPage? {
        for (down in listOf(true, false)) {
            for (step in 0..MOST_STEPS) {
                val page = screen.until(PAGE_MS) { it.settings?.selected == true } ?: return null
                if (page.name != null) return page
                if (!screen.scroll(page.scroller ?: return null, down)) break
                delay(SCROLL_MS)
            }
        }
        return null
    }

    /** Whatever has gone wrong: neither the dialog nor the settings stay open. */
    private suspend fun tidy(screen: LocalSendScreen) {
        if (!midway) return
        val page = screen.look() ?: return // it is no longer in front: the next time
        page.dismiss?.let { screen.dismiss(it) }
        val last = if (page.dismiss == null) page else screen.until(PAGE_MS) { it.hasTabs } ?: return
        if (last.settings?.selected == true && !screen.press(last.receive!!)) return
        midway = false
    }

    private suspend fun LocalSendScreen.until(millis: Long, test: (LocalSendPage) -> Boolean): LocalSendPage? = withTimeoutOrNull(millis) {
        while (true) {
            look()?.takeIf(test)?.let { return@withTimeoutOrNull it }
            delay(LOOK_MS)
        }
        @Suppress("UNREACHABLE_CODE") null
    }

    companion object {
        /** After that LocalSend opens as it is. */
        const val MOST_MS = 15_000L
        const val TRIES = 3
        private const val START_MS = 8_000L
        private const val PAGE_MS = 2_000L
        private const val SERVER_MS = 4_000L
        private const val STILL_MS = 400L
        private const val SCROLL_MS = 250L
        private const val LOOK_MS = 100L
        private const val TIDY_MS = 2_500L
        private const val MOST_STEPS = 8

        /** As on Goldfish OS. */
        fun nameOf(device: String, person: String?): String = if (person.isNullOrBlank()) device else "$person ($device)"
    }
}
