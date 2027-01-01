package io.github.wi_wissen.goldfish

import android.Manifest
import android.app.ActivityManager
import android.app.ActivityOptions
import android.app.AlarmManager
import android.app.Application
import android.app.KeyguardManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.net.ConnectivityManager
import android.os.Build
import android.os.Environment
import android.os.PowerManager
import android.os.Process
import android.os.SystemClock
import android.os.UserManager
import android.provider.Settings
import android.util.Log
import android.view.Display
import android.widget.Toast
import io.github.wi_wissen.goldfish.accounts.Account
import io.github.wi_wissen.goldfish.accounts.AccountControl
import io.github.wi_wissen.goldfish.accounts.Accounts
import io.github.wi_wissen.goldfish.accounts.AndroidAccounts
import io.github.wi_wissen.goldfish.accounts.OwnAccount
import io.github.wi_wissen.goldfish.admin.AdminNotice
import io.github.wi_wissen.goldfish.admin.AndroidBar
import io.github.wi_wissen.goldfish.admin.AndroidDeviceControl
import io.github.wi_wissen.goldfish.admin.AppSettings
import io.github.wi_wissen.goldfish.admin.DeviceControl
import io.github.wi_wissen.goldfish.admin.KeptSettings
import io.github.wi_wissen.goldfish.admin.OwnRight
import io.github.wi_wissen.goldfish.admin.PermissionPages
import io.github.wi_wissen.goldfish.admin.PolicyManager
import io.github.wi_wissen.goldfish.admin.Radios
import io.github.wi_wissen.goldfish.admin.Rights
import io.github.wi_wissen.goldfish.admin.SchoolBrowser
import io.github.wi_wissen.goldfish.admin.SettingsGuard
import io.github.wi_wissen.goldfish.admin.SettingsWatch
import io.github.wi_wissen.goldfish.admin.StandardAppRules
import io.github.wi_wissen.goldfish.admin.StuckApp
import io.github.wi_wissen.goldfish.admin.SystemPages
import io.github.wi_wissen.goldfish.admin.named
import io.github.wi_wissen.goldfish.apps.AndroidPackages
import io.github.wi_wissen.goldfish.apps.AppArchive
import io.github.wi_wissen.goldfish.apps.AppCatalog
import io.github.wi_wissen.goldfish.apps.AppResult
import io.github.wi_wissen.goldfish.apps.AppUpdater
import io.github.wi_wissen.goldfish.apps.DeviceTraits
import io.github.wi_wissen.goldfish.apps.DroppedApps
import io.github.wi_wissen.goldfish.apps.HandInstall
import io.github.wi_wissen.goldfish.apps.HttpDownloads
import io.github.wi_wissen.goldfish.apps.NetworkWait
import io.github.wi_wissen.goldfish.apps.NightlyLook
import io.github.wi_wissen.goldfish.apps.SchoolDownloads
import io.github.wi_wissen.goldfish.apps.Shortcuts
import io.github.wi_wissen.goldfish.apps.StandardApps
import io.github.wi_wissen.goldfish.capture.GuppyAccessibilityService
import io.github.wi_wissen.goldfish.capture.Monitors
import io.github.wi_wissen.goldfish.capture.ScreenCapture
import io.github.wi_wissen.goldfish.bar.TopPanel
import io.github.wi_wissen.goldfish.classroom.Blocks
import io.github.wi_wissen.goldfish.classroom.ClassroomNetwork
import io.github.wi_wissen.goldfish.classroom.Overlays
import io.github.wi_wissen.goldfish.classroom.PupilController
import io.github.wi_wissen.goldfish.classroom.TabletCertificate
import io.github.wi_wissen.goldfish.classroom.TeacherController
import io.github.wi_wissen.goldfish.config.ClassroomConfig
import io.github.wi_wissen.goldfish.config.ConfigFile
import io.github.wi_wissen.goldfish.config.DeviceRole
import io.github.wi_wissen.goldfish.config.Versions
import io.github.wi_wissen.goldfish.controls.DeviceControls
import io.github.wi_wissen.goldfish.devicetest.DeviceTest
import io.github.wi_wissen.goldfish.drives.DriveFactory
import io.github.wi_wissen.goldfish.files.FileApp
import io.github.wi_wissen.goldfish.files.FilesController
import io.github.wi_wissen.goldfish.kiosk.FileGuard
import io.github.wi_wissen.goldfish.kiosk.KioskController
import io.github.wi_wissen.goldfish.kiosk.Pin
import io.github.wi_wissen.goldfish.kiosk.keepPupilHeld
import io.github.wi_wissen.goldfish.localsend.LocalSendNamer
import io.github.wi_wissen.goldfish.look.LookController
import io.github.wi_wissen.goldfish.look.ReadingAids
import io.github.wi_wissen.goldfish.network.SchoolSockets
import io.github.wi_wissen.goldfish.notices.NoticeListener
import io.github.wi_wissen.goldfish.notices.NoticeSound
import io.github.wi_wissen.goldfish.notices.Notices
import io.github.wi_wissen.goldfish.projector.OnePage
import io.github.wi_wissen.goldfish.projector.PageReceiver
import io.github.wi_wissen.goldfish.projector.Projector
import io.github.wi_wissen.goldfish.reset.FirstReset
import io.github.wi_wissen.goldfish.reset.MediaList
import io.github.wi_wissen.goldfish.reset.NewDay
import io.github.wi_wissen.goldfish.reset.NewDayReceiver
import io.github.wi_wissen.goldfish.reset.OwnPages
import io.github.wi_wissen.goldfish.reset.ResetController
import io.github.wi_wissen.goldfish.reset.ResetRunner
import io.github.wi_wissen.goldfish.reset.ResetState
import io.github.wi_wissen.goldfish.reset.ResetSteps
import io.github.wi_wissen.goldfish.reset.SharedStorage
import io.github.wi_wissen.goldfish.server.Connections
import io.github.wi_wissen.goldfish.server.ServerController
import io.github.wi_wissen.goldfish.setup.FinishReceiver
import io.github.wi_wissen.goldfish.setup.GuidedSwitch
import io.github.wi_wissen.goldfish.setup.SetupFinisher
import io.github.wi_wissen.goldfish.setup.SetupProvider
import io.github.wi_wissen.goldfish.setup.SetupRights
import io.github.wi_wissen.goldfish.setup.SetupStore
import io.github.wi_wissen.goldfish.setup.Station
import io.github.wi_wissen.goldfish.setup.qr.QrSetupFlow
import io.github.wi_wissen.goldfish.store.AdminAuth
import io.github.wi_wissen.goldfish.store.AesGcmBox
import io.github.wi_wissen.goldfish.store.ConfigEditor
import io.github.wi_wissen.goldfish.store.ConfigStore
import io.github.wi_wissen.goldfish.store.LocalState
import io.github.wi_wissen.goldfish.store.SecretBox
import io.github.wi_wissen.goldfish.updates.AndroidUpdates
import io.github.wi_wissen.goldfish.updates.SupportDates
import io.github.wi_wissen.goldfish.webapp.SiteIcons
import io.github.wi_wissen.goldfish.webapp.StartPage
import io.github.wi_wissen.goldfish.webapp.StartPages
import io.github.wi_wissen.goldfish.webapp.WebAppWindows
import java.io.File
import java.time.ZoneId
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.random.Random
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull

/** Builds the parts of the app once per process and connects them. */
class AppGraph(
    val context: Context,
    val control: DeviceControl = AndroidDeviceControl(context),
    private val box: SecretBox = AesGcmBox.androidKeystore("guppy"),
    drives: DriveFactory? = null,
    /** 0: any free one, so that tests do not wait for each other. */
    val classroomPort: Int = ClassroomNetwork.PORT,
    accountControl: AccountControl = AndroidAccounts(context),
) {
    val scope = CoroutineScope(
        SupervisorJob() + Dispatchers.Default + CoroutineExceptionHandler { _, e ->
            Log.e(TAG, "background work failed: ${e.javaClass.simpleName}")
            BuildHooks.onFailure(e)
        },
    )
    val state = LocalState(context)
    val config = ConfigStore(File(context.filesDir, "config"), box)
    val editor = ConfigEditor(config)
    val setupStore = SetupStore(File(context.filesDir, "setup"), box)
    private val qrStore = SetupStore(File(context.filesDir, "setup-qr"), box)
    val finisher = SetupFinisher(setupStore, config, state, ::rights, showsName = { state.station })
    val accounts = Accounts(accountControl, config, state, ::bootCount)
    val ownAccount: OwnAccount = OwnAccount(accountControl, control, config, state) { onAccountSettings() }
    val auth = AdminAuth(state, config::passwordHash, ::bootCount, SystemClock::elapsedRealtime)
    val policies = PolicyManager(control, state, box, context.packageName, ::bootCount) { rights.teacher.value }
    val catalog = AppCatalog(context, ::fileAppBehind, { stuckApp.onOpened(it) }) { config.settings()?.android?.named.orEmpty() }
    val shortcuts = Shortcuts(context)
    val kiosk: KioskController = KioskController(
        control, state, context.packageName, ::bootCount, SystemClock::elapsedRealtime, scope,
        companions = { setOfNotNull(fileAppBehind()) },
    ) {
        if (StartPages.isAddress(it)) isSchoolPage(it) else catalog.isInstalled(it)
    }

    val fileApp = FileApp(context)
    val fileGuard = FileGuard(
        control, context.packageName, { fileApp.packageName }, { fileApp.pictureChoosers() },
    ) { fileApp.givers() - FileApp.MEDIA_STORAGE + StandardApps.packages }
    private var guarding: Job? = null

    /** Android's file app, if "Meine Dateien" is there to open it. */
    private fun fileAppBehind(): String? = if (files.services.isEmpty()) null else fileApp.packageName

    /** Only then the kiosk can open it. */
    fun isSchoolPage(address: String): Boolean = config.settings()?.let { StartPages.inKiosk(StartPages.of(it), setOf(address)).isNotEmpty() } ?: false

    val controls = DeviceControls(context, control)

    private val kept = KeptSettings(control, state)

    /** After the reset that begins it. A further account of the tablet stays as Android has it. */
    private fun isSession() = state.finished && state.lastResetBoot == bootCount() && !ownAccount.isHere && !accounts.away.value

    val androidBar = AndroidBar(control, ::isSession)
    val settingsGuard = SettingsGuard(control, catalog::settingsPackage, androidBar, kept) { isSession() && isPupil() }

    /** What only a person can switch on and is not on. The tablet works without it. */
    fun missingSwitches(): List<GuidedSwitch> = GuidedSwitch.entries.filterNot(::isOn)

    /** It was on and is lost. Whoever never switched it on is not reminded. */
    fun isLost(switch: GuidedSwitch): Boolean = switch.id in state.switchesSeen && !isOn(switch)

    private fun rememberSwitches() {
        val on = GuidedSwitch.entries.filter(::isOn).map { it.id }
        if (!state.switchesSeen.containsAll(on)) state.switchesSeen += on
    }

    private val listens = AtomicBoolean(false)

    /** Many tablets are scanned first and plugged in much later. */
    fun listenForPower() {
        if (!station.isWaiting || listens.getAndSet(true)) return
        context.registerReceiver(
            object : BroadcastReceiver() {
                override fun onReceive(context: Context, intent: Intent) = station.open()
            },
            IntentFilter(Intent.ACTION_POWER_CONNECTED),
        )
    }

    val station = Station(scope, control, setupStore, state, ::bootCount, SystemClock::elapsedRealtime)
    private val naming = MutableStateFlow(state.nameToShow)

    /** After a setup the home screen shows how this tablet is called, until somebody has seen it. */
    val nameToShow: StateFlow<Boolean> = naming.asStateFlow()

    fun nameSeen() {
        state.nameToShow = false
        naming.value = false
        applyKiosk()
    }

    /** The switch, not the service behind it: that may be away for a moment. */
    private fun isOn(switch: GuidedSwitch) = when (switch) {
        GuidedSwitch.REMOTE_CONTROL -> control.isAccessibilityEnabled()
        GuidedSwitch.NOTIFICATIONS -> NoticeListener.isAccessGranted(context)
    }

    /** Over USB Guppy may switch the first one on itself, the installer the other. Waits for them and returns those that stay off. */
    fun turnOnSwitches(): List<GuidedSwitch> {
        try {
            control.enableAccessibility()
        } catch (e: RuntimeException) {
            Log.w(TAG, "accessibility not switched on: ${e.javaClass.simpleName}")
        }
        val end = SystemClock.elapsedRealtime() + SWITCH_WAIT_MS
        while (!GuidedSwitch.entries.all(::isOn) && SystemClock.elapsedRealtime() < end) Thread.sleep(100)
        return GuidedSwitch.entries.filterNot(::isOn)
    }

    /** Its only app would open above the name of the tablet. */
    @Synchronized
    private fun applyKiosk() {
        kiosk.setPermanent(config.settings()?.android?.kiosk.takeUnless { state.nameToShow })
    }

    val permissionPages = PermissionPages.of(context)
    val systemPages = SystemPages(catalog::isPartOfAndroid, catalog::isOffered, catalog::aids)

    /** What keeps pupils from being shut out of Android's settings completely, in short technical words. */
    fun settingsGaps(): List<String> = buildList {
        if (GuppyAccessibilityService.instance.value != null) {
            addAll(permissionPages.missing())
        } else if (SettingsWatch.isNeeded() && !control.holds(OwnRight.PAGE_IN_FRONT)) {
            add("page in front")
        }
    }

    /** Not the one page that is open for a teacher, and not Android's "not allowed", only a notice above the app in use. */
    private fun isSettingsPage(app: String, page: String) =
        if (app == catalog.settingsPackage()) !projectorPage.belongs(page) && AdminNotice().judge(page) == AdminNotice.Page.SETTINGS else systemPages.isSetting(app, page)

    val stuckApp = StuckApp()

    /** After every time Guppy has led away from the settings. */
    fun onLedAway() {
        val app = stuckApp.onLedAway() ?: return
        scope.launch {
            // The start screen has to be there first: on a slow tablet it would else come over the app that has just started.
            ownPages.isOneInFront(StuckApp.CLOSING_MS)
            delay(AFTER_HOME_MS)
            // Once more if the start screen has come over it all the same.
            repeat(2) { time ->
                val screen = kiosk.screen.value
                if (screen.held || screen.covered || reset.status.value !is ResetState.Idle) return@launch
                if (time > 0 && !ownPages.isOneNow) return@launch
                Log.i(TAG, "a page of the settings lay in the window of an app, it starts anew")
                stuckApp.onStartedAnew()
                catalog.open(app, anew = true)
                delay(STARTED_MS)
            }
        }
    }

    private var toldAt = 0L

    private fun sendAway() {
        if (stuckApp.isStartingAnew) return // it is called again if the page stays
        focusHome()
        onLedAway()
        val now = SystemClock.elapsedRealtime()
        if (now - toldAt > TOLD_MS) Toast.makeText(context, R.string.settings_closed, Toast.LENGTH_LONG).show()
        toldAt = now
    }

    /** On a pupil tablet nobody can switch the Wi-Fi on, so it must not stay off. */
    private fun keepWifiOn() {
        if (!settingsGuard.isClosed) return
        try {
            control.turnOnWifi()
        } catch (e: RuntimeException) {
            Log.w(TAG, "Wi-Fi not switched on: ${e.javaClass.simpleName}")
        }
    }

    val rights = Rights(
        role = { config.settings()?.device?.role },
        isScreenLockSet = { control.isScreenLockSet },
        school = { config.model(ConfigFile.CLASSROOM) as? ClassroomConfig },
        signedIn = { school -> server.teacherPass.value?.permission(school) },
    )

    private fun isPupil() = !ownAccount.isHere && config.settings()?.device?.role == DeviceRole.PUPIL

    private var settingsTimer: Job? = null

    @Volatile
    var adminInFront = false

    /** The start screen is in front: what an admin or the choice of a projector has opened closes again. */
    suspend fun closeSettings() {
        projectorPage.onHome()
        settingsGuard.close()
    }

    /** Only with the main password. Somebody may lay the tablet aside while the settings are open. Until then the start screen closes them. */
    @Synchronized
    fun openSettingsForAdmin() {
        if (settingsGuard.isClosed) kept.restore() // not what a pupil has left
        settingsGuard.open()
        settingsTimer?.cancel()
        settingsTimer = scope.launch {
            delay(SettingsGuard.OPEN_MINUTES * 60_000L)
            if (settingsGuard.isClosed) return@launch
            settingsGuard.close()
            if (settingsGuard.isClosed && !adminInFront) showHome()
        }
    }

    val aids = ReadingAids(control, scope)

    fun removePupilsScreenLock() {
        if (state.finished && isPupil() && control.isScreenLockSet) policies.removeScreenLock()
    }

    val appSettings = AppSettings(control, state, { config.settings()?.android?.apps.orEmpty() }, catalog::isInstalled) {
        context.getString(R.string.browser_bookmarks) to config.settings()?.desktop?.bookmarks.orEmpty()
    }
    private val browser = SchoolBrowser(
        control, state, ::browserRules, catalog::isInstalled, catalog::browsers,
        mayHide = ::isNobodyThere,
    )
    private val standardApps = StandardAppRules(control, ::standardRules, catalog::isInstalled) { it.signer in packages.installed(it.packageName)?.signers.orEmpty() }
    val blocks = Blocks(control, state, ::bootCount, appSettings, catalog::onTheWeb, context.packageName, scope)

    val windows = WebAppWindows(context)
    val icons = SiteIcons(context, NetworkWait(context))

    val notices = Notices(kiosk.screen, androidBar.isClosed, scope, { stuckApp.onOpened(it) }) { scope.launch { NoticeSound.play() } }

    /** Whether this session has read that LocalSend must stay open. */
    val localSendTold = AtomicBoolean(false)

    /** Under which name others see this tablet in LocalSend. */
    val localSend = LocalSendNamer(
        object : LocalSendNamer.Memory {
            override var given by state::localSendName
        },
    ) { config.settings()?.device?.name?.let { LocalSendNamer.nameOf(it, files.session.value?.user ?: server.teacherPass.value?.user) } }

    /** Nothing an app has told one person stays for the next. */
    fun forgetNotices() {
        localSendTold.set(false)
        localSend.forget()
        NoticeListener.instance.value?.removeAll()
        notices.clear()
    }

    /** Also for apps that were installed a moment ago. */
    private fun applyNotifications() {
        val settings = config.settings() ?: return
        policies.applyNotifications(settings, catalog.allApps(), catalog.clocks(), notWithout = setOf(StandardApps.MUSIC_PLAYER))
        if (notices.follow(settings)) NoticeListener.instance.value?.reload()
    }

    private val resetSteps = ResetSteps(
        control = control,
        settings = config::settings,
        wallpaper = { look.resetWallpaper() },
        alsoEmptied = { catalog.emptiedPackages() + catalog.keyboards() },
        storage = SharedStorage(Environment.getExternalStorageDirectory()) {
            Environment.getExternalStorageState() == Environment.MEDIA_MOUNTED && Environment.isExternalStorageManager()
        },
        forgetWebApps = windows::forget,
        // A teacher tablet keeps the lock of the school.
        removeScreenLock = { !isPupil() || policies.removeScreenLock() },
        ownPackage = context.packageName,
        forgetDeleted = MediaList(context)::forgetDeleted,
        wakeKeyboard = {
            if (catalog.keyboards().isNotEmpty() && catalog.showsKeyboard()) {
                keyboardAwake.value = false
                withTimeoutOrNull(KEYBOARD_WAIT_MS) { keyboardAwake.first { it } } ?: onKeyboardWoken(came = false) // no home screen
            }
        },
    )
    val pin = Pin()

    /** False while the cover of the reset has to open the keyboard once. */
    val keyboardAwake = MutableStateFlow(true)

    fun onKeyboardWoken(came: Boolean) {
        if (!came) Log.w(TAG, "the emptied keyboard has not come up")
        keyboardAwake.value = true
    }

    /** The tablet was emptied. The start screen begins the new session, even if it opens only after the reset. */
    val newSession = MutableStateFlow(false)
    private val power = context.getSystemService(PowerManager::class.java)
    private val newDay = NewDay(state, ::bootCount, System::currentTimeMillis, SystemClock::elapsedRealtime)
    val reset: ResetController = ResetController(
        scope = scope,
        state = state,
        runner = ResetRunner(resetSteps.all()),
        bootCount = ::bootCount,
        isAllowed = { !ownAccount.isHere },
        mayTryAgain = { repair.value == Repair.NONE },
        restartApp = { Process.killProcess(Process.myPid()) },
        prepare = {
            // The lock page and the kiosk of a teacher stay: otherwise a reset would be the way out.
            showHome() // covers everything, then there is time for the last files
            projectorPage.end()
            projector.disconnect() // or the next person is on it; the files may take half a minute
            files.leave()
            forgetBefore()
            browser.showListed()
            forgetNotices()
            look.forgetAll()
            teacher.end() // the next one opens the classroom anew
            aids.reset()
            if (isPupil()) kept.restore()
            controls.forget()
            kiosk.forgetOpened()
            droppedApps.remove()
            // Behind the cover, so that nobody loses an app they are using.
            browser.apply(covered = true)
        },
        afterwards = {
            accounts.offer()
            newSession.value = true
            newDay.begin(power.isInteractive)
            settingsGuard.close()
            // The service leads away from a page that opens. One that was opened during the start is there already.
            if (settingsGuard.leadsAway && GuppyAccessibilityService.instance.value?.appInFront() == catalog.settingsPackage()) showHome()
            keepWifiOn()
        },
    )
    val packages = AndroidPackages(context, policies)
    private val droppedApps = DroppedApps(
        packages = packages,
        config = { config.settings()?.android },
        kiosk = { kiosk.screen.value.kiosk.orEmpty() },
        ownPackage = context.packageName,
        byHand = { state.handInstalled },
    )
    private val archive = AppArchive(
        context.resources.configuration.let { now ->
            val own = (0 until now.locales.size()).map { now.locales[it].language }
            DeviceTraits(Build.VERSION.SDK_INT, Build.SUPPORTED_ABIS.toList(), now.densityDpi, own.toSet() + "de" + "en")
        },
    )
    val handInstall = HandInstall(
        packages, archive,
        folder = File(context.cacheDir, "by-hand"),
        ownPackage = context.packageName,
        listed = { config.settings()?.android?.apps.orEmpty() },
        label = { apk ->
            context.packageManager.getPackageArchiveInfo(apk.path, 0)?.applicationInfo?.let {
                it.sourceDir = apk.path
                it.publicSourceDir = apk.path
                it.loadLabel(context.packageManager).toString()
            }
        },
        remember = { state.handInstalled += it },
        onInstalled = ::afterInstallation,
    )
    private val downloads = SchoolDownloads(HttpDownloads(), look = { server.appSources() })
    val updater = AppUpdater(
        packages = packages,
        downloads = downloads,
        network = NetworkWait(context),
        cache = File(context.cacheDir, "apk"),
        settings = config::settings,
        ownPackage = context.packageName,
        ownVersion = checkNotNull(packages.installed(context.packageName)).versionCode,
        updateBase = BuildConfig.UPDATE_BASE,
        channel = { server.channel },
        onInstalled = ::afterInstallation,
        school = downloads,
        archive = archive,
        mine = { it.packageName !in StandardApps.large },
    )

    /** Loads for a long time, so nothing waits for it: neither the other apps nor a reset. */
    val largeUpdater = SchoolDownloads(HttpDownloads(), look = { server.appSources() }).let { own ->
        AppUpdater(
            packages = packages,
            downloads = own,
            network = NetworkWait(context),
            cache = File(context.cacheDir, "apk-large"),
            settings = config::settings,
            ownPackage = context.packageName,
            ownVersion = 0,
            updateBase = "",
            onInstalled = ::afterInstallation,
            school = own,
            archive = archive,
            mine = { it.packageName in StandardApps.large },
            updatesItself = false,
            mayInstall = { reset.status.first { it is ResetState.Idle } },
        )
    }
    private val ownPages = OwnPages()
    val isOwnPageInFront: Boolean get() = ownPages.isOneNow

    /** Another app is in front, and somebody can see it. A window of a website counts as one. */
    internal suspend fun isAppInUse(): Boolean = power.isInteractive && !ownPages.isOneInFront() &&
        !context.getSystemService(KeyguardManager::class.java).isKeyguardLocked
    val nightlyLook = NightlyLook(context, state)

    /** Updates of Android itself. */
    val androidUpdates = AndroidUpdates(control, state, ::bootCount, SystemClock::elapsedRealtime, later = { ms, action -> scope.launch { delay(ms); action() } })
    /** "Android wird aktualisiert" */
    val updateNotice = MutableStateFlow(false)

    /** What Guppy and Android are, and what is waiting for them. */
    val versions: Flow<Versions> get() = combine(androidUpdates.update, updater.own) { _, _ -> versions() }.distinctUntilChanged()

    fun versions(): Versions = androidUpdates.update.value.let { android ->
        Versions(
            "Guppy ${BuildConfig.VERSION_NAME}", updater.own.value, Build.VERSION.RELEASE, Versions.date(Build.VERSION.SECURITY_PATCH),
            android.progress, android.waitingSince?.atZone(ZoneId.systemDefault())?.toLocalDate(), SupportDates.endOf(Build.VERSION.SDK_INT),
        )
    }

    /** Both, Guppy and Android, because somebody wants it now. */
    fun updateNow() {
        // First: a new version of this app ends this one.
        if (androidUpdates.installNow(byPerson = true)) scope.launch {
            updateNotice.value = true
            delay(NOTICE_MS)
            updateNotice.value = false
        }
        scope.launch { updater.run() }
    }

    private var lastSearch = -SEARCH_EVERY_MS

    /**
     * "Nach Updates suchen", for everybody as on Goldfish OS. Only Guppy can search at once. What Android has found is installed
     * at night all the same. Not in a lesson: a new version of this app would end what the teacher has set.
     */
    fun searchForUpdates() {
        androidUpdates.look()
        val now = SystemClock.elapsedRealtime()
        if (isInLesson() || now - lastSearch < SEARCH_EVERY_MS) return
        lastSearch = now
        scope.launch { updater.run() }
    }

    /** A teacher is connected, or has locked this tablet or its apps. */
    fun isInLesson(): Boolean = pupil.service.value?.state?.value?.connected == true ||
        kiosk.screen.value.let { it.kioskUntil != null || it.screenLocked || it.showing }

    /** Android has news about its updates: the school server hears of it, but not from all tablets at once. */
    fun onAndroidUpdate() {
        androidUpdates.look()
        if (state.finished && server.isUsed) scope.launch {
            delay(Random.nextLong(SERVER_WAIT_MS))
            server.run()
        }
    }
    val firstReset = FirstReset(
        state,
        listed = { config.settings()?.android?.apps.orEmpty().map { it.packageName } - StandardApps.large },
        isInstalled = { packages.installed(it) != null },
        updates = updater.status,
        isSettingUp = nameToShow,
        isUnused = {
            largeAppAtRest()
            reset.status.first { it is ResetState.Idle }
            // In a kiosk something may have opened by itself, and nobody can say whether a person is at it.
            kiosk.screen.value.kiosk == null && !state.hasOwner && files.session.value == null && server.teacherPass.value == null &&
                !isAppInUse()
        },
        reset = { reset.start() },
    )

    /** An app has just come, at a start, at night, or because a teacher or an admin wanted it. */
    internal fun afterInstallation() {
        appSettings.apply()
        blocks.onInstalled()
        applyKiosk() // it may be the only one that is allowed
        applyNotifications()
        scope.launch { chooseBrowser() }
        scope.launch { prepareStandardApps() }
    }

    /** Settings of the school server first, they may change the list of apps. False: nothing could be reached. */
    suspend fun lookForNews(): Boolean {
        androidUpdates.look()
        server.run()
        updater.run()
        return updater.hasReached.also { largeUpdater.run() }
    }

    /** An app half installed cannot be emptied. Loading does no harm. */
    private suspend fun largeAppAtRest() {
        largeUpdater.status.first { AppResult.INSTALLING !in it.results.values }
    }

    /** At a start only what is missing. A new version comes at night, or when an admin looks for it. */
    private suspend fun loadLargeApps() {
        val missing = config.settings()?.android?.apps.orEmpty().any { it.packageName in StandardApps.large && packages.installed(it.packageName) == null }
        if (missing && !context.getSystemService(ConnectivityManager::class.java).isActiveNetworkMetered) largeUpdater.runAtStart(immediately = true)
    }

    val capture = ScreenCapture(context) { rights().projectMedia }
    val certificate = TabletCertificate(config)
    val pupil = PupilController(context, this)
    val overlays = Overlays(context, this)

    /** The start screen is in front and draws the bar itself, and how often something else wanted its notifications and quick settings. */
    val startBar = MutableStateFlow(false)
    val startPanel = MutableStateFlow(0)

    /** Guppy's notifications and quick settings, or away with them. False: not now. */
    fun openPanel(): Boolean {
        if (!startBar.value) return overlays.panel.value?.open(TopPanel.BOTH) == true
        startPanel.value++
        return true
    }

    private val monitors = Monitors(context, this)
    val projectorPage: OnePage = OnePage(
        scope, settingsGuard, catalog::settingsPackage,
        isTeacher = { rights.teacher.value },
        projector = flow { emitAll(projector.connected) },
        showHome = ::showHome,
        memory = object : OnePage.Memory {
            override var isOpen by state::pageOpen

            override fun wakeIn(ms: Long?) {
                val alarm = PendingIntent.getBroadcast(context, 0, Intent(context, PageReceiver::class.java), PendingIntent.FLAG_IMMUTABLE)
                if (ms == null) alarms.cancel(alarm) else alarms.setExactly(AlarmManager.ELAPSED_REALTIME_WAKEUP, SystemClock.elapsedRealtime() + ms, alarm)
            }
        },
        clock = SystemClock::elapsedRealtime,
    )
    val projector: Projector = Projector(
        context, scope, monitors.isConnected,
        mayOffer = { rights.teacher.value && !kiosk.screen.value.pinned },
        pages = projectorPage,
    )

    /** For everything that goes to a computer of the school. */
    val schoolSockets = SchoolSockets(context)
    val schoolConnections = Connections(schoolSockets, schoolSockets::lookup)
    val teacher = TeacherController(context, this)
    val server = ServerController(context, this)
    val files = drives?.let { FilesController(context, this, it) } ?: FilesController(context, this)
    val look = LookController(context, this)
    val deviceTest = DeviceTest(context, this)

    private val started = AtomicBoolean(false)

    /** The start of Guppy in a further account: only what the start screen needs. */
    private fun onAccountStart() {
        setSetupOpen(false)
        ownAccount.start()
        onUnlocked()
    }

    private fun onAccountSettings() {
        look.start()
        look.refresh()
        followPages()
    }

    /** What holds for the whole tablet, although it is meant for the shared account. */
    private fun onAway(away: Boolean) {
        val role = config.settings()?.device?.role ?: return
        if (!away) pauseService(false)
        if (away) settingsGuard.open() else settingsGuard.close()
        policies.setPupilRules(role, away)
        blocks.setAway(away)
    }

    /** The start screen is in front. In "Schule" its service is asked for again every time, in case it was refused before. */
    fun onStartScreen() {
        accounts.onFront(true) // Android says it a little later
        if (!ownAccount.isHere && state.finished) scope.launch { if (!accounts.away.value) pauseService(false) }
    }

    /** Somebody has chosen their account on the start screen. False: Android does not switch. */
    suspend fun enter(account: Account): Boolean {
        var done = false
        try {
            pupil.setAbsent(true)
            done = accounts.enter(account, ::endService)
        } finally {
            if (!done) {
                pupil.setAbsent(false)
                pauseService(false)
            }
        }
        return done
    }

    /**
     * While an accessibility service runs in the account that is left, Android 11 does not tell the password page of the
     * other one that it has the focus: no keyboard comes and no key arrives (measured, never without the service). Android 16
     * does; the versions between them were not tried.
     */
    private suspend fun endService() {
        val runs = GuppyAccessibilityService.instance
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA || runs.value == null) return
        pauseService(true)
        if (withTimeoutOrNull(SERVICE_END_MS) { runs.first { it == null } } == null) Log.w(TAG, "the accessibility service has not ended")
    }

    private fun pauseService(paused: Boolean) = try {
        control.setAccessibilityPaused(paused)
    } catch (e: RuntimeException) {
        Log.w(TAG, "accessibility service not paused or back: ${e.javaClass.simpleName}")
        Unit
    }

    private fun followFront() {
        context.registerReceiver(
            object : BroadcastReceiver() {
                override fun onReceive(context: Context, intent: Intent) = accounts.onFront(intent.action == Intent.ACTION_USER_FOREGROUND)
            },
            IntentFilter(Intent.ACTION_USER_FOREGROUND).apply { addAction(Intent.ACTION_USER_BACKGROUND) },
        )
        // This app may have died while another account was in front, and the start screen may be faster than the lines below.
        val atStart = accounts.away.value
        scope.launch {
            if (atStart) onAway(true)
            var before = atStart
            accounts.away.collect { away ->
                if (away != before) onAway(away)
                before = away
            }
        }
    }

    fun onProcessStart() {
        if (ownAccount.isHere) return onAccountStart()
        (context.applicationContext as Application).registerActivityLifecycleCallbacks(ownPages)
        followFront()
        station.appear()
        listenForPower()
        // The cover and the lock page must not be left, so both change what Android allows.
        scope.launch {
            reset.status.map { it !is ResetState.Idle }.distinctUntilChanged().collect(kiosk::setCovered)
        }
        // In the kiosk no window stays open that does not belong to it.
        scope.launch {
            kiosk.screen.map { it.kiosk }.distinctUntilChanged().collect { if (it != null) windows.close(startPages()) }
        }
        scope.launch { keepPupilHeld() }
        context.registerReceiver(
            object : BroadcastReceiver() {
                override fun onReceive(context: Context, intent: Intent) = settingsGuard.open()
            },
            IntentFilter(Intent.ACTION_SHUTDOWN),
        )
        context.registerReceiver(
            object : BroadcastReceiver() {
                override fun onReceive(context: Context, intent: Intent) {
                    if (intent.action == Intent.ACTION_SCREEN_OFF) {
                        projectorPage.leave()
                        androidUpdates.laidAside()
                    }
                    if (intent.action != Intent.ACTION_SCREEN_ON) return onDayMayHaveChanged()
                    onTaken()
                    scope.launch { keepWifiOn() }
                }
            },
            IntentFilter(Intent.ACTION_SCREEN_ON).apply {
                addAction(Intent.ACTION_SCREEN_OFF)
                addAction(Intent.ACTION_TIME_CHANGED)
                addAction(Intent.ACTION_TIMEZONE_CHANGED)
            },
        )
        waitForMidnight()
        scope.launch { GuppyAccessibilityService.instance.collect { rememberSwitches() } }
        scope.launch { NoticeListener.instance.collect { rememberSwitches() } }
        onUnlocked()
        monitors.start()
        overlays.start()
        scope.launch(Dispatchers.IO) {
            combine(settingsGuard.isLeading, GuppyAccessibilityService.instance) { leads, service -> leads && service == null }.distinctUntilChanged().collectLatest { alone ->
                if (alone && control.holds(OwnRight.PAGE_IN_FRONT)) SettingsWatch.of(context, ::isSettingsPage) { scope.launch(Dispatchers.Main) { sendAway() } }.run()
            }
        }
        Radios(context, control, scope) { settingsGuard.isClosed }.start()
        projector.start()
        scope.launch { kiosk.screen.map { it.pinned }.distinctUntilChanged().collect { if (it) projectorPage.leave() } }
        scope.launch { // the first value also puts right what a crash left
            rights.teacher.collect { teacher ->
                if (!teacher) {
                    projectorPage.leave()
                    projector.disconnect() // the next person must not be on it
                }
                if (state.finished) config.settings()?.let { policies.applyProjector(it.device.role) }
            }
        }
    }

    /**
     * "Abmelden", which the person has confirmed: waits for running transfers and then empties the tablet, on every
     * role. False: files are still open, nothing has happened, and the person can wait or [signOutAnyway]. Whoever closes
     * the page meanwhile has said that they are leaving, so then the tablet is emptied in any case.
     */
    suspend fun signOut(): Boolean {
        if (ownAccount.isHere) {
            ownAccount.leave()
            return true
        }
        reset.announce()
        val work = scope.async { files.signOut().also { if (it) reset.start() } } // at once, not when the page has time
        try {
            return work.await().also { if (!it) reset.withdraw() }
        } catch (e: CancellationException) {
            scope.launch {
                work.await()
                reset.start()
            }
            throw e
        }
    }

    /** In the scope of the app: the page goes away in the middle of it. */
    fun leaveAccount() {
        scope.launch { ownAccount.leave() }
    }

    /** "Trotzdem trennen": the person has read that files get lost. */
    fun signOutAnyway() {
        reset.announce()
        files.end()
        reset.start()
    }

    /** Somebody takes the tablet, and it was not emptied at midnight. The cover comes as fast as it can. */
    private fun onTaken() {
        if (isNewDay()) reset.start() else reset.tryAgain()
        newDay.touched()
        androidUpdates.touched()
    }

    /** Never under somebody's hands: only while the screen is off. */
    fun onDayMayHaveChanged() {
        waitForMidnight()
        if (power.isInteractive || !isNewDay()) return
        // Otherwise the tablet falls asleep in the middle of it.
        val awake = power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "guppy:new-day").apply { acquire(NEW_DAY_MS) }
        scope.launch {
            try {
                withTimeoutOrNull(NEW_DAY_MS) {
                    updater.status.first { !it.running } // an app half installed cannot be emptied
                    largeAppAtRest()
                    if (!power.isInteractive && isNewDay() && reset.start()) reset.status.first { it !is ResetState.Running }
                }
            } finally {
                if (awake.isHeld) awake.release()
            }
        }
    }

    private fun isNewDay() = state.finished && !state.policiesPending &&
        state.lastResetBoot == bootCount() && reset.status.value is ResetState.Idle && newDay.isDue()

    /**
     * Exact, because whoever takes the tablet before it was emptied sees the app of the day before for a moment: the
     * screen is on before anybody can cover it.
     */
    private fun waitForMidnight() {
        val alarm = PendingIntent.getBroadcast(context, 0, Intent(context, NewDayReceiver::class.java), PendingIntent.FLAG_IMMUTABLE)
        alarms.setExactly(AlarmManager.RTC_WAKEUP, newDay.next(), alarm)
    }

    private val alarms: AlarmManager get() = context.getSystemService(AlarmManager::class.java)

    private fun AlarmManager.setExactly(type: Int, at: Long, alarm: PendingIntent) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || canScheduleExactAlarms()) {
            setExactAndAllowWhileIdle(type, at, alarm)
        } else {
            setAndAllowWhileIdle(type, at, alarm)
        }
    }

    /** Once per process, as soon as the configuration is readable. Called from every entry point. */
    fun onUnlocked() {
        if (!context.getSystemService(UserManager::class.java).isUserUnlocked) return
        if (ownAccount.isHere) {
            look.start()
            scope.launch { ownAccount.refresh() }
            return
        }
        if (!state.finished) return
        look.start()
        state.takeOver(bootCount())
        reset.ensureBootReset()
        if (!started.compareAndSet(false, true)) return
        keepWatch()
        accounts.offer()
        scope.launch { accounts.tidy() }
        if (!accounts.away.value) pauseService(false) // this app may have died while another account was in front
        scope.launch {
            if (state.pageOpen) { // this app died meanwhile
                settingsGuard.close()
                projectorPage.leave() // unless it was faster that nobody is a teacher any more, see onProcessStart
            }
            blocks.restore()
            val afterSetup = state.policiesPending
            applySettings()
            state.policiesPending = false
            server.load()
            if (!afterSetup && server.isUsed) delay(Random.nextLong(SERVER_WAIT_MS)) // not the whole school at once
            nightlyLook.plan()
            AndroidUpdates.plan(context)
            server.run()
            launch { firstReset.follow() }
            updater.runAtStart(immediately = afterSetup)
            if (updater.hasReached) nightlyLook.done()
            loadLargeApps()
        }
    }

    /** What has to hold as long as this process lives, from a start of the tablet or from the setup on. */
    private fun keepWatch() {
        keepAccessibility()
        guarding?.cancel()
        guarding = scope.launch {
            launch { kiosk.screen.map { it.kiosk }.distinctUntilChanged().collect { prepareStandardApps() } }
            fileGuard.follow(kiosk.screen)
        }
    }

    /** In the settings of Android everybody could switch the accessibility service off, and with it the note about the view. */
    private fun keepAccessibility() {
        val observer = object : ContentObserver(null) {
            override fun onChange(selfChange: Boolean) {
                scope.launch { if (!accounts.away.value) policies.keepAccessibility() }
            }
        }
        listOf(Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, Settings.Secure.ACCESSIBILITY_ENABLED).forEach {
            context.contentResolver.registerContentObserver(Settings.Secure.getUriFor(it), false, observer)
        }
    }

    /** The protections and the kiosk as the configuration wants them. */
    fun applySettings() {
        val settings = config.settings() ?: return
        policies.apply(settings)
        androidUpdates.apply()
        if (accounts.away.value) policies.setPupilRules(settings.device.role, away = true)
        overlays.refresh()
        BuildHooks.onUsbLocked(this)
        rights.refresh()
        settingsGuard.close() // or open them, for example after the change to a teacher tablet
        appSettings.apply()
        applyKiosk()
        applyNotifications()
        pupil.refresh()
        look.start()
        look.refresh()
        scope.launch { chooseBrowser() }
        scope.launch { prepareStandardApps() }
        look.start()
        look.refresh()
        followPages()
    }

    /** The websites on the start screen, in the kiosk only those that belong to it. */
    fun startPages(): List<StartPage> {
        val settings = config.settings() ?: return emptyList()
        val all = StartPages.of(settings)
        return kiosk.screen.value.kiosk?.let { StartPages.inKiosk(all, it) } ?: all
    }

    private var pages: List<StartPage>? = null

    /** An open window would keep the rules it was opened with, so it closes when they change. */
    @Synchronized
    private fun followPages() {
        val settings = config.settings() ?: return
        val all = StartPages.of(settings)
        if (all == pages) return
        val kept = pages?.intersect(all.toSet()) ?: all
        pages = all
        windows.close(kept.toList())
        scope.launch { icons.refresh(all) }
    }

    private fun browserRules(): SchoolBrowser.Rules {
        val settings = config.settings()
        val android = settings?.android
        return SchoolBrowser.Rules(settings?.device?.role == DeviceRole.PUPIL, android?.apps?.map { it.packageName }.orEmpty(), android?.named.orEmpty().toList())
    }

    /** The tablet is empty and nobody has taken it since. Only then an app may go, or with the next reset. */
    private fun isNobodyThere() = reset.status.value is ResetState.Idle && !power.isInteractive && newDay.isUntouched

    private suspend fun chooseBrowser() {
        reset.status.first { it is ResetState.Idle }
        browser.apply()
        blocks.onInstalled() // while one was hidden, Android could not pause it
    }

    private fun standardRules(): StandardAppRules.Rules? = config.settings()?.let {
        StandardAppRules.Rules(it.android, kiosk.screen.value.kiosk)
    }

    private suspend fun prepareStandardApps() {
        reset.status.first { it is ResetState.Idle }
        standardApps.apply()
    }

    /** The accepted finish of the setup: rules, reset, and USB debugging off as the last step. */
    fun afterSetup() {
        if (!started.getAndSet(true)) keepWatch()
        setSetupOpen(false)
        station.end()
        naming.value = state.nameToShow
        qrStore.clear() // of a setup with a QR code that was broken off
        scope.launch {
            val settings = config.settings() ?: return@launch
            policies.apply(settings, lockUsb = false) // from here on this app is the home screen
            androidUpdates.apply()
            firstReset.begin()
            overlays.refresh()
            showHome()
            appSettings.apply()
            applyKiosk()
            reset.start()
            look.start() // no page has to come to the front for it: the start screen may have been open all the time
            delay(USB_LOCK_DELAY_MS) // the installer still has to read the answer
            policies.lockUsb()
            BuildHooks.onUsbLocked(this@AppGraph)
            state.policiesPending = false
            followPages()
            pupil.refresh()
            nightlyLook.plan()
            AndroidUpdates.plan(context)
            server.run()
            applyNotifications()
            launch { firstReset.follow() }
            updater.runAtStart(immediately = true)
            if (updater.hasReached) nightlyLook.done()
            loadLargeApps()
        }
    }

    /**
     * The setup with a QR code has a store of its own. Guppy gives itself what it can ([OwnRight]); without the access
     * to all files the configuration is not taken over. What only a person can switch on may follow at any time.
     */
    fun qrSetup(sealed: String): QrSetupFlow {
        val finisher = SetupFinisher(qrStore, config, state, { rights().copy(projectMedia = true, secureSettings = true) }, showsName = { true })
        return QrSetupFlow(sealed, qrStore, finisher, QrTablet(), ::afterQrSetup)
    }

    private inner class QrTablet : QrSetupFlow.Tablet {
        override fun grantOwnRights() {
            policies.grantOwnRights()
        }

        override val hasAllFiles get() = control.holds(OwnRight.FILES)
    }

    private var waitingForHelp: Job? = null

    /** An admin is on Android's page for one of the services: back to the start screen as soon as it runs. */
    fun returnWhenOn(switch: GuidedSwitch) {
        val service = when (switch) {
            GuidedSwitch.REMOTE_CONTROL -> GuppyAccessibilityService.instance
            GuidedSwitch.NOTIFICATIONS -> NoticeListener.instance
        }
        waitingForHelp?.cancel()
        waitingForHelp = scope.launch {
            withTimeoutOrNull(SettingsGuard.OPEN_MINUTES * 60_000L) { service.first { it != null } } ?: return@launch
            showHome()
        }
    }

    /**
     * Android's assistant is still in front. The reset and the apps follow when it has ended and the
     * home screen appears.
     */
    private fun afterQrSetup() {
        firstReset.begin()
        setSetupOpen(false)
        station.end()
        naming.value = state.nameToShow
        applySettings()
    }

    /** "Aus der Verwaltung entfernen": the tablet becomes an ordinary one, the app forgets everything. */
    fun removeManagement() {
        pupil.stop()
        teacher.end()
        files.end()
        scope.launch { windows.forget() }
        icons.clear()
        pages = null
        forgetNotices()
        blocks.liftAll()
        appSettings.clear()
        browser.showAll()
        guarding?.cancel()
        kiosk.stop()
        standardApps.clear()
        fileGuard.open()
        settingsGuard.open()
        reset.forget()
        policies.removeManagement()
        config.clear()
        setupStore.clear()
        qrStore.clear()
        state.clear()
        nightlyLook.forget()
        AndroidUpdates.forget(context)
        station.end()
        naming.value = false
        server.forget()
        look.forgetAll()
        setSetupOpen(true)
        started.set(false)
    }

    /** Somebody is back without having switched it on: later the start screen must not jump to the front. */
    fun stopWaitingForHelp() {
        waitingForHelp?.cancel()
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
        return SetupRights(
            deviceOwner = control.isDeviceOwner,
            projectMedia = control.holds(OwnRight.PICTURE),
            allFiles = control.holds(OwnRight.FILES),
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
        focusHome()
        // The lock page and the cover belong on every screen. Usually the accessibility service puts them there, see
        // ClassroomOverlay.
        val covers = kiosk.screen.value.held || reset.status.value !is ResetState.Idle
        if (covers && GuppyAccessibilityService.instance.value == null) monitors.cover()
    }

    /** Returns when neither a lock page nor a reset covers the screens any more. */
    suspend fun uncovered() {
        combine(kiosk.screen, reset.status) { screen, status -> screen.held || screen.covered || status !is ResetState.Idle }.first { !it }
    }

    /** For some minutes. If the same apps are allowed already, nobody is taken out of what they are doing. */
    fun startKiosk(packages: List<String>, minutes: Int, set: String = "", home: Boolean = false) {
        val before = kiosk.screen.value.kiosk
        kiosk.startTemporary(packages, minutes, set, home)
        val closed = context.getSystemService(ActivityManager::class.java).lockTaskModeState == ActivityManager.LOCK_TASK_MODE_LOCKED
        if (!closed || kiosk.screen.value.kiosk != before) showHome()
    }

    /** On the tablet itself: while somebody works at a monitor, Android would try it there and refuse. */
    fun focusHome() {
        try {
            context.startActivity(
                Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                ActivityOptions.makeBasic().setLaunchDisplayId(Display.DEFAULT_DISPLAY).toBundle(),
            )
        } catch (e: RuntimeException) {
            Log.w(TAG, "start screen refused: ${e.javaClass.simpleName}")
        }
    }

    /**
     * The lock page is a page of the home screen, so the home key leads to it and not past it. When it
     * goes, the app from before comes back.
     */
    fun setScreenLocked(locked: Boolean) {
        if (locked) {
            projectorPage.end()
            projector.disconnect()
        }
        if (locked) rememberApp()
        kiosk.setScreenLocked(locked)
        if (locked) showHome()
    }

    private class Before(val app: String?, val window: ActivityManager.AppTask?, val at: Long)

    /** What was in front when something began to hold the pupil. */
    private var before: Before? = null

    private fun rememberApp() {
        if (kiosk.screen.value.held) return
        val at = SystemClock.elapsedRealtime()
        // The windows of websites belong to this app, so its name alone would not lead back to them.
        val window = windows.inFront()
        // Half a second at most, and never on the main thread: the teacher's commands have threads of their own.
        val app = GuppyAccessibilityService.instance.value?.let { runBlocking { it.appInFront() } }
        before = Before(app?.takeIf(::mayReturn), window, at)
    }

    /** Called by the home screen as soon as nothing holds the pupil there any more. */
    fun returnToApp() {
        val then = before ?: return
        before = null
        val app = then.app ?: GuppyAccessibilityService.instance.value?.lastPages?.inFrontAt(then.at, ::mayReturn)
        when {
            app == null -> Unit
            app == context.packageName -> then.window?.let { runCatching(it::moveToFront) }
            mayReturn(app) -> catalog.open(app)
        }
    }

    /** Not a keyboard or a dialog of Android, nor an app that has been hidden or taken off the list meanwhile. */
    private fun mayReturn(app: String): Boolean =
        app == context.packageName || catalog.isOffered(app) && kiosk.screen.value.kiosk?.contains(app) != false

    /** A reset has emptied everything: nobody goes back to what was open before. */
    private fun forgetBefore() {
        before = null
        GuppyAccessibilityService.instance.value?.lastPages?.forget()
    }

    /** The teacher's screen covers this one, or no longer. */
    fun setShowing(showing: Boolean) {
        if (kiosk.screen.value.showing == showing) return
        if (showing) rememberApp()
        kiosk.setShowing(showing)
        if (showing) showHome()
    }

    enum class Repair { NONE, ASKED, OPEN }

    /** Somebody with the main password has signed in on a tablet that stays closed because its reset does not work. */
    val repair = MutableStateFlow(Repair.NONE)

    /**
     * To repair the tablet the admin may need Android's settings, and those open only outside of the lock task mode.
     * Only the home screen can end that, and it closes the page of the admin with it: so the home screen comes to the
     * front, ends the mode and opens the page again. It closes the tablet as soon as somebody comes back to it.
     */
    fun startRepair() {
        if (!kiosk.screen.value.covered) return
        repair.value = Repair.ASKED
        showHome()
    }

    companion object {
        const val AFTER_HOME_MS = 300L

        /** By then an app that starts anew has taken the place of the start screen. */
        const val STARTED_MS = 1_200L
        private const val TOLD_MS = 3_000L
        const val TAG = "Guppy"
        private const val KEYBOARD_WAIT_MS = 25_000L
        private const val SWITCH_WAIT_MS = 8_000L
        private const val SERVICE_END_MS = 15_000L
        private const val SERVER_WAIT_MS = 60_000L
        private const val NOTICE_MS = 60_000L
        private const val SEARCH_EVERY_MS = 300_000L
        private const val USB_LOCK_DELAY_MS = 3_000L
        private const val NEW_DAY_MS = 600_000L
    }
}
