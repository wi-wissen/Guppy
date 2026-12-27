package io.github.wi_wissen.goldfish.kiosk

import android.app.admin.DevicePolicyManager
import android.util.Log
import io.github.wi_wissen.goldfish.admin.DeviceControl
import io.github.wi_wissen.goldfish.config.Kiosk
import io.github.wi_wissen.goldfish.store.LocalState
import io.github.wi_wissen.goldfish.webapp.StartPages
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.net.URLDecoder
import java.net.URLEncoder

/** What the screen allows at the moment. The later entries win over the earlier ones. */
data class ScreenRule(
    /** Only these apps open, and the websites whose address stands here (StartPages); null: every app. */
    val kiosk: Set<String>? = null,
    /** The kiosk ends at this `elapsedRealtime`; null: it is permanent. */
    val kioskUntil: Long? = null,
    /** The teacher chose this list of the school, or the start page: what the teacher's device shows. */
    val kioskSet: String = "",
    val kioskHome: Boolean = false,
    /** The page "screen locked" is up. */
    val screenLocked: Boolean = false,
    /** The teacher's screen fills this one. It stands above the lock page. */
    val showing: Boolean = false,
    /** The reset is running behind its cover. */
    val covered: Boolean = false,
    /** Somebody lost their sign-in: they sign in again, or the tablet is emptied. Their apps are for nobody else. */
    val asking: Boolean = false,
) {
    /** Android's lock task mode must be on. */
    val pinned: Boolean get() = kiosk != null || shut

    /** The home screen shows a page that must not be left. */
    val held: Boolean get() = screenLocked || showing

    /** Nothing but this app may be in front. */
    val shut: Boolean get() = held || covered || asking
}

/**
 * Kiosk, lock page and cover all use Android's lock task mode. This class keeps the wishes, tells
 * Android which apps and which buttons are allowed, and the home screen enters or leaves the
 * mode, because only an activity can (see [followScreenRule]).
 */
class KioskController(
    private val control: DeviceControl,
    private val state: LocalState,
    private val ownPackage: String,
    private val bootCount: () -> Int,
    private val now: () -> Long,
    private val scope: CoroutineScope,
    /** What belongs to "Meine Dateien": the file app of Android, where it shows the drives. */
    private val companions: () -> Set<String> = { emptySet() },
    /** Before these apps open: some may be paused. */
    private val beforeOpen: (Set<String>) -> Unit = { },
    /** An installed app, or the address of a website of the school. */
    private val isThere: (String) -> Boolean,
) {
    private val rule = MutableStateFlow(ScreenRule())
    val screen: StateFlow<ScreenRule> = rule.asStateFlow()

    private var permanent: Set<String>? = null
    private var expiry: Job? = null

    /**
     * From `android.json`. Also restores a kiosk for some minutes after the app was restarted. Without anything that could
     * be opened there is none, or nobody could use the tablet: the school server can bring the bookmarks later. Called
     * again when apps were installed.
     */
    @Synchronized
    fun setPermanent(kiosk: Kiosk?) {
        permanent = kiosk?.run { packages + webApps }?.toSet()?.takeIf { kiosk.enabled && it.any(::canOpen) }
        refresh()
    }

    /** From the classroom or the admin area. Ends by itself, at the latest with the next restart. */
    @Synchronized
    fun startTemporary(packages: List<String>, minutes: Int, set: String = "", home: Boolean = false) {
        require(minutes in 1..MAX_MINUTES) { "minutes" }
        require(packages.any(::canOpen)) { "no installed app and no website of the school" }
        state.temporaryKiosk = TemporaryKiosk(bootCount(), now() + minutes * 60_000L, packages.toSet(), set, home)
        refresh()
    }

    private fun canOpen(entry: String) = entry != ownPackage && isThere(entry)

    @Synchronized
    fun endTemporary() {
        state.temporaryKiosk = null
        refresh()
    }

    /** A kiosk leaves "Meine Dateien" out, unless its list names this app: an exam with one app has no way to files. */
    val filesAllowed: Boolean get() = rule.value.kiosk?.contains(ownPackage) ?: true

    @Synchronized
    fun setScreenLocked(locked: Boolean) = update(rule.value.copy(screenLocked = locked))

    @Synchronized
    fun setShowing(showing: Boolean) = update(rule.value.copy(showing = showing))

    @Synchronized
    fun setCovered(covered: Boolean) = update(rule.value.copy(covered = covered))

    @Synchronized
    fun setAsking(asking: Boolean) = update(rule.value.copy(asking = asking))

    /** Ends the lock task mode without the page that began it. Android closes the pages it held. */
    @Synchronized
    fun release() {
        control.setLockTask(emptySet(), 0)
        update(rule.value)
    }

    /**
     * If a kiosk allows a single app, that opens by itself, but only once: not again when the teacher's tablet sends
     * the same apps again, when this app was restarted, and above all not when the app has crashed. Then the pupil
     * stays on the start screen with its icon.
     */
    @Synchronized
    fun opensByItself(kiosk: Set<String>): Boolean {
        val opened = bootCount() to kiosk
        if (rule.value.kiosk != kiosk || state.openedKiosk == opened) return false
        state.openedKiosk = opened
        return true
    }

    /** The next pupil finds the app open too. */
    @Synchronized
    fun forgetOpened() {
        state.openedKiosk = null
    }

    /** Ends everything, before the app gives up managing the tablet. */
    @Synchronized
    fun stop() {
        state.openedKiosk = null
        permanent = null
        state.temporaryKiosk = null
        expiry?.cancel()
        rule.value = ScreenRule()
    }

    @Synchronized
    private fun refresh() {
        val temporary = state.temporaryKiosk?.takeIf { it.bootCount == bootCount() && it.until > now() }
        if (temporary == null) state.temporaryKiosk = null
        expiry?.cancel()
        expiry = temporary?.let {
            scope.launch {
                // Deep sleep stops delay(), so look at the clock again afterwards.
                while (it.until > now()) delay((it.until - now()).coerceIn(1, 30_000))
                refresh()
            }
        }
        val kiosk = temporary?.packages ?: permanent
        if (state.openedKiosk?.second != kiosk) state.openedKiosk = null
        update(rule.value.copy(kiosk = kiosk, kioskUntil = temporary?.until, kioskSet = temporary?.set.orEmpty(), kioskHome = temporary?.home == true))
    }

    private fun update(next: ScreenRule) {
        // This app always stays on the list: Android closes the screens of an app it takes off.
        if (next.kiosk != null && next.kiosk != rule.value.kiosk) beforeOpen(next.kiosk)
        val packages = next.kiosk.orEmpty().filterNot(StartPages::isAddress).toSet() + ownPackage +
            if (ownPackage in next.kiosk.orEmpty()) companions() else emptySet()
        val features = if (next.shut) HELD_FEATURES else KIOSK_FEATURES
        try {
            control.setLockTask(packages, features)
        } catch (e: RuntimeException) {
            Log.w("Guppy", "lock task refused: ${e.javaClass.simpleName}")
        }
        rule.value = next
    }

    companion object {
        const val MAX_MINUTES = 24 * 60

        /**
         * No button at all. The lock task mode must never touch Android's lock screen: right after the start it may
         * still be up. Suppressed by the lock task mode, it would come back when that ends, although it is switched
         * off (measured on Android 16). Where it is switched off, this flag changes nothing else.
         */
        const val HELD_FEATURES = DevicePolicyManager.LOCK_TASK_FEATURE_KEYGUARD

        /** Home leads to the start screen, the power menu stays for switching off. */
        const val KIOSK_FEATURES = HELD_FEATURES or
            DevicePolicyManager.LOCK_TASK_FEATURE_HOME or
            DevicePolicyManager.LOCK_TASK_FEATURE_SYSTEM_INFO or
            DevicePolicyManager.LOCK_TASK_FEATURE_GLOBAL_ACTIONS
    }
}

/** A kiosk for some minutes. [until] is `elapsedRealtime`, which only means something in one boot. */
data class TemporaryKiosk(val bootCount: Int, val until: Long, val packages: Set<String>, val set: String = "", val home: Boolean = false) {
    override fun toString() = "$bootCount $until ${(marks() + packages).joinToString(" ")}"

    /** No package and no address begins like these. */
    private fun marks() = listOfNotNull(HOME.takeIf { home }, (SET + URLEncoder.encode(set, "UTF-8")).takeIf { set.isNotEmpty() })

    companion object {
        private const val HOME = "@home"
        private const val SET = "@set:"

        fun parse(text: String): TemporaryKiosk? {
            val parts = text.split(' ')
            if (parts.size < 3) return null
            return TemporaryKiosk(
                parts[0].toIntOrNull() ?: return null,
                parts[1].toLongOrNull() ?: return null,
                parts.drop(2).filterNot { it.startsWith("@") }.toSet(),
                parts.find { it.startsWith(SET) }?.let { URLDecoder.decode(it.removePrefix(SET), "UTF-8") }.orEmpty(),
                HOME in parts,
            )
        }
    }
}
