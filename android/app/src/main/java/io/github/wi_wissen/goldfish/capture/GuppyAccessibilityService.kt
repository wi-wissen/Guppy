package io.github.wi_wissen.goldfish.capture

import android.accessibilityservice.AccessibilityService
import android.view.accessibility.AccessibilityEvent
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Remote control and single pictures of the screen. It asks for no events. */
class GuppyAccessibilityService : AccessibilityService() {
    override fun onServiceConnected() {
        current.value = this
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit

    override fun onInterrupt() = Unit

    /** The package of the window in use, null if Android does not tell. */
    fun appInFront(): String? = rootInActiveWindow?.packageName?.toString()

    override fun onDestroy() {
        current.compareAndSet(this, null)
        super.onDestroy()
    }

    companion object {
        private val current = MutableStateFlow<GuppyAccessibilityService?>(null)

        /** Not null while Android has the service connected. */
        val instance: StateFlow<GuppyAccessibilityService?> = current.asStateFlow()
    }
}
