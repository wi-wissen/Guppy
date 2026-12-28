package io.github.wi_wissen.goldfish.look

import android.content.Context
import android.os.Build
import android.util.Log
import androidx.compose.ui.graphics.toArgb
import com.materialkolor.hct.Hct
import io.github.wi_wissen.goldfish.AppGraph
import io.github.wi_wissen.goldfish.admin.Wall
import io.github.wi_wissen.goldfish.config.AccountLook
import io.github.wi_wissen.goldfish.config.DeviceRole
import io.github.wi_wissen.goldfish.config.GuppyLook
import io.github.wi_wissen.goldfish.config.LookColor
import io.github.wi_wissen.goldfish.config.Style
import io.github.wi_wissen.goldfish.drives.Drive
import io.github.wi_wissen.goldfish.drives.DriveException
import io.github.wi_wissen.goldfish.drives.DriveFile
import io.github.wi_wissen.goldfish.drives.DrivePath
import io.github.wi_wissen.goldfish.drives.DriveProblem
import io.github.wi_wissen.goldfish.drives.DriveSession
import io.github.wi_wissen.goldfish.reset.ResetState
import io.github.wi_wissen.goldfish.ui.Schemes
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withTimeoutOrNull

/**
 * "Darstellung": light or dark, colour and wallpaper. The choice of a signed-in person lies on their own drive, that of a
 * guest on the tablet until the next reset, that of a teacher tablet on the tablet for good.
 */
class LookController(private val context: Context, private val graph: AppGraph) {
    val pictures = Pictures(context)

    /** Of whoever uses the tablet without signing in. */
    private var kept = Choice()
    private val chosen = MutableStateFlow(Choice())
    private val shown = MutableStateFlow(Look())
    private val trouble = MutableStateFlow<DriveProblem?>(null)

    /** What is chosen now, without what the school wants. */
    val choice: StateFlow<Choice> = chosen.asStateFlow()

    /** What the tablet shows. */
    val current: StateFlow<Look> = shown.asStateFlow()

    /** The last choice could not be stored on the drive. */
    val problem: StateFlow<DriveProblem?> = trouble.asStateFlow()

    /** Picture and theme for Android itself. */
    private val system = MutableStateFlow<Shown?>(null)
    private val started = AtomicBoolean(false)

    private data class Shown(val picture: Picture, val dark: Boolean, val seed: Int?) {
        constructor(look: Look, dark: Boolean) : this(look.picture, dark, look.seed)

        val stamp get() = "$picture $dark" + (seed?.let { " $it" } ?: "")
    }

    /** As soon as the configuration is readable. */
    fun start() {
        if (started.getAndSet(true)) return
        kept = graph.state.look?.let { (account, guppy) ->
            Choice(
                AccountLook.parse(account.toByteArray(), Wallpapers.GOLDFISH.toSet()),
                GuppyLook.parse(guppy.toByteArray(), Wallpapers.OWN.toSet()),
            )
        } ?: Choice()
        refresh()
        graph.scope.launch { graph.files.look.collect { refresh() } }
        graph.scope.launch(Dispatchers.IO) { system.filterNotNull().collectLatest(::showBehindApps) }
    }

    /** The person or the school's settings have changed. */
    @Synchronized
    fun refresh() {
        if (!started.get()) return
        val personal = graph.files.look.value
        if (personal == null) trouble.value = null
        val now = personal ?: kept
        val school = graph.config.settings()
        var look = Look.of(now, school?.desktop?.appearance, schoolPicture(), school?.android?.themedIcons == true).asAndroid()
        if (look.color == LookColor.Picture) {
            val seed = pictures.knownSeed(look.picture)
            if (seed == null) graph.scope.launch { if (pictures.seed(look.picture) != null) refresh() }
            look = look.copy(seed = seed)
        }
        chosen.value = now
        shown.value = look
        system.value = Shown(look, look.style == Style.DARK)
    }

    private fun schoolPicture() = graph.config.wallpaper.takeIf(File::isFile)?.let { Picture.School(it, it.lastModified()) }

    /** Null: the school has chosen none, so the default holds. */
    fun schoolChoice(): Picture? {
        val appearance = graph.config.settings()?.desktop?.appearance
        return Look.ofSchool(appearance, schoolPicture()).takeIf { it is Picture.School || appearance?.wallpaper in Wallpapers.IDS }
    }

    /** For the reset. */
    suspend fun resetWallpaper() {
        val appearance = graph.config.settings()?.desktop?.appearance
        val look = Look.of(Choice(), appearance, schoolPicture()).asAndroid()
        val shown = Shown(look, look.style == Style.DARK)
        followNight(shown.dark) // a pupil may have switched it in Android's bar, and for Guppy nothing has changed then
        graph.state.systemWallpaper = shown.stamp
        hang(shown, newPicture = true)
    }

    /** Android's dark theme was switched outside of Guppy, or came with a restart. */
    fun onAndroidChanged() = synchronized(switching) {
        val before = graph.state.night
        val now = graph.control.isNight
        val isTeacher = graph.config.settings()?.device?.role == DeviceRole.TEACHER
        if (graph.control.canSetNight && isTeacher && before != null && now != before) {
            graph.state.night = now // on a teacher tablet that is a choice too
            change { it.with(if (now) Style.DARK else Style.LIGHT) }
        } else {
            refresh() // the right may have come by cable
        }
    }

    private fun followNight(dark: Boolean) {
        if (!graph.control.canSetNight || refused) return
        val holds = try {
            // Android reports a change already while it switches. It must not look like the choice of a person.
            synchronized(switching) {
                graph.state.night = dark
                graph.control.setNight(dark)
            }
        } catch (e: RuntimeException) {
            Log.w("Guppy", "dark theme refused: ${e.javaClass.simpleName}")
            false
        }
        if (holds) return
        refused = true
        refresh()
    }

    private val switching = Any()

    /** Until the app starts again, or light and dark would take turns. */
    @Volatile
    private var refused = false

    /** All or nothing: where Android's own dark theme cannot be set, Guppy looks as Android and all other apps do. */
    private fun Look.asAndroid() = when {
        graph.control.canSetNight && !refused -> this
        else -> copy(style = if (graph.control.isNight) Style.DARK else Style.LIGHT)
    }

    /**
     * From Android 12 on other apps take their colours from Android's own wallpaper. Nobody sees that behind Guppy's start
     * screen, so it is nothing but a tone of the chosen colour. The lock screen shows the picture.
     */
    private suspend fun showBehindApps(shown: Shown) {
        if (!graph.state.finished) return
        delay(SETTLE_MS) // somebody is trying one after the other
        graph.reset.status.first { it is ResetState.Idle }
        followNight(shown.dark)
        if (graph.state.systemWallpaper == shown.stamp) return
        try {
            val newPicture = graph.state.systemWallpaper?.startsWith("${shown.picture} ${shown.dark}") != true
            graph.state.systemWallpaper = null // a newer choice may end this halfway, and then nobody knows
            hang(shown, newPicture)
            graph.state.systemWallpaper = shown.stamp
            delay(FOLLOW_MS)
            // Android takes new colours only once it has heard that they come from the app in front. The two messages
            // race. Now it has heard, so the same again works.
            if (!isFollowed(shown)) pictures.colorFile(shown.seed, shown.dark)?.let { set(it, if (hasLockScreen) Wall.HOME else Wall.BOTH) }
        } catch (e: RuntimeException) {
            Log.w("Guppy", "wallpaper refused: ${e.javaClass.simpleName}")
        } catch (e: java.io.IOException) {
            Log.w("Guppy", "wallpaper not set: ${e.javaClass.simpleName}")
        }
    }

    /** Only a teacher tablet has the lock screen of Android. */
    private val hasLockScreen get() = graph.config.settings()?.device?.role == DeviceRole.TEACHER

    private suspend fun hang(shown: Shown, newPicture: Boolean) {
        val color = pictures.colorFile(shown.seed, shown.dark)
        if (color == null || !hasLockScreen) {
            set(color ?: pictures.file(shown.picture, shown.dark, shown.seed))
            return
        }
        if (newPicture) {
            set(pictures.file(shown.picture, shown.dark, shown.seed), Wall.LOCK)
            // The colours come from the last one, and Android overhears the second if it follows at once.
            delay(APART_MS)
        }
        set(color, Wall.HOME)
    }

    /**
     * Android answers only when the picture was drawn, and waits up to 30 seconds for that. By then the picture has long
     * been handed over, so neither the reset nor a newer choice waits for the answer: an interrupted call has set it too.
     */
    private suspend fun set(picture: File?, where: Wall = Wall.BOTH) {
        withTimeoutOrNull(ANSWER_MS) { runInterruptible(Dispatchers.IO) { graph.control.setWallpaper(picture, where) } }
    }

    private fun isFollowed(shown: Shown): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return true
        fun hue(argb: Int) = Hct.fromInt(argb).hue
        val off = hue(context.getColor(android.R.color.system_accent1_500)) - hue(Schemes.of(shown.seed, shown.dark).primaryContainer.toArgb())
        return abs((off + 540) % 360 - 180) < SAME_HUE
    }

    // --- Changes ---------------------------------------------------------------------------------

    private class Unsaved(val session: DriveSession?, val before: Choice, val after: Choice)

    private var unsaved: Unsaved? = null
    private var saving: Job? = null
    private val storing = Any()

    /** Shown at once, stored a moment later: a slider sends many. */
    @Synchronized
    fun change(edit: (Choice) -> Choice) {
        val session = graph.files.session.value
        val before = chosen.value
        val after = edit(before)
        if (after == before) return
        unsaved = Unsaved(session, unsaved?.takeIf { it.session === session }?.before ?: before, after)
        if (session != null) graph.files.setLook(after) else kept = after
        refresh()
        saving?.cancel()
        saving = graph.scope.launch(Dispatchers.IO) {
            delay(SAVE_MS)
            save()
        }
    }

    /** Before the drives go: what was chosen just now is stored. */
    suspend fun flush(timeoutMs: Long) {
        synchronized(this) { saving?.cancel() }
        val work = graph.scope.launch(Dispatchers.IO) { save() }
        withTimeoutOrNull(timeoutMs) { work.join() }
    }

    private fun save(): Unit = synchronized(storing) {
        val work = synchronized(this) { unsaved.also { unsaved = null } }
        when {
            work == null -> Unit
            // Not after the reset: the choice of a guest goes with it.
            work.session == null -> synchronized(this) {
                if (kept == work.after) graph.state.look = work.after.account.toBytes().decodeToString() to work.after.guppy.toBytes().decodeToString()
            }
            else -> trouble.value = save(work.session, work)
        }
    }

    private fun save(session: DriveSession, work: Unsaved): DriveProblem? {
        val drive = session.drives.find { it.personal && it.problem == null } ?: return null
        return try {
            session.use(drive.id) { store(it, work.before, work.after) }
            null
        } catch (e: DriveException) {
            Log.w("Guppy", "appearance not stored: ${e.problem}")
            e.problem.takeIf { it != DriveProblem.CLOSED }
        }
    }

    /** Only what was changed here: a laptop may have written the files meanwhile. */
    private fun store(drive: Drive, before: Choice, after: Choice) {
        drive.edit(AccountLook.FILE_NAME, AccountLook.MAX_BYTES) { bytes ->
            val there = AccountLook.parse(bytes, null)
            val a = before.account
            val b = after.account
            val next = there.copy(
                style = if (a.style == b.style) there.style else b.style,
                accent = if (a.accent == b.accent) there.accent else b.accent,
                wallpaper = if (a.wallpaper == b.wallpaper) there.wallpaper else b.wallpaper,
            )
            if (next == there) null else next.toBytes()
        }
        drive.edit(GuppyLook.FILE_NAME, GuppyLook.MAX_BYTES) { bytes ->
            val there = GuppyLook.parse(bytes, null)
            val a = before.guppy
            val b = after.guppy
            val next = GuppyLook(
                wallpaper = if (a.wallpaper == b.wallpaper) there.wallpaper else b.wallpaper,
                color = if (a.color == b.color) there.color else b.color,
                themedIcons = if (a.themedIcons == b.themedIcons) there.themedIcons else b.themedIcons,
            )
            if (next == there) null else next.toBytes()
        }
    }

    /** [change] gets the content (empty: no file) and returns the new one, null: leave it as it is. */
    private fun Drive.edit(name: String, limit: Int, change: (ByteArray) -> ByteArray?) {
        val path = DrivePath.ROOT.child(name)
        for (last in listOf(false, true)) {
            val entry = try {
                stat(path)
            } catch (e: DriveException) {
                if (e.problem != DriveProblem.NOT_FOUND) throw e
                null
            }
            val next = change(entry?.let { open(path).use { file -> file.readAtMost(limit + 1) } } ?: ByteArray(0)) ?: return
            val temporary = File.createTempFile("look", null, context.cacheDir)
            try {
                temporary.writeBytes(next)
                write(path, temporary, entry)
                return
            } catch (e: DriveException) {
                // Somebody has written it since we looked: look again.
                if (last || e.problem != DriveProblem.CHANGED && e.problem != DriveProblem.EXISTS) throw e
            } finally {
                temporary.delete()
            }
        }
    }

    /** The reset: the choice of a guest ends, on every tablet: a teacher's is shared too. That of a person lies on their drive. */
    fun forgetAll() {
        synchronized(this) {
            saving?.cancel()
            unsaved = null
            kept = Choice()
            graph.state.look = null
        }
        refresh()
    }

    private companion object {
        const val SAVE_MS = 800L // as in Goldfish OS
        const val SETTLE_MS = 600L
        const val ANSWER_MS = 3_000L
        const val APART_MS = 1_000L
        const val FOLLOW_MS = 3_000L
        const val SAME_HUE = 20
    }
}

/** At most [limit] bytes from the start of the file. */
fun DriveFile.readAtMost(limit: Int): ByteArray {
    val buffer = ByteArray(limit)
    var length = 0
    while (length < limit) {
        val count = read(length.toLong(), buffer, length, limit - length)
        if (count <= 0) break
        length += count
    }
    return buffer.copyOf(length)
}
