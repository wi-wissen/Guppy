package io.github.wi_wissen.goldfish

import android.app.ActivityManager
import android.app.WallpaperManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.Color
import android.os.SystemClock
import android.os.Build
import io.github.wi_wissen.goldfish.admin.OwnRight
import io.github.wi_wissen.goldfish.admin.PolicyManager
import io.github.wi_wissen.goldfish.capture.GuppyAccessibilityService
import io.github.wi_wissen.goldfish.classroom.NetworkCheck
import io.github.wi_wissen.goldfish.files.SignInAnswer
import io.github.wi_wissen.goldfish.reset.ResetAttempts
import io.github.wi_wissen.goldfish.reset.ResetController
import io.github.wi_wissen.goldfish.reset.ResetState
import java.io.File
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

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
            "desktop" -> graph.desktop.choose(intent.getBooleanExtra("on", true)) // an emulator has a keyboard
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
            "day_before" -> graph.state.sessionBegan = graph.bootCount() to SystemClock.elapsedRealtime() - 86_400_000L
            "hide" -> { // trial
                val dpm = graph.context.getSystemService(android.app.admin.DevicePolicyManager::class.java)
                val admin = android.content.ComponentName(graph.context, io.github.wi_wissen.goldfish.admin.AdminReceiver::class.java)
                val begun = android.os.SystemClock.elapsedRealtime()
                val done = dpm.setApplicationHidden(admin, intent.getStringExtra("package")!!, intent.getBooleanExtra("on", true))
                return "$done ${android.os.SystemClock.elapsedRealtime() - begun} ms"
            }
            "prefer" -> { // trial
                val dpm = graph.context.getSystemService(android.app.admin.DevicePolicyManager::class.java)
                val admin = android.content.ComponentName(graph.context, io.github.wi_wissen.goldfish.admin.AdminReceiver::class.java)
                val name = android.content.ComponentName.unflattenFromString(intent.getStringExtra("component")!!)!!
                if (!intent.getBooleanExtra("on", true)) {
                    dpm.clearPackagePersistentPreferredActivities(admin, name.packageName)
                } else {
                    val filter = android.content.IntentFilter(Intent.ACTION_VIEW)
                    filter.addCategory(Intent.CATEGORY_DEFAULT)
                    filter.addDataType("text/plain")
                    filter.addDataScheme("content")
                    dpm.addPersistentPreferredActivity(admin, filter, name)
                }
            }
            "preferred" -> { // trial
                val filters = mutableListOf<android.content.IntentFilter>()
                val names = mutableListOf<android.content.ComponentName>()
                @Suppress("DEPRECATION")
                graph.context.packageManager.getPreferredActivities(filters, names, null)
                return names.joinToString { it.flattenToShortString() }
            }
            "crashed_resets" -> { // as if the app had died in every reset since the start
                graph.state.resetAttempts = ResetAttempts(graph.bootCount(), ResetController.MAX_ATTEMPTS)
                graph.state.lastResetBoot = -1
            }
            "kiosk" -> {
                graph.kiosk.startTemporary(intent.getStringExtra("package")!!.split(','), intent.getIntExtra("minutes", 5))
                graph.showHome()
            }
            "kiosk_always" -> { // as an admin does; without packages it ends
                val packages = intent.getStringExtra("package")?.split(',').orEmpty()
                check(graph.editor.setKiosk(packages.isNotEmpty(), packages).isEmpty())
                graph.applySettings()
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
            "unsaved" -> return graph.files.uploads.unsaved.value.let { "${it.waiting} ${it.failed} ${it.problem} lost=${graph.files.uploads.lost.value}" }
            "look" -> return graph.files.look.value?.let { "${it.account.style} ${it.wallpaper}" }
            "settings" -> graph.context.startActivity(Intent(graph.context, SettingsActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            "choose_picture" -> graph.look.change { it.withWallpaper(intent.getStringExtra("id")!!) }
            // The picture behind the apps, and the colour Android takes from it for them (from Android 12 on).
            "theme" -> return "${graph.state.systemWallpaper} " +
                if (Build.VERSION.SDK_INT >= 31) "%08x".format(graph.context.getColor(android.R.color.system_accent1_500)) else "-"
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
            .put("missing_switches", JSONArray(graph.switches.check().map { it.id }))
            .put("name", graph.config.settings()?.device?.name)
            .put("boot", graph.bootCount())
            .put("reset_boot", graph.state.lastResetBoot)
            .put("resetting", graph.reset.status.value is ResetState.Running)
            .put("stuck", graph.reset.status.value is ResetState.Stuck)
            .put("reset_time", report?.time)
            .put("reset_failures", JSONArray(report?.steps?.filterNot { it.ok }?.map { "${it.step} ${it.failures}" }.orEmpty()))
            .put("policy_failures", JSONArray(graph.state.policyFailures))
            .put("missing_rules", JSONArray(PolicyManager.ALL.filterNot(graph.policies::isActive)))
            .put("missing_rights", JSONArray(OwnRight.entries.filterNot(graph.control::holds).map { it.op }))
            .put("secure_settings", graph.rights().secureSettings)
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
