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


/** The drafts of the start screen with the icons of real, free apps. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "de-w1280dp-h800dp-land-mdpi")
class HomeDraftsTest {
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

    private fun letter(label: String, color: Long): StartTile {
        val bitmap = Bitmap.createBitmap(432, 432, Bitmap.Config.ARGB_8888)
        val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { this.color = -1; textSize = 170f; textAlign = android.graphics.Paint.Align.CENTER; isFakeBoldText = true }
        android.graphics.Canvas(bitmap).drawText(label.take(1), 216f, 276f, paint)
        val drawing = BitmapDrawable(context.resources, bitmap)
        return maker.of("https://$label", AdaptiveIconDrawable(ColorDrawable(color.toInt()), drawing, drawing)).let { StartTile(label, label, it.icon.asImageBitmap(), it.mark?.asImageBitmap()) }
    }

    private val tiles by lazy { apps.map { Draft(tile(it)) } }
    private val pages by lazy { listOf(letter("ANTON", 0xFF7A5200), letter("LernSax", 0xFF1F6F5C), letter("Moodle", 0xFFB85C00), letter("Schulwebsite", 0xFF3F6B2A)).map { Draft(it) } }
    private val files by lazy { Draft("Meine Dateien", R.drawable.ic_folder) }
    private val settings by lazy { Draft("Einstellungen", R.drawable.ic_settings) }
    private val classroom by lazy { Draft("Klassenraum", R.drawable.ic_tablet) }
    private val state = StartState(deviceName = "r204-07", time = "09:41", date = "Montag, 28. Dezember", user = "mia.muster")

    private fun shot(name: String, dark: Boolean = false, seed: Int? = null, content: @androidx.compose.runtime.Composable () -> Unit) {
        compose.setContent { GuppyTheme(dark, seed) { androidx.compose.material3.Surface(Modifier.fillMaxSize()) { content() } } }
        compose.waitForIdle()
        captureScreenRoboImage("build/outputs/screenshots/$name.png")
    }

    @androidx.compose.runtime.Composable
    private fun a(state: StartState = this.state, teacher: Boolean = false) {
        val dock = listOfNotNull(classroom.takeIf { teacher }, files, tiles[1], tiles[0], tiles[4])
        HomeA(state, listOf(tiles[2], tiles[3], tiles[5]) + pages + settings, dock) { StatusBar(state.time) }
    }

    @androidx.compose.runtime.Composable
    private fun b(state: StartState = this.state) = HomeB(state, listOf(files) + (tiles + pages).sortedBy { it.tile.label.lowercase() } + settings) { StatusBar(state.time) }

    @Test fun aLandscape() = shot("home-a") { a() }
    @Test fun aDark() = shot("home-a-dark", dark = true) { a() }
    @Test fun aThemed() = shot("home-a-teal", seed = 0x2190a4) { a(state.copy(themedIcons = true, user = "f.lehrer"), teacher = true) }
    @Test fun aAllApps() = shot("home-a-all-apps") { AllApps(state, listOf(files) + tiles + pages + settings) { StatusBar(state.time) } }
    @Test fun aQuick() = shot("home-a-quick") { a(); QuickPanel(state) }
    @Test fun bLandscape() = shot("home-b") { b() }
    @Test fun bDark() = shot("home-b-dark", dark = true) { b() }
    @Test @Config(qualifiers = "de-w800dp-h1280dp-port-mdpi") fun aPortrait() = shot("home-a-portrait") { a() }
    @Test @Config(qualifiers = "de-w800dp-h1280dp-port-mdpi") fun bPortrait() = shot("home-b-portrait") { b() }
}
