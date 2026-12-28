package io.github.wi_wissen.goldfish.setup

import android.content.Context
import android.content.Intent
import android.provider.Settings
import io.github.wi_wissen.goldfish.notices.NoticeListener

/**
 * What only a person can switch on, on a page of Android, where it did not come over USB.
 * "Device setup" leads there at any time. Whether a setup waits for it: [GuidedSwitches.REQUIRED]. [id] is the name in docs/SETUP-PROTOCOL.md.
 */
enum class GuidedSwitch(val id: String, private val page: String) {
    /** The accessibility service: remote control, and the note that somebody watches. */
    REMOTE_CONTROL("remote_control", Settings.ACTION_ACCESSIBILITY_SETTINGS),

    /** The access to notifications: Guppy shows those of the apps a school allows. */
    NOTIFICATIONS("notifications", Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS);

    /** Android's page with the switch, or with the list it is in. */
    fun open(context: Context): Intent = Intent(page).apply {
        if (this@GuidedSwitch == NOTIFICATIONS) {
            putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, NoticeListener.component(context).flattenToString())
        }
    }
}
