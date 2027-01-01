package io.github.wi_wissen.goldfish.updates

import android.app.job.JobInfo
import android.app.job.JobScheduler
import android.content.ComponentName
import android.content.Context
import android.util.Log
import io.github.wi_wissen.goldfish.admin.DeviceControl
import io.github.wi_wissen.goldfish.apps.LookService
import io.github.wi_wissen.goldfish.config.UpdateProgress
import io.github.wi_wissen.goldfish.store.LocalState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.time.DayOfWeek
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.concurrent.TimeUnit

/** What Android has said about an update of itself, and what was asked of it. */
data class AndroidUpdate(
    /** Null: none is waiting, as far as Android has said. */
    val waitingSince: Instant? = null,
    val isInstalling: Boolean = false,
) {
    val progress: UpdateProgress
        get() = when {
            waitingSince == null -> UpdateProgress.CURRENT
            isInstalling -> UpdateProgress.INSTALLING
            else -> UpdateProgress.WAITING
        }
}

/**
 * Updates of Android itself (docs/ANDROID-UPDATES.md). Android installs them at night in a window. One that misses it for days,
 * because the tablet is off at night, is installed as soon as nobody uses the tablet: after 30 days Android would ask
 * whoever is there.
 */
class AndroidUpdates(
    private val control: DeviceControl,
    private val state: LocalState,
    private val bootCount: () -> Int,
    private val elapsed: () -> Long,
    private val now: () -> Instant = Instant::now,
    private val zone: () -> ZoneId = ZoneId::systemDefault,
    private val later: (Long, () -> Unit) -> Unit,
) {
    /** When the screen went off; at first the start of this app. */
    internal var laidAside = elapsed()
    private val mutable = MutableStateFlow(AndroidUpdate())
    val update: StateFlow<AndroidUpdate> = mutable.asStateFlow()

    /** At every start, and whenever the settings are applied: the window, or what was asked for since the last start of the tablet. */
    @Synchronized
    fun apply() {
        val atOnce = isAsked()
        if (!atOnce) state.androidUpdate = null
        set(atOnce)
        look()
    }

    /** Android has news, or somebody wants to know. */
    @Synchronized
    fun look() {
        val since = try {
            control.waitingSystemUpdate()
        } catch (e: RuntimeException) {
            Log.w("Guppy", "Android says nothing about its updates: ${e.javaClass.simpleName}")
            null
        }
        mutable.value = AndroidUpdate(since?.let(Instant::ofEpochMilli), since != null && isAsked())
    }

    /**
     * Installs at once what is waiting. Android then restarts the tablet by itself, and nobody knows when. False: nothing is
     * waiting. [byPerson]: not only because nobody is there, so it stays when somebody takes the tablet.
     */
    @Synchronized
    fun installNow(byPerson: Boolean): Boolean {
        look()
        if (mutable.value.waitingSince == null) return false
        state.androidUpdate = Asked(bootCount(), elapsed() + ASKED_MS, byPerson)
        Log.i("Guppy", "an update of Android is installed now")
        set(atOnce = true)
        look()
        return true
    }

    /** The screen went off. */
    fun laidAside() {
        laidAside = elapsed()
    }

    /** Somebody takes the tablet: what has not begun waits again. */
    @Synchronized
    fun touched() {
        if (state.androidUpdate?.byPerson == false) end()
    }

    /** What was asked for has come to nothing, for example for want of space. In a later lesson it must not surprise anybody. */
    @Synchronized
    fun tidy() {
        if (state.androidUpdate != null && !isAsked()) end()
    }

    private fun end() {
        state.androidUpdate = null
        set(atOnce = false)
        look()
    }

    private fun set(atOnce: Boolean) {
        try {
            control.setSystemUpdates(atOnce)
        } catch (e: RuntimeException) {
            Log.w("Guppy", "no rule for the updates of Android: ${e.javaClass.simpleName}")
        }
        if (atOnce) state.androidUpdate?.let { later(it.until - elapsed() + 1_000, ::tidy) }
    }

    private fun isAsked() = state.androidUpdate?.let { it.boot == bootCount() && elapsed() < it.until } == true

    /** [used]: somebody has the tablet, is signed in, or it is part of a lesson. */
    fun catchUp(used: Boolean, battery: Int) {
        tidy()
        look()
        val since = mutable.value.waitingSince ?: return
        if (!used && elapsed() - laidAside >= UNUSED_MS && battery >= ENOUGH_BATTERY && isDue(since, now().atZone(zone()))) installNow(byPerson = false)
    }

    /** The command of a teacher, [until] in `elapsedRealtime`. A restart ends it. */
    data class Asked(val boot: Int, val until: Long, val byPerson: Boolean)

    companion object {
        /** Minutes after midnight, in the time of the tablet: after the reset of the new day. */
        const val WINDOW_START = 60
        const val WINDOW_END = 300

        const val JOB = 3
        private const val ENOUGH_BATTERY = 50
        private val EVERY_MS = TimeUnit.HOURS.toMillis(3)
        private val ASKED_MS = TimeUnit.HOURS.toMillis(3)
        private val LESSONS = 7..16
        internal val UNUSED_MS = TimeUnit.MINUTES.toMillis(30)

        /** Some nights have passed. Within the hours of lessons only if it waits for so long that Android will ask soon. */
        fun isDue(since: Instant, now: ZonedDateTime): Boolean {
            val days = TimeUnit.SECONDS.toDays(now.toEpochSecond() - since.epochSecond)
            val isLesson = now.dayOfWeek <= DayOfWeek.FRIDAY && now.hour in LESSONS
            return days >= 14 || days >= 3 && !isLesson
        }

        /** Android chooses the moment: the tablet has not been used for a while. */
        fun plan(context: Context) {
            val scheduler = context.getSystemService(JobScheduler::class.java)
            if (scheduler.getPendingJob(JOB) != null) return
            scheduler.schedule(
                JobInfo.Builder(JOB, ComponentName(context, LookService::class.java)).setPeriodic(EVERY_MS).setRequiresDeviceIdle(true).setRequiresBatteryNotLow(true).build(),
            )
        }

        fun forget(context: Context) = context.getSystemService(JobScheduler::class.java).cancel(JOB)
    }
}
