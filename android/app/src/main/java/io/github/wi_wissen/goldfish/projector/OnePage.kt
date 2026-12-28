package io.github.wi_wissen.goldfish.projector

import io.github.wi_wissen.goldfish.admin.SettingsGuard
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * The page of Android's settings on which a projector is chosen, while all the others stay closed. The accessibility
 * service leads away from any other page. Without it Android 11 to 14 keep the page closed, because opening it would open
 * all of them; from Android 15 on they are open then anyway.
 *
 * It closes when the picture is there, after some minutes, when the start screen or another app comes, at the sign-out
 * and with every lock.
 */
class OnePage(
    private val scope: CoroutineScope,
    private val guard: SettingsGuard,
    private val settingsPackage: () -> String,
    /** The accessibility service is there. */
    private val isWatched: StateFlow<Boolean>,
    private val projector: Flow<String?>,
    private val showHome: () -> Unit,
    private val clock: () -> Long,
) {
    private var ending: Job? = null

    @Volatile
    private var openedAt = 0L

    fun mayOpen(app: String): Boolean = app != settingsPackage() || isWatched.value || !guard.isSuspended && !guard.onePage

    /** Closed, and somebody leads away: only then there is something to keep closed. */
    private val needsGuard get() = guard.isClosed && isWatched.value

    /** [page] is the name of the page's class. */
    @Synchronized
    fun open(app: String, page: String, start: () -> Unit): Boolean {
        if (!mayOpen(app)) return false
        if (app != settingsPackage() || !needsGuard) {
            start()
            return true
        }
        if (!guard.openPage(page)) return false
        openedAt = clock()
        try {
            start()
        } catch (e: RuntimeException) {
            guard.closePage()
            throw e
        }
        ending?.cancel()
        ending = scope.launch {
            val connected = withTimeoutOrNull(MINUTES * 60_000L) {
                merge(projector.map { if (it != null) true else null }, isWatched.map { if (!it) false else null }).first { it != null }
            }
            if (connected == true) delay(SEEN_MS) // the page says so as well
            leave()
        }
        return true
    }

    /** Back to Guppy, if the page is still open. */
    fun leave() {
        if (end()) showHome()
    }

    /** False: it was not open. */
    fun end(): Boolean = guard.closePage()

    /** What a window of the settings means: true if it belongs to the page. */
    fun belongs(window: String): Boolean =
        guard.isOnPage(window) || guard.onePage && window.endsWith(HOME_PAGE) && justOpened

    /** The start screen is in front. It can be so once more for a moment while the page is only opening. */
    fun onHome() {
        if (!justOpened) end()
    }

    private val justOpened get() = clock() - openedAt < OPENING_MS

    companion object {
        const val MINUTES = 5

        /** On a large screen Android 12 and newer opens a page by way of its first page, and may leave that one beside it. */
        private const val HOME_PAGE = ".SettingsHomepageActivity"
        private const val OPENING_MS = 3_000L
        private const val SEEN_MS = 1_500L
    }
}
