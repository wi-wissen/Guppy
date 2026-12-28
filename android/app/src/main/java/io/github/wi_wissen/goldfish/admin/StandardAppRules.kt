package io.github.wi_wissen.goldfish.admin

import android.util.Log
import io.github.wi_wissen.goldfish.apps.StandardApps
import io.github.wi_wissen.goldfish.config.AndroidConfig
import io.github.wi_wissen.goldfish.store.LocalState
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull

/** Every app the school names, wherever it is. Websites are among them. */
val AndroidConfig.named: Set<String>
    get() = buildSet {
        apps.forEach { add(it.packageName) }
        addAll(kiosk.packages)
        addAll(home?.items.orEmpty())
        appSets.forEach { addAll(it.items) }
    }

/**
 * Makes the standard apps ready for use: they have their rights and open their files without a question, and the app that
 * came with the tablet for the same is hidden as long as ours is there. Pupils and teachers see the same. Like in
 * [SchoolBrowser] nothing goes while somebody may be using the tablet.
 */
class StandardAppRules(
    private val control: DeviceControl,
    private val state: LocalState,
    private val rules: () -> Rules?,
    private val isInstalled: (String) -> Boolean,
    private val isPartOfAndroid: (String) -> Boolean,
    /** Nobody uses the tablet, and it is not being emptied: the reset empties what it sees. */
    private val mayHide: () -> Boolean,
) {
    /** [kiosk]: the list in force, null if there is none. */
    class Rules(val pupil: Boolean, val android: AndroidConfig, val kiosk: Set<String>?) {
        /** Whatever the school or a teacher names stays, wherever it is named. */
        val named: Set<String> get() = android.named + kiosk.orEmpty()
    }

    private val single = Mutex()

    /** The tablet is given back, perhaps while something was about to be hidden. */
    @Volatile private var over = false

    /**
     * After a change of the configuration or the kiosk, at every start and when an app was installed, and [covered]
     * before the tablet is emptied.
     */
    suspend fun apply(covered: Boolean = false) = single.withLock {
        val rules = rules() ?: return@withLock
        over = false
        val present = StandardApps.chosen(rules.android).filter { isInstalled(it.packageName) }
        present.forEach { app -> guarded("rights", app.packageName) { control.setRights(app.packageName, app.rights) } }
        for (app in StandardApps.all) {
            // In a kiosk Android would open an app that is not on the list too, instead of the one that is.
            val opens = app in present && (rules.kiosk == null || app.packageName in rules.kiosk)
            guarded("files", app.packageName) { control.setOpener(app.packageName, if (opens) app.opens else emptyList()) }
        }
        val twins = present.flatMapTo(HashSet()) { it.twins } - rules.named
        show(state.hiddenTwins - twins)
        hide(twins.filter { it !in state.hiddenTwins && isInstalled(it) && isPartOfAndroid(it) && control.mayHide(it) }, empty = rules.pupil, covered)
    }

    /** Before the app gives the tablet back. */
    fun clear() {
        over = true
        StandardApps.all.forEach { app ->
            guarded("files", app.packageName) { control.setOpener(app.packageName, emptyList()) }
            if (isInstalled(app.packageName)) guarded("rights", app.packageName) { control.setRights(app.packageName, app.rights.mapValues { null }) }
        }
        show(state.hiddenTwins)
    }

    private suspend fun hide(packages: List<String>, empty: Boolean, covered: Boolean) {
        fun may() = covered || mayHide()
        if (packages.isEmpty() || !may()) return
        // What a pupil has left in it would come back with it. A teacher's tablet keeps what is on it.
        if (empty) packages.forEach { name -> runCatching { withTimeoutOrNull(CLEAR_MS) { control.clearAppData(name) } } }
        synchronized(this) {
            if (over || !may()) return
            state.hiddenTwins += packages // first written down, so that nothing stays hidden unnoticed
            packages.forEach { guarded("hiding", it) { control.setHidden(listOf(it), true) } }
        }
    }

    private fun show(packages: Set<String>): Unit = synchronized(this) {
        packages.forEach { if (guarded("showing", it) { control.setHidden(listOf(it), false) }) state.hiddenTwins -= it }
    }

    private inline fun guarded(what: String, app: String, action: () -> Unit): Boolean = try {
        action()
        true
    } catch (e: RuntimeException) {
        Log.w("Guppy", "$what of $app: ${e.javaClass.simpleName}")
        false
    }

    private companion object {
        const val CLEAR_MS = 20_000L
    }
}
