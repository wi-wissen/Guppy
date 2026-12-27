package io.github.wi_wissen.goldfish

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.wi_wissen.goldfish.ui.ProjectorDialog

/** "Auf Beamer zeigen", above whatever is open: says what the class will see, then leads to the choice of the projector. */
class ProjectorActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!graph.projector.isAvailable && graph.projector.connected.value == null) return finish()
        setContent {
            SchoolTheme {
                val name by graph.projector.connected.collectAsStateWithLifecycle()
                var refused by rememberSaveable { mutableStateOf(false) }
                ProjectorDialog(
                    name, refused,
                    onGoOn = { if (graph.projector.openChoice()) finish() else refused = true },
                    onDisconnect = {
                        graph.projector.disconnect()
                        finish()
                    },
                    onClose = ::finish,
                )
            }
        }
    }
}
