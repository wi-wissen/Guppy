package io.github.wi_wissen.goldfish.ui

import android.accessibilityservice.AccessibilityServiceInfo
import android.content.Context
import android.content.res.Configuration
import android.view.accessibility.AccessibilityManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect

/** Whoever uses TalkBack, a switch or a keyboard cannot swipe up. */
@Composable
fun rememberHelped(): Boolean {
    val context = LocalContext.current
    val manager = remember { context.getSystemService(AccessibilityManager::class.java) }
    var aided by remember { mutableStateOf(manager.aids(context)) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { aided = manager.aids(context) }
    DisposableEffect(manager) {
        val touch = AccessibilityManager.TouchExplorationStateChangeListener { aided = manager.aids(context) }
        val any = AccessibilityManager.AccessibilityStateChangeListener { aided = manager.aids(context) }
        manager.addTouchExplorationStateChangeListener(touch)
        manager.addAccessibilityStateChangeListener(any)
        onDispose {
            manager.removeTouchExplorationStateChangeListener(touch)
            manager.removeAccessibilityStateChangeListener(any)
        }
    }
    return aided || LocalConfiguration.current.keyboard == Configuration.KEYBOARD_QWERTY
}

/** Guppy's own service is always on and helps nobody. */
private fun AccessibilityManager.aids(context: Context) = isTouchExplorationEnabled ||
    getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK).any { it.resolveInfo?.serviceInfo?.packageName != context.packageName }
