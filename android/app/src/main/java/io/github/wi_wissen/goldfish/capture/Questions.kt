package io.github.wi_wissen.goldfish.capture

import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Asks Android what is on the screens. The answer can take five seconds, for example while a monitor is new and
 * Android does not know its windows yet. On the main thread the app would stand still, and Android ends it for that.
 */
internal object Questions {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** Null: nobody knows. Android has not answered within [millis], or the question went wrong. */
    suspend fun <T : Any> ask(millis: Long = 1_000, question: () -> T?): T? {
        // The question itself cannot be stopped, so nobody waits for its end.
        val answer = scope.async {
            try {
                question()
            } catch (e: RuntimeException) {
                Log.w("Guppy", "no answer about the screens: ${e.javaClass.simpleName}")
                null
            }
        }
        return withTimeoutOrNull(millis) { answer.await() }
    }
}
