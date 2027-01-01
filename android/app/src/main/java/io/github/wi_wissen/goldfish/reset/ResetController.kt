package io.github.wi_wissen.goldfish.reset

import android.util.Log
import io.github.wi_wissen.goldfish.store.LocalState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

sealed interface ResetState {
    data object Idle : ResetState
    data class Running(val step: ResetStepId?, val done: Int, val total: Int) : ResetState

    /** The app died in every attempt since the start, or files could not be deleted. The tablet stays closed. */
    data object Stuck : ResetState
}

/** Resets begun but not completed since the start with this number. */
data class ResetAttempts(val bootCount: Int, val count: Int)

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
    /** Never in a further account of the tablet: what is in it belongs to a person. */
    private val isAllowed: () -> Boolean = { true },
    /** Not while an admin repairs the tablet. */
    private val mayTryAgain: () -> Boolean = { true },
    /** Ends this process. Android starts it again, because it is the start screen, and the reset begins anew. */
    private val restartApp: () -> Unit = {},
) {
    private val progress = MutableStateFlow<ResetState>(ResetState.Idle)
    val status: StateFlow<ResetState> = progress.asStateFlow()

    /** Files of the person before are left: how often that was so, one after the other. */
    private var filesStayed = 0
    private var again: Job? = null

    fun isBootResetDue(): Boolean =
        state.finished && state.lastResetBoot != bootCount()

    /**
     * Somebody is about to sign out. If the app dies from here on, or somebody opens the start screen, the reset begins
     * as after a restart.
     */
    @Synchronized
    fun announce() {
        if (isAllowed() && progress.value is ResetState.Idle) state.lastResetBoot = -1
    }

    /** They have changed their mind. */
    @Synchronized
    fun withdraw() {
        if (progress.value is ResetState.Idle) state.lastResetBoot = bootCount()
    }

    /** Call it from everything that can be the first to run after a start. */
    @Synchronized
    fun ensureBootReset() {
        if (!isBootResetDue() || progress.value !is ResetState.Idle) return
        if (attempts() < MAX_ATTEMPTS) start() else stuck()
    }

    /** From the start screen, the admin area and the page of [ResetState.Stuck]. False while one is running. */
    @Synchronized
    fun start(): Boolean {
        if (!isAllowed() || progress.value is ResetState.Running) return false
        progress.value = ResetState.Running(null, 0, runner.stepIds.size)
        state.resetAttempts = ResetAttempts(bootCount(), attempts() + 1)
        state.lastResetBoot = -1 // if the app dies now, the next one to ask starts over
        again?.cancel()
        var completed = false
        var filesLeft = false
        var outOfReach = false
        scope.launch {
            val report = try {
                val shown = launch { delay(minimumMs) } // no flicker on a fast tablet
                try {
                    prepare()
                } catch (e: RuntimeException) {
                    Log.w("Guppy", "preparing the reset failed: ${e.javaClass.simpleName}")
                }
                var done = 0
                val report = runner.run { step -> progress.value = ResetState.Running(step, done++, runner.stepIds.size) }
                state.resetReport = report
                shown.join()
                filesLeft = report.leavesFiles
                outOfReach = report.isOutOfReach
                if (filesLeft) return@launch
                state.lastResetBoot = bootCount()
                state.resetAttempts = null
                filesStayed = 0
                completed = true
                report
            } finally {
                when {
                    completed -> progress.value = ResetState.Idle
                    filesLeft -> keepClosed(outOfReach)
                    else -> stuck()
                }
            }
            afterwards(report)
        }
        return true
    }

    /**
     * The report says why. Behind the files works another app of Android, which can refuse for longer than one reset waits.
     * So the next one begins by itself: nobody may be there to restart the tablet. Until one works the tablet stays closed.
     */
    @Synchronized
    private fun keepClosed(outOfReach: Boolean) {
        progress.value = ResetState.Stuck
        if (outOfReach && attempts() < MAX_ATTEMPTS) { // counted as if the app had died, so that this has an end
            Log.w("Guppy", "the storage is out of reach, the app starts anew")
            return restartApp()
        }
        if (!outOfReach) state.resetAttempts = null // the app has not died
        val pause = AGAIN_MS.getOrNull(filesStayed++) ?: return
        again = scope.launch {
            delay(pause)
            tryAgain()
        }
    }

    /** Somebody takes the tablet, or the pause is over. Does nothing unless files have kept it closed. */
    @Synchronized
    fun tryAgain() {
        if (progress.value is ResetState.Stuck && filesStayed > 0 && mayTryAgain()) start()
    }

    /** The tablet is no longer managed: nothing is closed any more. */
    @Synchronized
    fun forget() {
        again?.cancel()
        if (progress.value is ResetState.Stuck) progress.value = ResetState.Idle
    }

    /** Only within one boot: switching the tablet off is no sign that the reset does not work. */
    private fun attempts(): Int = state.resetAttempts?.takeIf { it.bootCount == bootCount() }?.count ?: 0

    /** Never opens the tablet: whoever can make the app crash would keep the data of the pupil before. */
    private fun stuck() {
        Log.e("Guppy", "the reset does not get to its end")
        state.resetReport = ResetReport(
            System.currentTimeMillis(),
            runner.stepIds.map { StepResult(it, listOf("interrupted")) },
        )
        progress.value = ResetState.Stuck
    }

    companion object {
        const val MAX_ATTEMPTS = 3

        /** One reset tries for 40 seconds by itself. After the last one it waits until somebody takes the tablet. */
        internal val AGAIN_MS = listOf(5_000L, 15_000L, 30_000L, 60_000L, 120_000L, 300_000L, 600_000L, 600_000L)
    }
}
