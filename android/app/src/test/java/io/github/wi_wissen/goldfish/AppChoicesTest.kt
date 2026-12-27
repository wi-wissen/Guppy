package io.github.wi_wissen.goldfish

import io.github.wi_wissen.goldfish.admin.AppChoices
import org.junit.Assert.assertEquals
import org.junit.Test

class AppChoicesTest {
    private var stored = setOf("com.dialer/.Main")
    private var first: Set<String>? = null
    private val choices = AppChoices({ stored }, { first }) { first = it }

    @Test
    fun `only what was chosen after the setup, each app once`() {
        assertEquals("before the setup nothing is known", emptyList<String>(), choices.since())
        choices.remember()
        assertEquals("Android's own", emptyList<String>(), choices.since())
        stored = stored + setOf("org.viewer/.Text", "org.viewer/.Picture", "org.browser/.Main")
        choices.remember()
        assertEquals(listOf("org.browser", "org.viewer"), choices.since())
        stored = setOf("com.dialer/.Main")
        assertEquals("cleared by the admin", emptyList<String>(), choices.since())
    }
}
