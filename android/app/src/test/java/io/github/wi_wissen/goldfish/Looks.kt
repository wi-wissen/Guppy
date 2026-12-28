package io.github.wi_wissen.goldfish

import android.content.res.Configuration
import android.graphics.Bitmap
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import com.github.takahirom.roborazzi.captureScreenRoboImage
import io.github.wi_wissen.goldfish.ui.GuppyTheme
import org.junit.Assert.assertEquals

private fun ComposeContentTestRule.save(name: String) {
    waitForIdle()
    captureScreenRoboImage("build/outputs/screenshots/$name.png")
}

/** One page light and dark: a picture of each, and every text can be read. */
fun ComposeContentTestRule.bothLooks(name: String, content: @Composable () -> Unit) {
    var dark by mutableStateOf(false)
    setContent {
        val configuration = Configuration(LocalConfiguration.current).apply {
            uiMode = uiMode and Configuration.UI_MODE_NIGHT_MASK.inv() or if (dark) Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO
        }
        CompositionLocalProvider(LocalConfiguration provides configuration) { GuppyTheme(dark, content = content) }
    }
    save(name)
    val light = pale()
    dark = true
    save("$name-dark")
    assertEquals("texts below 4.5 : 1", emptyList<String>(), light.map { "light: $it" } + pale().map { "dark: $it" })
}

/** The texts whose colour is too close to what is behind them, measured in the picture itself. */
private fun ComposeContentTestRule.pale(): List<String> {
    val windows = onAllNodes(isRoot(), useUnmergedTree = true)
    return windows.fetchSemanticsNodes().indices.flatMap { at ->
        val root = windows[at].fetchSemanticsNode()
        if (root.size.width == 0 || root.size.height == 0) return@flatMap emptyList() // a dialog leaves nothing in the page
        val picture = windows[at].captureToImage().asAndroidBitmap()
        // Robolectric draws nothing of a dialog here, only in the picture of the whole screen.
        if (picture.isEmpty()) return@flatMap emptyList()
        // What lies dimmed behind an open sheet is not for reading.
        (root.panes().ifEmpty { listOf(root) }).flatMap { it.texts() }.mapNotNull { node ->
            val text = node.config[SemanticsProperties.Text].joinToString(" ") { it.text }
            contrast(picture, node)?.takeIf { it < 4.5f }?.let { "$text %.1f".format(it) }
        }
    }
}

private fun Bitmap.isEmpty() = IntArray(width * height).also { getPixels(it, 0, width, 0, 0, width, height) }.let { all -> all.all { it == all[0] } }

/** Not what is hidden: the list of all apps lies ready before anybody opens it. */
private fun SemanticsNode.panes(): List<SemanticsNode> = when {
    config.isClearingSemantics -> emptyList()
    config.getOrNull(SemanticsProperties.PaneTitle) != null -> listOf(this)
    else -> children.flatMap { it.panes() }
}

private fun SemanticsNode.texts(): List<SemanticsNode> = when {
    config.getOrNull(SemanticsProperties.Disabled) != null -> emptyList()
    children.isEmpty() -> listOf(this).filter { it.config.getOrNull(SemanticsProperties.Text)?.any { text -> text.text.isNotBlank() } == true }
    else -> children.flatMap { it.texts() }
}

/** The most frequent colour is the ground. The text is the colour farthest from it which is there more than by chance. */
private fun contrast(picture: Bitmap, node: SemanticsNode): Float? {
    val place = node.boundsInRoot
    if (place.width < node.size.width - 1 || place.height < node.size.height - 1) return null // scrolled away
    val left = place.left.toInt().coerceAtLeast(0)
    val top = place.top.toInt().coerceAtLeast(0)
    val width = place.width.toInt().coerceAtMost(picture.width - left)
    val height = place.height.toInt().coerceAtMost(picture.height - top)
    if (width < 4 || height < 4) return null
    val pixels = IntArray(width * height).also { picture.getPixels(it, 0, width, left, top, width, height) }
    val counts = pixels.toList().groupingBy { it }.eachCount()
    val ground = Color(counts.maxBy { it.value }.key).luminance()
    return counts.filter { it.value >= 3 }.maxOf { (color) ->
        val other = Color(color).luminance()
        (maxOf(ground, other) + 0.05f) / (minOf(ground, other) + 0.05f)
    }
}
