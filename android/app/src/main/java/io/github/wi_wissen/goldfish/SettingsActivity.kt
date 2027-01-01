package io.github.wi_wissen.goldfish

import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import io.github.wi_wissen.goldfish.controls.ControlsState
import io.github.wi_wissen.goldfish.files.text
import io.github.wi_wissen.goldfish.ui.AppearancePane
import io.github.wi_wissen.goldfish.ui.AppearanceState
import io.github.wi_wissen.goldfish.ui.SettingsActions
import io.github.wi_wissen.goldfish.ui.SettingsScreen
import io.github.wi_wissen.goldfish.ui.SettingsSection
import io.github.wi_wissen.goldfish.ui.SettingsState
import io.github.wi_wissen.goldfish.ui.SignOutDialog
import io.github.wi_wissen.goldfish.ui.StillOpenDialog
import io.github.wi_wissen.goldfish.ui.actions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** "Einstellungen", the page for everybody. What only an admin may do is in [AdminActivity]. */
class SettingsActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        graph.onUnlocked()
        wanted.value = intent.section()
        if (savedInstanceState == null) askToSignOut(intent)
        lifecycleScope.launch {
            // A kiosk is there for its apps only.
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                graph.kiosk.screen.first { it.kiosk != null }
                finish()
            }
        }
        setContent {
            SchoolTheme {
                val asked by wanted.collectAsStateWithLifecycle()
                val messages = remember { SnackbarHostState() }
                val problem by graph.look.problem.collectAsStateWithLifecycle()
                val refused by graph.aids.refused.collectAsStateWithLifecycle()
                LaunchedEffect(refused) { if (refused) messages.showSnackbar(getString(R.string.look_aids_refused)) }
                LaunchedEffect(problem) { problem?.let { messages.showSnackbar(getString(R.string.look_not_saved, getString(it.text()))) } }
                val leave by leaving.collectAsStateWithLifecycle()
                val unsaved by graph.files.uploads.unsaved.collectAsStateWithLifecycle()
                SettingsScreen(state().copy(signingOut = leave == Leaving.WAITING), actions, messages, asked) { Appearance() }
                when (leave) {
                    Leaving.BUSY -> StillOpenDialog(unsaved.failed.isNotEmpty(), { leaving.value = null }) {
                        graph.signOutAnyway()
                        finish()
                    }
                    Leaving.ASKED -> SignOutDialog({ leaving.value = null }, ::signOut)
                    else -> Unit
                }
            }
        }
    }

    /** The page somebody looked for on the start screen. */
    private val wanted = MutableStateFlow<SettingsSection?>(null)

    private fun Intent.section() = getStringExtra(SECTION)?.let { name -> SettingsSection.entries.find { it.name == name } }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        intent.section()?.let { wanted.value = it }
        askToSignOut(intent)
    }

    /** The tile of the quick settings: one touch alone signs nobody out. */
    private fun askToSignOut(intent: Intent) {
        if (intent.getBooleanExtra(SIGN_OUT, false) && graph.files.session.value != null && leaving.value == null) leaving.value = Leaving.ASKED
    }

    companion object {
        const val SECTION = "section"
        const val SIGN_OUT = "sign_out"
    }

    private enum class Leaving { ASKED, WAITING, BUSY }

    private val leaving = MutableStateFlow<Leaving?>(null)

    /** As in "Meine Dateien": it waits for running transfers. */
    private fun signOut() {
        if (leaving.value != null && leaving.value != Leaving.ASKED) return
        leaving.value = Leaving.WAITING
        lifecycleScope.launch { if (graph.signOut()) finish() else leaving.value = Leaving.BUSY }
    }

    private val actions by lazy { SettingsActions(
        close = ::finish,
        files = { startActivity(Intent(this, FilesActivity::class.java)) },
        signOut = { if (graph.ownAccount.isHere) graph.leaveAccount() else leaving.value = leaving.value ?: Leaving.ASKED },
        reset = {
            graph.reset.start()
            finish()
        },
        admin = { startActivity(Intent(this, AdminActivity::class.java)) },
        search = graph::searchForUpdates,
        controls = graph.controls.actions(),
    ) }

    @Composable
    private fun state(): SettingsState {
        val session by graph.files.session.collectAsStateWithLifecycle()
        val account by graph.ownAccount.name.collectAsStateWithLifecycle()
        val pass by graph.server.teacherPass.collectAsStateWithLifecycle()
        val controls by graph.controls.state.collectAsStateWithLifecycle(ControlsState())
        val unsaved by graph.files.uploads.unsaved.collectAsStateWithLifecycle()
        val versions by graph.versions.collectAsStateWithLifecycle(graph.versions())
        val searching by graph.updater.status.collectAsStateWithLifecycle()
        val lessons = remember { graph.pupil.service.flatMapLatest { it?.state ?: flowOf(null) }.map { it?.connected == true }.distinctUntilChanged() }
        val teacher by lessons.collectAsStateWithLifecycle(false)
        val device = remember { graph.config.settings()?.device }
        return SettingsState(
            files = graph.files.services.isNotEmpty(),
            user = account ?: session?.user ?: pass?.user,
            account = graph.ownAccount.isHere,
            deviceName = device?.name.orEmpty(),
            room = device?.room.orEmpty(),
            model = "${Build.MANUFACTURER} ${Build.MODEL}",
            versions = versions,
            searching = searching.running,
            inLesson = remember(searching, versions, teacher) { graph.isInLesson() },
            controls = controls,
            canBeDark = graph.control.canSetNight,
            unsaved = unsaved.count,
        )
    }

    @Composable
    private fun Appearance() {
        val look by graph.look.current.collectAsStateWithLifecycle()
        val choice by graph.look.choice.collectAsStateWithLifecycle()
        val session by graph.files.session.collectAsStateWithLifecycle()
        val aids by graph.aids.state.collectAsStateWithLifecycle()
        LifecycleResumeEffect(Unit) {
            lifecycleScope.launch(Dispatchers.IO) { graph.aids.refresh() }
            onPauseOrDispose { }
        }
        val open = session
        val lasts = when {
            open != null && open.drives.any { it.personal && it.problem == null } -> R.string.look_lasts_person
            open != null -> R.string.look_lasts_session
            graph.ownAccount.isHere -> R.string.look_lasts_account
            else -> R.string.look_lasts_guest
        }
        val pictures = graph.look.pictures
        AppearancePane(
            AppearanceState(choice, look, graph.look.schoolChoice(), lasts, backdrop(look), aids, canBeDark = graph.control.canSetNight),
            { picture, dark -> withContext(Dispatchers.IO) { pictures.thumbnail(picture, dark, look.seed) } },
            setAids = graph.aids::set,
            change = graph.look::change,
        )
    }
}
