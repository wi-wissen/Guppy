package io.github.wi_wissen.goldfish

import android.content.res.Configuration
import android.os.Bundle
import android.view.Display
import androidx.activity.ComponentActivity
import androidx.activity.addCallback
import androidx.activity.compose.setContent
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import io.github.wi_wissen.goldfish.reset.ResetState
import io.github.wi_wissen.goldfish.ui.CoverScreen
import io.github.wi_wissen.goldfish.ui.LockScreen
import io.github.wi_wissen.goldfish.ui.hideSystemBars
import kotlinx.coroutines.launch

/** The lock page or the cover of a reset on a monitor, as long as it lasts. See Monitors.cover. */
class MonitorCoverActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        onBackPressedDispatcher.addCallback(this) { }
        hideSystemBars()
        lifecycleScope.launch {
            graph.uncovered()
            finishAndRemoveTask()
        }
        setContent {
            val reset by graph.reset.status.collectAsStateWithLifecycle()
            SchoolTheme { (reset as? ResetState.Running)?.let { CoverScreen(it) } ?: LockScreen() }
        }
    }

    override fun onStart() {
        super.onStart()
        endOnTablet()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        endOnTablet()
    }

    /** When the monitor is unplugged, Android may move this page to the tablet, which has its own. */
    private fun endOnTablet() {
        if (display?.displayId == Display.DEFAULT_DISPLAY) finishAndRemoveTask()
    }
}
