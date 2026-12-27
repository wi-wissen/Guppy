package io.github.wi_wissen.goldfish

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.github.takahirom.roborazzi.captureScreenRoboImage
import io.github.wi_wissen.goldfish.look.AppDrawings
import io.github.wi_wissen.goldfish.look.AppIcons
import io.github.wi_wissen.goldfish.look.Picture
import io.github.wi_wissen.goldfish.look.Pictures
import io.github.wi_wissen.goldfish.look.iconOutline
import io.github.wi_wissen.goldfish.ui.AppIconView
import io.github.wi_wissen.goldfish.ui.DesktopScreen
import io.github.wi_wissen.goldfish.ui.GuppyTheme
import io.github.wi_wissen.goldfish.ui.StartActions
import io.github.wi_wissen.goldfish.ui.StartScreen
import io.github.wi_wissen.goldfish.ui.StartState
import io.github.wi_wissen.goldfish.ui.StartTile
import io.github.wi_wissen.goldfish.webapp.IconPicture
import io.github.wi_wissen.goldfish.webapp.SiteRules
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** With the icons of real, free apps, see src/test/resources/icons. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "de-w1280dp-h800dp-land-mdpi")
class IconTest {
    @get:Rule val compose = createComposeRule()
    private val context get() = ApplicationProvider.getApplicationContext<Context>()
    private val maker by lazy { AppIcons(context) }

    private fun layer(name: String): Drawable =
        BitmapDrawable(context.resources, requireNotNull(javaClass.getResourceAsStream("/icons/$name.png")).use(BitmapFactory::decodeStream))

    private class App(val label: String, val packageName: String, val icon: Drawable)

    private val white = ColorDrawable(Color.WHITE)
    private val apps by lazy {
        listOf(
            App("LocalSend", "org.localsend.localsend_app", AdaptiveIconDrawable(white, layer("localsend-foreground"), layer("localsend-monochrome"))),
            App("Kiwix", "org.kiwix.kiwixmobile", AdaptiveIconDrawable(white, layer("kiwix-foreground"), layer("kiwix-foreground"))),
            App("phyphox", "de.rwth_aachen.phyphox", layer("phyphox-legacy")),
            App("AnkiDroid", "com.ichi2.anki", AdaptiveIconDrawable(layer("ankidroid-background"), layer("ankidroid-foreground"), layer("ankidroid-monochrome"))),
            App("VLC", "org.videolan.vlc", AdaptiveIconDrawable(layer("vlc-background"), layer("vlc-foreground"), layer("vlc-monochrome"))),
            App("Wikipedia", "org.wikipedia", AdaptiveIconDrawable(ColorDrawable(0xFFF3F4F5.toInt()), layer("wikipedia-foreground"), layer("wikipedia-foreground"))),
        )
    }

    private fun tile(app: App, name: String = app.packageName, icon: Drawable = app.icon) =
        maker.of(name, icon).let { StartTile(app.packageName, app.label, it.icon.asImageBitmap(), it.mark?.asImageBitmap()) }

    /** As HomeActivity does it, here with a letter because nothing is loaded. */
    private fun site(name: String, url: String) = maker.of(SiteRules.hostOf(url)!!, BitmapDrawable(context.resources, IconPicture.letter(name, url)))
        .let { StartTile(url, name, it.icon.asImageBitmap(), it.mark?.asImageBitmap()) }

    private fun save(name: String) {
        compose.waitForIdle()
        captureScreenRoboImage("build/outputs/screenshots/$name.png")
    }

    private val start by lazy {
        StartState(
            deviceName = "r204-07", time = "09:41", date = "Montag, 28. Dezember", files = true, desktop = true, settings = true, user = "mia.muster", pinned = 6,
            apps = apps.map(::tile), bookmarks = listOf(site("Schulwebsite", "https://schule.example/"), site("LernSax", "https://www.lernsax.de/"), site("ANTON", "https://anton.app/")),
        )
    }

    private fun startShot(name: String, themed: Boolean, dark: Boolean, seed: Int?, picture: String) {
        compose.setContent {
            GuppyTheme(dark, seed) { StartScreen(start.copy(themedIcons = themed, backdrop = Pictures(context).backdrop(Picture.Collection(picture), dark)), StartActions()) }
        }
        save(name)
    }

    @Test fun original() = startShot("look-icons", false, false, null, "goldfish")
    @Test fun themed() = startShot("look-icons-themed", true, false, null, "goldfish")
    @Test fun themedTeal() = startShot("look-icons-themed-teal", true, false, 0x2190a4, "reef")
    @Test fun themedDark() = startShot("look-icons-themed-dark", true, true, 0x9141ac, "bubbles")

    @Test
    fun desktop() {
        compose.setContent {
            GuppyTheme(false, 0x3a944a) {
                DesktopScreen(start.copy(themedIcons = true, backdrop = Pictures(context).backdrop(Picture.Collection("lilies"), false)), StartActions(), menuOpen = true)
            }
        }
        save("look-icons-desktop")
    }

    /** Original, the app's own drawing or Lawnicons', only Lawnicons', only computed. */
    @Test
    fun ways() {
        val rows = listOf(
            apps.map(::tile) to false, apps.map(::tile) to true,
            apps.map { tile(it, icon = layer("phyphox-legacy")) } to true,
            apps.map { app -> tile(app, "org.example.unknown", (app.icon as? AdaptiveIconDrawable)?.let { AdaptiveIconDrawable(it.background, it.foreground) } ?: app.icon) } to true,
        )
        compose.setContent {
            GuppyTheme(false, 0x2190a4) {
                Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceContainer).padding(24.dp), Arrangement.spacedBy(24.dp)) {
                    rows.forEach { (tiles, themed) -> Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) { tiles.forEach { AppIconView(it, themed, Modifier.size(150.dp)) } } }
                }
            }
        }
        save("look-icons-ways")
    }

    private fun Bitmap.at(x: Double, y: Double) = getPixel((width * x).toInt(), (height * y).toInt())

    @Test
    fun `every icon fills the same shape`() {
        val shape = android.graphics.Region().apply { setPath(iconOutline(192f), android.graphics.Region(0, 0, 192, 192)) }
        for (app in apps + App("round", "x", layer("localsend-foreground")) + App("empty", "y", ColorDrawable(0))) {
            val icon = maker.of(app.packageName, app.icon).icon
            var wrong = 0
            for (y in 0 until 192) for (x in 0 until 192) {
                // Not at the edge itself, which is smooth.
                val all = shape.contains(x, y) && shape.contains(x - 3, y) && shape.contains(x + 3, y) && shape.contains(x, y - 3) && shape.contains(x, y + 3)
                val none = !shape.contains(x, y) && !shape.contains(x - 3, y) && !shape.contains(x + 3, y) && !shape.contains(x, y - 3) && !shape.contains(x, y + 3)
                val alpha = Color.alpha(icon.getPixel(x, y))
                if (all && alpha != 255 || none && alpha != 0) wrong++
            }
            assertEquals(app.label, 0, wrong)
        }
    }

    @Test
    fun `an old icon goes on with its own background`() {
        val icon = maker.of("x", layer("phyphox-legacy")).icon
        for ((x, y) in listOf(0.5 to 0.02, 0.1 to 0.1, 0.9 to 0.1, 0.5 to 0.98)) {
            val color = icon.at(x, y)
            assertTrue("%08x at $x, $y".format(color), Color.red(color) > 215 && Color.green(color) in 95..150 && Color.blue(color) < 70)
        }
        assertEquals("a logo without a background gets a white one", Color.WHITE, maker.of("x", layer("kiwix-foreground")).icon.at(0.5, 0.03))
    }

    @Test
    fun `where the drawing comes from`() {
        assertNotNull("computed", maker.of("org.example.unknown", layer("phyphox-legacy")).mark)
        assertNull("nothing to see: the original stays", maker.of("org.example.unknown", ColorDrawable(Color.BLUE)).mark)
        assertNotNull("drawn by Lawnicons", maker.of("org.videolan.vlc", ColorDrawable(Color.BLUE)).mark)
    }

    @Test
    fun `a website is found by its host`() {
        for (host in listOf("wikipedia.org", "de.wikipedia.org", "www.lernsax.de")) assertNotNull(host, AppDrawings.find(host))
        for (host in listOf("wikipedia.org.example.com", "notwikipedia.org", "org", "")) assertNull(host, AppDrawings.find(host))
    }

    @Test
    @Config(sdk = [30])
    fun `Android 11 knows no drawings of the apps themselves`() {
        val icon = AdaptiveIconDrawable(white, layer("localsend-foreground"))
        assertNotNull(maker.of("org.localsend.localsend_app", icon).mark)
        assertNotNull(maker.of("org.example.unknown", icon).mark)
    }

    @Test
    fun `every drawing can be read`() {
        for ((name, _) in AppDrawings.OF) assertNotNull(name, maker.of(name, ColorDrawable(Color.BLUE)).mark)
    }
}
