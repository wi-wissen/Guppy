package io.github.wi_wissen.goldfish

import android.app.ActivityManager
import android.app.DownloadManager
import android.app.WallpaperManager
import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.view.inputmethod.InputMethodManager
import io.github.wi_wissen.goldfish.admin.OwnRight
import io.github.wi_wissen.goldfish.admin.PolicyManager
import io.github.wi_wissen.goldfish.capture.GuppyAccessibilityService
import io.github.wi_wissen.goldfish.classroom.NetworkCheck
import io.github.wi_wissen.goldfish.config.AndroidConfig
import io.github.wi_wissen.goldfish.config.ConfigFile
import io.github.wi_wissen.goldfish.config.GoldfishConfig
import io.github.wi_wissen.goldfish.config.LookColor
import io.github.wi_wissen.goldfish.config.toJson
import io.github.wi_wissen.goldfish.files.SignInAnswer
import io.github.wi_wissen.goldfish.notices.NoticeListener
import io.github.wi_wissen.goldfish.reset.ResetAttempts
import io.github.wi_wissen.goldfish.reset.ResetController
import io.github.wi_wissen.goldfish.reset.ResetState
import io.github.wi_wissen.goldfish.store.Arranged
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
            "note_in_picture" -> return graph.capture.last?.let { graph.overlays.overlay.value?.showsNoteIn(it) }.toString()
            "school_is_mobile" -> graph.schoolSockets.transports = listOf(android.net.NetworkCapabilities.TRANSPORT_CELLULAR)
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
            "home" -> { // a folder with this app and nothing else, or without an app the start screen as before
                val app = intent.getStringExtra("package")
                val folder = JSONObject().put("folder", "E2E").put("items", JSONArray(listOf(app)))
                val content = JSONObject().put("version", 1).put("apps", JSONArray()).put("kiosk", JSONObject().put("enabled", false).put("packages", JSONArray(listOfNotNull(app))))
                if (app != null) content.put("home", JSONObject().put("pages", JSONArray(listOf(JSONArray(listOf(folder))))))
                graph.config.take(mapOf(ConfigFile.ANDROID to content.toString().toByteArray()), null, null)
                graph.applySettings()
            }
            "gaps" -> return graph.settingsGaps().toString()
            "label" -> return graph.context.packageManager.let { it.getApplicationInfo(intent.getStringExtra("package")!!, 0).loadLabel(it).toString() }
            "shortcuts" -> return graph.shortcuts.all().map { (app, those) -> "$app=${those.first().label}" }.joinToString(";")
            "projector" -> return graph.projector.run { "$state ${openChoice()}" }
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
            "account_add" -> return graph.accounts.add(intent.getStringExtra("name")!!, intent.getStringExtra("password")!!)?.name ?: "added"
            "account_enter" -> return graph.enter(graph.accounts.list.value.first { it.name == intent.getStringExtra("name") }).toString()
            "account_shared" -> graph.accounts.chooseShared()
            "account_remove" -> return graph.accounts.remove(graph.accounts.list.value.first { it.name == intent.getStringExtra("name") }).toString()
            "account_leave" -> graph.leaveAccount()
            "accounts" -> return JSONObject()
                .put("names", JSONArray(graph.accounts.list.value.map { it.name }))
                .put("choosing", graph.accounts.choosing.value)
                .put("away", graph.accounts.away.value)
                .put("here", graph.ownAccount.isHere)
                .put("name", graph.ownAccount.name.value)
                .put("rules", JSONArray((PolicyManager.ALL + PolicyManager.PUPIL + io.github.wi_wissen.goldfish.admin.SettingsGuard.rules()).filter(graph.policies::isActive)))
                .put("apps", JSONArray(graph.catalog.startApps(emptyList(), only = false).map { it.packageName }))
                .put("finished", graph.state.finished)
                .toString()
            "repair" -> graph.startRepair() // as if an admin had signed in
            "lose_home" -> { // as if Android had closed the page that began the lock task mode
                val tasks = graph.context.getSystemService(ActivityManager::class.java).appTasks
                return tasks.filter { it.taskInfo?.baseActivity?.className == HomeActivity::class.java.name }.onEach { it.finishAndRemoveTask() }.size.toString()
            }
            "notices" -> return graph.notices.run { "card=${card.value?.text} list=${list.value.map { it.text }} bound=${NoticeListener.instance.value != null}" }
            "notice" -> { // as a tap on the newest one, or on one of its buttons
                val notice = graph.notices.list.value.firstOrNull() ?: return "none"
                val at = intent.getIntExtra("action", -1)
                if (at < 0) graph.notices.open(notice) else graph.notices.press(notice, notice.actions[at])
            }
            "lock" -> graph.setScreenLocked(true)
            "unlock" -> graph.setScreenLocked(false)
            "reset" -> graph.reset.start()
            "download" -> graph.context.getSystemService(DownloadManager::class.java)
                .enqueue(DownloadManager.Request(Uri.parse("http://10.0.2.2:1/")).setTitle(intent.getStringExtra("text")))
            "copy" -> graph.context.getSystemService(ClipboardManager::class.java)
                .setPrimaryClip(ClipData.newPlainText(null, intent.getStringExtra("text")))
            // Android tells it only to the app in front.
            "clipboard" -> return graph.context.getSystemService(ClipboardManager::class.java).primaryClip?.getItemAt(0)?.text?.toString() ?: "empty"
            // The language of the keyboard and the one of the tablet.
            "keyboard" -> return "${graph.context.getSystemService(InputMethodManager::class.java).currentInputMethodSubtype?.run { languageTag.ifEmpty { locale } }} " +
                graph.context.resources.configuration.locales[0].toLanguageTag()
            "versions" -> return JSONObject(graph.versions().toMap()).toString()
            "unused" -> graph.androidUpdates.laidAside -= 3_600_000L // as if an hour had passed since somebody laid it aside
            "day_before" -> graph.state.sessionBegan = graph.bootCount() to SystemClock.elapsedRealtime() - 86_400_000L
            "crashed_resets" -> { // as if the app had died in every reset since the start
                graph.state.resetAttempts = ResetAttempts(graph.bootCount(), ResetController.MAX_ATTEMPTS)
                graph.state.lastResetBoot = -1
            }
            "kiosk" -> graph.startKiosk(intent.getStringExtra("package")!!.split(','), intent.getIntExtra("minutes", 5))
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
            "sign_out" -> return if (graph.signOut()) null else "busy"
            "grant" -> graph.context.grantUriPermission( // as Android's file dialog does when somebody chooses a file
                intent.getStringExtra("package"), Uri.parse(intent.getStringExtra("uri")),
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
            )
            "unsaved" -> return graph.files.uploads.unsaved.value.let { "${it.waiting} ${it.failed} ${it.problem} lost=${graph.files.uploads.lost.value}" }
            "look" -> return graph.files.look.value?.let { "${it.account.style} ${it.wallpaper}" }
            "settings" -> graph.context.startActivity(Intent(graph.context, SettingsActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            // What the person wants, what Guppy shows, and what every thread with our code is doing, if one of them waits.
            "look_state" -> return "${graph.look.choice.value} | ${graph.look.current.value} | reset ${graph.reset.status.value} | " +
                Thread.getAllStackTraces().filterValues { calls -> calls.any { "goldfish" in it.className } }.entries
                    .joinToString(" # ") { (thread, calls) -> "${thread.name} ${thread.state}: " + calls.take(9).joinToString(" < ") { "${it.className.substringAfterLast('.')}.${it.methodName}:${it.lineNumber}" } }
            "choose_color" -> graph.look.change { it.with(LookColor.Seed(intent.getStringExtra("color")!!.toInt(16))) }
            "arranged" -> return graph.config.arranged(Arranged.IN_FORCE)?.toJson() ?: "school"
            // As the arranging page stores it. Without "home": back to the school's.
            "arrange" -> {
                val home = intent.getStringExtra("home")?.let { json ->
                    val file = GoldfishConfig.parse(ConfigFile.ANDROID, "{\"version\": 1, \"home\": $json}".toByteArray())
                    (file.getOrNull() as? AndroidConfig)?.home ?: return "no home"
                }
                if (!graph.config.arrange(Arranged.IN_FORCE, home)) return "refused"
                graph.applySettings()
            }
            "choose_picture" -> graph.look.change { it.withWallpaper(intent.getStringExtra("id")!!) }
            // The picture behind the apps, and the colour Android takes from it for them (from Android 12 on).
            "theme" -> return "${graph.state.systemWallpaper} " +
                if (Build.VERSION.SDK_INT >= 31) "%08x".format(graph.context.getColor(android.R.color.system_accent1_500)) else "-"
            "install" -> {
                val apk = File(intent.getStringExtra("file")!!)
                val facts = graph.packages.inspect(apk) ?: return "not an APK"
                // Not waited for: Android 16 hands the answer over only after this broadcast, and ends the app meanwhile.
                graph.scope.launch { graph.packages.install(apk, facts) }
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
            .put("version", graph.packages.installed(graph.context.packageName)?.versionCode)
            .put("owner", graph.control.isDeviceOwner)
            .put("finished", graph.state.finished)
            .put("missing_switches", JSONArray(graph.missingSwitches().map { it.id }))
            .put("name", graph.config.settings()?.device?.name)
            .put("updates", graph.config.settings()?.device?.updates)
            .put("boot", graph.bootCount())
            .put("reset_boot", graph.state.lastResetBoot)
            .put("resetting", graph.reset.status.value is ResetState.Running)
            .put("stuck", graph.reset.status.value is ResetState.Stuck)
            .put("reset_time", report?.time)
            .put("reset_failures", JSONArray(report?.steps?.filterNot { it.ok }?.map { "${it.step} ${it.failures}" }.orEmpty()))
            .put("policy_failures", JSONArray(graph.state.policyFailures))
            .put("missing_rules", JSONArray(PolicyManager.ALL.filterNot(graph.policies::isActive)))
            .put("missing_rights", JSONArray(OwnRight.wanted().filterNot(graph.control::holds).map { it.op }))
            .put("secure_settings", graph.rights().secureSettings)
            .put("accessibility", GuppyAccessibilityService.instance.value != null)
            .put("lock_task", lockTask)
            .put("failed_logins", graph.state.failedLogins)
            .put("locked_page", graph.kiosk.screen.value.held)
            .put("files_gap", graph.fileGuard.gap.value)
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
            .put("usb_opened", BuildHooks.usbOpened)
            .toString()
    }

    companion object {
        fun prefs(context: Context): SharedPreferences =
            context.createDeviceProtectedStorageContext().getSharedPreferences("e2e", Context.MODE_PRIVATE)
    }
}
