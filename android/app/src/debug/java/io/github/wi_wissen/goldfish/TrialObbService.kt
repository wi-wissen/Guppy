package io.github.wi_wissen.goldfish

import android.app.Service
import android.content.Intent
import android.os.Environment
import android.util.Log
import java.io.File

/** Trial only: a process of its own, started while the restriction is lifted. */
class TrialObbService : Service() {
    override fun onBind(intent: Intent?) = null

    override fun onStartCommand(intent: Intent, flags: Int, startId: Int): Int {
        val folder = File(Environment.getExternalStorageDirectory(), "Android/obb/" + intent.getStringExtra("package"))
        val made = folder.isDirectory || folder.mkdirs()
        val file = File(folder, "main.1.test.obb")
        Log.i("TrialObb", "may=${packageManager.canRequestPackageInstalls()} folder=$made " + runCatching { file.writeBytes(ByteArray(5_000_000) { 7 }); "written ${file.length()}" }.getOrElse { it.toString() })
        stopSelf()
        android.os.Handler(mainLooper).postDelayed({ android.os.Process.killProcess(android.os.Process.myPid()) }, 500)
        return START_NOT_STICKY
    }
}
