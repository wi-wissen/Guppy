package io.github.wi_wissen.goldfish

import android.content.res.Configuration
import android.graphics.Rect
import io.github.wi_wissen.goldfish.desktop.DesktopController
import io.github.wi_wissen.goldfish.desktop.DesktopState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class DesktopTest {
    @Test
    fun `starts by itself, and the choice wins`() {
        assertFalse(DesktopState(allowed = true).active)
        assertTrue(DesktopState(allowed = true, keyboard = true).active)
        assertTrue(DesktopState(allowed = true, monitor = 2).active)
        assertFalse(DesktopState(allowed = true, keyboard = true, chosen = false).active)
        assertTrue(DesktopState(allowed = true, chosen = true).active)
        assertFalse("desktop_mode: false", DesktopState(allowed = false, keyboard = true, monitor = 2, chosen = true).active)
    }

    @Test
    fun `a keyboard counts only while it is unfolded`() {
        fun has(keyboard: Int, hidden: Int) = DesktopController.hasKeyboard(Configuration().apply { this.keyboard = keyboard; hardKeyboardHidden = hidden })
        assertTrue(has(Configuration.KEYBOARD_QWERTY, Configuration.HARDKEYBOARDHIDDEN_NO))
        assertFalse(has(Configuration.KEYBOARD_QWERTY, Configuration.HARDKEYBOARDHIDDEN_YES))
        assertFalse(has(Configuration.KEYBOARD_NOKEYS, Configuration.HARDKEYBOARDHIDDEN_NO))
    }

    @Test
    fun `windows lie side by side above the taskbar`() {
        val all = (0..11).map { DesktopController.windowBounds(1920, 1080, it) }
        assertEquals(5, all.toSet().size)
        val room = Rect(0, 0, 1920, 1080 - 1080 / 12)
        all.forEach { assertTrue("$it", room.contains(it)) }
    }
}
