package io.github.wi_wissen.goldfish

import io.github.wi_wissen.goldfish.capture.LastPages
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LastPagesTest {
    private var now = 1_000L
    private val pages = LastPages(OWN) { now }
    private val isApp = { app: String -> app.startsWith("org.") }

    private fun came(at: Long, app: String, page: String = "$app.Main") {
        now = at
        pages.came(app, page)
    }

    @Test
    fun `an app that has just opened, below a keyboard and a note of this app`() {
        assertNull("nobody has reported anything", pages.inFrontAt(now, isApp))
        came(1_000, OWN)
        came(2_000, "org.browser")
        came(2_100, "com.android.keyboard")
        came(2_200, OWN, "android.widget.FrameLayout")
        assertEquals("org.browser", pages.inFrontAt(2_300, isApp))
    }

    @Test
    fun `its report may arrive after the lock page has begun to open`() {
        came(1_000, OWN)
        came(2_400, "org.browser")
        came(2_500, OWN) // the lock page
        assertEquals("org.browser", pages.inFrontAt(2_300, isApp))
        came(9_000, "org.reader")
        assertEquals("what comes much later was not in front", "org.browser", pages.inFrontAt(2_300, isApp))
    }

    @Test
    fun `whoever was on the start screen stays there`() {
        came(1_000, "org.browser")
        came(2_000, OWN)
        assertEquals(OWN, pages.inFrontAt(3_000, isApp))
        pages.forget()
        assertNull("after a reset", pages.inFrontAt(3_000, isApp))
    }

    private companion object {
        const val OWN = "io.github.guppy"
    }
}
