package io.github.wi_wissen.goldfish.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import kotlin.math.abs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * How far all apps have come up from the bottom: 0 is closed, 1 is open. It follows the finger, can be turned back
 * half way and goes on by itself when the finger lets go, by the rules of Launcher3 for tablets.
 */
@Stable
class Drawer(open: Boolean, private val scope: CoroutineScope, private val spec: AnimationSpec<Float>, private val keep: (Boolean) -> Unit = {}) {
    private val at = Animatable(if (open) 1f else 0f)

    /** Where it rests, or is on its way to. */
    var isOpen by mutableStateOf(open)
        private set

    val part: Float get() = at.value.coerceIn(0f, 1f)

    /** The page of all apps exists. */
    val isThere: Boolean by derivedStateOf { isOpen || at.value > 0.001f }

    fun move(by: Float) {
        scope.launch { at.snapTo((at.value + by).coerceIn(0f, 1f)) }
    }

    /** The finger is gone. [speed]: parts per second, up is positive. */
    fun release(speed: Float) {
        scope.launch {
            val enough = if (isOpen) 1 - ENOUGH else ENOUGH
            go(if (abs(speed) > FLING) speed > 0 else at.value > enough, speed)
        }
    }

    fun open() = go(true)

    fun close() = go(false)

    /** Without a motion, while nobody sees it. */
    fun shut() {
        settle(false)
        scope.launch { at.snapTo(0f) }
    }

    private fun go(open: Boolean, speed: Float = 0f) {
        settle(open)
        scope.launch { at.animateTo(if (open) 1f else 0f, spec, speed) }
    }

    private fun settle(open: Boolean) {
        isOpen = open
        keep(open)
    }

    private companion object {
        /** TABLET_BOTTOM_SHEET_SUCCESS_TRANSITION_PROGRESS */
        const val ENOUGH = 0.3f
        const val FLING = 0.6f
    }
}

@Composable
fun rememberDrawer(open: Boolean): Drawer {
    var kept by rememberSaveable { mutableStateOf(open) }
    val scope = rememberCoroutineScope()
    val spec = MaterialTheme.motionScheme.defaultSpatialSpec<Float>()
    return remember { Drawer(kept, scope, spec) { kept = it } }
}
