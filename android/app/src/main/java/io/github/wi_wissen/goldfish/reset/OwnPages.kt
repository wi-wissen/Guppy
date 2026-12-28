package io.github.wi_wissen.goldfish.reset

import android.app.Activity
import android.app.Application
import android.os.Bundle
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withTimeoutOrNull

/** Whether a page of Guppy itself is in front. Unlike the accessibility service it always knows. */
class OwnPages : Application.ActivityLifecycleCallbacks {
    private val inFront = MutableStateFlow(emptySet<Activity>())

    val isOneNow: Boolean get() = inFront.value.isNotEmpty()

    /** Between two pages there is none for a moment. */
    suspend fun isOneInFront(withinMs: Long = CHANGE_MS): Boolean = withTimeoutOrNull(withinMs) { inFront.first { it.isNotEmpty() } } != null

    override fun onActivityResumed(activity: Activity) = inFront.update { it + activity }
    override fun onActivityPaused(activity: Activity) = inFront.update { it - activity }
    override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
    override fun onActivityStarted(activity: Activity) = Unit
    override fun onActivityStopped(activity: Activity) = Unit
    override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
    override fun onActivityDestroyed(activity: Activity) = Unit

    private companion object {
        const val CHANGE_MS = 2_000L
    }
}
