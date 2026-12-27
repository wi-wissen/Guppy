package io.github.wi_wissen.goldfish

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import io.github.wi_wissen.goldfish.look.Backdrop
import io.github.wi_wissen.goldfish.look.Ink
import io.github.wi_wissen.goldfish.look.iconOutline
import io.github.wi_wissen.goldfish.ui.DesktopScreen
import io.github.wi_wissen.goldfish.ui.GuppyTheme
import io.github.wi_wissen.goldfish.ui.ICON
import io.github.wi_wissen.goldfish.ui.StartActions
import io.github.wi_wissen.goldfish.ui.StartScreen
import io.github.wi_wissen.goldfish.ui.StartState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.abs

/** Whoever looks at the start screen cannot tell an app from a page or from a place of Guppy: one outline for all. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "de-w1280dp-h800dp-land-xhdpi")
class TileTest {
    @get:Rule val compose = createComposeRule()
    private val samples = Samples(ApplicationProvider.getApplicationContext())

    /** No icon has this colour, so everything else belongs to one. */
    private val magenta = 0xFFFF00FF.toInt()
    private val backdrop = Backdrop(Bitmap.createBitmap(64, 40, Bitmap.Config.ARGB_8888).apply { eraseColor(magenta) }.asImageBitmap(), Ink(true, 0f, 0f))
    private val everything = StartState(
        deviceName = "r204-07", files = true, classroom = true, settings = true, teacher = true, pinned = 10,
        apps = samples.tiles + samples.oldTiles, bookmarks = samples.pages, backdrop = backdrop, first = 2,
    )

    /** Null: whatever stands in the corner. */
    private var ground: Int? = magenta

    private fun Bitmap.mask(): List<Boolean> = (ground ?: getPixel(0, 0)).let { magenta -> IntArray(width * height).also { getPixels(it, 0, width, 0, 0, width, height) }.map { pixel ->
        listOf(16, 8, 0).sumOf { abs((pixel shr it and 0xff) - (magenta shr it and 0xff)) } > if (ground == null) 6 else 150
    } }

    /** How many places are filled although they should not be, or the other way round. The edge itself is soft. */
    private fun wrong(picture: Bitmap): Int {
        val size = picture.width
        assertEquals("a square", size, picture.height)
        fun shape(size: Float, inset: Float) = Bitmap.createBitmap(picture.width, picture.height, Bitmap.Config.ALPHA_8).also { bitmap ->
            Canvas(bitmap).apply { translate(inset, inset) }.drawPath(iconOutline(size), Paint())
        }.let { shape -> List(size.toInt().let { picture.width * picture.height }) { at -> shape.getPixel(at % picture.width, at / picture.width) ushr 24 > 0 } }
        val inner = shape(size - 4f, 2f)
        val outer = shape(size.toFloat(), 0f)
        return picture.mask().withIndex().count { (at, filled) -> if (filled) !outer[at] else inner[at] }
    }

    private fun compareAll(count: Int, ground: Int? = magenta, below: Int = 0) {
        this.ground = ground
        compose.waitForIdle()
        val icons = compose.onAllNodesWithTag(ICON, useUnmergedTree = true)
        val pictures = icons.fetchSemanticsNodes().indices.map { icons[it].captureToImage().asAndroidBitmap() }
        assertEquals("all of them are there", count, pictures.size)
        pictures.drop(below).forEachIndexed { at, picture -> assertTrue("icon $at: ${wrong(picture)} places differ", wrong(picture) <= picture.width / if (ground == null) 3 else 10) }
        assertEquals("one size", 1, pictures.drop(below).map { it.width }.distinct().size)
    }

    @Test
    fun `the start screen`() {
        compose.setContent { GuppyTheme { StartScreen(everything, StartActions()) } }
        compareAll(everything.apps.size + everything.bookmarks.size + 3)
    }

    @Test
    fun `the start screen with drawings, dark`() {
        compose.setContent { GuppyTheme(true, 0x2190a4) { StartScreen(everything.copy(themedIcons = true), StartActions()) } }
        compareAll(everything.apps.size + everything.bookmarks.size + 3)
    }

    @Test
    fun `a kiosk`() {
        compose.setContent { GuppyTheme { StartScreen(everything.copy(kiosk = true, settings = false, classroom = false, files = false, bookmarks = emptyList()), StartActions()) } }
        compareAll(everything.apps.size)
    }

    @Test
    fun `the pages on the desktop`() {
        compose.setContent { GuppyTheme { DesktopScreen(everything.copy(apps = emptyList(), files = false, classroom = false), StartActions()) } }
        compareAll(everything.bookmarks.size)
    }

    /** Its places are more than fit without scrolling, so a few of each kind. */
    @Test
    fun `all apps`() {
        val some = everything.copy(backdrop = null)
        compose.setContent { GuppyTheme(true) { StartScreen(some, StartActions(), allAppsOpen = true) } } // dark: a white icon stands out
        val home = some.apps.size + some.bookmarks.size + 3
        // Those of the start screen lie below the sheet, the other tests see them. Here the surface of the page is around the icons.
        compareAll(home * 2, ground = null, below = home)
    }

    /** The test itself: it would have seen the circles. */
    @Test
    fun `a circle is found`() {
        val circle = samples.old(Samples.Kind.ROUND, "x", 0xFF2E7D32.toInt()) as android.graphics.drawable.BitmapDrawable
        compose.setContent {
            Box(Modifier.background(Color(magenta))) { Image(circle.bitmap.asImageBitmap(), null, Modifier.size(68.dp).testTag(ICON)) }
        }
        val picture = compose.onAllNodesWithTag(ICON, useUnmergedTree = true)[0].captureToImage().asAndroidBitmap()
        assertTrue("${wrong(picture)}", wrong(picture) > 500)
    }
}
