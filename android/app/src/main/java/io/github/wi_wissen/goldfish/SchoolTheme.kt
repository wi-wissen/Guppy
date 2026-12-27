package io.github.wi_wissen.goldfish

import androidx.activity.ComponentActivity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.platform.LocalConfiguration
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.wi_wissen.goldfish.config.Style
import io.github.wi_wissen.goldfish.look.Backdrop
import io.github.wi_wissen.goldfish.look.Look
import io.github.wi_wissen.goldfish.ui.GuppyTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Light or dark and the colours: first as the person wants them, then as the school, then as the tablet. */
@Composable
fun ComponentActivity.SchoolTheme(content: @Composable () -> Unit) {
    val look by graph.look.current.collectAsStateWithLifecycle()
    val dark = look.isDark()
    // Android colours clock and battery for its own theme, which can be another one.
    SideEffect { darkSystemIcons(!dark) }
    GuppyTheme(dark, look.seed, content)
}

@Composable
fun Look.isDark(): Boolean = style?.let { it == Style.DARK } ?: isSystemInDarkTheme()

fun ComponentActivity.darkSystemIcons(dark: Boolean) = WindowCompat.getInsetsController(window, window.decorView).run {
    isAppearanceLightStatusBars = dark
    isAppearanceLightNavigationBars = dark
}

/** The wallpaper for the start screen. The one before stays until the new one is read. */
@Composable
fun ComponentActivity.backdrop(look: Look): Backdrop? {
    val dark = look.isDark()
    val found by produceState<Backdrop?>(null, look.picture, dark, look.seed, LocalConfiguration.current.orientation) {
        value = withContext(Dispatchers.IO) { graph.look.pictures.backdrop(look.picture, dark, look.seed) }
    }
    return found
}

/** The same choice at this moment, for a window in another process. Null: as the tablet. */
fun ComponentActivity.schoolStyle(): Style? = graph.look.current.value.style
