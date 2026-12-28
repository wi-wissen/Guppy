package io.github.wi_wissen.goldfish.localsend

import android.graphics.PixelFormat
import android.os.Build
import android.os.Bundle
import android.util.Log
import android.view.WindowManager
import android.view.WindowManager.LayoutParams
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import androidx.core.view.doOnPreDraw
import io.github.wi_wissen.goldfish.AppGraph
import io.github.wi_wissen.goldfish.bar.overlayView
import io.github.wi_wissen.goldfish.capture.GuppyAccessibilityService
import io.github.wi_wissen.goldfish.capture.Questions
import io.github.wi_wissen.goldfish.classroom.Blocks
import io.github.wi_wissen.goldfish.ui.PreparingScreen
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.job
import kotlinx.coroutines.launch

/** [LocalSendNamer] at work, below a cover: as soon as LocalSend comes to the front, and no longer than it stays there. */
class LocalSendNaming(private val service: GuppyAccessibilityService, private val graph: AppGraph, private val scope: CoroutineScope) {
    private var working: Job? = null
    private var isAnotherInFront = false

    /** An app has come to the front. */
    fun cameForward(app: String?) {
        if (app != null && graph.catalog.isOffered(app)) isAnotherInFront = app != Blocks.LOCALSEND
        if (app != Blocks.LOCALSEND || working?.isActive == true) return
        val name = graph.localSend.next() ?: return
        if (isClosed()) return
        working = scope.launch {
            val work = coroutineContext.job
            val leaving = launch {
                var gone = 0 // between two pages it may look so for a moment
                while (gone < 2) {
                    delay(LEFT_MS)
                    if (isClosed()) gone++ else gone = 0
                }
                work.cancel()
            }
            val uncover = cover()
            try {
                Log.i("Guppy", "the name in LocalSend: ${graph.localSend.run(name, Screen())}, ${graph.localSend.steps.trim()}") // never the name itself
            } finally {
                leaving.cancel()
                uncover()
            }
        }
    }

    /** Another app, the start screen or the lock page is in front: the cover must not lie above it. */
    private fun isClosed() = isAnotherInFront || graph.isOwnPageInFront || graph.kiosk.screen.value.let { it.held || it.covered }

    /** Takes the touches, but not the keyboard: LocalSend stays the app in use. Returns what removes it. */
    private fun cover(): () -> Unit {
        val manager = service.getSystemService(WindowManager::class.java)
        val (view, owner) = overlayView(service, graph) { PreparingScreen() }
        val params = LayoutParams(
            LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT, LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            LayoutParams.FLAG_NOT_FOCUSABLE or LayoutParams.FLAG_LAYOUT_IN_SCREEN or LayoutParams.FLAG_LAYOUT_NO_LIMITS, PixelFormat.TRANSLUCENT,
        ).apply {
            fitInsetsTypes = 0
            title = "Guppy preparing"
            alpha = 0f
        }
        try {
            manager.addView(view, params)
        } catch (e: RuntimeException) {
            Log.w("Guppy", "no cover above LocalSend: ${e.javaClass.simpleName}")
            owner.end()
            return { }
        }
        // Not to be seen before "Fernansicht aktiv" stands above it.
        val seen = {
            if (view.isAttachedToWindow && params.alpha == 0f) {
                params.alpha = 1f
                runCatching { manager.updateViewLayout(view, params) }
            }
        }
        view.doOnPreDraw {
            view.post { if (view.isAttachedToWindow) graph.overlays.overlay.value?.noteToFront(seen) ?: seen() }
            view.postDelayed(seen, SEEN_MS)
        }
        return {
            owner.end()
            runCatching { manager.removeView(view) }
        }
    }

    private inner class Screen : LocalSendScreen {
        override suspend fun look(): LocalSendPage? = Questions.ask {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) service.clearCache()
            val root = service.windows.filter { it.type == AccessibilityWindowInfo.TYPE_APPLICATION }.firstNotNullOfOrNull { window -> window.root?.takeIf { it.packageName == Blocks.LOCALSEND } }
            root?.let { LocalSendPage(read(it)) }
        }

        private fun read(root: AccessibilityNodeInfo): List<UiNode> {
            val found = ArrayList<UiNode>()
            fun walk(node: AccessibilityNodeInfo, parent: Int) {
                // Android keeps what a service has seen, and does not always hear of a change.
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU && !node.refresh()) return
                val at = found.size
                val actions = node.actionList.map { it.id }
                found += UiNode(
                    at, parent, (node.contentDescription ?: node.text)?.toString().orEmpty(), node.className == "android.widget.Button",
                    node.isClickable && node.isEnabled, node.isSelected, node.isEditable, node.isScrollable, AccessibilityNodeInfo.ACTION_DISMISS in actions, node,
                )
                if (found.size < MOST_NODES) for (child in 0 until node.childCount) node.getChild(child)?.let { walk(it, at) }
            }
            walk(root, -1)
            return found
        }

        override suspend fun press(node: UiNode) = act(node, AccessibilityNodeInfo.ACTION_CLICK)
        override suspend fun dismiss(node: UiNode) = act(node, AccessibilityNodeInfo.ACTION_DISMISS)
        override suspend fun scroll(node: UiNode, down: Boolean) = act(node, if (down) AccessibilityNodeInfo.ACTION_SCROLL_FORWARD else AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD)
        override suspend fun type(node: UiNode, text: String) =
            act(node, AccessibilityNodeInfo.ACTION_SET_TEXT, Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text) })

        private suspend fun act(node: UiNode, action: Int, extras: Bundle? = null): Boolean =
            Questions.ask { (node.handle as AccessibilityNodeInfo).performAction(action, extras) } == true
    }

    private companion object {
        const val LEFT_MS = 100L
        const val MOST_NODES = 500
        const val SEEN_MS = 500L // whatever the note does
    }
}
