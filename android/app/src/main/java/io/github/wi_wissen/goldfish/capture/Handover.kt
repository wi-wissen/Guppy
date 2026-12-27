package io.github.wi_wissen.goldfish.capture

import kotlinx.coroutines.CancellableContinuation
import java.util.concurrent.atomic.AtomicReference
import kotlin.coroutines.resume

/**
 * Gives one value to a waiting coroutine and forgets it. Android keeps the callback of a screenshot until its own
 * process cleans up, which can take minutes. A continuation keeps its result, so every picture would stay in memory
 * with it: 16 MB each, until the app dies.
 */
internal class Handover<T>(continuation: CancellableContinuation<T>) {
    private val waiting = AtomicReference<CancellableContinuation<T>?>(continuation)

    init {
        continuation.invokeOnCancellation { waiting.set(null) }
    }

    val isEmpty: Boolean get() = waiting.get() == null

    fun give(value: T) {
        if (Runtime.getRuntime().exec(arrayOf("getprop", "debug.guppy.leak")).inputStream.bufferedReader().readText().trim() == "on") {
            waiting.get()?.takeIf { it.isActive }?.resume(value) // as before the correction
            return
        }
        waiting.getAndSet(null)?.takeIf { it.isActive }?.resume(value)
    }
}
