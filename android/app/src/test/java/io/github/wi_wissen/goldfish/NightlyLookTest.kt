package io.github.wi_wissen.goldfish

import android.app.Application
import android.app.job.JobInfo
import android.app.job.JobScheduler
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.net.NetworkCapabilities
import android.os.BatteryManager
import android.os.PowerManager
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.wi_wissen.goldfish.apps.NightlyLook
import io.github.wi_wissen.goldfish.config.ConfigFile
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import java.util.concurrent.TimeUnit

@RunWith(AndroidJUnit4::class)
class NightlyLookTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val device = FakeDevice()
    private val graph = AppGraph(app, device, testBox(), classroomPort = 0)
    private val scheduler = app.getSystemService(JobScheduler::class.java)
    private var now = TimeUnit.DAYS.toMillis(20_000)
    private val look = NightlyLook(app, graph.state) { now }

    @Before
    fun aTabletWithoutApps() {
        graph.state.finished = true
        graph.config.fill(ConfigFile.DEVICE to DEVICE_JSON)
        screen(false)
        battery(80)
    }

    private fun screen(on: Boolean) = shadowOf(app.getSystemService(PowerManager::class.java)).turnScreenOn(on)
    private fun battery(percent: Int) =
        shadowOf(app.getSystemService(BatteryManager::class.java)).setIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY, percent)
    private fun job(id: Int): JobInfo = checkNotNull(scheduler.getPendingJob(id))
    private fun hoursLater(hours: Long) { now += TimeUnit.HOURS.toMillis(hours) }
    private fun hours(ms: Long) = TimeUnit.MILLISECONDS.toHours(ms)

    @Test
    fun `once a day, only on the charger, idle and in a network that costs nothing`() {
        look.plan()
        val night = job(NightlyLook.NIGHT)
        assertTrue(night.isPeriodic && night.isRequireCharging && night.isRequireDeviceIdle)
        assertEquals(24, hours(night.intervalMillis))
        assertTrue(night.requiredNetwork!!.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED))
        assertFalse(night.requiredNetwork!!.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET))
        val overdue = job(NightlyLook.OVERDUE)
        assertTrue(!overdue.isRequireCharging && overdue.isRequireDeviceIdle && overdue.isRequireBatteryNotLow)
        look.plan()
        assertEquals("a start does not plan it twice", 2, scheduler.allPendingJobs.size)
        look.forget()
        assertTrue(scheduler.allPendingJobs.isEmpty())
    }

    @Test
    fun `on battery only a week after the last look`() {
        look.done()
        hoursLater(5 * 24)
        scheduler.cancelAll() // a restart of the tablet
        look.plan()
        assertEquals(2 * 24, hours(job(NightlyLook.OVERDUE).minLatencyMillis))
        hoursLater(-30 * 24)
        scheduler.cancelAll()
        look.plan()
        assertEquals("the clock was wrong", 0, job(NightlyLook.OVERDUE).minLatencyMillis)
    }

    @Test
    fun `a new tablet does not begin on battery`() {
        look.plan()
        assertEquals(6, TimeUnit.MILLISECONDS.toDays(job(NightlyLook.OVERDUE).minLatencyMillis))
        assertTrue("but the first night counts", looks(NightlyLook.NIGHT))
    }

    private var reached = true

    private var again = false

    private fun looks(id: Int): Boolean {
        val before = graph.state.lastLook
        again = runBlocking { look.run(id, graph) { reached } }
        return graph.state.lastLook != before
    }

    @Test
    fun `not while somebody uses the tablet, not soon after a start, not on a low battery`() {
        look.done()
        hoursLater(3)
        assertFalse("a start has just looked", looks(NightlyLook.NIGHT))
        assertFalse(again)
        hoursLater(20)
        screen(true)
        assertFalse("somebody works", looks(NightlyLook.NIGHT))
        assertTrue("so it comes back this night, not tomorrow", again)
        screen(false)
        battery(50)
        assertFalse(looks(NightlyLook.OVERDUE))
        assertEquals(6, hours(job(NightlyLook.OVERDUE).minLatencyMillis))
        reached = false
        assertFalse("without a connection it does not count", looks(NightlyLook.NIGHT))
        reached = true
        assertTrue("on the charger that does not matter", looks(NightlyLook.NIGHT))
        assertEquals("the week begins anew", 7 * 24, hours(job(NightlyLook.OVERDUE).minLatencyMillis))
        hoursLater(8 * 24)
        battery(51)
        assertTrue(looks(NightlyLook.OVERDUE))
    }

    @Test
    fun `nothing is planned any more on a tablet that is given back`() {
        graph.nightlyLook.plan()
        graph.removeManagement()
        assertNull(scheduler.getPendingJob(NightlyLook.NIGHT))
        assertNull(scheduler.getPendingJob(NightlyLook.OVERDUE))
    }

    @Test
    fun `a restriction whose only app comes later begins with it, however it comes`() {
        graph.config.fill(
            ConfigFile.DEVICE to DEVICE_JSON,
            ConfigFile.ANDROID to """{"version": 1, "apps": [{"package": "org.example.app", "source": "fdroid", "notifications": true}],
                "kiosk": {"enabled": true, "packages": ["org.example.app"]}}""",
        )
        graph.applySettings()
        assertNull("nothing could be opened", graph.kiosk.screen.value.kiosk)
        shadowOf(app.packageManager).installPackage(PackageInfo().apply {
            packageName = "org.example.app"
            applicationInfo = ApplicationInfo().apply { packageName = "org.example.app"; enabled = true }
        })
        graph.afterInstallation()
        assertEquals(setOf("org.example.app"), graph.kiosk.screen.value.kiosk)
    }
}
