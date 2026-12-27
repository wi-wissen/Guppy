package io.github.wi_wissen.goldfish.setup

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import io.github.wi_wissen.goldfish.graph
import kotlin.concurrent.thread

/** `am broadcast -n io.github.wi_wissen.goldfish/.setup.FinishReceiver`. */
class FinishReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        val graph = context.graph
        thread(name = "setup-finish") {
            SetupProvider.awaitWrites()
            val outcome = graph.finisher.finish()
            when (outcome) {
                FinishOutcome.Closed -> Unit
                FinishOutcome.Accepted -> pending.setResult(outcome.resultCode, FinishOutcome.Accepted.toJson(graph.turnOnSwitches()), null)
                is FinishOutcome.Refused -> pending.setResult(outcome.resultCode, outcome.toJson(), null)
            }
            pending.finish()
            if (outcome == FinishOutcome.Accepted) graph.afterSetup()
        }
    }
}
