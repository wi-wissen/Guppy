package io.github.wi_wissen.goldfish

import android.app.ActivityManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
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
@android.annotation.SuppressLint("MissingPermission")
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
            "network" -> return NetworkCheck.run()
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
            "panel" -> return graph.context.getSystemService(android.app.admin.DevicePolicyManager::class.java).setStatusBarDisabled(
                android.content.ComponentName(graph.context, io.github.wi_wissen.goldfish.admin.AdminReceiver::class.java),
                intent.getBooleanExtra("closed", true),
            ).toString()
            "mic" -> {
                microphone?.release()
                microphone = null
                if (!intent.getBooleanExtra("on", true)) return "closed"
                val size = android.media.AudioRecord.getMinBufferSize(16000, android.media.AudioFormat.CHANNEL_IN_MONO, android.media.AudioFormat.ENCODING_PCM_16BIT)
                val record = android.media.AudioRecord(android.media.MediaRecorder.AudioSource.MIC, 16000, android.media.AudioFormat.CHANNEL_IN_MONO, android.media.AudioFormat.ENCODING_PCM_16BIT, size * 4)
                microphone = record
                record.startRecording()
                return "state ${record.recordingState} (3: recording)"
            }
            "camera" -> {
                camera?.close()
                camera = null
                if (!intent.getBooleanExtra("on", true)) return "closed"
                val cameras = graph.context.getSystemService(android.hardware.camera2.CameraManager::class.java)
                val opened = kotlinx.coroutines.CompletableDeferred<String>()
                cameras.openCamera(cameras.cameraIdList.first(), object : android.hardware.camera2.CameraDevice.StateCallback() {
                    override fun onOpened(device: android.hardware.camera2.CameraDevice) {
                        camera = device
                        // Android counts the camera as in use when pictures flow.
                        val reader = android.media.ImageReader.newInstance(640, 480, android.graphics.ImageFormat.YUV_420_888, 2)
                        val main = android.os.Handler(android.os.Looper.getMainLooper())
                        reader.setOnImageAvailableListener({ it.acquireLatestImage()?.close(); opened.complete("a picture") }, main)
                        @Suppress("DEPRECATION")
                        device.createCaptureSession(listOf(reader.surface), object : android.hardware.camera2.CameraCaptureSession.StateCallback() {
                            override fun onConfigured(session: android.hardware.camera2.CameraCaptureSession) {
                                val request = device.createCaptureRequest(android.hardware.camera2.CameraDevice.TEMPLATE_PREVIEW)
                                request.addTarget(reader.surface)
                                session.setRepeatingRequest(request.build(), null, main)
                            }
                            override fun onConfigureFailed(session: android.hardware.camera2.CameraCaptureSession) {
                                opened.complete("not configured")
                            }
                        }, main)
                    }
                    override fun onDisconnected(device: android.hardware.camera2.CameraDevice) = device.close()
                    override fun onError(device: android.hardware.camera2.CameraDevice, error: Int) {
                        opened.complete("error $error")
                    }
                }, android.os.Handler(android.os.Looper.getMainLooper()))
                return kotlinx.coroutines.withTimeoutOrNull(8_000) { opened.await() } ?: "no answer"
            }
            "record" -> if (intent.getBooleanExtra("on", true)) {
                graph.capture.use("trial", 200) {}
                return graph.capture.start().toString()
            } else {
                graph.capture.release("trial")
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
            .put("shown_pixel", graph.pupil.service.value?.shown?.value?.frame?.let { "%08x".format(it.pixels[it.pixels.size / 2]) })
            .put("usb", prefs(graph.context).getString("usb_evidence", ""))
            .toString()
    }

    companion object {
        private var microphone: android.media.AudioRecord? = null
        private var camera: android.hardware.camera2.CameraDevice? = null

        fun prefs(context: Context): SharedPreferences =
            context.createDeviceProtectedStorageContext().getSharedPreferences("e2e", Context.MODE_PRIVATE)
    }
}
