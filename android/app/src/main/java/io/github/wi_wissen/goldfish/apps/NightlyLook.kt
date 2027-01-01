package io.github.wi_wissen.goldfish.apps

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.BatteryManager
import android.os.PowerManager
import android.util.Log
import io.github.wi_wissen.goldfish.AppGraph
import io.github.wi_wissen.goldfish.graph
import io.github.wi_wissen.goldfish.reset.ResetState
import io.github.wi_wissen.goldfish.store.LocalState
import io.github.wi_wissen.goldfish.updates.AndroidUpdates
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.concurrent.TimeUnit

/**
 * A tablet that nobody restarts looks for settings of the school server and for apps as well: once a day, on the
 * charger, in a network that costs nothing and while nobody uses it. Android chooses the moment. One that has not
 * looked for a week, because it was never on a charger that long, does it on battery.
 */
class NightlyLook(private val context: Context, private val state: LocalState, private val clock: () -> Long = System::currentTimeMillis) {
    private val scheduler get() = context.getSystemService(JobScheduler::class.java)

    /** Called at every start. What is planned already keeps its time. */
    fun plan() {
        // A new tablet: the week begins now, and the first night on the charger counts.
        if (state.lastLook == 0L) state.lastLook = clock() - RECENT_MS
        if (scheduler.getPendingJob(NIGHT) == null) {
            scheduler.schedule(job(NIGHT).setPeriodic(TimeUnit.DAYS.toMillis(1)).setRequiresCharging(true).build())
        }
        if (scheduler.getPendingJob(OVERDUE) == null) planOverdue(maxOf(0, OVERDUE_AFTER_MS - sinceLast()))
    }

    private fun planOverdue(inMs: Long) {
        scheduler.schedule(job(OVERDUE).setMinimumLatency(inMs).setRequiresBatteryNotLow(true).build())
    }

    private fun job(id: Int) = JobInfo.Builder(id, ComponentName(context, LookService::class.java))
        .setRequiresDeviceIdle(true)
        // Without the internet the apps may come by way of the school, so only the kind of the network counts.
        .setRequiredNetwork(
            NetworkRequest.Builder().removeCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED).build(),
        )

    fun forget() {
        scheduler.cancel(NIGHT)
        scheduler.cancel(OVERDUE)
    }

    /** Looked, in whatever way. What could not be reached is looked for again the next night. */
    fun done() {
        state.lastLook = clock()
        planOverdue(OVERDUE_AFTER_MS)
    }

    /** Never negative: the clock may have been wrong. */
    private fun sinceLast(): Long = (clock() - state.lastLook).let { if (it < 0) OVERDUE_AFTER_MS else it }

    /**
     * What the job [id] does. [search] is false if nothing could be reached. Returns whether Android should come
     * back soon: whoever is still signed in at night is signed out by the reset of the new day, and it looks after that.
     */
    suspend fun run(id: Int, graph: AppGraph, search: suspend () -> Boolean = graph::lookForNews): Boolean {
        val battery = battery()
        when {
            sinceLast() < RECENT_MS -> Unit
            isUsed(graph) -> return true
            id == OVERDUE && battery <= ENOUGH_BATTERY -> planOverdue(AGAIN_MS)
            else -> {
                Log.i("Guppy", "looks for settings and apps while nobody uses the tablet")
                if (search()) done() else if (id == OVERDUE) planOverdue(AGAIN_MS)
            }
        }
        return false
    }

    fun battery(): Int = context.getSystemService(BatteryManager::class.java).getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)

    /** An open class counts as well, and somebody who has not signed out may have files that are not saved yet. */
    fun isUsed(graph: AppGraph) = context.getSystemService(PowerManager::class.java).isInteractive ||
        graph.teacher.classroom.value != null || graph.files.session.value != null || graph.reset.status.value !is ResetState.Idle

    companion object {
        const val NIGHT = 1
        const val OVERDUE = 2
        const val ENOUGH_BATTERY = 50
        val OVERDUE_AFTER_MS = TimeUnit.DAYS.toMillis(7)

        /** A start has just looked. */
        val RECENT_MS = TimeUnit.HOURS.toMillis(12)
        val AGAIN_MS = TimeUnit.HOURS.toMillis(6)
    }
}

/** Android keeps the tablet awake while it runs, and stops it as soon as somebody takes the tablet. */
class LookService : JobService() {
    private var running: Job? = null

    override fun onStartJob(params: JobParameters): Boolean {
        val graph = graph
        if (!graph.state.finished) return false
        running = graph.scope.launch {
            var again = false
            try {
                if (params.jobId == AndroidUpdates.JOB) graph.androidUpdates.catchUp(graph.nightlyLook.isUsed(graph) || graph.isInLesson(), graph.nightlyLook.battery())
                else again = graph.nightlyLook.run(params.jobId, graph)
            } finally {
                if (isActive) jobFinished(params, again) // otherwise Android has ended it
            }
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        running?.cancel()
        return true
    }
}
