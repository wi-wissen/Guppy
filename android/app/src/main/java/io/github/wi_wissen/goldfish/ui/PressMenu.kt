package io.github.wi_wissen.goldfish.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties

/** [tinted]: a sign of Guppy instead of a picture of the app. */
internal class PressEntry(val label: String, val icon: Painter?, val tinted: Boolean = false, val onClick: () -> Unit)

/** What a long press opens, in the form of Launcher3's popup: one rounded card for each entry, close together. */
@Composable
internal fun PressMenu(entries: List<PressEntry>, place: PopupPositionProvider, close: () -> Unit) {
    val shown = remember { Animatable(0.7f) }
    val spec = MaterialTheme.motionScheme.fastSpatialSpec<Float>()
    LaunchedEffect(Unit) { shown.animateTo(1f, spec) }
    Popup(place, close, PopupProperties(focusable = true)) {
        Column(
            Modifier.padding(8.dp).width(IntrinsicSize.Max).widthIn(min = 216.dp, max = 360.dp).verticalScroll(rememberScrollState()).graphicsLayer {
                scaleX = shown.value
                scaleY = shown.value
                alpha = ((shown.value - 0.7f) / 0.3f).coerceIn(0f, 1f)
            },
            Arrangement.spacedBy(2.dp),
        ) {
            entries.forEachIndexed { at, entry ->
                val top = if (at == 0) 26.dp else 4.dp
                val bottom = if (at == entries.lastIndex) 26.dp else 4.dp
                Surface(
                    { close(); entry.onClick() },
                    Modifier.fillMaxWidth().semantics { role = Role.Button },
                    shape = RoundedCornerShape(top, top, bottom, bottom),
                    color = MaterialTheme.colorScheme.surfaceContainerLowest,
                    shadowElevation = 2.dp,
                ) {
                    Row(Modifier.heightIn(min = 52.dp).padding(start = 10.dp, end = 20.dp, top = 8.dp, bottom = 8.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                        Box(Modifier.size(35.dp), contentAlignment = Alignment.Center) { entry.icon?.let { if (entry.tinted) Icon(it, null, Modifier.size(24.dp)) else Image(it, null, Modifier.size(35.dp)) } }
                        Text(entry.label, style = MaterialTheme.typography.bodyLarge, maxLines = 2)
                    }
                }
            }
        }
    }
}

/** Above the icon if there is room, otherwise below. */
internal object AboveIcon : PopupPositionProvider {
    override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize): IntOffset {
        val x = if (anchorBounds.center.x < windowSize.width / 2) anchorBounds.left else anchorBounds.right - popupContentSize.width
        val y = if (anchorBounds.top >= popupContentSize.height) anchorBounds.top - popupContentSize.height else anchorBounds.bottom
        return IntOffset(x, y).within(windowSize, popupContentSize)
    }
}

/** At the finger. */
internal class AtFinger(private val finger: IntOffset) : PopupPositionProvider {
    override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize): IntOffset =
        IntOffset(finger.x - popupContentSize.width / 2, finger.y - popupContentSize.height).within(windowSize, popupContentSize)
}

private fun IntOffset.within(window: IntSize, menu: IntSize) =
    IntOffset(x.coerceIn(0, (window.width - menu.width).coerceAtLeast(0)), y.coerceIn(0, (window.height - menu.height).coerceAtLeast(0)))
