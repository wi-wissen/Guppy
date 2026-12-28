package io.github.wi_wissen.goldfish.ui

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat

/**
 * The colours of Goldfish OS. For the logo, and for signs that must look the same on every tablet whatever colour somebody
 * has chosen ("Fernsteuerung aktiv"). Everything else takes its colours from the theme.
 */
object Brand {
    val Orange = Color(0xFFF5821F)
    val Amber = Color(0xFFFFB000)
    val Navy = Color(0xFF1B2B4B)
    val DeepNavy = Color(0xFF0F1829)
    val Light = Color(0xFFF2F4F8)
}

/** [seed] is the colour everything is computed from (0xRRGGBB), null: the colours of Goldfish. */
@Composable
fun GuppyTheme(dark: Boolean = isSystemInDarkTheme(), seed: Int? = null, content: @Composable () -> Unit) {
    val scheme = remember(seed, dark) { Schemes.of(seed, dark) }
    MaterialExpressiveTheme(colorScheme = scheme, motionScheme = MotionScheme.expressive()) {
        CompositionLocalProvider(LocalSeed provides seed) { Unlearned(content) }
    }
}

private val LocalSeed = compositionLocalOf<Int?> { null }

/** For the cover, the lock page and the notices that fill the screen: quiet in every classroom, in the colour that holds. */
@Composable
fun AlwaysDark(content: @Composable () -> Unit) = GuppyTheme(dark = true, seed = LocalSeed.current, content = content)

/** For the cover and the lock page, which fill the whole screen. */
fun Activity.hideSystemBars() {
    WindowCompat.getInsetsController(window, window.decorView).apply {
        systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        hide(WindowInsetsCompat.Type.systemBars())
    }
}

/** Only that at the top: Guppy draws its own there. A swipe from the edge reaches the page, and Android shows its bar for a moment. */
fun Activity.hideStatusBar() {
    WindowCompat.getInsetsController(window, window.decorView).apply {
        systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        show(WindowInsetsCompat.Type.navigationBars())
        hide(WindowInsetsCompat.Type.statusBars())
    }
}

fun Activity.showSystemBars() =
    WindowCompat.getInsetsController(window, window.decorView).show(WindowInsetsCompat.Type.systemBars())
