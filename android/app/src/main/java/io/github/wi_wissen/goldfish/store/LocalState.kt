package io.github.wi_wissen.goldfish.store

import android.content.Context
import androidx.core.content.edit
import io.github.wi_wissen.goldfish.kiosk.TemporaryKiosk
import io.github.wi_wissen.goldfish.reset.ResetAttempts
import io.github.wi_wissen.goldfish.reset.ResetReport
import io.github.wi_wissen.goldfish.updates.AndroidUpdates

/**
 * Small facts that must be readable before the user storage is unlocked, so they lie in the
 * device protected storage. Nothing here is secret; the screen lock token is encrypted.
 */
class LocalState(context: Context) {
    private val prefs = context.createDeviceProtectedStorageContext()
        .getSharedPreferences("state", Context.MODE_PRIVATE)

    /** The setup over USB is done, its interface is closed. */
    var finished: Boolean
        get() = prefs.getBoolean("finished", false)
        set(value) = prefs.edit(commit = true) { putBoolean("finished", value) }

    /** Set at the finish, cleared when the policies are in force. Survives a crash in between. */
    var policiesPending: Boolean
        get() = prefs.getBoolean("policies_pending", false)
        set(value) = prefs.edit(commit = true) { putBoolean("policies_pending", value) }

    /** Settings of Android as they are meant to be, see KeptSettings. */
    var keptSettings: String?
        get() = prefs.getString("kept_settings", null)
        set(value) = prefs.edit(commit = true) { putString("kept_settings", value) }

    /** The one page of Android's settings is open for a teacher, see OnePage. */
    var pageOpen: Boolean
        get() = prefs.getBoolean("page_open", false)
        set(value) = prefs.edit(commit = true) { putBoolean("page_open", value) }

    /** An update of Android was asked for, see AndroidUpdates. */
    var androidUpdate: AndroidUpdates.Asked?
        get() = prefs.getInt("android_update_boot", -1).takeIf { it >= 0 }
            ?.let { AndroidUpdates.Asked(it, prefs.getLong("android_update_until", 0), prefs.getBoolean("android_update_person", false)) }
        set(value) = prefs.edit(commit = true) {
            putInt("android_update_boot", value?.boot ?: -1)
            putLong("android_update_until", value?.until ?: 0)
            putBoolean("android_update_person", value?.byPerson ?: false)
        }

    /** See LocalSendNamer. */
    var localSendName: String?
        get() = prefs.getString("localsend_name", null)
        set(value) = prefs.edit(commit = true) { putString("localsend_name", value) }

    /** Set at the finish of a setup without a computer's page for this one tablet: its name stays until somebody has seen it. */
    var nameToShow: Boolean
        get() = prefs.getBoolean("name_to_show", false)
        set(value) = prefs.edit(commit = true) { putBoolean("name_to_show", value) }

    /** Waits for the cable, see Station. */
    var station: Boolean
        get() = prefs.getBoolean("station", false)
        set(value) = prefs.edit(commit = true) { putBoolean("station", value) }

    /** The boot and the `elapsedRealtime` until which a computer may ask to be let in. */
    var stationUntil: Pair<Int, Long>?
        get() = prefs.getInt("station_boot", -1).takeIf { it >= 0 }?.let { it to prefs.getLong("station_until", 0) }
        set(value) = prefs.edit(commit = true) {
            putInt("station_boot", value?.first ?: -1)
            putLong("station_until", value?.second ?: 0)
        }

    /** The guided switches that were on once: only what is lost is worth a note on the start screen. */
    var switchesSeen: Set<String>
        get() = prefs.getStringSet("switches_seen", null).orEmpty()
        set(value) = prefs.edit(commit = true) { putStringSet("switches_seen", value) }

    /** `Settings.Global.BOOT_COUNT` of the last completed reset. */
    var lastResetBoot: Int
        get() = prefs.getInt("last_reset_boot", -1)
        set(value) = prefs.edit(commit = true) { putInt("last_reset_boot", value) }

    /** Teacher tablets were not emptied at the start before. The update must not empty one under somebody's hands. */
    fun takeOver(boot: Int) {
        if (!prefs.contains("resets_at_boot")) return
        if (!prefs.getBoolean("resets_at_boot", true)) lastResetBoot = boot
        prefs.edit(commit = true) { remove("resets_at_boot") }
    }

    /**
     * Whose files and sign-ins may be in the apps: a hash with a random salt, so that the same person is known again but
     * nobody can read who it was. From the sign-in to the next reset, also when the app dies in between.
     */
    fun isOwner(person: String): Boolean = owner?.let { (salt, hash) -> hash == hash(salt, person) } ?: false

    val hasOwner: Boolean get() = owner != null

    fun setOwner(person: String?) = prefs.edit(commit = true) {
        val salt = java.util.UUID.randomUUID().toString()
        putString("session_owner", person?.let { "$salt ${hash(salt, it)}" })
    }

    private val owner get() = prefs.getString("session_owner", null)?.split(' ')?.takeIf { it.size == 2 }?.let { it[0] to it[1] }

    private fun hash(salt: String, person: String): String =
        java.security.MessageDigest.getInstance("SHA-256").digest("$salt $person".toByteArray()).joinToString("") { "%02x".format(it) }

    /** See FirstReset. */
    var firstResetDue: Boolean
        get() = prefs.getBoolean("first_reset_due", false)
        set(value) = prefs.edit(commit = true) { putBoolean("first_reset_due", value) }

    /** Apps an admin has installed from a file. No list names them, and a reset must not remove them. */
    var handInstalled: Set<String>
        get() = prefs.getStringSet("hand_installed", null).orEmpty().toSet()
        set(value) = prefs.edit(commit = true) { putStringSet("hand_installed", value) }

    /** The boot and the `elapsedRealtime` at which the session began, see NewDay. */
    var sessionBegan: Pair<Int, Long>?
        get() = prefs.getInt("session_boot", -1).takeIf { it >= 0 }?.let { it to prefs.getLong("session_began", 0) }
        set(value) = prefs.edit(commit = true) {
            putInt("session_boot", value?.first ?: -1)
            putLong("session_began", value?.second ?: 0)
        }

    /** When this tablet last looked for settings and apps with success, by the clock. */
    var lastLook: Long
        get() = prefs.getLong("last_look", 0)
        set(value) = prefs.edit(commit = true) { putLong("last_look", value) }

    /** So that an app that crashes in the reset does not crash for ever. */
    var resetAttempts: ResetAttempts?
        get() = prefs.getInt("reset_attempts", 0).takeIf { it > 0 }
            ?.let { ResetAttempts(prefs.getInt("reset_attempts_boot", -1), it) }
        set(value) = prefs.edit(commit = true) {
            putInt("reset_attempts", value?.count ?: 0)
            putInt("reset_attempts_boot", value?.bootCount ?: -1)
        }

    /** The boot for which the admin lifted the USB debugging lock. The next restart ends it. */
    var usbOpenBoot: Int
        get() = prefs.getInt("usb_open_boot", -1)
        set(value) = prefs.edit(commit = true) { putInt("usb_open_boot", value) }

    /** The boot in which a further account came to the front, -1: the shared one is there. */
    var awayBoot: Int
        get() = prefs.getInt("away_boot", -1)
        set(value) = prefs.edit(commit = true) { putInt("away_boot", value) }

    var temporaryKiosk: TemporaryKiosk?
        get() = prefs.getString("temporary_kiosk", null)?.let(TemporaryKiosk::parse)
        set(value) = prefs.edit(commit = true) { putString("temporary_kiosk", value?.toString()) }

    /** The boot and the apps of the kiosk whose only app has opened by itself. */
    var openedKiosk: Pair<Int, Set<String>>?
        get() = prefs.getString("opened_kiosk", null)?.split(' ')?.let { parts -> parts[0].toIntOrNull()?.let { it to parts.drop(1).toSet() } }
        set(value) = prefs.edit(commit = true) { putString("opened_kiosk", value?.let { (boot, apps) -> "$boot ${apps.joinToString(" ")}" }) }

    /** Names this installation to the school server. Random, so it says nothing about the tablet. */
    val deviceId: String
        get() = prefs.getString("device_id", null) ?: java.util.UUID.randomUUID().toString().replace("-", "")
            .also { id -> prefs.edit(commit = true) { putString("device_id", id) } }

    /** The boot and the ids of the blocks a teacher has set. */
    var blocks: Pair<Int, List<String>>?
        get() = prefs.getString("blocks", null)?.split(' ')?.let { parts ->
            parts[0].toIntOrNull()?.let { it to parts.drop(1).filter(String::isNotEmpty) }
        }
        set(value) = prefs.edit(commit = true) {
            putString("blocks", value?.let { (listOf(it.first) + it.second).joinToString(" ") })
        }

    /** The settings of the web filter while one is set. */
    var webfilter: String?
        get() = prefs.getString("webfilter", null)
        set(value) = prefs.edit(commit = true) { putString("webfilter", value) }

    /** The browsers that SchoolBrowser has hidden. */
    var hiddenApps: Set<String>
        get() = prefs.getStringSet("hidden_apps", null)?.toSet().orEmpty()
        set(value) = prefs.edit(commit = true) { putStringSet("hidden_apps", value) }

    /** The apps that have managed settings from here. */
    var settledApps: Set<String>
        get() = prefs.getStringSet("settled_apps", null)?.toSet().orEmpty()
        set(value) = prefs.edit(commit = true) { putStringSet("settled_apps", value) }

    var screenLockToken: String?
        get() = prefs.getString("screen_lock_token", null)
        set(value) = prefs.edit(commit = true) { putString("screen_lock_token", value) }

    var resetReport: ResetReport?
        get() = prefs.getString("reset_report", null)?.let(ResetReport::parse)
        set(value) = prefs.edit(commit = true) { putString("reset_report", value?.toJson()) }

    var policyFailures: List<String>
        get() = prefs.getString("policy_failures", null)?.split(',')?.filter(String::isNotEmpty).orEmpty()
        set(value) = prefs.edit(commit = true) { putString("policy_failures", value.joinToString(",")) }

    var failedLogins: Int
        get() = prefs.getInt("failed_logins", 0)
        set(value) = prefs.edit(commit = true) { putInt("failed_logins", value) }

    /** The wait after wrong passwords. */
    var loginWait: LoginWait?
        get() = prefs.getLong("login_wait_ms", 0).takeIf { it > 0 }
            ?.let { LoginWait(prefs.getInt("login_wait_boot", -1), prefs.getLong("login_wait_since", 0), it) }
        set(value) = prefs.edit(commit = true) {
            putInt("login_wait_boot", value?.bootCount ?: -1)
            putLong("login_wait_since", value?.since ?: 0)
            putLong("login_wait_ms", value?.ms ?: 0)
        }

    /** "Darstellung" of a guest or of a teacher tablet: the contents of `.goldfish.json` and `.guppy.json`. */
    var look: Pair<String, String>?
        get() = prefs.getString("look_goldfish", null)?.let { it to prefs.getString("look_guppy", null).orEmpty() }
        set(value) = prefs.edit(commit = true) {
            putString("look_goldfish", value?.first)
            putString("look_guppy", value?.second)
        }

    /** What Android's dark theme was last set to from here. Null: never. */
    var night: Boolean?
        get() = if (prefs.contains("night")) prefs.getBoolean("night", false) else null
        set(value) = prefs.edit(commit = true) { if (value == null) remove("night") else putBoolean("night", value) }

    /** Which picture Android has as its wallpaper, so that it is not set again for nothing. */
    var systemWallpaper: String?
        get() = prefs.getString("system_wallpaper", null)
        set(value) = prefs.edit(commit = true) { putString("system_wallpaper", value) }

    var deviceTest: String?
        get() = prefs.getString("device_test", null)
        set(value) = prefs.edit(commit = true) { putString("device_test", value) }

    fun clear() = prefs.edit(commit = true) { clear() }
}
