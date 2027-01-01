package io.github.wi_wissen.goldfish.reset

import android.os.Environment
import android.util.Log
import io.github.wi_wissen.goldfish.admin.DeviceControl
import io.github.wi_wissen.goldfish.store.DeviceSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.io.IOException
import java.nio.file.FileVisitResult
import java.nio.file.DirectoryNotEmptyException
import java.nio.file.FileSystemException
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.NoSuchFileException
import java.nio.file.Path
import java.nio.file.SimpleFileVisitor
import java.nio.file.attribute.BasicFileAttributes

/** What a tablet gets where the configuration of the school names no value of its own. */
object SchoolDefaults {
    const val BRIGHTNESS_PERCENT = 60
    const val VOLUME_PERCENT = 30
}

/** The steps of the specification, in its order. */
class ResetSteps(
    private val control: DeviceControl,
    private val settings: () -> DeviceSettings?,
    private val wallpaper: suspend () -> Unit,
    private val alsoEmptied: () -> List<String>,
    private val storage: SharedStorage,
    private val forgetWebApps: suspend () -> List<String>,
    private val removeScreenLock: () -> Boolean,
    private val ownPackage: String,
    /** Android's list of pictures and files forgets what was deleted. */
    private val forgetDeleted: () -> Unit = {},
    /** Returns when the emptied keyboard has started, or after a while. */
    private val wakeKeyboard: suspend () -> Unit = {},
) {
    /** Listed apps, kiosk apps and whatever else the start screen offers, each once. Never this app. */
    fun packagesToClear(): List<String> {
        val android = settings()?.android
        val listed = android?.apps?.map { it.packageName }.orEmpty() + android?.kiosk?.packages.orEmpty()
        return (listed + alsoEmptied()).distinct().filter { it != ownPackage }
    }

    fun all(): List<ResetStep> = listOf(
        ResetStep(ResetStepId.APPS, 5 * 60_000L) { clearApps() },
        // Before the files: an open window could still be storing one.
        ResetStep(ResetStepId.WEB_APPS, 60_000L) { forgetWebApps() },
        ResetStep(ResetStepId.STORAGE, 5 * 60_000L) { storage.empty() },
        ResetStep(ResetStepId.MEDIA_LIST, 60_000L) { off(forgetDeleted) },
        ResetStep(ResetStepId.SCREEN_LOCK, 20_000L) { if (removeScreenLock()) emptyList() else listOf("refused") },
        ResetStep(ResetStepId.WALLPAPER, 30_000L) { off { wallpaper() } },
        ResetStep(ResetStepId.BRIGHTNESS, 10_000L) { off { control.setBrightness(SchoolDefaults.BRIGHTNESS_PERCENT) } },
        ResetStep(ResetStepId.VOLUME, 10_000L) { off { control.setVolume(SchoolDefaults.VOLUME_PERCENT) } },
        ResetStep(ResetStepId.WIFI, 30_000L) { off { settings()?.network?.wifi?.let(control::setOnlyWifi) } },
        ResetStep(ResetStepId.KEYBOARD, 30_000L) { wakeKeyboard(); emptyList() },
    )

    /** Returns the packages that could not be emptied. An app that is not installed has no data. */
    suspend fun clearApps(): List<String> {
        var left = packagesToClear().filterNot { clearApp(it) }
        for (pause in RETRY_MS) {
            if (left.isEmpty()) break
            delay(pause)
            left = left.filterNot { clearApp(it) }
        }
        return left
    }

    private suspend fun clearApp(name: String): Boolean =
        try {
            !control.isInstalled(name) || withTimeout(CLEAR_TIMEOUT_MS) { control.clearAppData(name) }
        } catch (_: TimeoutCancellationException) {
            false
        } catch (_: RuntimeException) {
            false
        }

    private suspend fun off(action: suspend () -> Unit): List<String> = withContext(Dispatchers.IO) {
        action()
        emptyList()
    }

    private companion object {
        const val CLEAR_TIMEOUT_MS = 20_000L
        val RETRY_MS = listOf(1_000L, 3_000L)
    }
}

/**
 * Downloads, pictures and documents. `Android` itself stays: `Android/data` belongs to the apps and
 * is emptied together with them, only `Android/media` is reachable and emptied here.
 *
 * Behind this storage works another app of Android, which can refuse for a while, above all shortly after the start
 * and while apps are being emptied. So what is left is looked up again and tried again.
 */
class SharedStorage(
    private val root: File,
    private val pauses: List<Long> = PAUSES_MS,
    private val mountTimeoutMs: Long = MOUNT_TIMEOUT_MS,
    private val remove: (Path) -> Unit = Files::delete,
    private val isReady: () -> Boolean,
) {
    /** Empty: no file of before is there any more. Otherwise a short reason; the tablet must not open then. */
    suspend fun empty(): List<String> = withContext(Dispatchers.IO) {
        // After the start the storage appears a little later than the start screen.
        if (withTimeoutOrNull(mountTimeoutMs) { while (!isReady()) delay(250); true } == null) return@withContext listOf("no access")
        val before = HashMap<Path, Before>()
        var reasons = deleteAll(before)
        var left = leftOver(before)
        var unread = 0
        for (pause in pauses) {
            if (left == 0) break
            Log.w("Guppy", "storage: $left left, $reasons")
            if (reasons == OUT_OF_REACH && ++unread > UNREAD_TRIES) return@withContext listOf(NOT_READABLE)
            delay(pause)
            reasons = deleteAll(before)
            left = leftOver(before)
        }
        STANDARD_FOLDERS.forEach { File(root, it).mkdirs() }
        if (left == 0) emptyList() else listOf("$left left $reasons")
    }

    /** The time of a file as it was found, and when it was deleted (0: not yet). */
    private class Before(val modified: Long) {
        var deleted = 0L
    }

    private fun deleteAll(before: MutableMap<Path, Before>): Map<String, Int> {
        val reasons = sortedMapOf<String, Int>()
        visit { path, problem ->
            val failure = problem ?: try {
                val known = before[path]?.takeUnless { isNew(path, it) } ?: Before(modified(path)).also { before[path] = it }
                remove(path)
                known.deleted = System.currentTimeMillis()
                null
            } catch (_: NoSuchFileException) {
                null
            } catch (e: IOException) {
                e
            }
            // A folder that is not empty follows from its content. Never the message: it holds the name.
            if (failure != null && failure !is DirectoryNotEmptyException) {
                val reason = (failure as? FileSystemException)?.reason?.takeIf { path.fileName.toString() !in it }
                reasons.merge(listOfNotNull(failure.javaClass.simpleName, reason).joinToString(": "), 1, Int::plus)
            }
        }
        return reasons
    }

    /**
     * What was there before, folders too, because their names can say something, and what cannot be looked into.
     * Whether deleting has worked is not asked, only what is there.
     */
    private fun leftOver(before: Map<Path, Before>): Int {
        var count = 0
        visit { path, problem ->
            val standard = path.parent == root.toPath() && path.fileName.toString() in SYSTEM_FOLDERS && Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS)
            if (problem != null || !standard && before[path]?.let { isNew(path, it) } != true) count++
        }
        return count
    }

    /** Only the time proves that a running app has made it anew: later than our deletion, and not the one from before. */
    private fun isNew(path: Path, before: Before): Boolean = try {
        val now = modified(path)
        before.deleted > 0 && now > before.deleted && now != before.modified
    } catch (_: IOException) {
        false
    }

    private fun modified(path: Path) = Files.getLastModifiedTime(path, LinkOption.NOFOLLOW_LINKS).toMillis()

    /** Files before their folders. Does not follow links. */
    private fun visit(action: (Path, IOException?) -> Unit) {
        val top = root.listFiles() ?: return action(root.toPath(), IOException(NOT_READABLE))
        val media = File(root, "Android/media").listFiles().orEmpty().flatMap { it.listFiles().orEmpty().toList() }
        val visitor = object : SimpleFileVisitor<Path>() {
            override fun visitFile(file: Path, attrs: BasicFileAttributes): FileVisitResult {
                action(file, null)
                return FileVisitResult.CONTINUE
            }

            override fun visitFileFailed(file: Path, e: IOException): FileVisitResult {
                if (e !is NoSuchFileException) action(file, e)
                return FileVisitResult.CONTINUE
            }

            override fun postVisitDirectory(dir: Path, e: IOException?): FileVisitResult {
                action(dir, e)
                return FileVisitResult.CONTINUE
            }
        }
        (top.filter { it.name != "Android" } + media).forEach { Files.walkFileTree(it.toPath(), visitor) }
    }

    companion object {
        /**
         * The storage as a whole. Seen on Android 16 about once in 300 starts: this app began in the moment in which Android made the
         * storage available, and then never got to see it. Only a new process does.
         */
        const val NOT_READABLE = "not readable"
        private val OUT_OF_REACH = mapOf("IOException" to 1)
        private const val UNREAD_TRIES = 3
        private const val MOUNT_TIMEOUT_MS = 90_000L
        private val PAUSES_MS = listOf(500L, 1_000L, 2_000L, 4_000L, 8_000L, 8_000L, 8_000L, 8_000L)
        /** Android makes them again by itself. */
        private val SYSTEM_FOLDERS = setOf(
            "Alarms", "Audiobooks", "DCIM", "Documents", "Download", "Movies", "Music", "Notifications", "Pictures", "Podcasts", "Recordings",
            "Ringtones",
        )
        val STANDARD_FOLDERS = listOf(
            Environment.DIRECTORY_DOWNLOADS,
            Environment.DIRECTORY_PICTURES,
            Environment.DIRECTORY_DOCUMENTS,
            Environment.DIRECTORY_DCIM,
            Environment.DIRECTORY_MOVIES,
            Environment.DIRECTORY_MUSIC,
        )
    }
}
