package io.github.wi_wissen.goldfish.files

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import io.github.wi_wissen.goldfish.R
import io.github.wi_wissen.goldfish.drives.DriveEntry
import io.github.wi_wissen.goldfish.drives.DriveException
import io.github.wi_wissen.goldfish.drives.DrivePath
import io.github.wi_wissen.goldfish.drives.DriveProblem
import io.github.wi_wissen.goldfish.drives.DriveSession
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.io.IOException
import java.util.UUID

/**
 * An app that saves into a drive writes into a file here first. When it closes the file, the file goes to the
 * drive as a whole, so a broken connection leaves no half file there.
 */
class Uploads(
    private val context: Context,
    private val files: FilesController,
    private val dir: File,
    private val scope: CoroutineScope,
) {
    private val running = MutableStateFlow(0)
    private val handler by lazy { Handler(HandlerThread("drive-write").apply { start() }.looper) }

    /** Opens [path] for writing. [existing]: the entry as it is now, null for a new file. */
    fun open(session: DriveSession, drive: String, path: DrivePath, existing: DriveEntry?, mode: String): ParcelFileDescriptor {
        val local = temporary()
        // "w" also keeps the old content where the app writes nothing, so it is needed as with "rw".
        if (existing != null && 't' !in mode && existing.size != 0L) session.open(drive, path).use { it.copyTo(local) } else local.createNewFile()
        synchronized(this) { running.value += 1 }
        return ParcelFileDescriptor.open(local, ParcelFileDescriptor.parseMode(mode), handler) { error ->
            if (error != null) Log.w("Guppy", "an app ended while it wrote to a drive")
            scope.launch(Dispatchers.IO) {
                try {
                    store(session, drive, path, local, existing)
                } finally {
                    local.delete()
                    done()
                }
            }
        }
    }

    /** From the share menu and the page itself. Returns the name in the drive. */
    fun add(session: DriveSession, drive: String, folder: DrivePath, name: String, write: (File) -> Unit): String {
        val local = temporary()
        synchronized(this) { running.value += 1 }
        try {
            write(local)
            return storeNew(session, drive, folder, name, local)
        } finally {
            local.delete()
            done()
        }
    }

    private fun store(session: DriveSession, drive: String, path: DrivePath, local: File, existing: DriveEntry?) {
        try {
            try {
                session.use(drive) { it.write(path, local, existing) }
            } catch (e: DriveException) {
                // Somebody else stored the file meanwhile: keep both.
                if (e.problem != DriveProblem.CHANGED && e.problem != DriveProblem.EXISTS) throw e
                storeNew(session, drive, checkNotNull(path.parent), path.name, local)
            }
            path.parent?.let { DriveDocumentsProvider.changed(context, drive, it) }
        } catch (e: DriveException) {
            Log.w("Guppy", "not stored on the drive: ${e.problem}")
            tellFailure(path.name)
        }
    }

    private fun storeNew(session: DriveSession, drive: String, folder: DrivePath, name: String, local: File): String {
        for (candidate in names(name)) {
            try {
                session.use(drive) { it.write(folder.child(candidate), local, null) }
                DriveDocumentsProvider.changed(context, drive, folder)
                return candidate
            } catch (e: DriveException) {
                if (e.problem != DriveProblem.EXISTS) throw e
            }
        }
        throw DriveException(DriveProblem.EXISTS)
    }

    /** The app that saved is long gone, so only a notification can say it. */
    private fun tellFailure(name: String) {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
        ) {
            return
        }
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL, context.getString(R.string.files_title), NotificationManager.IMPORTANCE_HIGH),
        )
        manager.notify(
            name.hashCode(),
            NotificationCompat.Builder(context, CHANNEL)
                .setSmallIcon(R.drawable.ic_launcher_monochrome)
                .setContentTitle(context.getString(R.string.files_not_saved))
                .setContentText(name)
                .setAutoCancel(true)
                .build(),
        )
    }

    suspend fun awaitAll(timeoutMs: Long): Boolean = withTimeoutOrNull(timeoutMs) { running.first { it == 0 } } != null

    fun forgetAll() {
        dir.deleteRecursively()
    }

    private fun done() = synchronized(this) { running.value -= 1 }

    private fun temporary(): File {
        if (!dir.isDirectory && !dir.mkdirs()) throw IOException("no space")
        return File(dir, UUID.randomUUID().toString())
    }

    companion object {
        private const val CHANNEL = "files"

        /** "Name.txt", "Name (2).txt", … */
        fun names(name: String): Sequence<String> {
            val dot = name.lastIndexOf('.').takeIf { it > 0 } ?: name.length
            return sequenceOf(name) + (2..99).asSequence().map { "${name.substring(0, dot)} ($it)${name.substring(dot)}" }
        }
    }
}

/** The whole file of a drive into a local one. */
fun io.github.wi_wissen.goldfish.drives.DriveFile.copyTo(target: File) {
    target.outputStream().use { output ->
        val buffer = ByteArray(256 * 1024)
        var position = 0L
        while (true) {
            val count = read(position, buffer, 0, buffer.size)
            if (count <= 0) break
            output.write(buffer, 0, count)
            position += count
        }
    }
}
