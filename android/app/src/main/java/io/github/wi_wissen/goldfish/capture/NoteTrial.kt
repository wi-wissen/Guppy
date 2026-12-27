package io.github.wi_wissen.goldfish.capture

import android.app.ActivityOptions
import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.os.Build
import android.os.Bundle
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import android.view.accessibility.AccessibilityEvent

/** Trial only, with made-up contents. */
object NoteTrial {
    private var last: Notification? = null

    fun take(event: AccessibilityEvent) {
        val note = event.parcelableData as? Notification
        Log.i("NoteTrial", "event ${event.packageName} data=${event.parcelableData?.javaClass?.simpleName} ${describe(note)}")
        if (note != null && event.packageName == "org.localsend.localsend_app") last = note
    }

    fun describe(note: Notification?) = note?.run {
        "title=${extras.getCharSequence(Notification.EXTRA_TITLE)} text=${extras.getCharSequence(Notification.EXTRA_TEXT)} actions=${actions.orEmpty().map { it.title }} " +
            "content=${contentIntent != null} full=${fullScreenIntent != null} icon=${smallIcon != null} channel=$channelId category=$category group=$group"
    }

    fun run(context: Context, action: Int): String {
        val note = last ?: return "nothing"
        val intent: PendingIntent = (if (action < 0) note.contentIntent else note.actions[action].actionIntent) ?: return "no intent"
        val options: Bundle? = if (Build.VERSION.SDK_INT >= 34) {
            @Suppress("DEPRECATION")
            ActivityOptions.makeBasic().setPendingIntentBackgroundActivityStartMode(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED).toBundle()
        } else null
        intent.send(context, 0, null, null, null, null, options)
        return "sent"
    }
}

class NoteTrialListener : NotificationListenerService() {
    override fun onListenerConnected() { Log.i("NoteTrial", "listener connected") }
    override fun onNotificationPosted(sbn: StatusBarNotification) { Log.i("NoteTrial", "listener posted ${sbn.packageName} ${NoteTrial.describe(sbn.notification)}") }
    override fun onNotificationRemoved(sbn: StatusBarNotification) { Log.i("NoteTrial", "listener removed ${sbn.packageName}") }
}
