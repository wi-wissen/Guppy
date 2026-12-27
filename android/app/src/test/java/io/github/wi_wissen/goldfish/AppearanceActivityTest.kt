package io.github.wi_wissen.goldfish

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The page with the tablet behind it: what is touched arrives there. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "de-w1280dp-h800dp-land-mdpi", application = TestApp::class)
class AppearanceActivityTest {
    @get:Rule val compose = createAndroidComposeRule<AppearanceActivity>()
    private val device get() = (compose.activity.application as TestApp).device
    private val magnify = "Vergrößern durch dreimaliges Tippen"

    private fun shown() = compose.waitUntil(5_000) { compose.onAllNodes(androidx.compose.ui.test.hasText(magnify)).fetchSemanticsNodes().isNotEmpty() }

    @Test
    fun `text size and magnification reach the tablet`() {
        shown()
        compose.onNodeWithText(magnify).performScrollTo().assertIsOff().performClick()
        compose.waitUntil(5_000) { device.isMagnificationOn }
        compose.onNodeWithText(magnify).assertIsOn()
        compose.onNodeWithContentDescription("Schriftgröße").performSemanticsAction(SemanticsActions.SetProgress) { it(6f) }
        compose.waitUntil(5_000) { device.fontScale == 2f }
        assertEquals(true, device.isMagnificationOn)
    }
}
