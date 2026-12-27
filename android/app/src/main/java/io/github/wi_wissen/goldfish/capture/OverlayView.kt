package io.github.wi_wissen.goldfish.capture

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.ComposeView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import io.github.wi_wissen.goldfish.AppGraph
import io.github.wi_wissen.goldfish.isDark
import io.github.wi_wissen.goldfish.ui.GuppyTheme

/** What an activity otherwise provides for a Compose view. */
class OverlayOwner : LifecycleOwner, SavedStateRegistryOwner {
    private val registry = LifecycleRegistry(this)
    private val saved = SavedStateRegistryController.create(this)
    override val lifecycle: Lifecycle get() = registry
    override val savedStateRegistry: SavedStateRegistry get() = saved.savedStateRegistry

    init {
        saved.performRestore(null)
        registry.currentState = Lifecycle.State.RESUMED
    }

    fun end() {
        registry.currentState = Lifecycle.State.DESTROYED
    }
}

/** For a window of the accessibility service, in the look of the person. */
fun overlayView(context: Context, graph: AppGraph, content: @Composable () -> Unit): Pair<ComposeView, OverlayOwner> {
    val owner = OverlayOwner()
    val view = ComposeView(context).apply {
        setViewTreeLifecycleOwner(owner)
        setViewTreeSavedStateRegistryOwner(owner)
        setContent {
            val look by graph.look.current.collectAsState()
            GuppyTheme(look.isDark(), look.seed) { content() }
        }
    }
    return view to owner
}
