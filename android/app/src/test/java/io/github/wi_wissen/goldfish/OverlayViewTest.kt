package io.github.wi_wissen.goldfish

import android.os.Looper
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.compose.material3.Text
import androidx.compose.ui.platform.ComposeView
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.wi_wissen.goldfish.bar.OverlayOwner
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf

@RunWith(AndroidJUnit4::class)
class OverlayViewTest {
    @Test
    fun `a page in a frame that is a window of its own`() {
        ActivityScenario.launch(ComponentActivity::class.java).onActivity { activity ->
            val owner = OverlayOwner()
            val page = ComposeView(activity).apply { setContent { Text("here") } }
            val frame = FrameLayout(activity).apply { addView(page) }
            owner.belongsTo(frame)
            activity.windowManager.addView(frame, WindowManager.LayoutParams())
            shadowOf(Looper.getMainLooper()).idle()
            assertTrue("it is drawn, not only there", page.isAttachedToWindow && page.childCount == 1)
            activity.windowManager.removeView(frame)
            owner.end()
        }
    }
}
