package io.github.wi_wissen.goldfish.capture

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.util.Log
import io.github.wi_wissen.goldfish.classroom.Frame
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeout
import java.util.concurrent.ConcurrentHashMap

/**
 * The recording of the screen with MediaProjection. The installer granted PROJECT_MEDIA, so
 * Android answers the permission intent at once and shows no question. A setup with a QR code cannot give that right.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ScreenCapture(private val context: Context, private val isGranted: () -> Boolean) {
    private val mutex = Mutex()
    private val running = MutableStateFlow(false)
    @Volatile
    private var starting: CompletableDeferred<Boolean>? = null

    /** One entry for every changed picture. */
    private val changes = MutableSharedFlow<Unit>(replay = 1, extraBufferCapacity = 1)

    private class Use(val everyMs: Long, val consumer: ((Frame) -> Unit)?) {
        @Volatile
        var next = 0L

        /** The newest picture came too early for this user. */
        @Volatile
        var behind = false
    }

    /** A colleague may watch this tablet while its teacher shows the screen to the class: both need the recording. */
    private val uses = ConcurrentHashMap<Any, Use>()

    /**
     * [user] needs the recording from now on. [consumer] is called on the capture thread, at most every [everyMs] and
     * only when the screen changed.
     */
    fun use(user: Any, everyMs: Long, consumer: ((Frame) -> Unit)?) {
        uses[user] = Use(everyMs, consumer)
    }

    /** The recording ends with its last user. */
    fun release(user: Any) {
        uses.remove(user)
        if (uses.isEmpty()) stop()
    }

    internal val minimumMs: Long get() = uses.values.minOfOrNull { it.everyMs } ?: 200

    @Volatile
    internal var last: Frame? = null
        private set

    /** How many pictures Android has sent since the app started, to tell on which side a still picture hangs. */
    @Volatile
    internal var received = 0
        private set

    internal fun deliver(frame: Frame) {
        received++
        last = frame
        changes.tryEmit(Unit)
        val now = System.nanoTime() / 1_000_000
        uses.values.forEach { use ->
            if (now < use.next) {
                // It may be the last change before the screen comes to rest, so it must not get lost.
                if (!use.behind) Handler(Looper.myLooper() ?: Looper.getMainLooper()).postDelayed({ catchUp(use) }, use.next - now)
                use.behind = true
                return@forEach
            }
            use.behind = false
            use.next = now + use.everyMs * 9 / 10 // the recording keeps the pace, this only thins it out
            use.consumer?.invoke(frame)
        }
    }

    private fun catchUp(use: Use) {
        if (!use.behind || uses.values.none { it === use }) return
        use.behind = false
        use.next = System.nanoTime() / 1_000_000 + use.everyMs * 9 / 10
        last?.let { use.consumer?.invoke(it) }
    }

    /** Hands the newest picture to [user] once more: a still screen sends no new one. */
    fun repeat(user: Any) {
        last?.let { uses[user]?.consumer?.invoke(it) }
    }

    /** Returns when Android or the app ended the recording. */
    suspend fun awaitStop() {
        running.first { !it }
    }

    val isRunning: Boolean get() = running.value
    val recording: StateFlow<Boolean> = running.asStateFlow()

    /**
     * [mayAsk]: without the right Android asks on the screen. That is fine for a teacher who wants to show it, but no
     * pupil gets such a question because somebody watches.
     */
    suspend fun start(mayAsk: Boolean = false): Boolean = mutex.withLock {
        if (running.value) return true
        val granted = isGranted()
        if (!granted && !mayAsk) return false
        if (!granted) return ask(false) ?: false
        // An app that opens in the same moment covers the page. Then Android does not answer at all or says no, although
        // Guppy has the right. So neither is taken for an answer.
        for (attempt in 1..ATTEMPTS) {
            if (ask(true) == true) return true
            delay(AGAIN_MS)
        }
        Log.w("Guppy", "screen capture: Android gave no recording in $ATTEMPTS tries")
        false
    }

    /** Somebody waits for the answer. A page that comes to life later has nothing to ask any more. */
    internal val isAsking: Boolean get() = starting != null

    /** Null if nothing came in time. */
    private suspend fun ask(granted: Boolean): Boolean? {
        val answer = CompletableDeferred<Boolean>()
        starting = answer
        return try {
            context.startActivity(
                Intent(context, CapturePermissionActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_MULTIPLE_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION),
            )
            withTimeout(if (granted) START_TIMEOUT_MS else ASK_TIMEOUT_MS) { answer.await() }
        } catch (_: TimeoutCancellationException) {
            null
        } finally {
            starting = null
            closePages()
        }
    }

    /**
     * Nothing of the asking stays on the screen or behind it, whatever came of it. A page that is left over would also
     * be brought to the front by the next try, instead of a new one.
     */
    private fun closePages() {
        val page = CapturePermissionActivity::class.java.name
        context.getSystemService(ActivityManager::class.java).appTasks.forEach { task ->
            try {
                if (task.taskInfo?.baseIntent?.component?.className == page) task.finishAndRemoveTask()
            } catch (_: IllegalArgumentException) {
                Log.w("Guppy", "trial: page was gone")
                // It has closed by itself in this moment, and Android no longer knows it.
            }
        }
    }

    private fun stop() {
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
            if (!wasRunning && uses.isEmpty()) stop()
        }
    }

    private companion object {
        const val ATTEMPTS = 3
        const val AGAIN_MS = 500L
        const val START_TIMEOUT_MS = 5_000L
        const val ASK_TIMEOUT_MS = 60_000L // somebody has to read and touch
        const val FRAME_TIMEOUT_MS = 5_000L
    }
}
