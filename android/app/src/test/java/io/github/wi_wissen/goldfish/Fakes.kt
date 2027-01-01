package io.github.wi_wissen.goldfish

import androidx.test.core.app.ApplicationProvider
import io.github.wi_wissen.goldfish.admin.AndroidBar
import io.github.wi_wissen.goldfish.admin.DeviceControl
import io.github.wi_wissen.goldfish.admin.FactoryResetProtection
import io.github.wi_wissen.goldfish.admin.KeptSettings
import io.github.wi_wissen.goldfish.admin.OwnRight
import io.github.wi_wissen.goldfish.admin.SettingsGuard
import io.github.wi_wissen.goldfish.admin.Wall
import io.github.wi_wissen.goldfish.apps.Opens
import io.github.wi_wissen.goldfish.config.ConfigFile
import io.github.wi_wissen.goldfish.config.Wifi
import io.github.wi_wissen.goldfish.store.AesGcmBox
import io.github.wi_wissen.goldfish.store.ConfigStore
import io.github.wi_wissen.goldfish.store.PasswordHashes
import io.github.wi_wissen.goldfish.store.LocalState
import java.io.File
import javax.crypto.spec.SecretKeySpec

fun settingsGuard(device: DeviceControl, settings: String): SettingsGuard {
    val state = LocalState(ApplicationProvider.getApplicationContext())
    return SettingsGuard(device, { settings }, AndroidBar(device) { true }, KeptSettings(device, state)) { true }
}

/** A tablet that remembers what was asked of it. */
class FakeDevice : DeviceControl {
    val calls: MutableList<String> = java.util.concurrent.CopyOnWriteArrayList()
    val restrictions: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet() // read while the app still changes it
    val broken = mutableSetOf<String>()
    var lockTask: Pair<Set<String>, Int> = emptySet<String>() to 0
    var installed = mutableSetOf<String>()
    val cleared = mutableListOf<String>()
    val notClearable = mutableSetOf<String>()
    var tokenActive = false
    var factoryAccounts: List<String>? = null

    private fun call(name: String) {
        calls += name
        if (name in broken) throw SecurityException(name)
    }

    override var isDeviceOwner = true
    override fun setRestriction(key: String, active: Boolean) {
        call("restriction $key")
        if (active) restrictions += key else restrictions -= key
    }
    override fun isRestricted(key: String) = key in restrictions
    val rights = OwnRight.entries.toMutableSet()

    /** Android takes the call and does nothing. */
    var ignoresRights = false
    override fun holds(right: OwnRight) = right in rights
    override fun grantOwn(right: OwnRight) {
        call("grant ${right.op}")
        if (!ignoresRights) rights += right
    }
    override fun setUserControlDisabled(packages: List<String>) = call("user_control $packages")
    override fun setFactoryResetAccounts(accounts: List<String>): FactoryResetProtection {
        call("factory_reset_accounts")
        factoryAccounts = accounts
        return if (accounts.isEmpty()) FactoryResetProtection.NO_ACCOUNTS else FactoryResetProtection.ACTIVE
    }
    override fun allowOwnNotifications() = call("notifications")
    val mayNotify = mutableMapOf<String, Boolean>()
    override fun setMayNotify(packageName: String, allowed: Boolean) {
        call("may_notify $packageName")
        mayNotify[packageName] = allowed
    }
    override fun setAsHome(active: Boolean) = call("home $active")
    override fun setKeyguardDisabled(disabled: Boolean) = call("keyguard_disabled $disabled")
    override fun setScreenLockRequired(required: Boolean) = call("screen_lock_required $required")
    override var isScreenLockSet = false
    override fun setLockTask(packages: Set<String>, features: Int) {
        call("lock_task")
        lockTask = packages to features
    }
    override fun isInstalled(packageName: String) = packageName in installed
    override suspend fun clearAppData(packageName: String): Boolean {
        cleared += packageName
        return packageName !in notClearable
    }
    override fun setBrightness(percent: Int) = call("brightness $percent")
    var statusBarOff = false
    override fun setStatusBarClosed(closed: Boolean) {
        call("status_bar $closed")
        statusBarOff = closed
    }
    override fun setVolume(percent: Int) = call("volume $percent")
    override fun setBrightnessValue(value: Int) = call("brightness value $value")
    /** Android has the picture but does not answer, as while nothing of it is on the screen. */
    @Volatile
    var wallpaperUnanswered = false
    override fun setWallpaper(picture: File?, where: Wall) {
        call("wallpaper ${picture?.name}" + if (where == Wall.BOTH) "" else " $where")
        if (wallpaperUnanswered) try {
            Thread.sleep(30_000)
        } catch (_: InterruptedException) { // as WallpaperManager does it
        }
    }
    override fun setOnlyWifi(wifi: Wifi) = call("wifi ${wifi.ssid}")
    override fun turnOnWifi() = call("wifi_on")
    override fun turnOnBluetooth() = call("bluetooth_on")
    val androidSettings = mutableMapOf<String, String?>()
    /** Settings Android lets nobody read. */
    val unreadable = mutableSetOf<String>()
    override fun readSetting(key: String): String? {
        if (key in unreadable) throw SecurityException("Settings key: <$key> is only readable to apps with targetSdkVersion lower than or equal to: 33")
        return androidSettings[key]
    }
    override fun writeSetting(key: String, value: String?) {
        call("setting $key")
        androidSettings[key] = value
    }
    override fun endDoNotDisturb() = call("do_not_disturb_off")
    override fun isScreenLockTokenActive() = tokenActive
    override fun registerScreenLockToken(token: ByteArray): Boolean {
        call("token_registered")
        tokenActive = true
        return true
    }
    override fun removeScreenLock(token: ByteArray): Boolean {
        call("screen_lock_removed ${token.size}")
        return tokenActive
    }
    @Volatile var serviceRests = false
    override fun setAccessibilityPaused(paused: Boolean) {
        serviceRests = paused
    }
    override fun enableAccessibility(): Boolean {
        call("accessibility")
        return true
    }
    private var onStorage: () -> Unit = {}
    var removableStorage = false
        set(value) {
            field = value
            onStorage()
        }
    override fun hasRemovableStorage() = removableStorage
    override fun onStorageChanged(action: () -> Unit) { onStorage = action }
    override var canSetAids = true
    override var isNight = false
    override var canSetNight = true
    var nightWorks = true
    var whileSwitching = { }
    override fun setNight(on: Boolean): Boolean {
        whileSwitching()
        if (nightWorks) isNight = on
        call("night $on")
        return isNight == on
    }
    private var scale = 1f
    override val fontScale get() = scale
    override fun setFontScale(scale: Float) {
        call("font_scale")
        this.scale = scale
    }
    private var magnifies = false
    override val isMagnificationOn get() = magnifies
    override fun setMagnification(on: Boolean) {
        call("magnification")
        magnifies = on
    }
    override fun hideFullScreenNotice() = call("full_screen_notice")
    var accessibilityOn = true
    override fun isAccessibilityEnabled() = accessibilityOn
    var internetBlocked = false
    val suspended = mutableSetOf<String>()
    val notSuspendable = mutableSetOf<String>()
    val refusesPolicy = mutableSetOf<String>()
    val appPolicies = mutableMapOf<String, Map<String, Any>>()
    /** Android sets the block up, but it does not take effect. */
    var blockFails = false
    private var onLost: () -> Unit = {}
    override fun setInternetBlocked(blocked: Boolean): Boolean {
        call("internet_blocked")
        internetBlocked = blocked && !blockFails
        return internetBlocked
    }
    override fun internetBlockHolds() = internetBlocked
    override fun onInternetBlockLost(action: () -> Unit) { onLost = action }
    fun loseInternetBlock() {
        internetBlocked = false
        onLost()
    }
    override fun setSuspended(packages: List<String>, suspended: Boolean): List<String> {
        if (suspended) this.suspended += packages - notSuspendable else this.suspended -= packages.toSet()
        return packages.filter { it in notSuspendable }
    }
    override fun setAppPolicy(packageName: String, values: Map<String, Any>) {
        check(packageName !in refusesPolicy) { "refused" }
        appPolicies[packageName] = values
    }
    /** Android's rule: who is alone becomes the default and stays it. */
    val browsers = mutableListOf<String>()
    val hidden = mutableSetOf<String>()
    var browser: String? = null
    override fun defaultBrowser() = browser
    val needed = mutableSetOf<String>()
    override fun mayHide(packageName: String) = packageName !in needed
    override fun setHidden(packages: List<String>, hidden: Boolean) {
        call("hidden $hidden")
        if (hidden) this.hidden += packages else this.hidden -= packages.toSet()
        browsers.filter { it !in this.hidden }.singleOrNull()?.let { browser = it }
    }
    val given = mutableMapOf<String, Map<String, Boolean?>>()
    override fun setRights(packageName: String, rights: Map<String, Boolean?>) {
        given[packageName] = rights
    }
    val openers = mutableMapOf<String, List<Opens>>()
    override fun setOpener(packageName: String, opens: List<Opens>) {
        if (opens.isEmpty()) openers -= packageName else openers[packageName] = opens
    }
    override fun setUsbDebugging(active: Boolean) = call("usb $active")
    override fun reboot() = call("reboot")

    var waitingUpdate: Long? = null
    override fun setSystemUpdates(atOnce: Boolean?) = call("updates $atOnce")
    override fun waitingSystemUpdate(): Long? = waitingUpdate
    override fun giveUpOwnership() {
        call("give_up")
        isDeviceOwner = false
    }
}

/** The Android Keystore does not exist on a PC; the encryption is the same. */
fun testBox() = AesGcmBox { SecretKeySpec(ByteArray(32) { 7 }, "AES") }

const val DEVICE_JSON = """{"version": 1, "room": "R204", "number": "07"}"""
const val TEACHER_JSON = """{"version": 1, "room": "r204", "number": "00", "role": "teacher"}"""
const val ADMIN_JSON = """{"version": 1, "password": "correct horse", "root_password": "battery staple"}"""
const val NETWORK_JSON = """{"version": 1, "wifi": {"ssid": "School", "password": "wifi-secret-1"}}"""
val SIGNER = "ab".repeat(32)

fun ConfigStore.fill(vararg files: Pair<ConfigFile, String>, passwords: PasswordHashes = PasswordHashes("hash", "hash")) =
    replace(files.associate { it.first to it.second.toByteArray() }, null, passwords)
