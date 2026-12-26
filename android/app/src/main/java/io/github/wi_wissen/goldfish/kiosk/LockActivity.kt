package io.github.wi_wissen.goldfish.kiosk

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.addCallback
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.lifecycleScope
import io.github.wi_wissen.goldfish.graph
import io.github.wi_wissen.goldfish.ui.GuppyTheme
import io.github.wi_wissen.goldfish.ui.LockScreen
import io.github.wi_wissen.goldfish.ui.hideSystemBars
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** "Bildschirm gesperrt". It stays in front until the rule is lifted. */
class LockActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        hideSystemBars()
        onBackPressedDispatcher.addCallback(this) { }
        followScreenRule()
        lifecycleScope.launch {
            graph.kiosk.screen.first { !it.screenLocked }
            // Without a kiosk the mode must end here: the start screen may not be in front next.
            if (!graph.kiosk.screen.value.pinned) runCatching { stopLockTask() }
            finish()
        }
        setContent { GuppyTheme { LockScreen() } }
    }

    companion object {
        fun intent(context: Context): Intent = Intent(context, LockActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
    }
}
