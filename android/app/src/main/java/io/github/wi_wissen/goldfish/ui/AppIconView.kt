package io.github.wi_wissen.goldfish.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asComposePath
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import io.github.wi_wissen.goldfish.look.iconOutline

/** The shape of every app icon, for what stands between them. */
object IconShape : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline =
        Outline.Generic(iconOutline(size.minDimension).asComposePath())
}

/** The icon of an app. [themed]: its drawing in the colour of the theme, if there is one. */
@Composable
fun AppIconView(tile: StartTile, themed: Boolean, modifier: Modifier) {
    val mark = tile.mark
    if (themed && mark != null) {
        Box(modifier.background(MaterialTheme.colorScheme.primaryContainer, IconShape)) {
            Image(mark, null, Modifier.fillMaxSize(), colorFilter = ColorFilter.tint(MaterialTheme.colorScheme.onPrimaryContainer))
        }
    } else if (tile.icon != null) {
        Image(tile.icon, null, modifier)
    }
}
