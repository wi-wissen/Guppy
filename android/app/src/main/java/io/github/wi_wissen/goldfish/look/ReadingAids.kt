package io.github.wi_wissen.goldfish.look

import android.util.Log
import io.github.wi_wissen.goldfish.admin.DeviceControl
import io.github.wi_wissen.goldfish.admin.OwnRight
import io.github.wi_wissen.goldfish.ui.Aids
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** Text size and magnification for the whole tablet. Both end with the session: what one needs would disturb the next. */
class ReadingAids(private val control: DeviceControl, private val scope: CoroutineScope) {
    private val shown = MutableStateFlow<Aids?>(null)
    private val refusals = MutableStateFlow(false)
    private var sending: Job? = null

    /** What is chosen. Null: Guppy may change neither. */
    val state: StateFlow<Aids?> = shown.asStateFlow()

    /** Android has not taken the last choice; [state] shows again what holds. */
    val refused: StateFlow<Boolean> = refusals.asStateFlow()

    /** Not on the main thread. */
    @Synchronized
    fun refresh() {
        if (sending?.isActive != true) shown.value = read()
    }

    /** Without the right that only a setup over USB gives, there is the text size alone. */
    private fun read() = when {
        control.canSetAids -> Aids(control.fontScale, control.isMagnificationOn)
        control.holds(OwnRight.SETTINGS) -> Aids(control.fontScale, null)
        else -> null
    }

    /**
     * Every size opens the pages of all apps anew. With a keyboard, or for whoever is looking for the right one, a slider
     * brings many, so only the last one goes to Android.
     */
    @Synchronized
    fun set(wanted: Aids) {
        val before = shown.value ?: return
        refusals.value = false
        shown.value = wanted
        sending?.cancel()
        sending = scope.launch(Dispatchers.IO) {
            if (wanted.fontScale != before.fontScale || wanted.fontScale != control.fontScale) delay(PAUSE_MS)
            send(wanted)
        }
    }

    @Synchronized
    private fun send(wanted: Aids) {
        // Somebody has signed out or reset the tablet in the meantime.
        if (shown.value != wanted) return
        refusals.value = !tried {
            if (wanted.magnification != null && wanted.magnification != control.isMagnificationOn) control.setMagnification(wanted.magnification)
            if (wanted.fontScale != control.fontScale) control.setFontScale(wanted.fontScale)
        }
        shown.value = read()
    }

    @Synchronized
    fun reset() {
        sending?.cancel()
        tried {
            if (control.fontScale != 1f && (control.canSetAids || control.holds(OwnRight.SETTINGS))) control.setFontScale(1f)
            if (control.canSetAids && control.isMagnificationOn) control.setMagnification(false)
        }
        refusals.value = false
        shown.value = read()
    }

    private fun tried(action: () -> Unit) = try {
        action()
        true
    } catch (e: RuntimeException) {
        Log.w("Guppy", "reading aids refused: ${e.javaClass.simpleName}")
        false
    }

    internal companion object {
        const val PAUSE_MS = 500L
    }
}
