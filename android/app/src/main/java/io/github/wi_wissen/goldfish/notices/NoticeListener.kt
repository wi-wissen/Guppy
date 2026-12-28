package io.github.wi_wissen.goldfish.notices

import android.app.ActivityOptions
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.os.Build
import android.os.Bundle
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import io.github.wi_wissen.goldfish.capture.GuppyAccessibilityService
import io.github.wi_wissen.goldfish.graph
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Android tells this service about the notifications of every app. Those the school did not allow are passed over
 * without a look at what they say. Contents never go to the log, to a file or to the classroom.
 */
class NoticeListener : NotificationListenerService(), NoticeSource {
    private val notices get() = graph.notices

    override fun onListenerConnected() {
        notices.source = this
        reload()
        current.value = this
    }

    override fun onListenerDisconnected() = end()

    override fun onDestroy() {
        end()
        super.onDestroy()
    }

    /** Updates and removals would be missed from here on, so nothing old stays in the list. */
    private fun end() {
        if (!current.compareAndSet(this, null)) return
        notices.source = null
        notices.clear()
    }

    /** Other apps are allowed now, or the service has just started. */
    fun reload() {
        val active = asked("list") { activeNotifications }.orEmpty()
        active.filterNot { notices.isAllowed(it.packageName) }.forEach(::holdBack)
        notices.replaceAll(active.filter { notices.isAllowed(it.packageName) && importance(it) >= NotificationManager.IMPORTANCE_LOW }.mapNotNull(::read))
    }

    override fun onNotificationPosted(posted: StatusBarNotification) {
        if (!notices.isAllowed(posted.packageName)) return holdBack(posted)
        val importance = importance(posted)
        val notice = if (importance >= NotificationManager.IMPORTANCE_LOW) read(posted) else null
        if (notice == null) return notices.remove(posted.key)
        val flags = posted.notification.flags
        val again = flags and Notification.FLAG_ONLY_ALERT_ONCE != 0 && notices.list.value.any { it.key == notice.key }
        val quiet = flags and Notification.FLAG_ONGOING_EVENT != 0 || again
        notices.post(notice, alert = importance >= NotificationManager.IMPORTANCE_DEFAULT && !quiet)
    }

    /**
     * Before Android 13 nobody can take the right to notify from an app, so its notifications are taken away one by one.
     * While the screen is off Android opens the page of a full-screen one, above everything. That is closed again.
     */
    private fun holdBack(posted: StatusBarNotification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) return
        val app = posted.packageName
        if (notices.mayComeForward(app, posted.notification.category) || app in graph.catalog.clocks()) return
        if (posted.notification.fullScreenIntent != null && !graph.catalog.isPartOfAndroid(app)) {
            GuppyAccessibilityService.instance.value?.sendBack(app)
            remove(posted.key)
        } else if (app in graph.catalog.allApps()) { // not what Android itself says, for example about the battery
            if (posted.isClearable) remove(posted.key) else asked("put away") { snoozeNotification(posted.key, AWAY_MS) }
        }
    }

    override fun onNotificationRemoved(removed: StatusBarNotification) = notices.remove(removed.key)

    /** Everything of a session, also at the apps themselves. */
    fun removeAll() {
        asked("remove all") { cancelAllNotifications() }
    }

    override fun open(key: String) {
        val notification = find(key)?.notification ?: return
        send(notification.contentIntent)
        if (notification.flags and Notification.FLAG_AUTO_CANCEL != 0) remove(key)
    }

    override fun press(key: String, action: Int) = send(find(key)?.notification?.actions?.getOrNull(action)?.actionIntent)

    override fun remove(key: String) {
        asked("remove") { cancelNotification(key) }
    }

    private fun find(key: String) = asked("find") { getActiveNotifications(arrayOf(key)) }?.firstOrNull()

    private fun importance(posted: StatusBarNotification): Int {
        val ranking = Ranking()
        val known = asked("ranking") { currentRanking.getRanking(posted.key, ranking) } == true
        return if (known) ranking.importance else NotificationManager.IMPORTANCE_DEFAULT
    }

    /** Null for what only holds others together, and for what says nothing. */
    private fun read(posted: StatusBarNotification): Notice? {
        val notification = posted.notification
        if (notification.flags and Notification.FLAG_GROUP_SUMMARY != 0) return null
        val extras = notification.extras
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty().trim()
        val text = (extras.getCharSequence(Notification.EXTRA_BIG_TEXT) ?: extras.getCharSequence(Notification.EXTRA_TEXT))?.toString().orEmpty().trim()
        if (title.isEmpty() && text.isEmpty()) return null
        // A button that wants a written answer needs a field for it. The app itself has one.
        val actions = notification.actions.orEmpty().withIndex()
            .filter { (_, action) -> action.actionIntent != null && action.remoteInputs.isNullOrEmpty() && !action.title.isNullOrBlank() }
            .map { (at, action) -> Notice.Action(at, action.title.toString().take(MOST_LETTERS)) }
        return Notice(
            posted.key, posted.packageName, title.take(MOST_LETTERS), text.take(MOST_LETTERS), posted.postTime, actions.take(MOST_ACTIONS),
            opens = notification.contentIntent != null, stays = !posted.isClearable,
        )
    }

    private fun send(intent: PendingIntent?) {
        try {
            intent?.send(this, 0, null, null, null, null, startOptions())
        } catch (e: PendingIntent.CanceledException) {
            Log.i("Guppy", "a notification has ended")
        }
    }

    /** From Android 14 on an app may open a page this way only if the one who taps says so. */
    private fun startOptions(): Bundle? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return null
        @Suppress("DEPRECATION")
        return ActivityOptions.makeBasic().setPendingIntentBackgroundActivityStartMode(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED).toBundle()
    }

    /** Android refuses while it is connecting or disconnecting the service. */
    private fun <T> asked(what: String, action: () -> T): T? = try {
        action()
    } catch (e: RuntimeException) {
        Log.w("Guppy", "notifications: $what refused: ${e.javaClass.simpleName}")
        null
    }

    companion object {
        private const val MOST_LETTERS = 500
        private const val AWAY_MS = 24 * 60 * 60_000L // that of a running service cannot be removed
        private const val MOST_ACTIONS = 3
        private val current = MutableStateFlow<NoticeListener?>(null)

        /** Not null while Android has the service connected. */
        val instance: StateFlow<NoticeListener?> = current.asStateFlow()

        fun component(context: Context) = ComponentName(context, NoticeListener::class.java)

        /** Whether the switch is on. The service itself may be away for a moment, for example after an update. */
        fun isAccessGranted(context: Context): Boolean =
            context.getSystemService(NotificationManager::class.java).isNotificationListenerAccessGranted(component(context))
    }
}
