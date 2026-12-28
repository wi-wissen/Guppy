package io.github.wi_wissen.goldfish.admin

import android.Manifest
import android.annotation.SuppressLint
import android.app.AppOpsManager
import android.app.KeyguardManager
import android.app.NotificationManager
import android.app.UiModeManager
import android.app.WallpaperManager
import android.app.admin.DevicePolicyManager
import android.app.admin.FactoryResetProtectionPolicy
import android.bluetooth.BluetoothManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.database.ContentObserver
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.Uri
import android.net.wifi.WifiConfiguration
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.SystemClock
import android.os.UserManager
import android.os.storage.StorageManager
import android.os.storage.StorageVolume
import android.provider.Settings
import android.util.Log
import android.view.inputmethod.InputMethodManager
import io.github.wi_wissen.goldfish.HomeActivity
import io.github.wi_wissen.goldfish.apps.Opens
import io.github.wi_wissen.goldfish.capture.GuppyAccessibilityService
import io.github.wi_wissen.goldfish.classroom.InternetBlockService
import io.github.wi_wissen.goldfish.classroom.InternetProbe
import io.github.wi_wissen.goldfish.config.Wifi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asExecutor
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.suspendCancellableCoroutine
import java.io.File
import java.util.concurrent.Executor
import kotlin.coroutines.resume

class AndroidDeviceControl(private val context: Context) : DeviceControl {
    private val dpm = context.getSystemService(DevicePolicyManager::class.java)
    private val admin = ComponentName(context, AdminReceiver::class.java)

    override val isDeviceOwner: Boolean get() = dpm.isDeviceOwnerApp(context.packageName)

    override fun setRestriction(key: String, active: Boolean) {
        if (active) dpm.addUserRestriction(admin, key) else dpm.clearUserRestriction(admin, key)
    }

    override fun isRestricted(key: String): Boolean =
        context.getSystemService(UserManager::class.java).hasUserRestriction(key)

    override fun holds(right: OwnRight): Boolean = when (right) {
        OwnRight.PICTURE, OwnRight.PAGE_IN_FRONT -> context.getSystemService(AppOpsManager::class.java)
            .unsafeCheckOpNoThrow(right.op, Process.myUid(), context.packageName) == AppOpsManager.MODE_ALLOWED
        OwnRight.FILES -> Environment.isExternalStorageManager()
        OwnRight.SETTINGS -> Settings.System.canWrite(context)
        OwnRight.WINDOWS -> Settings.canDrawOverlays(context)
    }

    override fun grantOwn(right: OwnRight) {
        // AppOpsService lets the owner of the device change the app-ops of its user. The method is a system API: not in
        // the SDK, but on Google's list of interfaces every app may call ("sdk,system-api", Android 11 to 16).
        setOp(right.op, Process.myUid(), context.packageName, AppOpsManager.MODE_ALLOWED)
    }

    private fun setOp(op: String, uid: Int, packageName: String, mode: Int) {
        AppOpsManager::class.java
            .getMethod("setMode", String::class.java, Integer.TYPE, String::class.java, Integer.TYPE)
            .invoke(context.getSystemService(AppOpsManager::class.java), op, uid, packageName, mode)
    }

    override fun setUserControlDisabled(packages: List<String>) =
        dpm.setUserControlDisabledPackages(admin, packages)

    override fun setFactoryResetAccounts(accounts: List<String>): FactoryResetProtection {
        val policy = if (accounts.isEmpty()) {
            null
        } else {
            FactoryResetProtectionPolicy.Builder()
                .setFactoryResetProtectionAccounts(accounts)
                .setFactoryResetProtectionEnabled(true)
                .build()
        }
        try {
            dpm.setFactoryResetProtectionPolicy(admin, policy)
        } catch (_: UnsupportedOperationException) {
            return FactoryResetProtection.UNSUPPORTED
        }
        // Google Play services keep the accounts and must be told, see
        // https://developer.android.com/work/dpc/security#enable_enterprise_frp
        context.sendBroadcast(
            Intent("com.google.android.gms.auth.FRP_CONFIG_CHANGED").setPackage("com.google.android.gms"),
        )
        return if (policy == null) FactoryResetProtection.NO_ACCOUNTS else FactoryResetProtection.ACTIVE
    }

    override fun allowOwnNotifications() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        val granted = dpm.setPermissionGrantState(
            admin,
            context.packageName,
            Manifest.permission.POST_NOTIFICATIONS,
            DevicePolicyManager.PERMISSION_GRANT_STATE_GRANTED,
        )
        check(granted) { "not granted" }
    }

    override fun setMayNotify(packageName: String, allowed: Boolean?) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        val wanted = when (allowed) {
            true -> DevicePolicyManager.PERMISSION_GRANT_STATE_GRANTED
            false -> DevicePolicyManager.PERMISSION_GRANT_STATE_DENIED
            null -> DevicePolicyManager.PERMISSION_GRANT_STATE_DEFAULT
        }
        val permission = Manifest.permission.POST_NOTIFICATIONS
        if (dpm.getPermissionGrantState(admin, packageName, permission) == wanted) return
        // Refused for an app that does not ask for the right at all, and for some of the system.
        dpm.setPermissionGrantState(admin, packageName, permission, wanted)
    }

    override fun setAsHome(active: Boolean) {
        dpm.clearPackagePersistentPreferredActivities(admin, context.packageName)
        if (!active) return
        val filter = IntentFilter(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_HOME)
            addCategory(Intent.CATEGORY_DEFAULT)
        }
        dpm.addPersistentPreferredActivity(admin, filter, ComponentName(context, HomeActivity::class.java))
    }

    override fun setKeyguardDisabled(disabled: Boolean) {
        // Returns false while a PIN is set; the next reset removes the PIN and tries again.
        dpm.setKeyguardDisabled(admin, disabled)
    }

    @Suppress("DEPRECATION") // the replacement exists from Android 12 on
    override fun setScreenLockRequired(required: Boolean) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            dpm.requiredPasswordComplexity = if (required) {
                DevicePolicyManager.PASSWORD_COMPLEXITY_LOW
            } else {
                DevicePolicyManager.PASSWORD_COMPLEXITY_NONE
            }
        } else {
            dpm.setPasswordQuality(
                admin,
                if (required) {
                    DevicePolicyManager.PASSWORD_QUALITY_SOMETHING
                } else {
                    DevicePolicyManager.PASSWORD_QUALITY_UNSPECIFIED
                },
            )
        }
    }

    override val isScreenLockSet: Boolean
        get() = context.getSystemService(KeyguardManager::class.java).isDeviceSecure

    override fun setLockTask(packages: Set<String>, features: Int) {
        if (packages.isNotEmpty() && dpm.getLockTaskFeatures(admin) != features) dpm.setLockTaskFeatures(admin, features)
        if (dpm.getLockTaskPackages(admin).toSet() == packages) return
        dpm.setLockTaskPackages(admin, packages.toTypedArray())
    }

    override fun isInstalled(packageName: String): Boolean = try {
        context.packageManager.getApplicationInfo(packageName, 0)
        true
    } catch (_: PackageManager.NameNotFoundException) {
        false
    }

    override suspend fun clearAppData(packageName: String): Boolean = suspendCancellableCoroutine { waiting ->
        dpm.clearApplicationUserData(admin, packageName, Executor(Runnable::run)) { _, succeeded ->
            if (waiting.isActive) waiting.resume(succeeded)
        }
    }

    override fun setBrightness(percent: Int) {
        dpm.setSystemSetting(admin, Settings.System.SCREEN_BRIGHTNESS, (percent * 255 / 100).toString())
        dpm.setSystemSetting(
            admin,
            Settings.System.SCREEN_BRIGHTNESS_MODE,
            Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC.toString(),
        )
    }

    override fun setBrightnessValue(value: Int) =
        dpm.setSystemSetting(admin, Settings.System.SCREEN_BRIGHTNESS, value.toString())

    override fun setVolume(percent: Int) {
        val audio = context.getSystemService(AudioManager::class.java)
        dpm.setMasterVolumeMuted(admin, false)
        val refused = listOf(AudioManager.STREAM_MUSIC, AudioManager.STREAM_RING, AudioManager.STREAM_NOTIFICATION)
            .filter { stream ->
                try {
                    audio.setStreamVolume(stream, audio.getStreamMaxVolume(stream) * percent / 100, 0)
                    false
                } catch (_: SecurityException) {
                    true // "Do not disturb" protects ringer and notifications
                }
            }
        check(AudioManager.STREAM_MUSIC !in refused) { "volume refused" }
    }

    override fun setWallpaper(picture: File?, where: Wall) {
        val manager = WallpaperManager.getInstance(context)
        val both = WallpaperManager.FLAG_SYSTEM or WallpaperManager.FLAG_LOCK
        if (picture == null) {
            manager.clear(both)
            return
        }
        val which = when (where) {
            Wall.BOTH -> both
            Wall.HOME -> WallpaperManager.FLAG_SYSTEM
            Wall.LOCK -> WallpaperManager.FLAG_LOCK
        }
        picture.inputStream().use { manager.setStream(it, null, false, which) }
    }

    // The replacements for apps without special rights only suggest networks. A device owner still
    // manages the saved networks through this interface.
    @Suppress("DEPRECATION")
    @SuppressLint("MissingPermission")
    override fun setOnlyWifi(wifi: Wifi) {
        val manager = context.getSystemService(WifiManager::class.java)
        turnOnWifi()
        val config = WifiConfiguration().apply {
            SSID = "\"${wifi.ssid}\""
            hiddenSSID = wifi.hidden
            val password = wifi.password
            if (password == null) {
                setSecurityParams(WifiConfiguration.SECURITY_TYPE_OPEN)
            } else {
                setSecurityParams(WifiConfiguration.SECURITY_TYPE_PSK)
                preSharedKey = if (HEX_KEY.matches(password)) password else "\"$password\""
            }
        }
        // First add, then remove: a failure must not leave the tablet without any network.
        val id = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            fun isOwn(id: Int) = manager.callerConfiguredNetworks.any { it.networkId == id }
            var added = manager.addNetworkPrivileged(config).networkId
            check(added >= 0) { "network refused" }
            manager.removeNonCallerConfiguredNetworks()
            // Whoever connected the tablet in Android's assistant has stored this network before. Then Android only
            // changed that entry, and it has just gone with the others.
            if (!isOwn(added)) added = manager.addNetworkPrivileged(config).networkId
            check(isOwn(added)) { "network not stored" }
            manager.callerConfiguredNetworks.filter { it.networkId != added }.forEach { manager.removeNetwork(it.networkId) }
            added
        } else {
            // Android 11 shows the list of networks only with access to the location, but a device owner may
            // remove any of them. Their numbers begin at 0 with every start. It also refuses to change a
            // network that the setup wizard stored with other settings, so that one has to go first.
            fun removeAllBut(keep: Int) = (0 until MAX_NETWORKS).filter { it != keep }.forEach(manager::removeNetwork)
            var added = manager.addNetwork(config)
            if (added < 0) {
                removeAllBut(-1)
                added = manager.addNetwork(config)
            }
            added.also { if (it >= 0) removeAllBut(it) }
        }
        check(id >= 0) { "network refused" }
        manager.enableNetwork(id, false)
    }

    @Suppress("DEPRECATION") // still open to a device owner
    override fun turnOnWifi() {
        val manager = context.getSystemService(WifiManager::class.java)
        if (!manager.isWifiEnabled) manager.isWifiEnabled = true
    }

    @SuppressLint("MissingPermission") // granted right here; before Android 12 it comes with the installation
    @Suppress("DEPRECATION") // still open to a device owner
    override fun turnOnBluetooth() {
        val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            dpm.setPermissionGrantState(admin, context.packageName, Manifest.permission.BLUETOOTH_CONNECT, DevicePolicyManager.PERMISSION_GRANT_STATE_GRANTED)
        }
        if (!adapter.isEnabled) check(adapter.enable()) { "refused" }
    }

    override var quickTiles: String?
        get() = Settings.Secure.getString(context.contentResolver, QUICK_TILES)
        set(value) {
            Settings.Secure.putString(context.contentResolver, QUICK_TILES, value)
        }

    override fun onQuickTilesChanged(action: () -> Unit) = context.contentResolver.registerContentObserver(
        Settings.Secure.getUriFor(QUICK_TILES), false,
        object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) = action()
        },
    )

    override fun readSetting(key: String): String? = when {
        key in KeptSettings.SYSTEM -> Settings.System.getString(context.contentResolver, key)
        // From Android 14 on no app may read the list itself, only write it. "disabled_system_input_methods" stays unknown there.
        key == Settings.Secure.ENABLED_INPUT_METHODS && Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE ->
            context.getSystemService(InputMethodManager::class.java).enabledInputMethodList.map { it.id }.sorted().joinToString(":").ifEmpty { null }
        else -> Settings.Secure.getString(context.contentResolver, key)
    }

    override fun writeSetting(key: String, value: String?) {
        if (key in KeptSettings.SYSTEM) Settings.System.putString(context.contentResolver, key, value) else Settings.Secure.putString(context.contentResolver, key, value)
    }

    /** The device owner has the access to it, once the permission is in the manifest. */
    override fun endDoNotDisturb() {
        val manager = context.getSystemService(NotificationManager::class.java)
        if (manager.currentInterruptionFilter != NotificationManager.INTERRUPTION_FILTER_ALL) manager.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_ALL)
    }

    override fun setStatusBarClosed(closed: Boolean) = check(dpm.setStatusBarDisabled(admin, closed)) { "status bar refused" }

    override fun isScreenLockTokenActive(): Boolean = dpm.isResetPasswordTokenActive(admin)

    override fun registerScreenLockToken(token: ByteArray): Boolean = dpm.setResetPasswordToken(admin, token)

    override fun removeScreenLock(token: ByteArray): Boolean = dpm.resetPasswordWithToken(admin, "", token, 0)

    override fun isAccessibilityEnabled(): Boolean = SERVICE in enabledServices() &&
        Settings.Secure.getInt(context.contentResolver, Settings.Secure.ACCESSIBILITY_ENABLED, 0) == 1

    override fun setAccessibilityPaused(paused: Boolean) {
        if (canSetAids) {
            if (!paused) {
                enableAccessibility()
            } else if (isAccessibilityEnabled()) {
                Settings.Secure.putString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, (enabledServices() - SERVICE).joinToString(":"))
            }
            return
        }
        // After a setup with a QR code a person has switched it on, and only a person could again. So Android's switch stays
        // as it is and the service itself is taken away. Android notices that about twenty seconds later.
        val state = if (paused) PackageManager.COMPONENT_ENABLED_STATE_DISABLED else PackageManager.COMPONENT_ENABLED_STATE_DEFAULT
        val service = ComponentName(context, GuppyAccessibilityService::class.java)
        if (context.packageManager.getComponentEnabledSetting(service) != state) context.packageManager.setComponentEnabledSetting(service, state, PackageManager.DONT_KILL_APP)
    }

    override fun enableAccessibility(): Boolean {
        if (isAccessibilityEnabled()) return true // perhaps by hand, without the right to change it
        val services = enabledServices()
        val before = SERVICE in services
        val resolver = context.contentResolver
        if (!before) {
            Settings.Secure.putString(
                resolver,
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
                (services + SERVICE).joinToString(":"),
            )
        }
        Settings.Secure.putInt(resolver, Settings.Secure.ACCESSIBILITY_ENABLED, 1)
        return before
    }

    override val canSetAids: Boolean
        get() = context.checkSelfPermission(Manifest.permission.WRITE_SECURE_SETTINGS) == PackageManager.PERMISSION_GRANTED

    override val canSetNight: Boolean get() = canSetAids // the same right

    private val modes get() = context.getSystemService(UiModeManager::class.java)

    override val isNight: Boolean get() = modes.nightMode == UiModeManager.MODE_NIGHT_YES

    /**
     * Android keeps `setNightMode` for its own apps (config_lockDayNightMode). It reads the setting itself when it
     * starts and when its car mode ends (UiModeManagerService.setCarModeLocked), so that begins and ends at once here.
     */
    @SuppressLint("WrongConstant") // 0 is allowed: do not go to the home screen
    override fun setNight(on: Boolean): Boolean {
        val mode = if (on) UiModeManager.MODE_NIGHT_YES else UiModeManager.MODE_NIGHT_NO
        if (modes.nightMode == mode) return true
        check(Settings.Secure.putInt(context.contentResolver, "ui_night_mode", mode)) { "not stored" }
        // The car mode of somebody else would end with ours.
        if (modes.currentModeType != Configuration.UI_MODE_TYPE_CAR) {
            modes.enableCarMode(0)
            modes.disableCarMode(0)
        }
        return modes.nightMode == mode
    }

    override val fontScale: Float get() = Settings.System.getFloat(context.contentResolver, Settings.System.FONT_SCALE, 1f)

    override fun setFontScale(scale: Float) {
        check(Settings.System.putFloat(context.contentResolver, Settings.System.FONT_SCALE, scale)) { "not stored" }
    }

    override val isMagnificationOn: Boolean get() = Settings.Secure.getInt(context.contentResolver, MAGNIFICATION, 0) == 1

    override fun setMagnification(on: Boolean) {
        check(Settings.Secure.putInt(context.contentResolver, MAGNIFICATION, if (on) 1 else 0)) { "not stored" }
    }

    override fun hideFullScreenNotice() {
        // The name is not part of Android's public API; Android itself writes this once somebody has touched "Got it".
        check(Settings.Secure.putString(context.contentResolver, "immersive_mode_confirmations", "confirmed"))
    }

    private fun enabledServices(): List<String> = Settings.Secure
        .getString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
        ?.split(':')?.filter(String::isNotEmpty).orEmpty()
        .map { ComponentName.unflattenFromString(it)?.flattenToString() ?: it }

    private val storage get() = context.getSystemService(StorageManager::class.java)

    override fun hasRemovableStorage(): Boolean = storage.storageVolumes.any {
        it.isRemovable && (it.state == Environment.MEDIA_MOUNTED || it.state == Environment.MEDIA_MOUNTED_READ_ONLY)
    }

    override fun onStorageChanged(action: () -> Unit) = storage.registerStorageVolumeCallback(
        Dispatchers.IO.asExecutor(),
        object : StorageManager.StorageVolumeCallback() {
            override fun onStateChanged(volume: StorageVolume) = action()
        },
    )

    override fun setInternetBlocked(blocked: Boolean): Boolean {
        // As always-on VPN Android starts the service itself, without a question. No lockdown: with
        // it the school network would be cut off as well.
        dpm.setAlwaysOnVpnPackage(admin, if (blocked) context.packageName else null, false)
        if (blocked) return (InternetProbe.await(VPN_TIMEOUT_MS) && !leadsThroughProxy()).also { if (!it) Log.w("Guppy", "the internet block does not take effect") }
        context.stopService(Intent(context, InternetBlockService::class.java))
        val end = SystemClock.elapsedRealtime() + VPN_TIMEOUT_MS
        while (leadsThroughVpn() && SystemClock.elapsedRealtime() < end) Thread.sleep(50)
        return leadsThroughVpn()
    }

    override fun internetBlockHolds(): Boolean = !leadsThroughProxy() && InternetProbe.await(HOLDS_MS)

    /**
     * The school network stays open, and so does a web proxy in it. What counts is the proxy Android gives to the apps
     * at this moment; one that is set in an app itself cannot be seen from here.
     */
    private fun leadsThroughProxy(): Boolean = context.getSystemService(ConnectivityManager::class.java).defaultProxy != null

    override fun onInternetBlockLost(action: () -> Unit) {
        val vpn = NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_VPN)
            .removeCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN).build()
        context.getSystemService(ConnectivityManager::class.java).registerNetworkCallback(
            vpn,
            object : ConnectivityManager.NetworkCallback() {
                override fun onLost(network: Network) = action()
            },
        )
    }

    private fun leadsThroughVpn(): Boolean {
        val networks = context.getSystemService(ConnectivityManager::class.java)
        return networks.getNetworkCapabilities(networks.activeNetwork)?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true
    }

    override fun setSuspended(packages: List<String>, suspended: Boolean): List<String> {
        val installed = packages.filter(::isInstalled)
        if (installed.isEmpty()) return emptyList()
        return dpm.setPackagesSuspended(admin, installed.toTypedArray(), suspended).toList()
    }

    override fun setAppPolicy(packageName: String, values: Map<String, Any>) {
        val bundle = Bundle()
        values.forEach { (key, value) ->
            when (value) {
                is Boolean -> bundle.putBoolean(key, value)
                is Int -> bundle.putInt(key, value)
                is String -> bundle.putString(key, value)
                is List<*> -> bundle.putStringArray(key, value.map { it.toString() }.toTypedArray())
                else -> throw IllegalArgumentException(key)
            }
        }
        dpm.setApplicationRestrictions(admin, packageName, bundle)
        val kept = dpm.getApplicationRestrictions(admin, packageName).keySet()
        check(kept == values.keys) { "not kept" }
    }

    override fun defaultBrowser(): String? {
        val page = Intent(Intent.ACTION_VIEW, Uri.parse("https://example.org")).addCategory(Intent.CATEGORY_BROWSABLE)
        // Where Android would ask, this is a window of Android itself.
        return context.packageManager.resolveActivity(page, PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName?.takeIf { it != "android" }
    }

    override fun setHidden(packages: List<String>, hidden: Boolean) {
        packages.filter { !hidden || mayHide(it) }.forEach { dpm.setApplicationHidden(admin, it, hidden) }
    }

    override fun mayHide(packageName: String): Boolean = (packageName !in neverHidden).also { if (!it) Log.w("Guppy", "$packageName stays, Android needs it") }

    private val neverHidden = NeverHidden(context)

    override fun setRights(packageName: String, rights: Map<String, Boolean?>) {
        val asked = context.packageManager.getPackageInfo(packageName, PackageManager.GET_PERMISSIONS).requestedPermissions.orEmpty()
        for ((right, allowed) in rights) {
            if (right !in asked || !isKnown(right)) continue
            val op = OPS[right]
            if (op != null) {
                val uid = context.packageManager.getPackageUid(packageName, 0)
                try {
                    setOp(op, uid, packageName, if (allowed == true) AppOpsManager.MODE_ALLOWED else AppOpsManager.MODE_DEFAULT)
                } catch (e: ReflectiveOperationException) { // then the app asks, as it would without Guppy
                    Log.w("Guppy", "$op not set for $packageName: ${e.cause?.javaClass?.simpleName}")
                }
                continue
            }
            val wanted = when (allowed) {
                true -> DevicePolicyManager.PERMISSION_GRANT_STATE_GRANTED
                false -> DevicePolicyManager.PERMISSION_GRANT_STATE_DENIED
                null -> DevicePolicyManager.PERMISSION_GRANT_STATE_DEFAULT
            }
            if (dpm.getPermissionGrantState(admin, packageName, right) == wanted) continue
            if (!dpm.setPermissionGrantState(admin, packageName, right, wanted)) Log.w("Guppy", "${right.substringAfterLast('.')} not set for $packageName")
        }
    }

    /** Not every version of Android has every right. */
    private fun isKnown(right: String): Boolean = try {
        context.packageManager.getPermissionInfo(right, 0)
        true
    } catch (_: PackageManager.NameNotFoundException) {
        false
    }

    override fun setOpener(packageName: String, opens: List<Opens>) {
        dpm.clearPackagePersistentPreferredActivities(admin, packageName)
        for (what in opens) {
            // Its page for that may be called differently in the next version, so it is asked for each time.
            val asked = Intent(what.action).setPackage(packageName)
            what.type?.let { asked.setDataAndType(Uri.parse("content://$packageName/file"), it) }
            val page = context.packageManager.resolveActivity(asked, PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo ?: continue
            val filter = IntentFilter(what.action).apply {
                addCategory(Intent.CATEGORY_DEFAULT)
                what.type?.let {
                    addDataType(it)
                    addDataScheme("content")
                    addDataScheme("file")
                }
            }
            dpm.addPersistentPreferredActivity(admin, filter, ComponentName(page.packageName, page.name))
        }
    }

    override fun setUsbDebugging(active: Boolean) {
        val value = if (active) "1" else "0"
        dpm.setGlobalSetting(admin, Settings.Global.ADB_ENABLED, value)
        try {
            Settings.Global.putString(context.contentResolver, Settings.Global.DEVELOPMENT_SETTINGS_ENABLED, value)
        } catch (_: SecurityException) {
            // A tablet set up with a QR code has no right for this one. It only shows the page of the options.
        }
    }

    override fun reboot() = dpm.reboot(admin)

    @Suppress("DEPRECATION") // the only way without erasing the tablet
    override fun giveUpOwnership() = dpm.clearDeviceOwnerApp(context.packageName)

    private companion object {
        /** No ordinary rights: Android keeps them as an app-op. */
        val OPS = mapOf(
            Manifest.permission.MANAGE_MEDIA to "android:manage_media",
            Manifest.permission.MANAGE_EXTERNAL_STORAGE to "android:manage_external_storage",
        )

        /** `Settings.Secure.QS_TILES`, not part of the SDK. */
        private const val QUICK_TILES = "sysui_qs_tiles"
        const val VPN_TIMEOUT_MS = 15_000L
        const val HOLDS_MS = 1_500L

        /** The name is not part of the public API. */
        const val MAGNIFICATION = "accessibility_display_magnification_enabled"
        const val MAX_NETWORKS = 64
        val HEX_KEY = Regex("[0-9A-Fa-f]{64}")
        val SERVICE: String =
            ComponentName(io.github.wi_wissen.goldfish.BuildConfig.APPLICATION_ID, GuppyAccessibilityService::class.java.name)
                .flattenToString()
    }
}
