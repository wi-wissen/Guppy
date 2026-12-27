package io.github.wi_wissen.goldfish.capture

import android.view.Display

/**
 * Where somebody is working, from what Android says about its windows. It may say nothing, or still name the monitor
 * that has just been unplugged: nobody works there, and a teacher's view would stand on its last picture.
 */
internal class DisplayInUse(private val exists: (Int) -> Boolean) {
    @Volatile
    private var last = Display.DEFAULT_DISPLAY

    /** [answer] is null if Android has not answered: then it is the display from before, if it is still there. */
    fun after(answer: Int?): Int {
        val display = (answer ?: last).takeIf { it == Display.DEFAULT_DISPLAY || exists(it) } ?: Display.DEFAULT_DISPLAY
        last = display
        return display
    }
}
