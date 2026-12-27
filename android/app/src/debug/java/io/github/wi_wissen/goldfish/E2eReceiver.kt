package io.github.wi_wissen.goldfish

import android.app.ActivityManager
import android.app.WallpaperManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.Color
import io.github.wi_wissen.goldfish.admin.PolicyManager
import io.github.wi_wissen.goldfish.capture.GuppyAccessibilityService
import io.github.wi_wissen.goldfish.classroom.NetworkCheck
import io.github.wi_wissen.goldfish.files.SignInAnswer
import io.github.wi_wissen.goldfish.reset.ResetAttempts
import io.github.wi_wissen.goldfish.reset.ResetController
import io.github.wi_wissen.goldfish.reset.ResetState
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Lets android/e2e/run.sh look inside and do what the classroom will do later. Debug build only. */
class E2eReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        val graph = context.graph
        graph.scope.launch {
            val answer = try {
                run(graph, intent) ?: "ok"
            } catch (e: Exception) {
                "error ${e.javaClass.simpleName} ${e.message}"
            }
            pending.setResult(1, answer, null)
            pending.finish()
        }
    }

    private suspend fun run(graph: AppGraph, intent: Intent): String? {
        when (val command = intent.getStringExtra("do")) {
            "keep_usb" -> prefs(graph.context).edit().putBoolean("keep_usb", true).commit()
            "state" -> return state(graph)
            "open_usb" -> return graph.policies.openUsb().toString() // stays open when the app starts again
            "last_picture" -> return graph.capture.last?.let { frame -> // in eighths, as screen.py writes down what arrives
                listOf(1, 4, 7).flatMap { x -> listOf(1, 4, 7).map { y -> x to y } }.joinToString { (x, y) ->
                    "$x,$y=%06x".format(frame.pixels[frame.height * y / 8 * frame.width + frame.width * x / 8] and 0xffffff)
                }
            } ?: "nothing"
            "network" -> return NetworkCheck.run()
            "wallpaper" -> WallpaperManager.getInstance(graph.context) // as an app of a pupil could
                .setBitmap(Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.RED) })
            "capture" -> return graph.capture.probe().toString()
            "windows" -> return GuppyAccessibilityService.instance.value?.run {
                val all = windowsOnAllDisplays
                (0 until all.size()).joinToString("; ") { at ->
                    "${all.keyAt(at)}: " + all.valueAt(at).joinToString { "${it.type}${if (it.isFocused) " focused" else ""}${if (it.isActive) " active" else ""}" }
                }
            }
            "display_pixel" -> return GuppyAccessibilityService.instance.value?.takePicture(intent.getIntExtra("display", 0))
                ?.let { "%08x".format(it.pixels[it.height / 2 * it.width + it.width / 8]) }
            "aids" -> {
                intent.getStringExtra("scale")?.let { graph.control.setFontScale(it.toFloat()) }
                graph.control.setMagnification(intent.getBooleanExtra("magnify", false))
                return "${graph.control.canSetAids} ${graph.control.fontScale} ${graph.control.isMagnificationOn}"
            }
            "gaps" -> return graph.settingsGaps().toString()
            "admin" -> graph.settingsGuard.open() // the first thing after the sign-in of an admin
            "memory" -> { // in MB, after a cleanup of its own
                repeat(2) {
                    Runtime.getRuntime().gc()
                    delay(300)
                }
                return Runtime.getRuntime().run { "${(totalMemory() - freeMemory()) shr 20} of ${maxMemory() shr 20}" }
            }
            "race" -> { // the bare pattern: close a channel under the thread that listens
                val stay = intent.getStringExtra("stay") == "yes"
                val closed = java.util.concurrent.atomic.AtomicInteger()
                repeat(8) { worker ->
                    Thread {
                        val end = System.nanoTime() + 100_000_000_000
                        while (System.nanoTime() < end) {
                            val channel = java.nio.channels.DatagramChannel.open(java.net.StandardProtocolFamily.INET)
                            channel.bind(java.net.InetSocketAddress(java.net.InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1)), 0))
                            val gate = java.util.concurrent.CountDownLatch(1)
                            val begun = java.util.concurrent.CountDownLatch(1)
                            Thread {
                                try {
                                    begun.countDown()
                                    channel.receive(java.nio.ByteBuffer.allocate(16))
                                } catch (_: java.io.IOException) {
                                } finally {
                                    if (stay) gate.await()
                                }
                            }.start()
                            begun.await()
                            val pause = System.nanoTime() + (closed.get() % 40) * 5_000L
                            while (System.nanoTime() < pause) Unit
                            channel.close()
                            gate.countDown()
                            if (closed.incrementAndGet() % 50_000 == 0) android.util.Log.i("Guppy", "race stay=$stay: ${closed.get()}")
                        }
                        android.util.Log.i("Guppy", "race stay=$stay worker $worker done: ${closed.get()}")
                    }.start()
                }
            }
            "networks" -> { // as if the network had changed so many times
                val pupil = graph.pupil.service.value ?: return "no classroom"
                repeat(intent.getStringExtra("times")!!.toInt()) {
                    pupil.networkChanged()
                    delay(4)
                }
                return "ok"
            }
            "repair" -> graph.startRepair() // as if an admin had signed in
            "lock" -> graph.setScreenLocked(true)
            "unlock" -> graph.setScreenLocked(false)
            "reset" -> graph.reset.start()
            "crashed_resets" -> { // as if the app had died in every reset since the start
                graph.state.resetAttempts = ResetAttempts(graph.bootCount(), ResetController.MAX_ATTEMPTS)
                graph.state.lastResetBoot = -1
            }
            "kiosk" -> {
                graph.kiosk.startTemporary(intent.getStringExtra("package")!!.split(','), intent.getIntExtra("minutes", 5))
                graph.showHome()
            }
            "kiosk_end" -> {
                graph.kiosk.endTemporary()
                graph.showHome()
            }
            "sign_in" -> return graph.files.signIn(
                graph.files.services.first(),
                intent.getStringExtra("user")!!,
                intent.getStringExtra("password")!!.toCharArray(),
            ).let { if (it is SignInAnswer.Refused) graph.context.resources.getResourceEntryName(it.text) else null }
            "sign_out" -> return if (graph.files.signOut()) null else "busy"
            "look" -> return graph.files.look.value?.let { "${it.style} ${it.wallpaper}" }
            "install" -> {
                val apk = File(intent.getStringExtra("file")!!)
                graph.packages.install(apk, graph.packages.inspect(apk) ?: return "not an APK")
            }
            "remove" -> {
                graph.removeManagement()
                graph.showHome()
            }
            else -> return "unknown command $command"
        }
        return null
    }

    private fun state(graph: AppGraph): String {
        val report = graph.state.resetReport
        val lockTask = graph.context.getSystemService(ActivityManager::class.java).lockTaskModeState
        return JSONObject()
            .put("version", BuildConfig.VERSION_CODE)
            .put("owner", graph.control.isDeviceOwner)
            .put("finished", graph.state.finished)
            .put("name", graph.config.settings()?.device?.name)
            .put("boot", graph.bootCount())
            .put("reset_boot", graph.state.lastResetBoot)
            .put("resetting", graph.reset.status.value is ResetState.Running)
            .put("stuck", graph.reset.status.value is ResetState.Stuck)
            .put("reset_time", report?.time)
            .put("reset_failures", JSONArray(report?.steps?.filterNot { it.ok }?.map { "${it.step} ${it.failures}" }.orEmpty()))
            .put("policy_failures", JSONArray(graph.state.policyFailures))
            .put("missing_rules", JSONArray(PolicyManager.ALL.filterNot(graph.policies::isActive)))
            .put("accessibility", GuppyAccessibilityService.instance.value != null)
            .put("lock_task", lockTask)
            .put("failed_logins", graph.state.failedLogins)
            .put("locked_page", graph.kiosk.screen.value.held)
            .put("leads_away", graph.settingsGuard.leadsAway)
            .put("screen_lock", graph.control.isScreenLockSet)
            .put("new_session", graph.newSession.value)
            .put("recording", graph.capture.isRunning)
            .put("recorded", graph.capture.received)
            .put("sent", E2eFieldActivity.sent)
            .put("clicks", E2eFieldActivity.clicks)
            .put("holds", E2eFieldActivity.holds)
            .put("swiped", E2eFieldActivity.swiped)
            .put("shown_pixel", graph.pupil.service.value?.shown?.value?.frame?.let { "%08x".format(it.pixels[it.pixels.size / 2]) })
            .put("usb", prefs(graph.context).getString("usb_evidence", ""))
            .toString()
    }

    companion object {
        fun prefs(context: Context): SharedPreferences =
            context.createDeviceProtectedStorageContext().getSharedPreferences("e2e", Context.MODE_PRIVATE)
    }
}
