package io.github.wi_wissen.goldfish

import androidx.compose.ui.graphics.luminance
import io.github.wi_wissen.goldfish.look.Rgb
import io.github.wi_wissen.goldfish.look.tones
import io.github.wi_wissen.goldfish.ui.Schemes
import io.github.wi_wissen.goldfish.ui.iconGround
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode

/** A single-colour icon and a folder can stand anywhere on the wallpaper of the same colour. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class IconGroundTest {
    private fun contrast(a: Float, b: Float) = (maxOf(a, b) + 0.05f) / (minOf(a, b) + 0.05f)

    @Test
    fun `it stands out from every place of the wallpaper, and the drawing from it`() {
        for (seed in listOf(null, 0x2190a4, 0xf5821f, 0xb3261e, 0x386a20, 0x6750a4, 0x808080)) for (dark in listOf(false, true)) {
            val name = "${seed?.toString(16)} dark=$dark"
            val colors = Schemes.of(seed, dark)
            val ground = colors.iconGround.luminance()
            val picture = tones(320, 200, seed, dark)
            // Icons stand below the head. The small circle of another hue is above them.
            val least = (0 until 320 step 4).minOf { x -> (80 until 200 step 4).minOf { y -> contrast(ground, Rgb(picture.getPixel(x, y)).luminance) } }
            println("$name: wallpaper $least, before ${contrast(colors.primaryContainer.luminance(), Rgb(picture.getPixel(16, 196)).luminance)}, drawing ${contrast(ground, colors.onPrimaryContainer.luminance())}")
            assertTrue("$name: $least", least >= 1.25f)
            assertTrue(name, contrast(ground, colors.onPrimaryContainer.luminance()) >= 4.5f)
        }
    }
}
