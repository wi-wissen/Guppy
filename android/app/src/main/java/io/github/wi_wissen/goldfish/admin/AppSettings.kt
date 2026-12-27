package io.github.wi_wissen.goldfish.admin

import android.util.Log
import io.github.wi_wissen.goldfish.classroom.ChromePolicy
import io.github.wi_wissen.goldfish.config.AndroidApp
import io.github.wi_wissen.goldfish.store.LocalState
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull

/**
 * What Android hands to other apps as their managed settings: the "settings" of `android.json`, and on top of them, as
 * long as a teacher wants it, the web filter. Both are written from here only, so that lifting the filter leads back to
 * exactly what the school has set.
 */
class AppSettings(
    private val control: DeviceControl,
    private val state: LocalState,
    private val listed: () -> List<AndroidApp>,
    private val isInstalled: (String) -> Boolean,
    private val browsers: () -> List<String>,
    /** Not while the tablet is being emptied. */
    private val mayHide: () -> Boolean,
) {
    private val choosing = Mutex()
    private var filter: ChromePolicy? = null

    /** Writes everything again: after a change of the configuration, at every start, and when an app was installed. */
    @Synchronized
    fun apply() {
        val school = listed().associate { it.packageName to it.settings }
        val wanted = school.filterValues { it.isNotEmpty() }.keys + if (filter == null) emptySet() else FILTERED
        val before = state.settledApps
        // First written down, then set: what a crash leaves behind is cleared the next time.
        state.settledApps = before + wanted
        val failed = (before + wanted + FILTERED).filterNot { name -> settle(name, school[name].orEmpty()) }
        state.settledApps = wanted + failed.filter { it in before }
    }

    /** [policy] null: no filter. Throws if an installed browser does not take it; another gets it with its installation. */
    @Synchronized
    fun setFilter(policy: ChromePolicy?) {
        filter = policy
        val school = listed().associate { it.packageName to it.settings }
        if (policy != null) state.settledApps += FILTERED
        val refused = FILTERED.filterNot { settle(it, school[it].orEmpty()) }
        check(refused.none(isInstalled)) { "a browser without filter" }
    }

    /** Before the app gives the tablet back. */
    @Synchronized
    fun clear() {
        filter = null
        (state.settledApps + FILTERED).forEach { name -> runCatching { control.setAppPolicy(name, emptyMap()) } }
        state.settledApps = emptySet()
        showBrowsers()
    }

    private fun settle(name: String, school: Map<String, Any>): Boolean = try {
        control.setAppPolicy(name, if (name in FILTERED) combine(school, filter) else school)
        true
    } catch (e: RuntimeException) {
        Log.w("Guppy", "settings of $name refused: ${e.javaClass.simpleName}")
        false
    }

    /**
     * Links open in the first browser of the list that is known here. Android lets no device owner say so. But if there
     * is only one browser, Android makes it the default by itself, and it stays that when the others are back: so they
     * hide for a moment. Without it the browser would also ask every pupil whether it may become the default.
     */
    suspend fun chooseBrowser() = choosing.withLock {
        showBrowsers()
        val wanted = listed().map { it.packageName }.firstOrNull { it in FILTERED && isInstalled(it) } ?: return@withLock
        if (control.defaultBrowser() == wanted) return@withLock
        val others = browsers().filter { it != wanted }
        try {
            if (hide(others)) withTimeoutOrNull(CHOICE_MS) { while (control.defaultBrowser() != wanted) delay(LOOK_MS) }
        } catch (e: RuntimeException) {
            Log.w("Guppy", "browser not chosen: ${e.javaClass.simpleName}")
        } finally {
            showBrowsers()
        }
        if (control.defaultBrowser() != wanted) Log.w("Guppy", "$wanted is not the default browser")
    }

    @Synchronized
    private fun hide(packages: List<String>): Boolean {
        if (!mayHide()) return false
        state.hiddenApps = packages.toSet() // first written down: after a crash the next start shows them again
        control.setHidden(packages, true)
        return true
    }

    /** Ends the moment of [chooseBrowser] at once: a reset empties only what it sees. */
    @Synchronized
    fun showBrowsers() {
        val hidden = state.hiddenApps
        if (hidden.isEmpty()) return
        try {
            control.setHidden(hidden.toList(), false)
            state.hiddenApps = emptySet()
        } catch (e: RuntimeException) {
            Log.e("Guppy", "browsers stay hidden: ${e.javaClass.simpleName}")
        }
    }

    companion object {
        private const val CHOICE_MS = 30_000L
        private const val LOOK_MS = 500L
        const val CHROME = "com.android.chrome"
        const val BRAVE = "com.brave.browser"

        /** The browsers that were seen to obey the lists of the web filter. All others pause while it is on. */
        val FILTERED = setOf(CHROME, BRAVE)

        private const val BLOCKED = "URLBlocklist"
        private const val ALLOWED = "URLAllowlist"

        /** Chromium ignores what comes after this number of entries (kMaxUrlFiltersPerPolicy). */
        private const val MAX_ENTRIES = 1000

        /** The teacher's own entries, which stand in front, see WebfilterSettings. */
        private const val OWN_ENTRIES = 202

        /** The settings of the school with the web filter on top. https://chromeenterprise.google/policies/ */
        fun combine(school: Map<String, Any>, filter: ChromePolicy?): Map<String, Any> {
            if (filter == null) return school
            fun entries(key: String) = (school[key] as? List<*>).orEmpty().filterIsInstance<String>()
            val own = filter.urlBlocklist
            val blocked = (own.take(OWN_ENTRIES) + entries(BLOCKED) + own).distinct().take(MAX_ENTRIES)
            // In a browser an allowed address wins over a blocked one. So the school's exceptions end where the filter blocks.
            val exceptions = if ("*" in own) emptyList() else entries(ALLOWED).filterNot { entry -> own.any { covers(it, entry) } }
            val allowed = (filter.urlAllowlist + exceptions).distinct().take(MAX_ENTRIES)
            return school + buildMap {
                put(BLOCKED, blocked)
                put(ALLOWED, allowed)
                // The names before Chrome 86. Without a Google account nobody updates the Chrome a tablet came with.
                put("URLBlacklist", blocked)
                put("URLWhitelist", allowed)
                put("IncognitoModeAvailability", filter.incognitoModeAvailability)
                filter.searchUrl?.let {
                    put("DefaultSearchProviderEnabled", true)
                    put("DefaultSearchProviderSearchURL", it)
                }
            }
        }

        /** Whether the blocked [entry], for example "example.org/a", also covers the address of [exception]. */
        private fun covers(entry: String, exception: String): Boolean {
            val address = exception.substringAfter("://").removePrefix(".")
            val blocked = entry.removePrefix(".")
            val host = address.substringBefore('/').substringBefore(':')
            val blockedHost = blocked.substringBefore('/')
            if (host != blockedHost && (entry.startsWith(".") || !host.endsWith(".$blockedHost"))) return false
            return address.removePrefix(address.substringBefore('/')).startsWith(blocked.removePrefix(blockedHost))
        }
    }
}
