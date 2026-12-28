package io.github.wi_wissen.goldfish.classroom

import android.content.Context
import android.provider.Settings
import io.github.wi_wissen.goldfish.AppGraph
import io.github.wi_wissen.goldfish.bar.TopPanel
import io.github.wi_wissen.goldfish.capture.GuppyAccessibilityService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/**
 * Keeps what stands above every app on the screen, whoever may put it there: the accessibility service while it runs,
 * because Android hides its windows nowhere, otherwise the app itself with the right to draw over other apps, which a
 * device owner takes ([io.github.wi_wissen.goldfish.admin.OwnRight.WINDOWS]).
 */
class Overlays(private val context: Context, private val graph: AppGraph) {
    private val current = MutableStateFlow<ClassroomOverlay?>(null)
    private val top = MutableStateFlow<TopPanel?>(null)
    private val mayDraw = MutableStateFlow(false)

    /** Null: nothing can tell a pupil that somebody watches, so nobody may. */
    val overlay: StateFlow<ClassroomOverlay?> = current.asStateFlow()

    /** Guppy's own bar above the apps. */
    val panel: StateFlow<TopPanel?> = top.asStateFlow()

    fun start() {
        refresh()
        CoroutineScope(SupervisorJob() + Dispatchers.Main).launch {
            combine(GuppyAccessibilityService.instance, mayDraw, ::Pair).collect { (service, mayDraw) ->
                val before = current.value
                if (before != null && before.service === service && (service != null || mayDraw)) return@collect
                // First the new one: the note must not be missing in between.
                current.value = if (service != null || mayDraw) ClassroomOverlay(service ?: context, graph, service) else null
                before?.close()
                top.value?.end()
                top.value = if (service != null || mayDraw) TopPanel(service ?: context, graph, service) else null
            }
        }
    }

    /** The right came or went. */
    fun refresh() {
        mayDraw.value = Settings.canDrawOverlays(context)
    }
}
