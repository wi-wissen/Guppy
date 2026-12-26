package io.github.wi_wissen.goldfish.reset

import android.os.Environment
import io.github.wi_wissen.goldfish.admin.DeviceControl
import io.github.wi_wissen.goldfish.store.DeviceSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.io.File
import java.io.IOException
import java.nio.file.FileVisitResult
import java.nio.file.Files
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
    private val wallpaper: () -> File?,
    private val alsoEmptied: () -> List<String>,
    private val storage: SharedStorage,
    private val removeScreenLock: () -> Boolean,
    private val ownPackage: String,
) {
    /** Listed apps, kiosk apps and whatever else the start screen offers, each once. Never this app. */
    fun packagesToClear(): List<String> {
        val android = settings()?.android
        val listed = android?.apps?.map { it.packageName }.orEmpty() + android?.kiosk?.packages.orEmpty()
        return (listed + alsoEmptied()).distinct().filter { it != ownPackage }
    }

    fun all(): List<ResetStep> = listOf(
        ResetStep(ResetStepId.APPS, 5 * 60_000L) { clearApps() },
        ResetStep(ResetStepId.STORAGE, 3 * 60_000L) { storage.empty() },
        ResetStep(ResetStepId.SCREEN_LOCK, 20_000L) { if (removeScreenLock()) emptyList() else listOf("refused") },
        ResetStep(ResetStepId.WALLPAPER, 30_000L) { off { control.setWallpaper(wallpaper()) } },
        ResetStep(ResetStepId.BRIGHTNESS, 10_000L) { off { control.setBrightness(SchoolDefaults.BRIGHTNESS_PERCENT) } },
        ResetStep(ResetStepId.VOLUME, 10_000L) { off { control.setVolume(SchoolDefaults.VOLUME_PERCENT) } },
        ResetStep(ResetStepId.WIFI, 30_000L) { off { settings()?.network?.wifi?.let(control::setOnlyWifi) } },
    )

    /** Returns the packages that could not be emptied. An app that is not installed has no data. */
    suspend fun clearApps(): List<String> = packagesToClear().filterNot { name ->
        try {
            !control.isInstalled(name) || withTimeout(CLEAR_TIMEOUT_MS) { control.clearAppData(name) }
        } catch (_: TimeoutCancellationException) {
            false
        } catch (_: RuntimeException) {
            false
        }
    }

    private suspend fun off(action: () -> Unit): List<String> = withContext(Dispatchers.IO) {
        action()
        emptyList()
    }

    private companion object {
        const val CLEAR_TIMEOUT_MS = 20_000L
    }
}

/**
 * Downloads, pictures and documents. `Android` itself stays: `Android/data` belongs to the apps and
 * is emptied together with them, only `Android/media` is reachable and emptied here.
 */
class SharedStorage(private val root: File, private val isReady: () -> Boolean) {
    suspend fun empty(): List<String> = withContext(Dispatchers.IO) {
        // After the start the storage appears a little later than the start screen.
        withTimeout(MOUNT_TIMEOUT_MS) { while (!isReady()) delay(250) }
        val failures = mutableListOf<String>()
        root.listFiles().orEmpty().filter { it.name != "Android" }.forEach { deleteTree(it, failures) }
        File(root, "Android/media").listFiles().orEmpty().forEach { app ->
            app.listFiles().orEmpty().forEach { deleteTree(it, failures) }
        }
        STANDARD_FOLDERS.forEach { File(root, it).mkdirs() }
        if (failures.isEmpty()) emptyList() else listOf("${failures.size} files")
    }

    private fun deleteTree(start: File, failures: MutableList<String>) {
        Files.walkFileTree(
            start.toPath(), // does not follow links
            object : SimpleFileVisitor<Path>() {
                override fun visitFile(file: Path, attrs: BasicFileAttributes) = delete(file)

                override fun visitFileFailed(file: Path, e: IOException): FileVisitResult {
                    failures += file.toString()
                    return FileVisitResult.CONTINUE
                }

                override fun postVisitDirectory(dir: Path, e: IOException?) = delete(dir)

                private fun delete(path: Path): FileVisitResult {
                    try {
                        Files.delete(path)
                    } catch (_: IOException) {
                        failures += path.toString()
                    }
                    return FileVisitResult.CONTINUE
                }
            },
        )
    }

    companion object {
        private const val MOUNT_TIMEOUT_MS = 30_000L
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
