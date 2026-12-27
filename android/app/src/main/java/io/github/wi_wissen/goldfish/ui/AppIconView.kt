package io.github.wi_wissen.goldfish.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asComposePath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import io.github.wi_wissen.goldfish.look.iconOutline

/** The shape of every app icon, for what stands between them. */
object IconShape : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline =
        Outline.Generic(iconOutline(size.minDimension).asComposePath())
}

/** The picture of a tile. [themed]: the drawing of an app in the colour of the theme, if there is one. */
@Composable
fun AppIconView(tile: StartTile, themed: Boolean, modifier: Modifier) {
    val mark = tile.mark
    val shaped = modifier.testTag(ICON)
    when {
        tile.symbol != null -> {
            val ground = if (themed) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.primary
            BoxWithConstraints(shaped.background(ground, IconShape), contentAlignment = Alignment.Center) {
                Icon(painterResource(tile.symbol), null, Modifier.size(maxWidth / 2), tint = if (themed) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onPrimary)
            }
        }
        themed && mark != null -> Box(shaped.background(MaterialTheme.colorScheme.primaryContainer, IconShape)) {
            Image(mark, null, Modifier.fillMaxSize(), colorFilter = ColorFilter.tint(MaterialTheme.colorScheme.onPrimaryContainer))
        }
        tile.icon != null -> Image(tile.icon, null, shaped)
    }
}

/**
 * One rule for all: apps, pages of the school, "Meine Dateien", "Klassenraum" and "Einstellungen" look, give way under
 * the finger and show the focus of a keyboard alike, wherever they stand. Without a [name] TalkBack reads it.
 */
@Composable
fun AppTile(
    tile: StartTile,
    themed: Boolean,
    size: Dp,
    open: () -> Unit,
    modifier: Modifier = Modifier,
    /** Belongs to what can be touched. */
    around: PaddingValues = PaddingValues(),
    name: (@Composable () -> Unit)? = null,
) {
    val touch = remember { MutableInteractionSource() }
    val pressed by touch.collectIsPressedAsState()
    val focused by touch.collectIsFocusedAsState()
    // The icon gives way under the finger and springs back.
    val scale by animateFloatAsState(if (pressed) 0.88f else 1f, MaterialTheme.motionScheme.fastSpatialSpec(), label = "tile")
    val spoken = if (name == null) Modifier.semantics { contentDescription = tile.label } else Modifier
    Column(
        modifier.then(spoken).clickable(touch, null, role = Role.Button, onClick = open).padding(around),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // Above the veil of its name.
        Box(Modifier.zIndex(1f)) {
            AppIconView(
                tile,
                themed,
                Modifier.size(size).graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                },
            )
            if (focused) Box(Modifier.size(size).border(3.dp, MaterialTheme.colorScheme.onSurface, IconShape))
        }
        name?.invoke()
    }
}

/** For the test which compares the outlines. */
const val ICON = "icon"
