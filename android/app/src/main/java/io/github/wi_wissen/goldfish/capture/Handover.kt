package io.github.wi_wissen.goldfish.capture

import android.util.Log
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeout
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
        waiting.getAndSet(null)?.takeIf { it.isActive }?.resume(value)
    }
}

/** What [ask] gets handed over, or null if nothing comes within [millis]: then nobody waits any more. */
internal suspend fun <T : Any> handedOver(millis: Long, ask: (Handover<T?>) -> Unit): T? =
    try {
        withTimeout(millis) { suspendCancellableCoroutine { ask(Handover(it)) } }
    } catch (_: TimeoutCancellationException) {
        Log.w("Guppy", "Android gave no answer within $millis ms")
        null
    }
