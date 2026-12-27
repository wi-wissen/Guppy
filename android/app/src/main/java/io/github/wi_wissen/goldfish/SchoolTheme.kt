package io.github.wi_wissen.goldfish

import androidx.activity.ComponentActivity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.wi_wissen.goldfish.config.Style
import io.github.wi_wissen.goldfish.ui.GuppyTheme

/** Light or dark: first as the signed-in person wants it, then as the school, then as the tablet. */
@Composable
fun ComponentActivity.SchoolTheme(content: @Composable () -> Unit) {
    val look by graph.files.look.collectAsStateWithLifecycle()
    val style = look?.style ?: graph.config.settings()?.desktop?.appearance?.style
    GuppyTheme(dark = style?.let { it == Style.DARK } ?: isSystemInDarkTheme(), content = content)
}

/** The same choice at this moment, for a window in another process. Null: as the tablet. */
fun ComponentActivity.schoolStyle(): Style? = graph.files.look.value?.style ?: graph.config.settings()?.desktop?.appearance?.style
