package io.github.wi_wissen.goldfish.admin

import android.util.Log
import io.github.wi_wissen.goldfish.store.LocalState
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull

/**
 * The browser of the school. As soon as a browser of the school's list that can be filtered is there, every browser the
 * school has not listed is hidden on a pupil tablet. Then links open in the school's browser: Android lets no device
 * owner choose the default browser, but makes the only one the default by itself. Teacher tablets keep all of them.
 *
 * Nothing goes while somebody may be using the tablet: what comes during a lesson takes effect with the next reset.
 */
class SchoolBrowser(
    private val control: DeviceControl,
    private val state: LocalState,
    private val rules: () -> Rules,
    private val isInstalled: (String) -> Boolean,
    /** The visible ones. */
    private val browsers: () -> List<String>,
    /** Nobody uses the tablet, and it is not being emptied: the reset empties what it sees. */
    private val mayHide: () -> Boolean,
) {
    /** [listed]: the apps of the school in their order. [kept]: what else the school names, for example in its kiosk or on the start screen. */
    class Rules(val pupil: Boolean, val listed: List<String>, val kept: List<String> = emptyList())

    private val single = Mutex()

    /**
     * After a change of the configuration, at every start and when an app was installed, and [covered] before the tablet
     * is emptied.
     */
    suspend fun apply(covered: Boolean = false) = single.withLock {
        val rules = rules()
        val wanted = rules.listed.firstOrNull { it in AppSettings.FILTERED && isInstalled(it) }
        if (!rules.pupil || wanted == null) return@withLock show(state.hiddenApps)
        val named = (rules.listed + rules.kept).toSet()
        show(state.hiddenApps.filter { it in named }) // also what a crash has left behind
        if (!covered && !mayHide()) return@withLock
        hide(browsers().filter { it !in named }, covered)
        if (control.defaultBrowser() == wanted) return@withLock
        // The school has listed another one too. It hides for a moment; Android keeps its choice when it is back.
        val others = browsers().filter { it != wanted }
        for (pause in CHOICE_MS) {
            // Links lead to the only one at once. That Android notes it as its choice takes longer, and nothing tells when.
            if (hide(others, covered)) delay(pause)
            show(others)
            delay(LOOK_MS)
            if (control.defaultBrowser() == wanted) {
                Log.i("Guppy", "$wanted is the default browser after $pause ms")
                return@withLock
            }
        }
        Log.w("Guppy", "$wanted is not the default browser")
    }

    /** Before a reset: a browser the school has listed must not be hidden now. */
    fun showListed() = rules().let { rules -> show(state.hiddenApps.filter { it in rules.listed || it in rules.kept }) }

    /** Before the app gives the tablet back. */
    fun showAll() = show(state.hiddenApps)

    private suspend fun hide(found: List<String>, covered: Boolean): Boolean {
        val packages = found.filter(control::mayHide)
        // What a pupil has left in it would come back with it.
        packages.forEach { name -> runCatching { withTimeoutOrNull(CLEAR_MS) { control.clearAppData(name) } } }
        return synchronized(this) {
            if (!covered && !mayHide()) return false
            state.hiddenApps += packages // first written down, so that nothing stays hidden unnoticed
            change(packages, true)
        }
    }

    private fun show(packages: Collection<String>): Unit = synchronized(this) {
        if (packages.isNotEmpty() && change(packages, false)) state.hiddenApps -= packages.toSet()
    }

    private fun change(packages: Collection<String>, hidden: Boolean): Boolean = try {
        control.setHidden(packages.toList(), hidden)
        true
    } catch (e: RuntimeException) {
        Log.w("Guppy", "browsers not ${if (hidden) "hidden" else "shown"}: ${e.javaClass.simpleName}")
        false
    }

    private companion object {
        val CHOICE_MS = listOf(10_000L, 30_000L)
        const val CLEAR_MS = 20_000L
        const val LOOK_MS = 1_000L
    }
}
