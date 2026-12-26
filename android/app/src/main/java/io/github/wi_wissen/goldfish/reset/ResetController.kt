package io.github.wi_wissen.goldfish.reset

import android.util.Log
import io.github.wi_wissen.goldfish.store.LocalState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

sealed interface ResetState {
    data object Idle : ResetState
    data class Running(val step: ResetStepId?, val done: Int, val total: Int) : ResetState
}

/**
 * Decides when the tablet is emptied. The boot counter of Android decides whether a start was
 * already handled, not a broadcast: the start screen can open before BOOT_COMPLETED arrives, and
 * whoever asks first starts the reset.
 */
class ResetController(
    private val scope: CoroutineScope,
    private val state: LocalState,
    private val runner: ResetRunner,
    private val bootCount: () -> Int,
    private val prepare: suspend () -> Unit = {},
    private val afterwards: suspend (ResetReport) -> Unit = {},
    private val minimumMs: Long = 1_500,
) {
    private val progress = MutableStateFlow<ResetState>(ResetState.Idle)
    val status: StateFlow<ResetState> = progress.asStateFlow()

    fun isBootResetDue(): Boolean =
        state.finished && state.resetsAtBoot && state.lastResetBoot != bootCount()

    /** Call it from everything that can be the first to run after a start. */
    fun ensureBootReset() {
        if (!isBootResetDue()) return
        if (progress.value is ResetState.Idle && state.resetAttempts >= MAX_ATTEMPTS) {
            // The app died in the middle several times. An open tablet with a warning in the
            // admin area is better than one that never starts again.
            Log.e("Guppy", "reset given up after $MAX_ATTEMPTS attempts")
            state.resetReport = ResetReport(
                System.currentTimeMillis(),
                runner.stepIds.map { StepResult(it, listOf("interrupted")) },
            )
            complete()
            return
        }
        start()
    }

    /** From the start screen, the admin area and later the classroom. False while one is running. */
    fun start(): Boolean {
        if (!progress.compareAndSet(ResetState.Idle, ResetState.Running(null, 0, runner.stepIds.size))) return false
        state.resetAttempts += 1
        state.lastResetBoot = -1 // if the app dies now, the next one to ask starts over
        scope.launch {
            var report: ResetReport? = null
            try {
                val shown = launch { delay(minimumMs) } // no flicker on a fast tablet
                try {
                    prepare()
                } catch (e: RuntimeException) {
                    Log.w("Guppy", "preparing the reset failed: ${e.javaClass.simpleName}")
                }
                var done = 0
                report = runner.run { step -> progress.value = ResetState.Running(step, done++, runner.stepIds.size) }
                state.resetReport = report
                shown.join()
                complete()
            } finally {
                progress.value = ResetState.Idle
            }
            report?.let { afterwards(it) }
        }
        return true
    }

    private fun complete() {
        state.lastResetBoot = bootCount()
        state.resetAttempts = 0
    }

    companion object {
        const val MAX_ATTEMPTS = 3
    }
}
