package io.github.wi_wissen.goldfish.admin

import android.provider.Settings
import android.util.Log
import io.github.wi_wissen.goldfish.store.LocalState
import org.json.JSONException
import org.json.JSONObject

/**
 * What a pupil can change in Android's quick settings, or on a page of the settings before it is gone, and what nothing else
 * puts back: the reset writes the values that held when the settings were closed.
 *
 * Guppy may always write what is in [SYSTEM]. For [SECURE] it needs the right the setup over USB brings. The size of
 * the display is in no table an app may write, so it stays as a pupil has left it.
 */
class KeptSettings(private val control: DeviceControl, private val state: LocalState) {
    val isKnown: Boolean get() = state.keptSettings != null

    /** An admin was here, or the tablet is new: this is how it is meant to be. */
    fun remember() {
        val now = JSONObject()
        keys().forEach { key -> attempt("not known", key) { now.put(key, control.readSetting(key) ?: JSONObject.NULL) } }
        state.keptSettings = now.toString()
    }

    fun restore() {
        val meant = try {
            JSONObject(state.keptSettings ?: return)
        } catch (_: JSONException) {
            return
        }
        keys().filter(meant::has).forEach { key ->
            val value = if (meant.isNull(key)) null else meant.getString(key)
            attempt("not put back", key) { if (control.readSetting(key) != value) control.writeSetting(key, value) }
        }
        attempt("not put back", "do not disturb") { control.endDoNotDisturb() }
    }

    private fun keys() = SYSTEM + if (control.canSetAids) SECURE else emptyList()

    private fun attempt(trouble: String, name: String, action: () -> Unit) = try {
        action()
    } catch (e: RuntimeException) {
        Log.w("Guppy", "$trouble: $name, ${e.javaClass.simpleName}")
        Unit
    }

    companion object {
        val SYSTEM = listOf(
            Settings.System.SCREEN_OFF_TIMEOUT,
            Settings.System.SOUND_EFFECTS_ENABLED,
            Settings.System.HAPTIC_FEEDBACK_ENABLED,
            Settings.System.TIME_12_24,
        )

        /** Keyboards and voice typing, and what helps one person and disturbs the next. The last names are not part of the SDK. */
        val SECURE = listOf(
            Settings.Secure.ENABLED_INPUT_METHODS,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
            Settings.Secure.ACCESSIBILITY_DISPLAY_INVERSION_ENABLED,
            Settings.Secure.TOUCH_EXPLORATION_ENABLED,
            "disabled_system_input_methods",
            "accessibility_display_daltonizer_enabled",
            "high_text_contrast_enabled",
            "night_display_activated",
        )
    }
}
