package io.github.wi_wissen.goldfish.files

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import android.provider.DocumentsContract
import android.util.Log
import io.github.wi_wissen.goldfish.AppGraph
import io.github.wi_wissen.goldfish.R
import io.github.wi_wissen.goldfish.classroom.Block
import io.github.wi_wissen.goldfish.config.AccountLook
import io.github.wi_wissen.goldfish.config.GuppyLook
import io.github.wi_wissen.goldfish.config.NetdriveService
import io.github.wi_wissen.goldfish.drives.DriveException
import io.github.wi_wissen.goldfish.drives.DriveFactory
import io.github.wi_wissen.goldfish.drives.DrivePath
import io.github.wi_wissen.goldfish.drives.DriveProblem
import io.github.wi_wissen.goldfish.drives.DriveSession
import io.github.wi_wissen.goldfish.look.Choice
import io.github.wi_wissen.goldfish.look.Wallpapers
import io.github.wi_wissen.goldfish.look.readAtMost
import io.github.wi_wissen.goldfish.reset.ResetState
import io.github.wi_wissen.goldfish.server.PasswordChange
import io.github.wi_wissen.goldfish.server.SchoolAccount
import io.github.wi_wissen.goldfish.server.SchoolSession
import io.github.wi_wissen.goldfish.server.ServerException
import io.github.wi_wissen.goldfish.server.SignIn
import io.github.wi_wissen.goldfish.server.text
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import java.io.File
import java.util.UUID
import java.util.concurrent.TimeUnit

/** Who is signed in to "Meine Dateien". The Android account stays the same, only the drives come and go. */
class FilesController(
    private val context: Context,
    private val graph: AppGraph,
    private val factory: DriveFactory = DriveFactory.network(
        OkHttpClient.Builder().connectTimeout(15, TimeUnit.SECONDS).readTimeout(60, TimeUnit.SECONDS)
            .socketFactory(graph.schoolSockets).dns(graph.schoolSockets::lookup).build(),
    ),
) {
    /** Android's own file app, which copies files from one place to another but never writes one itself. */
    fun isFileApp(packageName: String?): Boolean = packageName != null && packageName == graph.fileApp.packageName

    private val current = MutableStateFlow<DriveSession?>(null)

    /** Null: nobody is signed in, "Gast". */
    val session: StateFlow<DriveSession?> = current.asStateFlow()

    private val personalLook = MutableStateFlow<Choice?>(null)

    /** "Darstellung" from the person's own drive. Null: nobody is signed in. */
    val look: StateFlow<Choice?> = personalLook.asStateFlow()

    /** A choice of the person who is signed in. LookController stores it. */
    fun setLook(choice: Choice) = synchronized(lock) { if (current.value != null) personalLook.value = choice }

    /** Files that apps have written and that are on their way to a drive. */
    val uploads = Uploads(context, this, File(context.noBackupFilesDir, "drives"), graph.scope)

    private val signing = Mutex()

    /** The school server first, as in Goldfish OS. */
    val services: List<FilesService>
        get() = listOfNotNull(graph.server.pairing?.let { FilesService(context.getString(R.string.school_service), null) }) +
            graph.config.settings()?.netdrives?.services.orEmpty().map { FilesService(it.name, it) }

    /** Signed in with a first password; waits for [setNewPassword]. */
    private var passwordDue: Pair<SchoolSession, String>? = null
    val isPasswordDue: Boolean get() = passwordDue != null

    // Under the lock: how often everything was ended, and the mark of this sign-in inside the ids of its documents.
    private val lock = Any()
    private var endings = 0
    private var mark = ""

    /**
     * An address that means nothing after signing out. Apps can keep the permission for an address for ever. The slash
     * is there for Android's share menu, which shows what stands behind the last one as the name of the file.
     */
    fun documentId(drive: String, path: DrivePath): String = synchronized(lock) { "$mark-$drive:/$path" }

    /**
     * A drive in Android's list of places. Also new with every sign-in: Android's file app keeps the list for itself, and an old entry
     * of the same name would lead to addresses that mean nothing any more.
     */
    fun rootId(drive: String): String = synchronized(lock) { "$mark-$drive" }

    /** The session an address was made for. Throws if it is over. */
    fun sessionOf(mark: String): DriveSession = synchronized(lock) {
        current.value?.takeIf { mark.isNotEmpty() && mark == this.mark } ?: throw DriveException(DriveProblem.CLOSED)
    }

    val isLocked: Boolean get() = Block.DRIVES in graph.blocks.active.value

    private val cutOffNow = MutableStateFlow(false)

    /** Somebody is no longer signed in without having wanted it: this app died, or a teacher locked the drives. */
    val cutOff: StateFlow<Boolean> = cutOffNow.asStateFlow()

    init {
        uploads.clearLeftovers(graph.bootCount())
        cutOffNow.value = graph.state.hasOwner
        graph.scope.launch {
            graph.blocks.active.collect {
                if (Block.DRIVES !in it) return@collect
                if (current.value != null) cutOffNow.value = true
                endAndTell()
            }
        }
    }

    /** The array is overwritten. */
    suspend fun signIn(service: FilesService, user: String, password: CharArray): SignInAnswer = attempt(password) {
        if (graph.state.hasOwner && !graph.state.isOwner(person(user))) {
            // What the person before has left in the apps is not for this one.
            graph.reset.start()
            return@attempt SignInAnswer.Refused(R.string.files_other_person)
        }
        end()
        val ticket = synchronized(lock) { endings }
        val drives = service.drives
        if (drives != null) {
            connect(drives, user, password, ticket)
        } else {
            when (val answer = SchoolAccount(checkNotNull(graph.server.pairing), graph.schoolConnections).signIn(user, password.copyOf())) {
                is SignIn.Active -> enter(answer.session, user, password, ticket)
                is SignIn.PasswordDue -> synchronized(lock) {
                    if (ticket == endings) {
                        passwordDue = answer.session to user
                        SignInAnswer.PasswordDue
                    } else {
                        SignInAnswer.Refused(R.string.drive_closed)
                    }
                }
                SignIn.Wrong -> SignInAnswer.Refused(R.string.drive_sign_in)
                is SignIn.Locked -> SignInAnswer.Refused(R.string.sign_in_locked, answer.seconds.toString())
            }
        }
    }

    /** After a first password. The array is overwritten. */
    suspend fun setNewPassword(new: CharArray): SignInAnswer = attempt(new) {
        val (due, ticket) = synchronized(lock) { passwordDue to endings }
        val (session, user) = due ?: return@attempt SignInAnswer.Refused(R.string.drive_closed)
        when (val answer = session.setPassword(new.copyOf())) {
            PasswordChange.Changed -> {
                passwordDue = null
                enter(session, user, new, ticket)
            }
            is PasswordChange.Weak -> SignInAnswer.Refused(R.string.plain_text, answer.message)
            PasswordChange.Wrong -> SignInAnswer.Refused(R.string.server_refused)
            is PasswordChange.Locked -> SignInAnswer.Refused(R.string.sign_in_locked, answer.seconds.toString())
        }
    }

    private fun enter(session: SchoolSession, user: String, password: CharArray, ticket: Int): SignInAnswer {
        graph.server.begin(session)
        var stays = false
        try {
            if (isOver(ticket)) return SignInAnswer.Refused(R.string.drive_closed)
            val answer = connect(session.drives(), user, password, ticket)
            stays = answer == SignInAnswer.Done
            return answer
        } catch (e: DriveException) {
            // Without the drives a teacher can still lead the room.
            stays = graph.server.teacherPass.value != null
            if (stays) graph.state.setOwner(person(user))
            if (stays) return SignInAnswer.Refused(R.string.signed_in_without_drives, context.getString(e.problem.text()))
            throw e
        } finally {
            // Also when the tablet was reset meanwhile: the permission must not reach the next person.
            if (!stays || isOver(ticket)) graph.server.endSession()
        }
    }

    /** The same person, however they type the name: "SCHULE\\Mia", "mia@schule" or "mia". */
    private fun person(typed: String) = typed.trim().substringAfterLast('\\').substringBefore('@').lowercase()

    /** Everything was ended since the sign-in began. */
    private fun isOver(ticket: Int) = synchronized(lock) { ticket != endings || graph.reset.status.value !is ResetState.Idle }

    private fun connect(service: NetdriveService, user: String, password: CharArray, ticket: Int): SignInAnswer {
        val opened = DriveSession.signIn(service, user, password, factory, context.getString(R.string.files_drive))
        val wanted = readLook(opened)
        // While the server was answering, the teacher may have locked the drives, or the tablet was reset.
        val current = synchronized(lock) {
            (!isOver(ticket) && !isLocked).also {
                if (it) {
                    mark = UUID.randomUUID().toString().replace("-", "")
                    personalLook.value = wanted
                    change(opened)
                }
            }
        }
        if (current) {
            graph.look.refresh() // at once, whatever else is going on
            return SignInAnswer.Done
        }
        opened.abort()
        return SignInAnswer.Refused(if (isLocked) R.string.files_locked else R.string.drive_closed)
    }

    private suspend fun attempt(password: CharArray, work: () -> SignInAnswer): SignInAnswer {
        if (!signing.tryLock()) return SignInAnswer.Refused(R.string.drive_busy)
        try {
            if (isLocked) return SignInAnswer.Refused(R.string.files_locked)
            return withContext(Dispatchers.IO) { work() }
        } catch (e: DriveException) {
            return SignInAnswer.Refused(e.problem.text())
        } catch (e: CancellationException) {
            end() // the page was closed meanwhile: nobody waits for this sign-in
            throw e
        } catch (e: ServerException) {
            return SignInAnswer.Refused(e.problem.text())
        } finally {
            password.fill('\u0000')
            signing.unlock()
        }
    }

    fun uri(drive: String, path: DrivePath): Uri = DocumentsContract.buildDocumentUri(DriveDocumentsProvider.AUTHORITY, documentId(drive, path))

    /** The file dialogs of Android show the new drives, or none. */
    fun tellRoots() = context.contentResolver.notifyChange(DocumentsContract.buildRootsUri(DriveDocumentsProvider.AUTHORITY), null)

    private var toldAgain = -TELL_AGAIN_MS

    /**
     * Somebody asked for a drive of an earlier sign-in: their list is old, though it was told about the new one. A list
     * that was being read in that moment can be kept after the news.
     */
    fun onOldRoot() {
        val now = SystemClock.elapsedRealtime()
        synchronized(lock) {
            if (current.value == null || now - toldAgain < TELL_AGAIN_MS) return
            toldAgain = now
        }
        tellRoots()
    }

    /** A folder has another content now. */
    fun changed(drive: String, folder: DrivePath) = context.contentResolver.notifyChange(
        DocumentsContract.buildChildDocumentsUri(DriveDocumentsProvider.AUTHORITY, documentId(drive, folder)),
        null,
    )

    /**
     * Waits for running transfers. False: they need longer or were refused, nothing was disconnected. Whoever asked may close the page
     * meanwhile. The person has said that they are leaving, so then it ends in any case.
     */
    suspend fun signOut(): Boolean {
        val open = current.value
        if (open == null) {
            graph.windows.forget()
            end() // a teacher can be signed in without drives
            return true
        }
        val work = graph.scope.async(Dispatchers.IO) {
            graph.look.flush(waitMs)
            uploads.retry()
            (uploads.awaitAll(waitMs) && uploads.unsaved.value.count == 0 && open.signOut(waitMs)).also { if (it && end(open)) graph.windows.forget() }
        }
        try {
            return work.await()
        } catch (e: CancellationException) {
            graph.scope.launch(Dispatchers.IO) { if (!work.await() && end(open)) uploads.tellLost() }
            throw e
        }
    }

    internal var waitMs = 30_000L

    private companion object {
        const val TELL_AGAIN_MS = 2_000L
    }

    /**
     * Before every reset, under its cover: what apps have saved gets one more chance. A drive that does not answer must
     * not hold up the class, so it ends in any case.
     */
    suspend fun leave() {
        if (uploads.unsaved.value.count > 0) {
            uploads.retry()
            uploads.awaitSent(waitMs)
        }
        endAndTell()
        cutOffNow.value = false // the next person has never been signed in
        graph.state.setOwner(null)
    }

    /** The next start screen says it if files were lost. */
    private fun endAndTell() {
        val left = uploads.unsaved.value.count > 0
        end()
        if (left) uploads.markLost()
    }

    /** At once: "Trotzdem trennen", or nothing is open. */
    fun end() {
        end(null)
    }

    /** False: [only] has ended already, and perhaps somebody else is signed in now. */
    private fun end(only: DriveSession?): Boolean {
        val open = synchronized(lock) {
            if (only != null && current.value !== only) return false
            endings++ // also stops a sign-in that is on its way
            passwordDue = null
            mark = ""
            personalLook.value = null
            current.value?.also { change(null) }
        }
        graph.server.endSession()
        if (open != null) {
            graph.aids.reset()
            graph.forgetNotices()
        }
        open?.abort()
        uploads.forgetAll()
        if (open != null) context.revokeUriPermission(DriveDocumentsProvider.ALL, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        return true
    }

    private fun change(next: DriveSession?) {
        current.value = next
        if (next != null) {
            graph.state.setOwner(person(next.user))
            cutOffNow.value = false
        }
        tellRoots()
        graph.pupil.service.value?.setUser(next?.user.orEmpty())
    }

    /** The files are written by pupils: read little, and take only what the check lets through. */
    private fun readLook(session: DriveSession): Choice {
        val drive = session.drives.find { it.personal && it.problem == null } ?: return Choice()
        fun read(name: String, limit: Int): ByteArray = try {
            session.open(drive.id, DrivePath.ROOT.child(name)).use { it.readAtMost(limit + 1) }
        } catch (e: DriveException) {
            if (e.problem != DriveProblem.NOT_FOUND) Log.w("Guppy", "appearance not read: ${e.problem}")
            ByteArray(0)
        }
        return Choice(
            AccountLook.parse(read(AccountLook.FILE_NAME, AccountLook.MAX_BYTES), Wallpapers.GOLDFISH.toSet()),
            GuppyLook.parse(read(GuppyLook.FILE_NAME, GuppyLook.MAX_BYTES), Wallpapers.OWN.toSet()),
        )
    }
}

/** [drives] null: the school server, which names the drives after the sign-in. */
class FilesService(val name: String, val drives: NetdriveService?) {
    /** The password travels readable through the network. */
    val plain: Boolean get() = drives?.drives.orEmpty().any { it.url.startsWith("dav:") }
}

sealed interface SignInAnswer {
    data object Done : SignInAnswer

    /** Signed in with a first password: an own one is needed now. */
    data object PasswordDue : SignInAnswer

    /** [text] is a sentence for people, with [detail] in it. */
    data class Refused(val text: Int, val detail: String = "") : SignInAnswer
}
