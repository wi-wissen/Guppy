package io.github.wi_wissen.goldfish

import android.app.ActivityManager
import android.app.WallpaperManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.Color
import android.os.Build
import io.github.wi_wissen.goldfish.admin.PolicyManager
import io.github.wi_wissen.goldfish.capture.GuppyAccessibilityService
import io.github.wi_wissen.goldfish.classroom.NetworkCheck
import io.github.wi_wissen.goldfish.config.ConfigFile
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
            "quick_settings" -> { // as if the school had changed android.json
                val content = JSONObject().put("version", 1).put("quick_settings", intent.getStringExtra("value"))
                    .put("kiosk", JSONObject().put("enabled", false).put("packages", JSONArray(listOf(intent.getStringExtra("package")))))
                graph.config.take(mapOf(ConfigFile.ANDROID to content.toString().toByteArray()), null, null)
                graph.settingsGuard.close()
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
            // Trial: a drive in Android's own file app.
            "file_app" -> {
                val authority = "${graph.context.packageName}.files"
                val drive = graph.files.session.value!!.drives[intent.getIntExtra("drive", 0)]
                val rootUri = android.provider.DocumentsContract.buildRootUri(authority, drive.id)
                val wanted = when (intent.getStringExtra("how")) {
                    "root" -> Intent(Intent.ACTION_VIEW).setDataAndType(rootUri, "vnd.android.document/root")
                    "browse" -> Intent("android.provider.action.BROWSE").setData(rootUri)
                    "folder" -> Intent(Intent.ACTION_VIEW).setDataAndType(
                        android.provider.DocumentsContract.buildDocumentUri(
                            authority, graph.files.documentId(drive.id, io.github.wi_wissen.goldfish.drives.DrivePath.ROOT),
                        ),
                        "vnd.android.document/directory",
                    )
                    else -> Intent(Intent.ACTION_VIEW).setDataAndType(
                        android.provider.DocumentsContract.buildRootUri("com.android.externalstorage.documents", "primary"),
                        "vnd.android.document/root",
                    )
                }.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
                val target = graph.context.packageManager.resolveActivity(wanted, 0)?.activityInfo
                if (intent.getBooleanExtra("start", true)) graph.context.startActivity(wanted)
                return "${target?.packageName}/${target?.name} permission=${target?.permission}"
            }
            // Trial: the same in Material Files. Its own form of an address: storage of the kind "document tree".
            "material" -> {
                val drive = graph.files.session.value!!.drives[intent.getIntExtra("drive", 0)]
                val tree = android.provider.DocumentsContract.buildTreeDocumentUri(
                    "${graph.context.packageName}.files",
                    graph.files.documentId(drive.id, io.github.wi_wissen.goldfish.drives.DrivePath.ROOT),
                )
                val wanted = Intent(Intent.ACTION_VIEW).setClassName("me.zhanghai.android.files", "me.zhanghai.android.files.filelist.FileListActivity")
                    .setDataAndType(tree, "vnd.android.document/directory")
                    .addFlags(
                        Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION or
                            Intent.FLAG_GRANT_WRITE_URI_PERMISSION or Intent.FLAG_GRANT_PREFIX_URI_PERMISSION,
                    )
                if (intent.getStringExtra("how") != "data") {
                    wanted.putExtra("me.zhanghai.android.files.extra.PATH_URI", "document:///" + android.net.Uri.encode(tree.toString(), "/") + "?/")
                }
                graph.context.startActivity(wanted)
                return "started"
            }
            // Trial: the owner of the device gives another app the right to all files, without the shell and Android's settings.
            "files_right" -> {
                val name = "me.zhanghai.android.files"
                val uid = graph.context.packageManager.getApplicationInfo(name, 0).uid
                val ops = graph.context.getSystemService(android.app.AppOpsManager::class.java)
                val op = "android:manage_external_storage"
                if (intent.hasExtra("mode")) {
                    android.app.AppOpsManager::class.java
                        .getMethod("setMode", String::class.java, Integer.TYPE, String::class.java, Integer.TYPE)
                        .invoke(ops, op, uid, name, intent.getIntExtra("mode", 0))
                }
                if (android.os.Build.VERSION.SDK_INT >= 33 && intent.hasExtra("mode")) {
                    graph.context.getSystemService(android.app.admin.DevicePolicyManager::class.java).setPermissionGrantState(
                        android.content.ComponentName(graph.context, io.github.wi_wissen.goldfish.admin.AdminReceiver::class.java), name,
                        android.Manifest.permission.POST_NOTIFICATIONS, android.app.admin.DevicePolicyManager.PERMISSION_GRANT_STATE_GRANTED,
                    )
                }
                return "mode ${ops.unsafeCheckOpNoThrow(op, uid, name)}" // 0 allowed, 1 ignored, 2 errored, 3 default
            }
            "block_drives" -> graph.blocks.set(
                io.github.wi_wissen.goldfish.classroom.Block.valueOf(intent.getStringExtra("block") ?: "DRIVES"), intent.getBooleanExtra("on", true), null,
            ).let {}
            "start_apps" -> return graph.catalog.startApps(emptyList(), false).joinToString { it.packageName }
            "sign_out" -> return if (graph.files.signOut()) null else "busy"
            "look" -> return graph.files.look.value?.let { "${it.account.style} ${it.wallpaper}" }
            "settings" -> graph.context.startActivity(Intent(graph.context, SettingsActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            "wallpaper" -> graph.look.change { it.withWallpaper(intent.getStringExtra("id")!!) }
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
