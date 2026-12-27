package io.github.wi_wissen.goldfish

import android.content.Intent
import android.content.res.Configuration
import android.os.Bundle
import android.view.Display
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.withResumed
import io.github.wi_wissen.goldfish.capture.GuppyAccessibilityService
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** Taskbar and start menu on a connected monitor. The tablet itself keeps [HomeActivity]. */
class DesktopActivity : HomeActivity() {
    override val onMonitor = true
    private var covering: Job? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        lifecycleScope.launch {
            graph.desktop.state.first { it.monitor == null }
            finishAndRemoveTask()
        }
        if (savedInstanceState == null) stayBehindApps(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (!isCover(intent)) return stayBehindApps(intent)
        if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) return
        // The page came to the front to cover an app. Afterwards that app is in front again.
        covering?.cancel()
        covering = lifecycleScope.launch {
            graph.uncovered()
            moveTaskToBack(true)
        }
    }

    /** On a slow tablet this page comes seconds after the monitor. Whoever has opened an app there by then keeps it. */
    private fun stayBehindApps(intent: Intent) {
        val display = display?.displayId ?: return
        val service = GuppyAccessibilityService.instance.value
        if (isCover(intent) || service == null) return
        // The answer to a question may come when this page covers the app already, and then Android does not name it.
        val known = service.showedApp(display)
        lifecycleScope.launch {
            if (!known && service.isAppOpenOn(display) != true) return@launch
            // Android is still bringing the page to the front. A step back before that has ended is lost.
            withResumed { }
            delay(OPENING_MS)
            moveTaskToBack(true)
        }
    }

    private fun isCover(intent: Intent) = intent.getBooleanExtra(COVER, false)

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

    companion object {
        /** In front of everything, because the accessibility service cannot cover the monitor. */
        const val COVER = "cover"
        private const val OPENING_MS = 400L
    }
}
