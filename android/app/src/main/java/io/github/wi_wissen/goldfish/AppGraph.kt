package io.github.wi_wissen.goldfish

import android.Manifest
import android.app.AppOpsManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Environment
import android.os.SystemClock
import android.os.UserManager
import android.provider.Settings
import android.util.Log
import io.github.wi_wissen.goldfish.admin.AndroidDeviceControl
import io.github.wi_wissen.goldfish.admin.DeviceControl
import io.github.wi_wissen.goldfish.admin.PolicyManager
import io.github.wi_wissen.goldfish.apps.AndroidPackages
import io.github.wi_wissen.goldfish.apps.AppCatalog
import io.github.wi_wissen.goldfish.apps.AppUpdater
import io.github.wi_wissen.goldfish.apps.HttpDownloads
import io.github.wi_wissen.goldfish.apps.NetworkWait
import io.github.wi_wissen.goldfish.capture.GuppyAccessibilityService
import io.github.wi_wissen.goldfish.capture.ScreenCapture
import io.github.wi_wissen.goldfish.devicetest.DeviceTest
import io.github.wi_wissen.goldfish.kiosk.KioskController
import io.github.wi_wissen.goldfish.reset.ResetController
import io.github.wi_wissen.goldfish.reset.ResetRunner
import io.github.wi_wissen.goldfish.reset.ResetState
import io.github.wi_wissen.goldfish.reset.ResetSteps
import io.github.wi_wissen.goldfish.reset.SharedStorage
import io.github.wi_wissen.goldfish.setup.FinishReceiver
import io.github.wi_wissen.goldfish.setup.SetupFinisher
import io.github.wi_wissen.goldfish.setup.SetupProvider
import io.github.wi_wissen.goldfish.setup.SetupRights
import io.github.wi_wissen.goldfish.setup.SetupStore
import io.github.wi_wissen.goldfish.setup.qr.QrSetupFlow
import io.github.wi_wissen.goldfish.store.AdminAuth
import io.github.wi_wissen.goldfish.store.AesGcmBox
import io.github.wi_wissen.goldfish.store.ConfigEditor
import io.github.wi_wissen.goldfish.store.ConfigStore
import io.github.wi_wissen.goldfish.store.LocalState
import io.github.wi_wissen.goldfish.store.SecretBox
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

/** Builds the parts of the app once per process and connects them. */
class AppGraph(
    val context: Context,
    val control: DeviceControl = AndroidDeviceControl(context),
    private val box: SecretBox = AesGcmBox.androidKeystore("guppy"),
) {
    val scope = CoroutineScope(
        SupervisorJob() + Dispatchers.Default + CoroutineExceptionHandler { _, e ->
            Log.e(TAG, "background work failed: ${e.javaClass.simpleName}")
        },
    )
    val state = LocalState(context)
    val config = ConfigStore(File(context.filesDir, "config"), box)
    val editor = ConfigEditor(config)
    val setupStore = SetupStore(File(context.filesDir, "setup"), box)
    val finisher = SetupFinisher(setupStore, config, state, ::rights)
    val auth = AdminAuth(state, config::passwordHash)
    val policies = PolicyManager(control, state, box, context.packageName, ::bootCount)
    val catalog = AppCatalog(context)
    val kiosk = KioskController(control, state, context.packageName, ::bootCount, SystemClock::elapsedRealtime, scope) {
        catalog.isInstalled(it)
    }

    private val resetSteps = ResetSteps(
        control = control,
        settings = config::settings,
        wallpaper = { config.wallpaper.takeIf(File::isFile) },
        alsoEmptied = catalog::emptiedPackages,
        storage = SharedStorage(Environment.getExternalStorageDirectory()) {
            Environment.getExternalStorageState() == Environment.MEDIA_MOUNTED && Environment.isExternalStorageManager()
        },
        removeScreenLock = policies::removeScreenLock,
        ownPackage = context.packageName,
    )
    val reset = ResetController(
        scope = scope,
        state = state,
        runner = ResetRunner(resetSteps.all()),
        bootCount = ::bootCount,
        prepare = {
            kiosk.endTemporary()
            kiosk.setScreenLocked(false)
            showHome()
        },
    )
    val packages = AndroidPackages(context, policies)
    val updater = AppUpdater(
        packages = packages,
        downloads = HttpDownloads(),
        network = NetworkWait(context),
        cache = File(context.cacheDir, "apk"),
        settings = config::settings,
        ownPackage = context.packageName,
        ownVersion = BuildConfig.VERSION_CODE.toLong(),
        updateBase = BuildConfig.UPDATE_BASE,
    )
    val capture = ScreenCapture(context)
    val deviceTest = DeviceTest(context, this)

    private val started = AtomicBoolean(false)

    fun onProcessStart() {
        // The cover and the lock page must not be left, so both change what Android allows.
        scope.launch {
            reset.status.map { it is ResetState.Running }.distinctUntilChanged().collect(kiosk::setCovered)
        }
        onUnlocked()
    }

    /** Once per process, as soon as the configuration is readable. Called from every entry point. */
    fun onUnlocked() {
        if (!context.getSystemService(UserManager::class.java).isUserUnlocked) return
        if (!state.finished) return
        reset.ensureBootReset()
        if (!started.compareAndSet(false, true)) return
        scope.launch {
            val afterSetup = state.policiesPending
            applySettings()
            state.policiesPending = false
            updater.runAtStart(immediately = afterSetup)
        }
    }

    /** The protections and the kiosk as the configuration wants them. */
    fun applySettings() {
        val settings = config.settings() ?: return
        policies.apply(settings)
        BuildHooks.onUsbLocked(this)
        kiosk.setPermanent(settings.android.kiosk)
    }

    /** The accepted finish of the setup: rules, reset, and USB debugging off as the last step. */
    fun afterSetup() {
        started.set(true)
        setSetupOpen(false)
        scope.launch {
            val settings = config.settings() ?: return@launch
            policies.apply(settings, lockUsb = false) // from here on this app is the home screen
            showHome()
            kiosk.setPermanent(settings.android.kiosk)
            reset.start()
            delay(USB_LOCK_DELAY_MS) // the installer still has to read the answer
            policies.lockUsb()
            BuildHooks.onUsbLocked(this@AppGraph)
            state.policiesPending = false
            updater.runAtStart(immediately = true)
        }
    }

    /**
     * The setup with a QR code has a store of its own. ADB gives two of the rights, so this way they may be
     * missing: no screen pictures and no remote control then.
     */
    fun qrSetup(sealed: String): QrSetupFlow {
        val staged = SetupStore(File(context.filesDir, "setup-qr"), box)
        val finisher = SetupFinisher(staged, config, state, { rights().copy(projectMedia = true, secureSettings = true) })
        return QrSetupFlow(sealed, staged, finisher, Environment::isExternalStorageManager, ::afterQrSetup)
    }

    /**
     * Android's assistant is still in front. The reset and the apps follow in [onUnlocked], when it has ended and
     * the start screen appears.
     */
    private fun afterQrSetup() {
        setSetupOpen(false)
        applySettings()
    }

    /** "Aus der Verwaltung entfernen": the tablet becomes an ordinary one, the app forgets everything. */
    fun removeManagement() {
        kiosk.stop()
        policies.removeManagement()
        config.clear()
        setupStore.clear()
        state.clear()
        setSetupOpen(true)
        started.set(false)
    }

    private fun setSetupOpen(open: Boolean) {
        val wanted = if (open) {
            PackageManager.COMPONENT_ENABLED_STATE_DEFAULT
        } else {
            PackageManager.COMPONENT_ENABLED_STATE_DISABLED
        }
        listOf(SetupProvider::class.java, FinishReceiver::class.java).forEach {
            context.packageManager.setComponentEnabledSetting(
                ComponentName(context, it),
                wanted,
                PackageManager.DONT_KILL_APP,
            )
        }
    }

    fun rights(): SetupRights {
        val ops = context.getSystemService(AppOpsManager::class.java)
        return SetupRights(
            deviceOwner = control.isDeviceOwner,
            projectMedia = ops.unsafeCheckOpNoThrow(
                "android:project_media",
                android.os.Process.myUid(),
                context.packageName,
            ) == AppOpsManager.MODE_ALLOWED,
            allFiles = Environment.isExternalStorageManager(),
            secureSettings = context.checkSelfPermission(Manifest.permission.WRITE_SECURE_SETTINGS) ==
                PackageManager.PERMISSION_GRANTED,
        )
    }

    /** Counts the starts of the tablet since its last factory reset. */
    fun bootCount(): Int = Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT, 0)

    /**
     * The same way as the home key: only then is it the same start screen. Named directly, Android would open a
     * second one in a task of its own. A device owner may do this from the background.
     */
    fun showHome() {
        context.startActivity(
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }

    /**
     * The lock page is a page of the home screen, so the home key leads to it and not past it. When it
     * goes, the app from before comes back.
     */
    fun setScreenLocked(locked: Boolean) {
        val before = kiosk.screen.value.held
        if (locked && !before) appBefore = GuppyAccessibilityService.instance.value?.appInFront()
        kiosk.setScreenLocked(locked)
        if (locked) showHome()
    }

    private var appBefore: String? = null

    /** Called by the home screen as soon as nothing holds the pupil there any more. */
    fun returnToApp() {
        val app = appBefore ?: return
        appBefore = null
        if (app != context.packageName) catalog.open(app)
    }

    companion object {
        const val TAG = "Guppy"
        private const val USB_LOCK_DELAY_MS = 3_000L
    }
}
