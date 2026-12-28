package io.github.wi_wissen.goldfish.projector

import io.github.wi_wissen.goldfish.admin.SettingsGuard
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * The page of Android's settings on which a projector is chosen, for a teacher at a tablet whose settings are closed.
 * Never for anybody else: whether a teacher is here is asked in this place, whoever wants to open it.
 *
 * The accessibility service leads away from any other page. Without it Android 11 to 14 can open the settings only as a
 * whole, so then all of them are open for these minutes, within the rules that stay in force (decided by the
 * maintainer). It closes when the picture is there, after some minutes, when the start screen or another app comes, when
 * the screen goes off, at the sign-out and with every lock. If this app dies meanwhile, an alarm brings it back soon.
 */
class OnePage(
    private val scope: CoroutineScope,
    private val guard: SettingsGuard,
    private val settingsPackage: () -> String,
    private val isTeacher: () -> Boolean,
    private val projector: Flow<String?>,
    private val showHome: () -> Unit,
    private val memory: Memory,
    private val clock: () -> Long,
) {
    /** What outlives this process. */
    interface Memory {
        /** The page is open. */
        var isOpen: Boolean

        /** Starts this app in [ms], again and again put off while it lives. Null: no more. */
        fun wakeIn(ms: Long?)
    }

    private var ending: Job? = null

    @Volatile
    private var openedAt = 0L

    fun mayOpen(app: String): Boolean = app != settingsPackage() || !guard.isClosed || isTeacher()

    /** [page] is the name of the page's class. */
    @Synchronized
    fun open(app: String, page: String, start: () -> Unit): Boolean {
        if (!mayOpen(app)) return false
        if (app != settingsPackage() || !guard.isClosed) {
            start()
            return true
        }
        memory.isOpen = true // before anything is open
        memory.wakeIn(WAKE_MS)
        openedAt = clock()
        val opened = try {
            guard.openPage(page).also { if (it) start() }
        } catch (e: RuntimeException) {
            end()
            throw e
        }
        if (!opened || !isTeacher()) { // signed out in this moment
            end()
            return false
        }
        ending?.cancel()
        ending = scope.launch {
            val waking = launch {
                while (true) {
                    delay(WAKE_MS / 2)
                    memory.wakeIn(WAKE_MS)
                }
            }
            val connected = withTimeoutOrNull(MINUTES * 60_000L) { projector.map { it != null }.first { it } }
            if (connected == true) delay(SEEN_MS) // the page says so as well
            waking.cancel()
            leave()
        }
        return true
    }

    /** Back to Guppy, if the page is still open. */
    fun leave() {
        if (end()) showHome()
    }

    /** False: it was not open. */
    @Synchronized
    fun end(): Boolean {
        val wasOpen = guard.closePage()
        if (memory.isOpen) {
            memory.isOpen = false
            memory.wakeIn(null)
        }
        return wasOpen
    }

    /** This app has started and closed the settings. If it had died while the page was open, that may still be in front. */
    fun recover() {
        if (!memory.isOpen) return
        end()
        showHome()
    }

    /** What a window of the settings means: true if it belongs to the page. */
    fun belongs(window: String): Boolean =
        guard.isOnPage(window) || guard.onePage && window.endsWith(HOME_PAGE) && leftToOpen > 0

    /** The start screen is in front, and stays there: while the page is only opening it can be so for a moment. */
    suspend fun onHome() {
        if (guard.onePage) delay(leftToOpen)
        end()
    }

    private val leftToOpen get() = OPENING_MS - (clock() - openedAt)

    companion object {
        const val MINUTES = 5

        /** On a large screen Android 12 and newer opens a page by way of its first page, and may leave that one beside it. */
        private const val HOME_PAGE = ".SettingsHomepageActivity"
        private const val OPENING_MS = 3_000L
        private const val SEEN_MS = 1_500L
        const val WAKE_MS = 20_000L
    }
}
