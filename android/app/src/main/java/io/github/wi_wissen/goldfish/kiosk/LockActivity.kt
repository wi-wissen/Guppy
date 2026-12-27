package io.github.wi_wissen.goldfish.kiosk

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.addCallback
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import io.github.wi_wissen.goldfish.classroom.ShowMode
import io.github.wi_wissen.goldfish.classroom.ShownPicture
import io.github.wi_wissen.goldfish.graph
import io.github.wi_wissen.goldfish.ui.GuppyTheme
import io.github.wi_wissen.goldfish.ui.LockScreen
import io.github.wi_wissen.goldfish.ui.ShownScreen
import io.github.wi_wissen.goldfish.ui.hideSystemBars
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** "Bildschirm gesperrt", or the teacher's screen in full size. It stays in front until the rule is lifted. */
class LockActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        hideSystemBars()
        onBackPressedDispatcher.addCallback(this) { }
        followScreenRule()
        lifecycleScope.launch {
            graph.kiosk.screen.first { !it.held }
            // Without a kiosk the mode must end here: the start screen may not be in front next.
            if (!graph.kiosk.screen.value.pinned) runCatching { stopLockTask() }
            finish()
        }
        setContent {
            GuppyTheme {
                val service by graph.pupil.service.collectAsStateWithLifecycle()
                val shown by (service?.shown ?: NOTHING).collectAsStateWithLifecycle()
                val picture = shown?.takeIf { it.mode == ShowMode.FULLSCREEN }
                if (picture != null) ShownScreen(picture) else LockScreen()
            }
        }
    }

    companion object {
        private val NOTHING = MutableStateFlow<ShownPicture?>(null)

        fun intent(context: Context): Intent = Intent(context, LockActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
    }
}
