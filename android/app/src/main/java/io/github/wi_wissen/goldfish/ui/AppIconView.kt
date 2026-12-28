package io.github.wi_wissen.goldfish.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asComposePath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import io.github.wi_wissen.goldfish.R
import io.github.wi_wissen.goldfish.look.iconOutline

/** The shape of every app icon, for what stands between them. */
object IconShape : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline =
        Outline.Generic(iconOutline(size.minDimension).asComposePath())
}

/** The picture of a tile. [themed]: the drawing of an app in the colour of the theme, if there is one. */
@Composable
fun AppIconView(tile: StartTile, themed: Boolean, modifier: Modifier) = TilePicture(tile, themed, modifier.testTag(ICON))

/** [plain]: the ground of a single-colour one. */
@Composable
internal fun TilePicture(tile: StartTile, themed: Boolean, shaped: Modifier, plain: Color = MaterialTheme.colorScheme.iconGround) {
    val mark = tile.mark
    when {
        tile.inside.isNotEmpty() -> FolderPicture(tile.inside, themed, shaped)
        tile.symbol != null -> {
            val ground = if (themed) plain else MaterialTheme.colorScheme.primary
            BoxWithConstraints(shaped.background(ground, IconShape), contentAlignment = Alignment.Center) {
                Icon(painterResource(tile.symbol), null, Modifier.size(maxWidth / 2), tint = if (themed) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onPrimary)
            }
        }
        themed && mark != null -> Box(shaped.background(plain, IconShape)) {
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
    /** What the app offers itself. */
    onLongPress: (() -> Unit)? = null,
    name: (@Composable () -> Unit)? = null,
) {
    val origin = LocalOrigin.current
    val place = remember { arrayOfNulls<Rect>(1) }
    val touch = remember { MutableInteractionSource() }
    val pressed by touch.collectIsPressedAsState()
    val focused by touch.collectIsFocusedAsState()
    // The icon gives way under the finger and springs back.
    val scale by animateFloatAsState(if (pressed) 0.88f else 1f, MaterialTheme.motionScheme.fastSpatialSpec(), label = "tile")
    val said = if (tile.inside.isEmpty()) tile.label else pluralStringResource(R.plurals.start_folder, tile.inside.size, tile.label, tile.inside.size)
    val spoken = if (name == null || tile.inside.isNotEmpty()) Modifier.semantics { contentDescription = said } else Modifier
    Column(
        modifier.then(spoken).combinedClickable(
            touch,
            null,
            role = Role.Button,
            onLongClickLabel = if (onLongPress == null) null else stringResource(R.string.start_shortcuts),
            onLongClick = onLongPress?.let { press -> { place[0]?.let(origin); press() } },
        ) {
            place[0]?.let(origin)
            open()
        }.padding(around),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // Above the veil of its name.
        Box(Modifier.zIndex(1f).onGloballyPositioned { place[0] = it.boundsInWindow() }) {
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

/** Told where an icon stands just before it opens something, so that this can grow out of it. */
val LocalOrigin = staticCompositionLocalOf<(Rect) -> Unit> { { } }

/** For the test which compares the outlines. */
const val ICON = "icon"
