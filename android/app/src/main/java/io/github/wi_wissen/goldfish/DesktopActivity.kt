package io.github.wi_wissen.goldfish

import android.content.res.Configuration
import android.os.Bundle
import android.view.Display
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** Taskbar and start menu on a connected monitor. The tablet itself keeps [HomeActivity]. */
class DesktopActivity : HomeActivity() {
    override val onMonitor = true

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        lifecycleScope.launch {
            graph.desktop.state.first { it.monitor == null }
            finishAndRemoveTask()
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

    /** When the monitor is unplugged, Android may move this page to the tablet, where it knows no rule. */
    private fun endOnTablet() {
        if (display?.displayId == Display.DEFAULT_DISPLAY) finishAndRemoveTask()
    }
}
