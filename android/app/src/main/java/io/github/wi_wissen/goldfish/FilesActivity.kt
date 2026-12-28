package io.github.wi_wissen.goldfish

import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.provider.OpenableColumns
import android.text.format.Formatter
import android.view.KeyEvent
import android.view.MotionEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.core.content.IntentCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import io.github.wi_wissen.goldfish.drives.DriveEntry
import io.github.wi_wissen.goldfish.drives.DriveException
import io.github.wi_wissen.goldfish.drives.DrivePath
import io.github.wi_wissen.goldfish.drives.DriveSession
import io.github.wi_wissen.goldfish.files.DriveDocumentsProvider
import io.github.wi_wissen.goldfish.files.SignInAnswer
import io.github.wi_wissen.goldfish.files.Unsaved
import io.github.wi_wissen.goldfish.files.mimeType
import io.github.wi_wissen.goldfish.files.settled
import io.github.wi_wissen.goldfish.files.text
import io.github.wi_wissen.goldfish.ui.FileRow
import io.github.wi_wissen.goldfish.ui.FolderActions
import io.github.wi_wissen.goldfish.ui.FolderScreen
import io.github.wi_wissen.goldfish.ui.FolderState
import io.github.wi_wissen.goldfish.ui.NewPasswordScreen
import io.github.wi_wissen.goldfish.ui.ServiceChoice
import io.github.wi_wissen.goldfish.ui.SignInScreen
import io.github.wi_wissen.goldfish.ui.SignInState
import io.github.wi_wissen.goldfish.ui.SignOutDialog
import io.github.wi_wissen.goldfish.ui.StillOpenDialog
import io.github.wi_wissen.goldfish.ui.WithoutDrivesScreen
import io.github.wi_wissen.goldfish.ui.dateAndTime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException
import java.text.Collator

/**
 * "Meine Dateien": sign in, choose a drive, sign out. What is in a drive is shown by Android's own file app, and here
 * where a tablet has none or where another app saves something.
 */
open class FilesActivity : ComponentActivity() {
    /** Null: the list of drives. */
    private class Place(val drive: String, val path: DrivePath)

    private val place = MutableStateFlow<Place?>(null)
    private val folder = MutableStateFlow(FolderState())
    private var entries = emptyMap<String, DriveEntry>()
    private val messages = SnackbarHostState()

    /** What "In Meine Dateien speichern" got from another app. */
    protected open val shared: List<Uri> get() = emptyList()

    /** The sign-in was asked for by the page "Klassenraum", which follows it for a teacher. */
    private var leadsToClassroom = false

    private val chooser = registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { copyHere(it, finish = false) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (graph.files.services.isEmpty()) {
            android.widget.Toast.makeText(this, R.string.files_none, android.widget.Toast.LENGTH_LONG).show()
            finish()
            return
        }
        leadsToClassroom = savedInstanceState == null && intent.getBooleanExtra(FOR_CLASSROOM, false)
        setContent { SchoolTheme { Content() } }
        // Also when another app comes here through the share menu. Who has lost the sign-in comes here for it in every kiosk.
        lifecycleScope.launch { graph.kiosk.screen.collect { if (!graph.kiosk.filesAllowed && !it.asking) finish() } }
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.RESUMED) {
                delay(maxOf(SEEN_MS, STARTING_MS - SystemClock.elapsedRealtime()))
                graph.newSession.value = false
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        leadsToClassroom = intent.getBooleanExtra(FOR_CLASSROOM, false)
    }

    // Not onUserInteraction: Android calls it as well when another page takes over without a touch.
    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) taken()
        return super.dispatchTouchEvent(event)
    }

    @SuppressLint("RestrictedApi") // public in Android; only the one of androidx in between is marked
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN) taken()
        return super.dispatchKeyEvent(event)
    }

    private fun taken() {
        graph.newSession.value = false
        graph.firstReset.touched()
    }

    @Composable
    private fun Content() {
        val session by graph.files.session.collectAsStateWithLifecycle()
        val pass by graph.server.teacherPass.collectAsStateWithLifecycle()
        val blocks by graph.blocks.active.collectAsStateWithLifecycle()
        val state by folder.collectAsStateWithLifecycle()
        val current by place.collectAsStateWithLifecycle()
        var problem by remember { mutableStateOf<String?>(null) }
        var renewing by remember { mutableStateOf(false) }
        var busy by remember { mutableStateOf(false) }
        var leaving by remember { mutableStateOf<Leaving?>(null) }
        val open = session
        if (open == null) {
            LaunchedEffect(Unit) { place.value = null }
            val answered = { answer: SignInAnswer ->
                problem = (answer as? SignInAnswer.Refused)?.let { getString(it.text, it.detail) }
                renewing = graph.files.isPasswordDue
                busy = false
                if (leadsToClassroom && !renewing && graph.teacher.isAvailable) {
                    leadsToClassroom = false
                    startActivity(Intent(this, TeacherActivity::class.java))
                } else if (answer == SignInAnswer.Done && shared.isEmpty()) {
                    greet()
                }
                if (answer == SignInAnswer.Done && graph.kiosk.screen.value.asking) finish() // back to their apps
            }
            if (renewing) {
                NewPasswordScreen(busy, problem, { renewing = false; problem = null; graph.files.end() }) { new ->
                    busy = true
                    lifecycleScope.launch { answered(graph.files.setNewPassword(new)) }
                }
                return
            }
            pass?.takeIf { !busy }?.let { // while busy the drives are still being connected
                WithoutDrivesScreen(it.user, problem, ::finish, tablet()) { leaving = Leaving.ASKED }
                if (leaving == Leaving.ASKED) SignOutDialog({ leaving = null }) { signOut { leaving = it } }
                return
            }
            val services = remember { graph.files.services }
            SignInScreen(
                SignInState(
                    services.map { service -> ServiceChoice(service.name, service.plain) },
                    busy,
                    problem,
                    locked = blocks.any { it.id == "drives" },
                ),
                ::finish,
                tablet(),
            ) { index, user, password ->
                busy = true
                problem = null
                lifecycleScope.launch { answered(graph.files.signIn(services[index], user, password)) }
            }
            return
        }
        LaunchedEffect(open, current) { load(open, current) }
        BackHandler(enabled = current != null) { up() }
        val unsaved by remember { graph.files.uploads.unsaved.settled() }.collectAsStateWithLifecycle(Unsaved())
        FolderScreen(state.copy(unsaved = unsaved), actions(open) { leaving = it }, messages)
        when (leaving) {
            Leaving.ASKED -> SignOutDialog({ leaving = null }) { signOut { leaving = it } }
            Leaving.BUSY -> StillOpenDialog(unsaved.failed.isNotEmpty(), { leaving = null }) {
                graph.signOutAnyway()
                finish()
            }
            null -> Unit
        }
    }

    private enum class Leaving { ASKED, BUSY }

    private fun signOut(leave: (Leaving?) -> Unit) {
        leave(null)
        folder.value = folder.value.copy(signingOut = true)
        lifecycleScope.launch {
            if (graph.signOut()) return@launch finish()
            folder.value = folder.value.copy(signingOut = false)
            leave(Leaving.BUSY)
        }
    }

    /** Some drives may be missing although the sign-in worked. */
    private fun greet() {
        val missing = graph.files.session.value?.drives?.firstOrNull { it.problem != null } ?: return
        lifecycleScope.launch { messages.showSnackbar(missing.name + ": " + getString(missing.problem!!.text())) }
    }

    private suspend fun load(session: DriveSession, at: Place?) {
        val saving = shared.isNotEmpty()
        if (at == null) {
            folder.value = FolderState(
                null, session.user,
                session.drives.map { FileRow(it.id, it.name, true, it.problem?.let { problem -> getString(problem.text()) }.orEmpty(), it.problem != null) } +
                    listOfNotNull(tablet()?.let { FileRow(TABLET, getString(R.string.files_tablet), true) }),
                saving = saving,
            )
            return
        }
        val title = if (at.path.isRoot) session.drives.find { it.id == at.drive }?.name.orEmpty() else at.path.name
        folder.value = FolderState(title, session.user, loading = true, saving = saving)
        folder.value = try {
            val found = withContext(Dispatchers.IO) { session.use(at.drive) { it.list(at.path) } }.filter { !it.name.startsWith(".") }
            entries = found.associateBy { it.name }
            val collator = Collator.getInstance()
            FolderState(
                title, session.user,
                found.sortedWith(compareByDescending<DriveEntry> { it.isFolder }.then { a, b -> collator.compare(a.name, b.name) }).map(::row),
                saving = saving,
            )
        } catch (e: DriveException) {
            FolderState(title, session.user, problem = e.problem.text(), saving = saving)
        }
    }

    /** Opens what is stored on the tablet. Null where nothing could, or while another app saves something. */
    private fun tablet(): (() -> Unit)? =
        if (shared.isNotEmpty() || graph.fileApp.packageName == null) null else ({ if (!graph.fileApp.openTablet()) say(getString(R.string.start_app_failed)) })

    private fun row(entry: DriveEntry) = FileRow(
        entry.name, entry.name, entry.isFolder,
        listOfNotNull(
            entry.size.takeIf { it >= 0 && !entry.isFolder }?.let { Formatter.formatShortFileSize(this, it) },
            entry.modified?.let { dateAndTime(this, it.toEpochMilli()) },
        ).joinToString(" · "),
    )

    private fun up() {
        val at = place.value ?: return
        place.value = at.path.parent?.let { Place(at.drive, it) }
    }

    private fun refresh() {
        place.value = place.value?.let { Place(it.drive, it.path) }
    }

    /** Told once more just before, so that it reads the list anew. */
    private fun openInFileApp(drive: String): Boolean {
        graph.files.tellRoots()
        return graph.fileApp.openDrive(graph.files.rootId(drive))
    }

    private fun say(text: String) {
        lifecycleScope.launch { messages.showSnackbar(text) }
    }

    private fun actions(session: DriveSession, leave: (Leaving?) -> Unit) = object : FolderActions {
        override fun close() = finish()
        override fun up() = this@FilesActivity.up()

        override fun open(row: FileRow) {
            val at = place.value
            when {
                at == null && row.id == TABLET -> tablet()?.invoke()
                at == null -> if (shared.isNotEmpty() || !openInFileApp(row.id)) place.value = Place(row.id, DrivePath.ROOT)
                row.folder -> place.value = Place(at.drive, at.path.child(row.name))
                else -> entries[row.name]?.let { show(at.drive, it) }
            }
        }

        override fun newFolder(name: String) {
            val at = place.value ?: return
            lifecycleScope.launch {
                try {
                    withContext(Dispatchers.IO) { session.use(at.drive) { it.createFolder(at.path.child(name)) } }
                    refresh()
                } catch (e: DriveException) {
                    say(getString(e.problem.text()))
                }
            }
        }

        override fun addFile() = try {
            chooser.launch(arrayOf("*/*"))
        } catch (_: ActivityNotFoundException) {
            say(getString(R.string.start_app_failed))
        }

        override fun saveAgain() = graph.files.uploads.retry()

        override fun saveHere() = copyHere(shared, finish = true)

        override fun signOut() = leave(Leaving.ASKED)
    }

    /** The app gets the file through the same way as every file dialog, so it can also save it. */
    private fun show(drive: String, entry: DriveEntry) {
        val intent = Intent(Intent.ACTION_VIEW)
            .setDataAndType(graph.files.uri(drive, entry.path), entry.mimeType())
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        try {
            startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            say(getString(R.string.files_no_app))
        }
    }

    private fun copyHere(files: List<Uri>, finish: Boolean) {
        val at = place.value ?: return
        val session = graph.files.session.value ?: return
        if (files.isEmpty()) return
        folder.value = FolderState(folder.value.title, session.user, folder.value.rows, loading = true, saving = finish)
        lifecycleScope.launch {
            val failure = withContext(Dispatchers.IO) {
                try {
                    files.forEach { copy(session, at, it) }
                    null
                } catch (e: DriveException) {
                    getString(e.problem.text())
                } catch (e: IOException) {
                    getString(R.string.files_not_saved)
                } catch (e: SecurityException) {
                    getString(R.string.files_not_saved)
                }
            }
            if (failure == null && finish) {
                android.widget.Toast.makeText(this@FilesActivity, getString(R.string.files_saved, folder.value.title), android.widget.Toast.LENGTH_SHORT).show()
                finish()
            } else {
                refresh()
                if (failure != null) messages.showSnackbar(failure)
            }
        }
    }

    private fun copy(session: DriveSession, at: Place, source: Uri) {
        if (!mayRead(source, packageName)) throw IOException("not allowed")
        val type = contentResolver.getType(source) ?: "application/octet-stream"
        val name = contentResolver.query(source, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { if (it.moveToFirst()) it.getString(0) else null }
        val clean = (name ?: getString(R.string.files_unnamed)).map { if (it in "/\\:*?\"<>|" || it.isISOControl()) '_' else it }.joinToString("").take(120)
        graph.files.uploads.add(session, at.drive, at.path, DriveDocumentsProvider.named(clean, type), unseen = { isDestroyed }) { target ->
            (contentResolver.openInputStream(source) ?: throw IOException("empty")).use { input -> target.outputStream().use(input::copyTo) }
        }
    }

    companion object {
        private const val FOR_CLASSROOM = "classroom"

        /** The sign-in; a teacher gets to the classroom afterwards. */
        fun forClassroom(context: Context): Intent = Intent(context, FilesActivity::class.java).putExtra(FOR_CLASSROOM, true)

        private const val TABLET = "tablet"
        private const val SEEN_MS = 3_000L

        // While the tablet is still starting, Android's own launcher puts the start screen in front once more, up to
        // half a minute later. Until then only a touch counts.
        private const val STARTING_MS = 120_000L
    }
}

/**
 * Other apps choose the address: only content they may hand out, nothing of this app. Android also accepts a user
 * in front of the name ("0@…").
 */
fun mayRead(source: Uri, ownPackage: String): Boolean {
    val provider = source.authority.orEmpty().substringAfterLast('@')
    return source.scheme == "content" && provider.isNotEmpty() && !provider.startsWith(ownPackage)
}

/** "In Meine Dateien speichern" in the share menu, for apps without the file dialog of Android. */
class SaveActivity : FilesActivity() {
    override val shared: List<Uri> by lazy {
        when (intent.action) {
            Intent.ACTION_SEND -> listOfNotNull(IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java))
            Intent.ACTION_SEND_MULTIPLE -> IntentCompat.getParcelableArrayListExtra(intent, Intent.EXTRA_STREAM, Uri::class.java).orEmpty()
            else -> emptyList()
        }
    }
}
