package io.github.wi_wissen.goldfish.notices

import android.app.Notification
import io.github.wi_wissen.goldfish.kiosk.ScreenRule
import io.github.wi_wissen.goldfish.store.DeviceSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** What an app wants to say. Never written down, neither to a file nor to the log. */
data class Notice(
    /** Android's name for it: an update has the same. */
    val key: String,
    val app: String,
    val title: String,
    val text: String,
    val postedAt: Long,
    /** Names of the buttons, with their places in Android's list. */
    val actions: List<Action> = emptyList(),
    val opens: Boolean = false,
    /** Belongs to something that is going on, such as a download: only the app takes it away. */
    val stays: Boolean = false,
) {
    data class Action(val at: Int, val name: String)
}

/** What a person can do with a notice, answered by the app it comes from. */
interface NoticeSource {
    fun open(key: String)
    fun press(key: String, action: Int)
    fun remove(key: String)
}

/**
 * While Android's bar is closed ([barClosed]) or in a kiosk, Android shows no notifications. Guppy shows those of the apps
 * the school allows, as a card for some seconds and in a list. Everything is only in the memory, and gone with the session.
 */
class Notices(private val screen: StateFlow<ScreenRule>, private val barClosed: StateFlow<Boolean>, private val scope: CoroutineScope, private val onOpen: (app: String) -> Unit = {}, private val sound: () -> Unit) {
    private val all = MutableStateFlow<List<Notice>>(emptyList())
    private val shown = MutableStateFlow<Notice?>(null)
    private var allowed = emptySet<String>()

    private var hiding: Job? = null

    @Volatile
    var source: NoticeSource? = null

    /** The newest first. In the kiosk only those of its apps. */
    val list: StateFlow<List<Notice>> = combine(all, screen) { notices, rule -> notices.filter { mayShow(rule, it) } }
        .stateIn(scope, SharingStarted.Eagerly, emptyList())

    /** The one that lies above the apps at this moment. */
    val card: StateFlow<Notice?> = combine(shown, screen, barClosed) { notice, rule, closed -> notice?.takeIf { mayLie(rule, closed) && mayShow(rule, it) } }
        .stateIn(scope, SharingStarted.Eagerly, null)

    /** Returns whether other apps count now than before. */
    @Synchronized
    fun follow(settings: DeviceSettings): Boolean {
        val next = allowedApps(settings)
        if (next == allowed) return false
        allowed = next
        all.value = all.value.filter { it.app in next }
        if (shown.value?.app !in next) hide()
        return true
    }

    fun isAllowed(app: String): Boolean = app in allowed

    /** Whether an app may put a page of its own in front with a notification, as a call and an alarm do. */
    fun mayComeForward(app: String, category: String?): Boolean =
        isAllowed(app) || category == Notification.CATEGORY_CALL || category == Notification.CATEGORY_ALARM

    /** What is there already when Android connects the service: into the list, without a card and a sound. */
    @Synchronized
    fun replaceAll(notices: List<Notice>) {
        all.value = notices.filter { isAllowed(it.app) }.sortedByDescending { it.postedAt }
        shown.value?.let { old -> if (all.value.none { it.key == old.key }) hide() }
    }

    /** [alert]: with a card and a sound. A silent one that is on the screen already changes in its place. */
    @Synchronized
    fun post(notice: Notice, alert: Boolean) {
        if (!isAllowed(notice.app)) return
        all.value = (listOf(notice) + all.value.filter { it.key != notice.key }).take(MOST)
        val rule = screen.value
        if (alert && mayLie(rule, barClosed.value) && mayShow(rule, notice)) {
            shown.value = notice
            hiding?.cancel()
            hiding = scope.launch {
                delay(if (notice.actions.isEmpty()) CARD_MS else CARD_WITH_ACTIONS_MS)
                hide(notice.key)
            }
            sound()
        } else if (shown.value?.key == notice.key) {
            shown.value = notice
        }
    }

    @Synchronized
    fun remove(key: String) {
        all.value = all.value.filter { it.key != key }
        hide(key)
    }

    /** Nothing of one person is left for the next. */
    @Synchronized
    fun clear() {
        all.value = emptyList()
        hide()
    }

    /** The card goes, the list keeps the notice. */
    @Synchronized
    fun hide(key: String? = null) {
        if (key != null && shown.value?.key != key) return
        hiding?.cancel()
        shown.value = null
    }

    fun open(notice: Notice) {
        hide(notice.key)
        onOpen(notice.app)
        source?.open(notice.key)
    }

    fun press(notice: Notice, action: Notice.Action) {
        hide(notice.key)
        source?.press(notice.key, action.at)
    }

    /** Swiped away in the list. */
    fun dismiss(notice: Notice) {
        if (notice.stays) return hide(notice.key)
        remove(notice.key)
        source?.remove(notice.key)
    }

    /** All that a person sees in the list, not what a kiosk hides at the moment. */
    fun dismissAll() = list.value.forEach(::dismiss)

    /** Not twice, and not over the lock page, the teacher's screen or a reset. */
    private fun mayLie(rule: ScreenRule, closed: Boolean) = (closed || rule.kiosk != null) && !rule.held && !rule.covered

    private fun mayShow(rule: ScreenRule, notice: Notice) = rule.kiosk?.contains(notice.app) ?: true

    companion object {
        const val CARD_MS = 6_000L
        const val CARD_WITH_ACTIONS_MS = 12_000L
        private const val MOST = 50

        /** The same on every tablet. */
        fun allowedApps(settings: DeviceSettings): Set<String> = settings.android.apps.filter { it.notifications }.mapTo(HashSet()) { it.packageName }
    }
}
