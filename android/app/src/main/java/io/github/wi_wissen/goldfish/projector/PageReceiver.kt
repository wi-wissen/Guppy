package io.github.wi_wissen.goldfish.projector

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Only so that the app is started again if it died while a page of the settings was open: its start closes them. */
class PageReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) = Unit
}
