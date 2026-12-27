package io.github.wi_wissen.goldfish

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import io.github.wi_wissen.goldfish.classroom.Block
import io.github.wi_wissen.goldfish.classroom.WebfilterSettings
import kotlinx.coroutines.launch

/** For android/e2e/webapps.py: the switches of the classroom without a teacher, and closing the windows. Not part of any release. */
class E2eWebReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        val graph = context.graph
        if (intent.hasExtra("close")) {
            graph.windows.close()
            return pending.finish()
        }
        graph.scope.launch {
            val block = Block.entries.first { it.id == intent.getStringExtra("block") }
            val settings = intent.getStringExtra("sites")?.let { sites ->
                WebfilterSettings(WebfilterSettings.Mode.BLOCK, emptySet(), sites.split(','), emptyList())
            }
            pending.setResult(1, graph.blocks.set(block, intent.getBooleanExtra("on", false), settings).toString(), null)
            pending.finish()
        }
    }
}
