package io.github.wi_wissen.goldfish.reset

import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withTimeout

/** One part of the reset. Returns what did not work; may also throw. */
class ResetStep(val id: ResetStepId, val timeoutMs: Long, val run: suspend () -> List<String>)

/** Runs every step in order. A step that fails or hangs is reported and never stops the next one. */
class ResetRunner(private val steps: List<ResetStep>, private val now: () -> Long = System::currentTimeMillis) {
    val stepIds: List<ResetStepId> get() = steps.map(ResetStep::id)

    suspend fun run(onStep: (ResetStepId) -> Unit = {}): ResetReport {
        val results = steps.map { step ->
            onStep(step.id)
            val failures = try {
                withTimeout(step.timeoutMs) { step.run() }
            } catch (_: TimeoutCancellationException) {
                listOf("timeout")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) { // also a StackOverflowError: the next step must run
                // Only the class: a message could quote a file name or a network.
                listOf(e.javaClass.simpleName)
            }
            if (failures.isNotEmpty()) Log.w("Guppy", "reset step ${step.id} incomplete (${failures.size})")
            StepResult(step.id, failures)
        }
        return ResetReport(now(), results)
    }
}
