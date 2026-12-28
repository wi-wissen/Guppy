package io.github.wi_wissen.goldfish.files

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.Network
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
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.produceIn
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.io.IOException
import java.util.UUID

/** What is not on the drive of the signed-in person yet. */
data class Unsaved(
    val waiting: Int = 0,
    /** Names of files the drive did not take. They are kept until the person leaves. */
    val failed: List<String> = emptyList(),
    /** Why, for the first of them. */
    val problem: DriveProblem? = null,
) {
    val count: Int get() = waiting + failed.size
}

/** Most files arrive within a second; a sign for them would only flicker. */
@OptIn(ExperimentalCoroutinesApi::class)
fun Flow<Unsaved>.settled(): Flow<Unsaved> = flow {
    var shown = false
    emitAll(
        transformLatest {
            if (!shown && it.failed.isEmpty() && it.waiting > 0) delay(1_000)
            shown = it.count > 0
            emit(it)
        },
    )
}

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
    private val unsavedNow = MutableStateFlow(Unsaved())
    val unsaved: StateFlow<Unsaved> = unsavedNow.asStateFlow()

    /** One of our pages is open and shows [unsaved]. */
    val isShown: Boolean get() = unsavedNow.subscriptionCount.value > 0

    private val lostNow = MutableStateFlow(false)

    /** Files of the session before could not be stored. Without a name: somebody else may sit there now. */
    val lost: StateFlow<Boolean> = lostNow.asStateFlow()

    private val handler by lazy { Handler(HandlerThread("drive-write").apply { start() }.looper) }

    /** One file of a drive from the first opening until everything written to it is stored. Under the lock of this class. */
    private class Slot(var target: DrivePath) {
        var users = 0
        var last: Job? = null

        /** What the drive holds after the last upload; the next one replaces that. */
        var stored: DriveEntry? = null

        /** Closed by the app and not yet stored. */
        var newest: File? = null

        /** The drive did not take [newest]. Stays while the tablet tries again by itself, so the sign does not flicker. */
        var failed: DriveProblem? = null

        /** [newest] is on its way. */
        var sending = false
    }

    private data class Place(val session: DriveSession, val drive: String, val path: DrivePath)

    private val slots = HashMap<Place, Slot>()

    /** The sessions of files that are on their way without an app that has them open. */
    private val adding = mutableListOf<DriveSession>()

    /** Under the lock. */
    private fun publish() {
        val session = files.session.value
        val mine = slots.filter { it.key.session === session && it.value.newest != null }
        val failed = mine.filter { it.value.failed != null }.entries.sortedBy { it.key.path.name }
        unsavedNow.value = Unsaved(
            mine.size - failed.size + adding.count { it === session },
            failed.map { it.key.path.name },
            failed.firstOrNull()?.value?.failed,
        )
        if (session == null || passing().isEmpty()) {
            again?.cancel() // nothing waits any more, for example because somebody has sent it by hand
            again = null
        } else if (again?.isActive != true) {
            again = scope.launch { tryAgain(session) }
        }
    }

    private var again: Job? = null

    /** Under the lock. Failed for a reason that may be gone soon. A refused password, for example, is not tried again. */
    private fun passing() = slots.filter { it.key.session === files.session.value && it.value.failed in PASSING }

    /** By itself, with growing pauses, and at once at every [newChance]. Ends with the session. */
    private suspend fun tryAgain(session: DriveSession) {
        val network = newChance(context).conflate().produceIn(scope)
        try {
            var pause = firstPauseMs
            while (true) {
                val isBack = withTimeoutOrNull(pause) { network.receive() } != null
                pause = if (isBack) firstPauseMs else minOf(pause * 2, LONGEST_PAUSE_MS)
                val sent = synchronized(this) {
                    if (files.session.value !== session) return
                    passing().filterValues { !it.sending }.onEach { (place, slot) -> send(place, slot) }.values.mapNotNull { it.last }
                }
                sent.joinAll()
                synchronized(this) {
                    if (passing().isEmpty()) {
                        again = null // whoever fails from here on starts it anew
                        return
                    }
                }
            }
        } finally {
            network.cancel()
        }
    }

    internal var firstPauseMs = 5_000L

    /** The last parameter hears when the app closes the file, with an error if it ended before that. */
    internal var openFile: (File, Int, (IOException?) -> Unit) -> ParcelFileDescriptor =
        { file, mode, closed -> ParcelFileDescriptor.open(file, mode, handler) { closed(it) } }

    /**
     * Opens [path] for writing. [existing] asks for the entry as it is now, null for a new file. What an app wrote
     * before it broke off is stored too, it may be all there is. Half of a copy ([isCopy]) is not: it would look like
     * the whole file, which still is where it was.
     */
    fun open(
        session: DriveSession,
        drive: String,
        path: DrivePath,
        mode: String,
        isCopy: Boolean = false,
        existing: () -> DriveEntry?,
    ): ParcelFileDescriptor {
        val place = Place(session, drive, path)
        val local = temporary()
        val slot = synchronized(this) { slots.getOrPut(place) { Slot(path) }.also { it.users++ } }
        try {
            val waits = synchronized(this) {
                // "w" also keeps the old content where the app writes nothing, so it is needed as with "rw".
                slot.newest?.also { if ('t' !in mode) it.copyTo(local, overwrite = true) } != null
            }
            if (!waits) {
                val before = existing()
                synchronized(this) { if (slot.stored == null) slot.stored = before }
                if (before != null && 't' !in mode && before.size != 0L) session.open(drive, path).use { it.copyTo(local) }
            }
            local.createNewFile()
            val opened = openFile(local, ParcelFileDescriptor.parseMode(mode)) { error ->
                if (error != null) Log.w("Guppy", "an app ended while it wrote to a drive")
                if (error != null && isCopy) dropped(place, slot, local) else closed(place, slot, local)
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
    private fun closed(place: Place, slot: Slot, written: File) = synchronized(this) {
        val local = complete(written)
        if (slot.failed != null && !slot.sending) slot.newest?.delete()
        slot.newest = local
        slot.failed = null
        upload(place, slot, local)
    }

    /** The empty file that was made for the copy goes too. */
    private fun dropped(place: Place, slot: Slot, written: File) {
        written.delete()
        scope.launch(Dispatchers.IO) {
            try {
                val isEmpty = synchronized(this@Uploads) { slot.newest == null && slot.stored?.size == 0L }
                if (isEmpty) place.session.use(place.drive) { if (it.stat(place.path).size == 0L) it.delete(place.path) }
                place.path.parent?.let { files.changed(place.drive, it) }
            } catch (e: DriveException) {
                Log.w("Guppy", "half a copy: ${e.problem}")
            } finally {
                leave(place, slot)
                done()
            }
        }
    }

    /** What the drives did not take is sent once more. */
    fun retry() = synchronized(this) {
        slots.filterValues { it.failed != null }.forEach { (place, slot) ->
            slot.failed = null
            if (!slot.sending) send(place, slot)
        }
        publish()
    }

    /** Under the lock. */
    private fun send(place: Place, slot: Slot) {
        slot.users++
        running.value += 1
        upload(place, slot, checkNotNull(slot.newest))
    }

    /** Under the lock. */
    private fun upload(place: Place, slot: Slot, local: File) {
        slot.sending = true
        publish()
        val previous = slot.last
        slot.last = scope.launch(Dispatchers.IO) {
            var problem: DriveProblem? = DriveProblem.OTHER
            try {
                previous?.join()
                problem = store(place, slot, local)
            } finally {
                synchronized(this@Uploads) {
                    val isNewest = slot.newest === local
                    if (isNewest) slot.sending = false
                    if (isNewest && problem != null && files.session.value === place.session) {
                        if (slot.failed == null) tellFailure(place.session, place.path.name) // once, not with every try
                        slot.failed = problem
                    } else {
                        if (isNewest) slot.newest = null
                        local.delete()
                    }
                }
                leave(place, slot)
                done()
            }
        }
    }

    private fun leave(place: Place, slot: Slot) = synchronized(this) {
        if (--slot.users == 0 && slot.newest == null) slots.remove(place, slot)
        publish()
    }

    /** What an app has just saved and the drive does not have yet. */
    fun waiting(session: DriveSession, drive: String, path: DrivePath): ParcelFileDescriptor? = synchronized(this) {
        slots[Place(session, drive, path)]?.newest?.let { ParcelFileDescriptor.open(it, ParcelFileDescriptor.MODE_READ_ONLY) }
    }

    /** Whether something of [path], a file or a folder, is open for writing or not on the drive yet. */
    fun isWaiting(session: DriveSession, drive: String, path: DrivePath): Boolean = synchronized(this) {
        slots.keys.any { it.session === session && it.drive == drive && it.path.startsWith(path) }
    }

    /**
     * From the share menu and the page itself. Returns the name in the drive. [unseen]: nobody is there any more who
     * could be told that it failed, so the file is kept for [retry].
     */
    fun add(session: DriveSession, drive: String, folder: DrivePath, name: String, unseen: () -> Boolean = { false }, write: (File) -> Unit): String {
        var local = temporary()
        synchronized(this) {
            running.value += 1
            adding += session
            publish()
        }
        var kept = false
        try {
            write(local)
            local = complete(local)
            return storeNew(session, drive, folder, name, local)
        } catch (e: DriveException) {
            kept = unseen() && keep(Place(session, drive, folder.child(name)), local, e.problem)
            throw e
        } finally {
            if (!kept) local.delete()
            synchronized(this) {
                adding -= session
                publish()
            }
            done()
        }
    }

    private fun keep(place: Place, local: File, problem: DriveProblem): Boolean = synchronized(this) {
        if (files.session.value !== place.session || place in slots) return false
        slots[place] = Slot(place.path).apply {
            newest = local
            failed = problem
        }
        tellFailure(place.session, place.path.name)
        true
    }

    /** Null: it is on the drive. */
    private fun store(place: Place, slot: Slot, local: File): DriveProblem? {
        val (session, drive, path) = place
        return try {
            val target = slot.target
            slot.stored = try {
                session.use(drive) { it.write(target, local, slot.stored) }
            } catch (e: DriveException) {
                // Somebody else stored the file meanwhile: keep both. From now on this app saves into its own.
                if (e.problem != DriveProblem.CHANGED && e.problem != DriveProblem.EXISTS) throw e
                val folder = checkNotNull(path.parent)
                slot.target = folder.child(storeNew(session, drive, folder, path.name, local))
                session.use(drive) { it.stat(slot.target) }
            }
            path.parent?.let { files.changed(drive, it) }
            manager.cancel(TAG, path.name.hashCode())
            null
        } catch (e: DriveException) {
            Log.w("Guppy", "not stored on the drive: ${e.problem}")
            e.problem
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

    /**
     * For the person whose file it is, in the app they use now. Where one of our pages is open, it shows the sign
     * itself, and Android's message would lie above the button.
     */
    private fun tellFailure(session: DriveSession, name: String) = synchronized(this) {
        if (files.session.value === session && !isShown) notify(name.hashCode(), context.getString(R.string.files_not_saved), name)
    }

    /** An app could not even open the file for writing, so nothing of it is here. The page has no sign for that. */
    fun tellRefused(session: DriveSession, name: String) = synchronized(this) {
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

    /** Until every file has arrived or was refused. Files that apps still have open do not count. */
    suspend fun awaitSent(timeoutMs: Long): Boolean = withTimeoutOrNull(timeoutMs) { unsaved.first { it.waiting == 0 } } != null

    /** Nothing of the person stays, neither a file nor the name of one. */
    fun forgetAll() {
        synchronized(this) {
            slots.values.removeAll { it.failed != null && it.users == 0 }
            again?.cancel() // the next person gets a round of their own
            again = null
            publish()
            manager.activeNotifications.filter { it.tag == TAG }.forEach { manager.cancel(TAG, it.id) }
        }
        dir.deleteRecursively()
    }

    /**
     * When this app has died, nobody is signed in any more and what was still waiting cannot be stored. After a
     * restart of the tablet only what an app had closed counts: the rest was perhaps never changed.
     */
    fun clearLeftovers(boot: Int) {
        val left = dir.listFiles().orEmpty().flatMap { of -> of.list().orEmpty().map { of.name to it } }
        dir.deleteRecursively()
        current = File(dir, "$boot")
        if (left.any { it.first == "$boot" }) tellLost() else if (left.any { it.second.endsWith(COMPLETE) }) markLost()
    }

    /** The person may still sit there, in some app. */
    fun tellLost() {
        markLost()
        notify(LOST, context.getString(R.string.files_not_saved), context.getString(R.string.files_lost))
    }

    /** Only the start screen says it. */
    fun markLost() {
        lostNow.value = true
    }

    /** Somebody has read it. */
    fun lostSeen() {
        lostNow.value = false
        manager.cancel(TAG, LOST)
    }

    private var current = dir

    private fun done() = synchronized(this) { running.value -= 1 }

    /** The name says that the app has finished writing. */
    private fun complete(written: File): File =
        File(written.path + COMPLETE).takeIf { written.renameTo(it) } ?: written

    private fun temporary(): File {
        if (!current.isDirectory && !current.mkdirs()) throw IOException("no space")
        return File(current, UUID.randomUUID().toString())
    }

    companion object {
        private const val CHANNEL = "files"
        private const val TAG = "files"
        private const val LOST = 0
        private const val COMPLETE = ".saved"
        private const val LONGEST_PAUSE_MS = 60_000L
        private val PASSING = setOf(DriveProblem.UNREACHABLE, DriveProblem.BUSY)

        /** "Name.txt", "Name (2).txt", … */
        fun names(name: String): Sequence<String> {
            val dot = name.lastIndexOf('.').takeIf { it > 0 } ?: name.length
            return sequenceOf(name) + (2..99).asSequence().map { "${name.substring(0, dot)} ($it)${name.substring(dot)}" }
        }
    }
}

/**
 * Every time the network may work again: the tablet is in one after it was in none, Android gives it back to this app
 * after a rest (Android 11 takes it away then), or the screen goes on. While the tablet sleeps its pauses stand still.
 */
private fun newChance(context: Context): Flow<Unit> = callbackFlow {
    val connectivity = context.getSystemService(ConnectivityManager::class.java)
    var connected = connectivity.activeNetwork != null
    var blocked = false
    val callback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            if (!connected) trySend(Unit)
            connected = true
        }

        override fun onBlockedStatusChanged(network: Network, isBlocked: Boolean) {
            if (blocked && !isBlocked) trySend(Unit)
            blocked = isBlocked
        }

        override fun onLost(network: Network) {
            connected = false
        }
    }
    val screen = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            trySend(Unit)
        }
    }
    connectivity.registerDefaultNetworkCallback(callback)
    context.registerReceiver(screen, IntentFilter(Intent.ACTION_SCREEN_ON))
    awaitClose {
        connectivity.unregisterNetworkCallback(callback)
        context.unregisterReceiver(screen)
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
