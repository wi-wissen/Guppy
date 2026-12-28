package io.github.wi_wissen.goldfish.admin

import android.os.Build
import android.os.UserManager
import android.util.Log
import io.github.wi_wissen.goldfish.config.AndroidConfig
import io.github.wi_wissen.goldfish.config.DeviceRole
import io.github.wi_wissen.goldfish.notices.Notices
import io.github.wi_wissen.goldfish.store.DeviceSettings
import io.github.wi_wissen.goldfish.store.LocalState
import io.github.wi_wissen.goldfish.store.SecretBox
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.security.SecureRandom
import java.util.Base64

/**
 * The protections of the specification. All of them are applied again at every start, so a tablet
 * repairs itself. A rule that fails is reported by name and does not stop the others.
 */
class PolicyManager(
    private val control: DeviceControl,
    private val state: LocalState,
    private val box: SecretBox,
    private val ownPackage: String,
    private val bootCount: () -> Int,
    /** The person at the tablet has a teacher's rights at this moment. */
    private val isTeacherHere: () -> Boolean = { false },
) {
    private val installs = Mutex()

    @Volatile
    var factoryResetProtection: FactoryResetProtection? = null
        private set

    /** The admin may open USB debugging until the next restart. */
    val usbOpen: Boolean get() = state.usbOpenBoot == bootCount()

    /** Returns the names of the rules that failed. */
    fun apply(settings: DeviceSettings, lockUsb: Boolean = !usbOpen): List<String> {
        val failures = mutableListOf<String>()
        ALWAYS.forEach { failures.guarded(it) { control.setRestriction(it, true) } }
        if (lockUsb) {
            USB_LOCK.forEach { failures.guarded(it) { control.setRestriction(it, true) } }
        }
        failures += grantOwnRights().map { it.op }
        failures += applyProjector(settings.device.role)
        PUPIL.forEach { rule -> failures.guarded(rule) { control.setRestriction(rule, settings.device.role == DeviceRole.PUPIL) } }
        failures.guarded("user_control") { control.setUserControlDisabled(listOf(ownPackage)) }
        failures.guarded("notifications") { control.allowOwnNotifications() }
        failures.guarded("home") { control.setAsHome(true) }
        failures.guarded("factory_reset_accounts") { applyFactoryResetProtection(settings.android) }
        failures.guarded("accessibility") { control.enableAccessibility() }
        failures.guarded("full_screen_notice") { control.hideFullScreenNotice() }
        if (settings.device.role == DeviceRole.PUPIL) {
            failures.guarded("screen_lock_required") { control.setScreenLockRequired(false) }
            failures.guarded("keyguard") { control.setKeyguardDisabled(true) }
            failures.guarded("screen_lock_token") { ensureScreenLockToken() }
        } else {
            failures.guarded("keyguard") { control.setKeyguardDisabled(false) }
            failures.guarded("screen_lock_required") { control.setScreenLockRequired(true) }
        }
        state.policyFailures = failures
        return failures
    }

    /** They hold for the whole tablet, so they are lifted while a further account is in front. */
    fun setPupilRules(role: DeviceRole, away: Boolean) {
        val failures = mutableListOf<String>()
        PUPIL.forEach { rule -> failures.guarded(rule) { control.setRestriction(rule, role == DeviceRole.PUPIL && !away) } }
        if (away) PROJECTOR.forEach { rule -> failures.guarded(rule) { control.setRestriction(rule, false) } } else applyProjector(role)
    }

    /** Again after every sign-in and sign-out: a teacher may use a projector on a pupils' tablet as well. */
    fun applyProjector(role: DeviceRole): List<String> {
        val failures = mutableListOf<String>()
        PROJECTOR.forEach { rule -> failures.guarded(rule) { control.setRestriction(rule, role == DeviceRole.PUPIL && !isTeacherHere()) } }
        return failures
    }

    /**
     * On a pupil tablet only the allowed apps notify, and [clocks], whose alarm would be silent without the right.
     * Apps that do [notWithout] it have it on every tablet. Whether pupils see what they say is up to [Notices].
     * Repeated after every installation.
     */
    fun applyNotifications(settings: DeviceSettings, apps: List<String>, clocks: Set<String>, notWithout: Set<String> = emptySet()) {
        val pupil = settings.device.role == DeviceRole.PUPIL
        val allowed = Notices.allowedApps(settings)
        val failed = apps.filter { app ->
            val may = if (app in notWithout) true else if (pupil) app in allowed || app in clocks else null
            mutableListOf<String>().also { it.guarded("notifications of an app") { control.setMayNotify(app, may) } }.isNotEmpty()
        }
        if (failed.isNotEmpty()) Log.w("Guppy", "notifications not set for ${failed.size} apps")
    }

    /** Takes the rights Guppy may give itself, looks whether they hold, and returns those that do not. */
    @Synchronized
    fun grantOwnRights(): List<OwnRight> = OwnRight.wanted().filterNot { right ->
        control.holds(right) || control.isDeviceOwner && run {
            mutableListOf<String>().guarded(right.op) { control.grantOwn(right) }
            control.holds(right)
        }
    }

    /** Somebody changed the accessibility settings. */
    fun keepAccessibility() {
        if (!state.finished || !control.isDeviceOwner || control.isAccessibilityEnabled()) return
        Log.w("Guppy", "the accessibility service was switched off")
        mutableListOf<String>().guarded("accessibility") { control.enableAccessibility() }
    }

    /** The last step of the setup: from here on nobody gets in over USB. */
    fun lockUsb(): List<String> {
        state.usbOpenBoot = -1
        val failures = mutableListOf<String>()
        USB_LOCK.forEach { failures.guarded(it) { control.setRestriction(it, true) } }
        return failures
    }

    /**
     * For the device test and for `adb install -r`. Android refuses every installation while
     * DISALLOW_INSTALL_APPS is set, also by the shell and by the device owner itself.
     */
    fun openUsb(): List<String> {
        state.usbOpenBoot = bootCount()
        val failures = mutableListOf<String>()
        USB_LOCK.forEach { failures.guarded(it) { control.setRestriction(it, false) } }
        failures.guarded("adb") { control.setUsbDebugging(true) }
        return failures
    }

    /** Lets this app install something. Android refuses that even to the device owner otherwise. */
    suspend fun <T> whileInstallAllowed(action: suspend () -> T): T = without(UserManager.DISALLOW_INSTALL_APPS, action)

    /** The same for removing an app. */
    suspend fun <T> whileRemovalAllowed(action: suspend () -> T): T = without(UserManager.DISALLOW_UNINSTALL_APPS, action)

    private suspend fun <T> without(restriction: String, action: suspend () -> T): T = installs.withLock {
        control.setRestriction(restriction, false)
        try {
            action()
        } finally {
            if (state.finished && !usbOpen) control.setRestriction(restriction, true)
        }
    }

    fun isActive(restriction: String): Boolean = try {
        control.isRestricted(restriction)
    } catch (_: RuntimeException) {
        false
    }

    /** Undoes everything and gives the tablet back. Throws only if the ownership itself remains. */
    fun removeManagement() {
        val failures = mutableListOf<String>()
        failures.guarded("factory_reset_accounts") { control.setFactoryResetAccounts(emptyList()) }
        failures.guarded("lock_task") { control.setLockTask(emptySet(), 0) }
        failures.guarded("home") { control.setAsHome(false) }
        failures.guarded("keyguard") { control.setKeyguardDisabled(false) }
        failures.guarded("screen_lock_required") { control.setScreenLockRequired(false) }
        failures.guarded("user_control") { control.setUserControlDisabled(emptyList()) }
        (ALL + PUPIL + PROJECTOR).forEach { failures.guarded(it) { control.setRestriction(it, false) } }
        control.giveUpOwnership()
    }

    private fun applyFactoryResetProtection(config: AndroidConfig) {
        factoryResetProtection = control.setFactoryResetAccounts(config.factoryResetAccounts)
    }

    /** A pupil could set a PIN. The token removes it at the next reset, even before the unlock. */
    private fun ensureScreenLockToken() {
        val known = state.screenLockToken?.let {
            runCatching { box.open(Base64.getDecoder().decode(it)) }.getOrNull()
        }
        // Registering again would make the token inactive while a screen lock is set.
        if (known != null && control.isScreenLockTokenActive()) return
        val token = known ?: ByteArray(32).also(SecureRandom()::nextBytes)
        if (known == null) state.screenLockToken = Base64.getEncoder().encodeToString(box.seal(token))
        check(control.registerScreenLockToken(token)) { "token refused" }
    }

    fun removeScreenLock(): Boolean {
        val sealed = state.screenLockToken ?: return false
        return control.removeScreenLock(box.open(Base64.getDecoder().decode(sealed)))
    }

    private inline fun MutableList<String>.guarded(name: String, action: () -> Unit) {
        try {
            action()
        } catch (e: Exception) {
            Log.w("Guppy", "policy $name failed: ${e.javaClass.simpleName}")
            add(name)
        }
    }

    companion object {
        /** In force from the finish of the setup on. */
        val ALWAYS = listOf(
            UserManager.DISALLOW_FACTORY_RESET,
            UserManager.DISALLOW_SAFE_BOOT,
            UserManager.DISALLOW_ADD_USER,
            UserManager.DISALLOW_MODIFY_ACCOUNTS,
            UserManager.DISALLOW_UNINSTALL_APPS,
            UserManager.DISALLOW_INSTALL_UNKNOWN_SOURCES,
        )

        /**
         * On a phone. Android opens the phone app also in a kiosk, for emergency calls, and those stay possible with these
         * rules (measured on Android 11 and 16). Everything else does not leave the device. Teachers may call.
         */
        val PUPIL = listOf(UserManager.DISALLOW_OUTGOING_CALLS, UserManager.DISALLOW_SMS)

        /** No pupil appears on a projector uninvited: Miracast needs Wi-Fi Direct (docs/MIRACAST.md). */
        val PROJECTOR = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) listOf(UserManager.DISALLOW_WIFI_DIRECT) else emptyList()

        /** Set last, because the installer still talks to the tablet until then. */
        val USB_LOCK = listOf(
            UserManager.DISALLOW_INSTALL_APPS,
            UserManager.DISALLOW_DEBUGGING_FEATURES,
        )
        val ALL = ALWAYS + USB_LOCK
    }
}
