package io.github.wi_wissen.goldfish.admin

import io.github.wi_wissen.goldfish.apps.Opens
import io.github.wi_wissen.goldfish.config.Wifi
import java.io.File

/**
 * Everything the app asks of Android with its special rights. The rules and sequences are written
 * against this interface, so they are testable without a tablet. Every call may throw.
 */
interface DeviceControl {
    val isDeviceOwner: Boolean

    fun setRestriction(key: String, active: Boolean)
    fun isRestricted(key: String): Boolean

    /** These apps cannot be stopped or emptied in the settings. */
    fun setUserControlDisabled(packages: List<String>)

    /** An empty list removes the policy. */
    fun setFactoryResetAccounts(accounts: List<String>): FactoryResetProtection

    /** Whether the right really holds at this moment. */
    fun holds(right: OwnRight): Boolean

    /**
     * Sets [right] for this app itself. Android lets the device owner do that, but the call is not part of the public
     * API: a manufacturer or a later version may refuse it, so ask [holds] afterwards.
     */
    fun grantOwn(right: OwnRight)

    /** From Android 13 on an app needs a permission for that. */
    fun allowOwnNotifications()

    /** Whether an app may notify, from Android 13 on; null leaves it to the person. Nobody can change it otherwise. */
    fun setMayNotify(packageName: String, allowed: Boolean)

    fun setAsHome(active: Boolean)
    fun setKeyguardDisabled(disabled: Boolean)

    /** A teacher tablet needs a PIN, pattern or password. */
    fun setScreenLockRequired(required: Boolean)
    val isScreenLockSet: Boolean

    /** An empty list ends lock task mode. */
    fun setLockTask(packages: Set<String>, features: Int)

    fun isInstalled(packageName: String): Boolean

    /** Empties one app and waits for the result. */
    suspend fun clearAppData(packageName: String): Boolean

    fun setBrightness(percent: Int)
    fun setVolume(percent: Int)

    /** 0 to 255 as Android counts, chosen by a person. */
    fun setBrightnessValue(value: Int)

    /** Null: the one the maker has chosen. */
    fun setWallpaper(picture: File?, where: Wall = Wall.BOTH)

    /** Makes [wifi] the only saved network and turns Wi-Fi on. */
    fun setOnlyWifi(wifi: Wifi)

    /** From Android 13 on nobody else can on a pupil tablet. Does nothing if it is on. */
    fun turnOnWifi()

    /** Does nothing if it is on, or if the tablet has none. */
    fun turnOnBluetooth()

    /** A setting of Android, one of [KeptSettings]. */
    fun readSetting(key: String): String?
    fun writeSetting(key: String, value: String?)
    fun endDoNotDisturb()

    /** Android's notifications and quick settings, everywhere. Clock, Wi-Fi and battery stay. */
    fun setStatusBarClosed(closed: Boolean)

    /** Prepares [removeScreenLock]. Works at once while no screen lock is set. */
    fun isScreenLockTokenActive(): Boolean
    fun registerScreenLockToken(token: ByteArray): Boolean
    fun removeScreenLock(token: ByteArray): Boolean

    /**
     * Ends the accessibility service for as long as another account of the tablet is in front, or lets it come back. It stays
     * switched on in Android's settings where Guppy could not switch it on again.
     */
    fun setAccessibilityPaused(paused: Boolean)

    /** Turns the accessibility service on. Returns whether it already was. */
    fun enableAccessibility(): Boolean

    /**
     * Aids for reading, which pupils do not find in Android's settings any more. False: the right for it is missing, as
     * after a setup with a QR code.
     */
    val canSetAids: Boolean

    /** Android's own dark theme, which all other apps follow. */
    val isNight: Boolean

    /** False after a setup with a QR code. Then the tablet has no dark design at all. */
    val canSetNight: Boolean

    /** Returns whether it holds, which all apps then show at once. */
    fun setNight(on: Boolean): Boolean

    /** 1.0 is Android's default. */
    val fontScale: Float
    fun setFontScale(scale: Float)

    /** Touching the screen three times enlarges it. */
    val isMagnificationOn: Boolean
    fun setMagnification(on: Boolean)

    /** Android's notice "Viewing full screen" would lie over the lock page and over the teacher's picture. */
    fun hideFullScreenNotice()
    fun isAccessibilityEnabled(): Boolean

    /** A USB stick or memory card is in use at this moment. */
    fun hasRemovableStorage(): Boolean
    fun onStorageChanged(action: () -> Unit)

    /** Leads everything outside the school network into nothing. Waits until that is in force. */
    fun setInternetBlocked(blocked: Boolean): Boolean

    /** Asks the block itself. */
    fun internetBlockHolds(): Boolean

    /** [action] runs whenever the block falls away, also when it was lifted. */
    fun onInternetBlockLost(action: () -> Unit)

    /** Pauses apps or lets them go on. Returns the installed ones for which Android refused. */
    fun setSuspended(packages: List<String>, suspended: Boolean): List<String>

    /** The managed configuration of an app: Boolean, Int, String or a list of String. Throws if Android does not keep it. */
    fun setAppPolicy(packageName: String, values: Map<String, Any>)

    /** The app that opens web addresses without a question; null if Android would ask. */
    fun defaultBrowser(): String?

    /** Hidden apps are as good as not installed, but keep their data. This app and the WebView of Android stay. */
    fun setHidden(packages: List<String>, hidden: Boolean)

    /** False: Android needs this package itself, so it is not hidden, and must not be emptied for that either. */
    fun mayHide(packageName: String): Boolean

    /** Grants (true) or refuses rights beforehand; null leaves them to the person. What the app does not ask for is left out. */
    fun setRights(packageName: String, rights: Map<String, Boolean?>)

    /** From now on [packageName] opens these without a question; an empty list ends that. */
    fun setOpener(packageName: String, opens: List<Opens>)

    fun setUsbDebugging(active: Boolean)
    fun reboot()

    /** Android installs its own updates at night, or [atOnce] whatever is waiting, and then restarts by itself. Null: as without Guppy. */
    fun setSystemUpdates(atOnce: Boolean?)

    /** Since when an update of Android is waiting, in milliseconds since 1970. Null: Android has not said that there is one. */
    fun waitingSystemUpdate(): Long?

    /** Gives up being device owner. Everything set before must be undone first. */
    fun giveUpOwnership()
}

enum class FactoryResetProtection { ACTIVE, NO_ACCOUNTS, UNSUPPORTED }

/** Android keeps a picture for its home screen and one for its lock screen. */
enum class Wall { BOTH, HOME, LOCK }
