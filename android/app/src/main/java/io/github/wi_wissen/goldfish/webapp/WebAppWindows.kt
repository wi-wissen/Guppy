package io.github.wi_wissen.goldfish.webapp

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Process
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest

/**
 * The windows as the rest of the app sees them. They run in a process of their own ([PROCESS]): a website that
 * crashes takes nothing of the tablet's management with it, and at the reset the process ends and its files are
 * deleted, so that nothing depends on WebView forgetting everything by itself.
 */
class WebAppWindows(private val context: Context) {
    private val activities = context.getSystemService(ActivityManager::class.java)

    fun intent(page: StartPage, dark: Boolean?, seed: Int? = null): Intent = Intent(context, WebAppActivity::class.java)
        // Each website is a window of its own among the recent apps. The address itself could hold a secret.
        .setData(Uri.fromParts("guppy-web", id(page.key), null))
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NEW_DOCUMENT)
        .putExtra(WebAppActivity.URL, page.url)
        .putExtra(WebAppActivity.NAME, page.name)
        .putExtra(WebAppActivity.HOSTS, page.hosts.toTypedArray())
        .apply { if (dark != null) putExtra(WebAppActivity.DARK, dark) }
        .apply { if (seed != null) putExtra(WebAppActivity.SEED, seed) }

    private fun tasks() = activities.appTasks.filter {
        it.taskInfo?.baseIntent?.component?.className == WebAppActivity::class.java.name
    }

    /** The window in front, if one is. */
    fun inFront(): ActivityManager.AppTask? {
        val first = activities.appTasks.firstOrNull()?.taskInfo?.taskId ?: return null // the latest one comes first
        return tasks().find { it.taskInfo?.taskId == first }
    }

    /** Closes the windows of all websites except [keep]. */
    fun close(keep: List<StartPage> = emptyList()) {
        val kept = keep.map { id(it.key) }
        tasks().filter { it.taskInfo?.baseIntent?.data?.schemeSpecificPart !in kept }.forEach {
            runCatching { it.finishAndRemoveTask() } // it may just have ended
        }
    }

    /** Closes every window and deletes sign-ins, storage and cache. Returns what is left, as the steps of the reset do. */
    suspend fun forget(): List<String> = withContext(Dispatchers.IO) {
        var left = 0
        repeat(ATTEMPTS) { attempt ->
            close()
            if (attempt > 0) delay(PAUSE_MS)
            endProcess()
            left = files().count { !it.deleteRecursively() }
            if (left == 0 && processes().isEmpty()) return@withContext emptyList()
        }
        Log.w("Guppy", "web apps: $left left, process ${processes().isNotEmpty()}")
        listOf("$left left")
    }

    private suspend fun endProcess() {
        processes().forEach { Process.killProcess(it.pid) }
        repeat(WAITS) { if (processes().isEmpty()) return else delay(100) }
    }

    private fun processes() = activities.runningAppProcesses.orEmpty()
        .filter { it.uid == Process.myUid() && it.processName == context.packageName + PROCESS }

    /** Only the windows use WebView in this app, so everything that carries its name is theirs. */
    private fun files(): List<File> =
        listOf(context.dataDir, context.cacheDir, context.codeCacheDir, context.filesDir, context.noBackupFilesDir, File(context.dataDir, "shared_prefs"))
            .flatMap { it.listFiles().orEmpty().toList() }
            .filter { file -> MARKS.any { it in file.name.lowercase() } }

    companion object {
        /** As in the manifest. */
        const val PROCESS = ":web"

        /** The folder of WebView's data in that process, see WebView.setDataDirectorySuffix. */
        const val FOLDER = "web"
        private val MARKS = listOf("webview", "chromium", "awcomponent", "aworigin")
        private const val ATTEMPTS = 3
        private const val PAUSE_MS = 500L
        private const val WAITS = 30

        fun id(key: String): String =
            MessageDigest.getInstance("SHA-256").digest(key.toByteArray()).take(12).joinToString("") { "%02x".format(it) }
    }
}
