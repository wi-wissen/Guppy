package io.github.wi_wissen.goldfish.ui

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat

/** The colours of Goldfish OS. */
object Brand {
    val Orange = Color(0xFFF5821F)
    val Amber = Color(0xFFFFB000)
    val Navy = Color(0xFF1B2B4B)
    val DeepNavy = Color(0xFF0F1829)
    val Light = Color(0xFFF2F4F8)
}

// White on the brand orange is hard to read, so filled buttons are navy (light) or amber (dark).
private val LightColors = lightColorScheme(
    primary = Brand.Navy,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFD9E2F7),
    onPrimaryContainer = Brand.Navy,
    secondary = Color(0xFF9A4A00),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFFFDCC2),
    onSecondaryContainer = Color(0xFF4A2200),
    tertiary = Color(0xFF7A5400),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFFFE2AB),
    onTertiaryContainer = Color(0xFF3B2700),
    background = Brand.Light,
    onBackground = Brand.Navy,
    surface = Brand.Light,
    onSurface = Brand.Navy,
    surfaceVariant = Color(0xFFDFE4EE),
    onSurfaceVariant = Color(0xFF48546C),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color.White,
    surfaceContainer = Color(0xFFE9EDF4),
    surfaceContainerHigh = Color(0xFFE3E8F1),
    surfaceContainerHighest = Color(0xFFDDE3EE),
    outline = Color(0xFF75819A),
    outlineVariant = Color(0xFFC5CCDA),
)

private val DarkColors = darkColorScheme(
    primary = Brand.Amber,
    onPrimary = Color(0xFF3B2700),
    primaryContainer = Color(0xFF33456C),
    onPrimaryContainer = Color(0xFFDCE4F8),
    secondary = Color(0xFFFFB787),
    onSecondary = Color(0xFF4A2200),
    secondaryContainer = Color(0xFF6B3710),
    onSecondaryContainer = Color(0xFFFFDCC2),
    tertiary = Brand.Orange,
    onTertiary = Color(0xFF3A1800),
    background = Brand.DeepNavy,
    onBackground = Color(0xFFE4E9F4),
    surface = Brand.DeepNavy,
    onSurface = Color(0xFFE4E9F4),
    surfaceVariant = Color(0xFF2B3A5A),
    onSurfaceVariant = Color(0xFFB9C3D8),
    surfaceContainerLowest = Color(0xFF0B1220),
    surfaceContainerLow = Color(0xFF172440),
    surfaceContainer = Color(0xFF1B2B4B),
    surfaceContainerHigh = Color(0xFF223456),
    surfaceContainerHighest = Color(0xFF2A3D62),
    outline = Color(0xFF8592AD),
    outlineVariant = Color(0xFF3A4A6B),
)

@Composable
fun GuppyTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = if (dark) DarkColors else LightColors, content = content)
}

/** For the cover and the lock page, which fill the whole screen. */
fun Activity.hideSystemBars() {
    WindowCompat.getInsetsController(window, window.decorView).apply {
        systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        hide(WindowInsetsCompat.Type.systemBars())
    }
}

fun Activity.showSystemBars() =
    WindowCompat.getInsetsController(window, window.decorView).show(WindowInsetsCompat.Type.systemBars())
