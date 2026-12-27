package io.github.wi_wissen.goldfish

import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import io.github.wi_wissen.goldfish.config.DeviceRole
import io.github.wi_wissen.goldfish.files.text
import io.github.wi_wissen.goldfish.ui.Aids
import io.github.wi_wissen.goldfish.ui.AppearanceScreen
import io.github.wi_wissen.goldfish.ui.AppearanceState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** "Darstellung", opened from the start screen. */
class AppearanceActivity : ComponentActivity() {
    private val aids = MutableStateFlow<Aids?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        graph.onUnlocked()
        lifecycleScope.launch {
            // A kiosk is there for its apps only.
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                graph.kiosk.screen.first { it.kiosk != null }
                finish()
            }
        }
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.RESUMED) { aids.value = withContext(Dispatchers.IO) { readAids() } }
        }
        setContent {
            SchoolTheme {
                val look by graph.look.current.collectAsStateWithLifecycle()
                val choice by graph.look.choice.collectAsStateWithLifecycle()
                val session by graph.files.session.collectAsStateWithLifecycle()
                val problem by graph.look.problem.collectAsStateWithLifecycle()
                val messages = remember { SnackbarHostState() }
                LaunchedEffect(problem) { problem?.let { messages.showSnackbar(getString(R.string.look_not_saved, getString(it.text()))) } }
                val reading by aids.collectAsStateWithLifecycle()
                val open = session
                val lasts = when {
                    open != null && open.drives.any { it.personal && it.problem == null } -> R.string.look_lasts_person
                    open != null -> R.string.look_lasts_session
                    graph.config.settings()?.device?.role == DeviceRole.TEACHER -> R.string.look_lasts_teacher
                    else -> R.string.look_lasts_guest
                }
                val pictures = graph.look.pictures
                AppearanceScreen(
                    AppearanceState(choice, look, graph.look.schoolChoice(), lasts, backdrop(look), reading),
                    ::finish,
                    messages,
                    { picture, dark -> withContext(Dispatchers.IO) { pictures.thumbnail(picture, dark) } },
                    setAids = { wanted ->
                        lifecycleScope.launch { if (!setAids(wanted)) messages.showSnackbar(getString(R.string.look_aids_refused)) }
                    },
                    change = graph.look::change,
                )
            }
        }
    }

    private fun readAids() = graph.control.takeIf { it.canSetAids }?.let { Aids(it.fontScale, it.isMagnificationOn) }

    /** False: Android refuses. The page then shows what really holds. */
    private suspend fun setAids(wanted: Aids): Boolean = withContext(Dispatchers.IO) {
        val before = readAids() ?: return@withContext false
        val done = try {
            if (wanted.magnification != before.magnification) graph.control.setMagnification(wanted.magnification)
            // The last one: Android opens the page anew with it.
            if (wanted.fontScale != before.fontScale) graph.control.setFontScale(wanted.fontScale)
            true
        } catch (e: RuntimeException) {
            Log.w("Guppy", "aid refused: ${e.javaClass.simpleName}")
            false
        }
        aids.value = readAids()
        done
    }
}
