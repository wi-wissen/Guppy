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
import kotlinx.coroutines.Job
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

    /** One file of a drive from the first opening until everything written to it is stored. Under the lock of this class. */
    private class Slot(var target: DrivePath) {
        var users = 0
        var last: Job? = null

        /** What the drive holds after the last upload; the next one replaces that. */
        var stored: DriveEntry? = null

        /** Closed by the app and not yet stored. */
        var newest: File? = null
    }

    private data class Place(val session: DriveSession, val drive: String, val path: DrivePath)

    private val slots = HashMap<Place, Slot>()

    /** Opens [path] for writing. [existing] asks for the entry as it is now, null for a new file. */
    fun open(session: DriveSession, drive: String, path: DrivePath, mode: String, existing: () -> DriveEntry?): ParcelFileDescriptor {
        val place = Place(session, drive, path)
        val local = temporary()
        val slot = synchronized(this) { slots.getOrPut(place) { Slot(path) }.also { it.users++ } }
        try {
            var before: DriveEntry? = null
            val waits = synchronized(this) {
                // "w" also keeps the old content where the app writes nothing, so it is needed as with "rw".
                slot.newest?.also { if ('t' !in mode) it.copyTo(local, overwrite = true) } != null
            }
            if (!waits) {
                before = existing()
                synchronized(this) { if (slot.stored == null) slot.stored = before }
                if (before != null && 't' !in mode && before.size != 0L) session.open(drive, path).use { it.copyTo(local) }
            }
            local.createNewFile()
            val opened = ParcelFileDescriptor.open(local, ParcelFileDescriptor.parseMode(mode), handler) { error ->
                if (error != null) Log.w("Guppy", "an app ended while it wrote to a drive")
                closed(place, slot, local, before)
            }
            synchronized(this) { running.value += 1 }
            return opened
        } catch (e: Exception) {
            local.delete()
            leave(place, slot)
            throw e
        }
    }

    /** One upload after the other for each file, in the order in which the app closed it. */
    private fun closed(place: Place, slot: Slot, local: File, before: DriveEntry?) = synchronized(this) {
        slot.newest = local
        val previous = slot.last
        slot.last = scope.launch(Dispatchers.IO) {
            try {
                previous?.join()
                store(place, slot, local, before)
            } finally {
                synchronized(this@Uploads) { if (slot.newest === local) slot.newest = null }
                local.delete()
                leave(place, slot)
                done()
            }
        }
    }

    private fun leave(place: Place, slot: Slot) = synchronized(this) { if (--slot.users == 0) slots.remove(place) }

    /** What an app has just saved and the drive does not have yet. */
    fun waiting(session: DriveSession, drive: String, path: DrivePath): ParcelFileDescriptor? = synchronized(this) {
        slots[Place(session, drive, path)]?.newest?.let { ParcelFileDescriptor.open(it, ParcelFileDescriptor.MODE_READ_ONLY) }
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

    private fun store(place: Place, slot: Slot, local: File, before: DriveEntry?) {
        val (session, drive, path) = place
        try {
            val target = slot.target
            slot.stored = try {
                session.use(drive) { it.write(target, local, slot.stored ?: before) }
            } catch (e: DriveException) {
                // Somebody else stored the file meanwhile: keep both. From now on this app saves into its own.
                if (e.problem != DriveProblem.CHANGED && e.problem != DriveProblem.EXISTS) throw e
                val folder = checkNotNull(path.parent)
                slot.target = folder.child(storeNew(session, drive, folder, path.name, local))
                session.use(drive) { it.stat(slot.target) }
            }
            path.parent?.let { files.changed(drive, it) }
        } catch (e: DriveException) {
            Log.w("Guppy", "not stored on the drive: ${e.problem}")
            tellFailure(session, path.name)
        }
    }

    private fun storeNew(session: DriveSession, drive: String, folder: DrivePath, name: String, local: File): String {
        for (candidate in names(name)) {
            try {
                session.use(drive) { it.write(folder.child(candidate), local, null) }
                files.changed(drive, folder)
                return candidate
            } catch (e: DriveException) {
                if (e.problem != DriveProblem.EXISTS) throw e
            }
        }
        throw DriveException(DriveProblem.EXISTS)
    }

    /** The app that saved is long gone, so only a notification can say it, and only to the person whose file it is. */
    private fun tellFailure(session: DriveSession, name: String) = synchronized(this) {
        if (files.session.value === session) notify(name.hashCode(), context.getString(R.string.files_not_saved), name)
    }

    private fun notify(id: Int, title: String, text: String) {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
        ) {
            return
        }
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL, context.getString(R.string.files_title), NotificationManager.IMPORTANCE_HIGH),
        )
        manager.notify(
            TAG,
            id,
            NotificationCompat.Builder(context, CHANNEL)
                .setSmallIcon(R.drawable.ic_launcher_monochrome)
                .setContentTitle(title)
                .setContentText(text)
                .setAutoCancel(true)
                .build(),
        )
    }

    private val manager get() = context.getSystemService(NotificationManager::class.java)

    suspend fun awaitAll(timeoutMs: Long): Boolean = withTimeoutOrNull(timeoutMs) { running.first { it == 0 } } != null

    /** Nothing of the person stays, neither a file nor the name of one. */
    fun forgetAll() {
        synchronized(this) {
            manager.activeNotifications.filter { it.tag == TAG }.forEach { manager.cancel(TAG, it.id) }
        }
        dir.deleteRecursively()
    }

    /**
     * When this app has died, nobody is signed in any more and what was still waiting cannot be stored. Whoever sits
     * there is told so, without a name; after a restart of the tablet it is somebody else.
     */
    fun clearLeftovers(boot: Int) {
        val lost = dir.listFiles().orEmpty().any { it.name == "$boot" && !it.list().isNullOrEmpty() }
        dir.deleteRecursively()
        current = File(dir, "$boot")
        if (lost) tellLost()
    }

    /** Without the name of a file, because somebody else may sit there now. */
    fun tellLost() = notify(LOST, context.getString(R.string.files_not_saved), context.getString(R.string.files_lost))

    private var current = dir

    private fun done() = synchronized(this) { running.value -= 1 }

    private fun temporary(): File {
        if (!current.isDirectory && !current.mkdirs()) throw IOException("no space")
        return File(current, UUID.randomUUID().toString())
    }

    companion object {
        private const val CHANNEL = "files"
        private const val TAG = "files"
        private const val LOST = 0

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
