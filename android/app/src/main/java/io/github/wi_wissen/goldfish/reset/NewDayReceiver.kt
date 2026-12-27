package io.github.wi_wissen.goldfish.reset

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import io.github.wi_wissen.goldfish.graph

/** The alarm after midnight, for a tablet that lies in the cupboard. */
class NewDayReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) = context.graph.onDayMayHaveChanged()
}
