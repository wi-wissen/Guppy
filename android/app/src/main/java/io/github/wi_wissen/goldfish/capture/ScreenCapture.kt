package io.github.wi_wissen.goldfish.capture

import android.content.Context
import android.content.Intent
import android.util.Log
import io.github.wi_wissen.goldfish.classroom.Frame
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeout

/**
 * The recording of the screen with MediaProjection. The installer granted PROJECT_MEDIA, so
 * Android answers the permission intent at once and shows no question.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ScreenCapture(private val context: Context) {
    private val mutex = Mutex()
    private val running = MutableStateFlow(false)
    private var starting: CompletableDeferred<Boolean>? = null

    /** One entry for every changed picture. */
    private val changes = MutableSharedFlow<Unit>(replay = 1, extraBufferCapacity = 1)

    /** Called on the capture thread, at most every [minimumMs] and only when the screen changed. */
    @Volatile
    var consumer: ((Frame) -> Unit)? = null

    @Volatile
    var minimumMs: Long = 200

    @Volatile
    private var last: Frame? = null

    internal fun deliver(frame: Frame) {
        last = frame
        changes.tryEmit(Unit)
        consumer?.invoke(frame)
    }

    /** Hands the newest picture to the [consumer] once more: a still screen sends no new one. */
    fun repeat() {
        last?.let { consumer?.invoke(it) }
    }

    /** Returns when Android or the app ended the recording. */
    suspend fun awaitStop() {
        running.first { !it }
    }

    val isRunning: Boolean get() = running.value
    val recording: StateFlow<Boolean> = running.asStateFlow()

    suspend fun start(): Boolean = mutex.withLock {
        if (running.value) return true
        val answer = CompletableDeferred<Boolean>()
        starting = answer
        try {
            context.startActivity(
                Intent(context, CapturePermissionActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION),
            )
            withTimeout(START_TIMEOUT_MS) { answer.await() }
        } catch (_: TimeoutCancellationException) {
            Log.w("Guppy", "screen capture: Android did not answer, it may be asking the user")
            false
        } finally {
            starting = null
        }
    }

    fun stop() {
        context.stopService(Intent(context, CaptureService::class.java))
    }

    internal fun onStarted() {
        running.value = true
        starting?.complete(true)
    }

    internal fun onRefused() {
        starting?.complete(false)
    }

    internal fun onStopped() {
        running.value = false
        last = null
        changes.resetReplayCache()
        starting?.complete(false)
    }

    /** For the device test: does a picture arrive without anybody touching the tablet? */
    suspend fun probe(): Boolean = coroutineScope {
        val wasRunning = isRunning
        if (!start()) return@coroutineScope false
        val arrived = async { withTimeout(FRAME_TIMEOUT_MS) { changes.first() } }
        try {
            arrived.await()
            true
        } catch (_: TimeoutCancellationException) {
            false
        } finally {
            if (!wasRunning) stop()
        }
    }

    private companion object {
        const val START_TIMEOUT_MS = 8_000L
        const val FRAME_TIMEOUT_MS = 5_000L
    }
}
