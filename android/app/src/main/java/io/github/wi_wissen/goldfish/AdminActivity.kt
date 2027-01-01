package io.github.wi_wissen.goldfish

import android.content.ActivityNotFoundException
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.os.UserManager
import android.provider.Settings
import android.provider.OpenableColumns
import android.util.Log
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import io.github.wi_wissen.goldfish.config.Arrangement
import io.github.wi_wissen.goldfish.config.ClassroomConfig
import io.github.wi_wissen.goldfish.config.ConfigFile
import io.github.wi_wissen.goldfish.config.DeviceRole
import io.github.wi_wissen.goldfish.config.GoldfishConfig
import io.github.wi_wissen.goldfish.config.HomeLayout
import io.github.wi_wissen.goldfish.config.Problem
import io.github.wi_wissen.goldfish.config.WebAddress
import io.github.wi_wissen.goldfish.devicetest.TestItem
import io.github.wi_wissen.goldfish.server.Peer
import io.github.wi_wissen.goldfish.server.ServerException
import io.github.wi_wissen.goldfish.server.text
import io.github.wi_wissen.goldfish.setup.GuidedSwitch
import io.github.wi_wissen.goldfish.setup.arrangement
import io.github.wi_wissen.goldfish.store.AdminAuth
import io.github.wi_wissen.goldfish.store.AdminRight
import io.github.wi_wissen.goldfish.store.Arranged
import io.github.wi_wissen.goldfish.ui.AdminActions
import io.github.wi_wissen.goldfish.ui.AdminScreen
import io.github.wi_wissen.goldfish.ui.AdminState
import io.github.wi_wissen.goldfish.ui.AppRow
import io.github.wi_wissen.goldfish.ui.ArrangeActions
import io.github.wi_wissen.goldfish.ui.Arranger
import io.github.wi_wissen.goldfish.ui.ClassroomKey
import io.github.wi_wissen.goldfish.ui.KioskChoice
import io.github.wi_wissen.goldfish.ui.LocalArranger
import io.github.wi_wissen.goldfish.ui.LoginMessage
import io.github.wi_wissen.goldfish.ui.LoginScreen
import io.github.wi_wissen.goldfish.ui.MissingRight
import io.github.wi_wissen.goldfish.ui.ServerView
import io.github.wi_wissen.goldfish.ui.StartActions
import io.github.wi_wissen.goldfish.ui.text
import io.github.wi_wissen.goldfish.ui.StartScreen
import io.github.wi_wissen.goldfish.ui.StartState
import io.github.wi_wissen.goldfish.ui.clockTime
import io.github.wi_wissen.goldfish.ui.dateAndTime
import io.github.wi_wissen.goldfish.ui.rememberAction
import io.github.wi_wissen.goldfish.webapp.StartPages
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.InputStream

/**
 * "Geräte-Einrichtung" behind the admin password, which is for teaching, or the main password, which is for everything.
 * Every action checks by itself what the password of this visit may do. Leaving the page closes it again.
 */
class AdminActivity : ComponentActivity() {
    /** Of the password that was typed. Null: closed. */
    private val right = MutableStateFlow<AdminRight?>(null)
    private val isOpen get() = right.value != null

    /** The page of the password begins with the main one. */
    private var asksMain by mutableStateOf(false)
    private val state = MutableStateFlow(AdminState())
    private val reload = MutableStateFlow(0)
    private var testing = false

    /** Android's file dialog is in front of this page, and what it will get. */
    private var toSave: ByteArray? = null
    private val saveFile = registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        val content = toSave
        toSave = null
        if (uri == null || content == null || !isOpen) return@registerForActivityResult
        lifecycleScope.launch {
            val saved = withContext(Dispatchers.IO) {
                try {
                    contentResolver.openOutputStream(uri, "wt")?.use { it.write(content) } != null
                } catch (e: Exception) { // the dialog may belong to any app
                    Log.w("Guppy", "arrangement not saved: ${e.javaClass.simpleName}")
                    false
                }
            }
            Toast.makeText(this@AdminActivity, if (saved) R.string.arrange_saved else R.string.arrange_not_saved, Toast.LENGTH_LONG).show()
        }
    }

    /** The same while an admin chooses the file of an app. */
    private var choosing = false
    private val chooseApp = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        choosing = false
        if (uri == null || !isOpen) return@registerForActivityResult
        graph.scope.launch {
            val name = runCatching {
                contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }
            }.getOrNull()
            graph.handInstall.read(name.orEmpty()) { applicationContext.contentResolver.openInputStream(uri) }
        }
    }
    /** The same for classroom.json. */
    private val chooseKey = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        choosing = false
        if (uri == null || right.value != AdminRight.MAIN) return@registerForActivityResult
        lifecycleScope.launch {
            val text = withContext(Dispatchers.IO) { takeKey(uri) } ?: getString(R.string.classroom_key_taken)
            Toast.makeText(this@AdminActivity, text, Toast.LENGTH_LONG).show()
            reload.update { it + 1 }
        }
    }

    /** What is wrong with the file, null if the tablet has its certificate now. */
    private fun takeKey(uri: Uri): String? {
        val bytes = try {
            contentResolver.openInputStream(uri)?.use { it.readUpTo(GoldfishConfig.MAX_JSON_BYTES + 1) }
        } catch (e: Exception) { // the dialog may belong to any app
            Log.w("Guppy", "classroom.json not read: ${e.javaClass.simpleName}")
            null
        } ?: return getString(R.string.classroom_key_unreadable)
        val problems = graph.editor.setSchoolKey(bytes)
        if (problems.isNotEmpty()) return getString(R.string.file_error, problems.first().text(resources.configuration.locales[0].language == "de"))
        graph.applySettings()
        return null
    }

    private val inDialog get() = toSave != null || choosing

    /** Whoever finds the file dialog later must not get behind the password with it. */
    private val screenOff = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = closeBehindDialog()
    }

    private fun closeBehindDialog() {
        if (!inDialog) return
        toSave = null
        choosing = false
        close()
    }

    private val arranging = MutableStateFlow<Arranging?>(null)

    /** What is not finished when somebody else takes over the screen. */
    private var unfinished: HomeLayout? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) setRecentsScreenshotEnabled(false)
        enableEdgeToEdge()
        registerReceiver(screenOff, IntentFilter(Intent.ACTION_SCREEN_OFF))
        if (graph.repair.value == AppGraph.Repair.OPEN) right.value = AdminRight.MAIN
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                combine(graph.updater.status, graph.kiosk.screen, right, reload, merge(graph.server.state, graph.accounts.list, graph.largeUpdater.status)) { _, _, right, _, _ -> right }
                    .collectLatest { right -> if (right != null) state.value = load(right) }
            }
        }
        setContent {
            SchoolTheme {
                val right by right.collectAsStateWithLifecycle()
                val current by state.collectAsStateWithLifecycle()
                val arranged by arranging.collectAsStateWithLifecycle()
                val byHand by graph.handInstall.state.collectAsStateWithLifecycle()
                when {
                    right == null -> Login()
                    else -> {
                        val held = arranged
                        if (held == null) AdminScreen(current.copy(byHand = byHand), actions) else Arrange(held)
                    }
                }
            }
        }
    }

    override fun onStart() {
        // Before anything is drawn. FLAG_SECURE is no way: on Android 16 every later recording stays black.
        graph.pupil.setPrivate(true)
        graph.adminInFront = true
        graph.stopWaitingForHelp()
        // Back from the test of the lock page, in which the start screen has closed them.
        if (right.value == AdminRight.MAIN) graph.scope.launch { graph.settingsGuard.open() }
        super.onStart()
    }

    override fun onStop() {
        super.onStop()
        if (inDialog && !isChangingConfigurations) lifecycleScope.launch {
            delay(DIALOG_MS)
            if (!lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) closeBehindDialog()
        }
        graph.pupil.setPrivate(false)
        graph.adminInFront = false
        // The device test and the lock page put another window in front for a moment.
        if (!testing && !inDialog && !isChangingConfigurations) close()
    }

    private fun close() {
        right.value = null
        // The classroom locks the tablet, or the screen goes off: kept for the next time, but not in force.
        val layout = unfinished
        unfinished = null
        arranging.value = null
        if (layout != null) graph.scope.launch(Dispatchers.IO) { graph.config.arrange(Arranged.DRAFT, layout) }
        finish()
    }

    /** Opened again from outside while the file dialog was in front: then only with the password. */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        closeBehindDialog()
    }

    override fun onDestroy() {
        super.onDestroy()
        unregisterReceiver(screenOff)
    }

    private class Arranging(val state: StartState, val begun: HomeLayout, val byHand: Boolean, val isDraft: Boolean)

    /** The start screen itself, on which now things can be moved. */
    @androidx.compose.runtime.Composable
    private fun Arrange(held: Arranging) {
        val look by graph.look.current.collectAsStateWithLifecycle()
        val run = rememberAction()
        val scope = rememberCoroutineScope()
        val folder = stringResource(R.string.arrange_new_folder)
        // A turned tablet has other pages. Those of this moment are the ones that are arranged.
        DisposableEffect(Unit) {
            requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LOCKED
            onDispose {
                requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                enableEdgeToEdge() // its signs had the colour for the picture
            }
        }
        fun end(change: () -> Unit) {
            unfinished = null
            run {
                withContext(Dispatchers.IO) {
                    change()
                    graph.config.arrange(Arranged.DRAFT, null)
                }
                arranging.value = null
                reload.update { it + 1 }
            }
        }
        val actions = ArrangeActions(
            done = { layout ->
                // Without a step it only looked: the pages of this screen are nobody's wish.
                if (unfinished == null && !held.isDraft) end { } else end {
                    graph.config.arrange(Arranged.IN_FORCE, layout.takeIf { it != graph.config.schoolHome() })
                    graph.applySettings()
                }
            },
            discard = { end { } },
            backToSchool = if (!held.byHand) null else ({
                end {
                    graph.config.arrange(Arranged.IN_FORCE, null)
                    graph.applySettings()
                }
            }),
            save = { layout ->
                run {
                    toSave = withContext(Dispatchers.IO) { graph.arrangement(layout).toBytes() }
                    try {
                        saveFile.launch(Arrangement.FILE_NAME)
                    } catch (_: ActivityNotFoundException) {
                        toSave = null
                        Toast.makeText(this@AdminActivity, R.string.arrange_not_saved, Toast.LENGTH_LONG).show()
                    }
                }
            },
        )
        val arranger = remember(held) { Arranger(held.begun, held.isDraft, held.state.apps + held.state.bookmarks, folder, scope, actions) { unfinished = it } }
        val backdrop = backdrop(look)
        backdrop?.let { SideEffect { darkSystemIcons(it.ink.black) } }
        CompositionLocalProvider(LocalArranger provides arranger) {
            StartScreen(held.state.copy(backdrop = backdrop, themedIcons = look.themedIcons), StartActions())
        }
    }

    private suspend fun arrangement(): Arranging? = withContext(Dispatchers.IO) {
        val settings = graph.config.settings() ?: return@withContext null
        val state = StartTiles(this@AdminActivity).state(settings, all = true)
        val draft = graph.config.arranged(Arranged.DRAFT)
        Arranging(
            state,
            draft ?: state.home ?: HomeLayout(),
            byHand = graph.config.arranged(Arranged.IN_FORCE) != null,
            isDraft = draft != null,
        )
    }

    @androidx.compose.runtime.Composable
    private fun Login() {
        var checking by remember { mutableStateOf(false) }
        var message by remember { mutableStateOf<LoginMessage?>(null) }
        val run = rememberAction()
        LaunchedEffect(message) {
            // Counts the waiting time down, also when the page was closed in between.
            while (true) {
                val left = graph.auth.remainingWait()
                if (left == 0L) {
                    if (message is LoginMessage.Wait) message = null
                    break
                }
                message = LoginMessage.Wait("%d:%02d".format(left / 60, left % 60))
                delay(1_000)
            }
        }
        LoginScreen(checking, message, asksMain, { asksMain = it; if (message == LoginMessage.Wrong) message = null }, ::finish) { password ->
            checking = true
            message = null
            run {
                when (val answer = withContext(Dispatchers.Default) { graph.auth.check(password, if (asksMain) AdminRight.MAIN else AdminRight.ADMIN) }) {
                    is AdminAuth.Result.Ok -> enter(answer.right)
                    AdminAuth.Result.Wrong -> message = LoginMessage.Wrong
                    is AdminAuth.Result.Wait -> message = LoginMessage.Wait("…")
                }
                checking = false
            }
        }
    }

    /** The password was right. Android's settings and the repair of the tablet are for the main password only. */
    internal suspend fun enter(with: AdminRight) {
        if (with == AdminRight.MAIN) withContext(Dispatchers.Default) { graph.openSettingsForAdmin() }
        right.value = with
        if (with == AdminRight.MAIN) graph.startRepair()
    }

    private suspend fun load(right: AdminRight): AdminState = withContext(Dispatchers.IO) {
        val settings = graph.config.settings()
        val updates = graph.updater.status.value.let { it.copy(results = it.results + graph.largeUpdater.status.value.results) }
        val rule = graph.kiosk.screen.value
        val report = graph.state.resetReport
        val kiosk = settings?.android?.kiosk
        val listed = settings?.android?.apps.orEmpty()
        val installed = graph.catalog.kioskApps(listed.map { it.packageName } + kiosk?.packages.orEmpty(), graph.files.services.isNotEmpty())
        val labels = installed.associate { it.packageName to it.label }
        val pages = settings?.let(StartPages::of).orEmpty().filter { !it.inBrowser }
        // An address can be written in several ways; the one of the start screen counts here.
        val kioskPages = kiosk?.webApps.orEmpty().map { url -> pages.find { it.key == WebAddress.key(url) }?.url ?: url }
        val classroom = graph.config.model(ConfigFile.CLASSROOM) as? ClassroomConfig
        AdminState(
            hasMain = right == AdminRight.MAIN,
            name = settings?.device?.name.orEmpty(),
            room = settings?.device?.room.orEmpty(),
            number = settings?.device?.number.orEmpty(),
            teacher = settings?.device?.role == DeviceRole.TEACHER,
            schoolKey = classroom?.publicKey?.fingerprint(),
            classroom = classroomState(classroom),
            refused = graph.server.state.value.certificate?.let { getString(it.text()) },
            renamedNeedsKey = classroom != null && classroom.privateKey == null && !graph.server.isUsed,
            model = "${Build.MANUFACTURER} ${Build.MODEL}",
            version = BuildConfig.VERSION_NAME,
            versions = graph.versions(),
            testingChannel = settings?.device?.updates == "testing",
            ssid = settings?.network?.wifi?.ssid.orEmpty(),
            wifiOpen = settings?.network?.wifi?.let { it.password == null } ?: false,
            wifiHidden = settings?.network?.wifi?.hidden ?: false,
            apps = listed.map { app ->
                AppRow(
                    app.packageName,
                    labels[app.packageName] ?: app.packageName,
                    graph.packages.installed(app.packageName)?.versionName,
                    updates.results[app.packageName],
                )
            },
            homeWithout = graph.config.schoolHome()?.missing(labels.keys, settings?.desktop?.bookmarks.orEmpty().map { it.url }).orEmpty(),
            updating = updates.running,
            selfUpdate = updates.results[packageName],
            kioskEnabled = kiosk?.enabled ?: false,
            kioskIdle = kiosk?.enabled == true && rule.kiosk == null && !graph.nameToShow.value,
            kioskPackages = (kiosk?.packages.orEmpty() + kioskPages).toSet(),
            kioskChoices = installed.map { KioskChoice(it.packageName, it.label) } +
                kiosk?.packages.orEmpty().filter { it !in labels }.map { KioskChoice(it, it) } +
                (pages.map { KioskChoice(it.url, it.name) } + kioskPages.map { KioskChoice(it, getString(R.string.kiosk_no_page, WebAddress.host(it) ?: it)) }).distinctBy { it.packageName },
            kioskUntil = rule.kioskUntil?.let { clockTime(this@AdminActivity, inMs = it - SystemClock.elapsedRealtime()) },
            kioskFilesGap = graph.fileGuard.gap.value,
            rules = RULES.map { (key, text) -> text to graph.policies.isActive(key) },
            recovery = graph.policies.factoryResetProtection,
            settingsGaps = graph.settingsGaps().takeUnless { settings?.device?.role == DeviceRole.TEACHER },
            unsaved = graph.files.uploads.unsaved.value.count,
            projector = graph.projector.state,
            usbOpen = graph.policies.usbOpen,
            lastReset = report?.let { done ->
                val failures = done.steps.filterNot { it.ok }.joinToString { "${it.step.name} (${it.failures.joinToString()})" }
                dateAndTime(this@AdminActivity, done.time) to failures.ifEmpty { null }
            },
            test = graph.deviceTest.results(),
            testRunning = testing,
            server = graph.server.state.value.let { ServerView(it.name, it.code, it.problem?.let { problem -> getString(problem.text()) }, it.keepsOldPassword) },
            accounts = graph.accounts.list.value.map { it.name },
            missing = buildList {
                val rights = graph.rights()
                if (!rights.allFiles) add(MissingRight.FILES)
                // The switches as everywhere else: the service behind one may be away for a moment.
                val off = graph.missingSwitches()
                if (GuidedSwitch.REMOTE_CONTROL in off) add(MissingRight.INPUT)
                if (GuidedSwitch.NOTIFICATIONS in off) add(MissingRight.NOTICES)
                if (!rights.projectMedia) add(MissingRight.CAPTURE)
                if (!graph.control.canSetNight) add(MissingRight.DARK)
            },
        )
    }

    private fun classroomState(school: ClassroomConfig?): ClassroomKey = when {
        school == null -> ClassroomKey.OFF
        graph.rights.isTeachersDevice -> if (school.privateKey != null) ClassroomKey.READY else if (school.lockedKey != null) ClassroomKey.LOCKED else ClassroomKey.NEEDS_KEY
        graph.certificate.current() != null -> ClassroomKey.READY
        graph.server.isUsed -> ClassroomKey.WAITING
        else -> ClassroomKey.NEEDS_KEY
    }

    /**
     * What the pages do. Each action asks first whether the password of this visit is enough: a button that is only
     * greyed out protects nothing. [AdminRight.ADMIN] is for teaching, everything about the place, the network, accounts
     * and security needs [AdminRight.MAIN], in doubt too.
     */
    internal val actions: AdminActions = object : AdminActions {
        private fun may(needed: AdminRight): Boolean = right.value.let { it != null && it >= needed }

        /** The answer of an action that the page shows as text. */
        private val needsMain get() = getString(R.string.needs_main)

        override fun close() = finish()

        override fun askMain() {
            asksMain = true
            right.value = null
        }

        override suspend fun saveDevice(room: String, number: String, teacher: Boolean): String? {
            if (!may(AdminRight.MAIN)) return needsMain
            val problem = save { graph.editor.setDevice(room, number, teacher) }
            // A new name needs a new certificate, and the server lists this tablet under it.
            if (problem == null && graph.server.isUsed) graph.scope.launch { graph.server.run() }
            return problem
        }

        override fun chooseKey() {
            if (!may(AdminRight.MAIN)) return
            choosing = true
            try {
                this@AdminActivity.chooseKey.launch(arrayOf("*/*"))
            } catch (_: ActivityNotFoundException) {
                choosing = false
            }
        }

        override suspend fun saveWifi(ssid: String, password: String?, hidden: Boolean) = if (!may(AdminRight.MAIN)) needsMain else save {
            val problems = graph.editor.setWifi(ssid, password, hidden)
            if (problems.isEmpty()) graph.config.settings()?.network?.wifi?.let(graph.control::setOnlyWifi)
            problems
        }

        override suspend fun saveKiosk(enabled: Boolean, packages: Set<String>) =
            if (!may(AdminRight.ADMIN)) needsMain else save { graph.editor.setKiosk(enabled, packages.toList()) }

        private suspend fun save(change: () -> List<Problem>): String? = withContext(Dispatchers.IO) {
            val problem = try {
                change().firstOrNull()?.text(german = resources.configuration.locales[0].language == "de")
            } catch (e: Exception) {
                e.javaClass.simpleName
            }
            if (problem == null) graph.applySettings()
            reload.update { it + 1 }
            problem?.let { getString(R.string.file_error, it) }
        }

        override fun checkUpdates() {
            if (!may(AdminRight.ADMIN)) return
            graph.scope.launch {
                graph.updater.run()
                graph.largeUpdater.run()
            }
        }

        override fun updateNow() {
            if (may(AdminRight.ADMIN)) graph.updateNow()
        }

        override fun chooseApp() {
            if (!may(AdminRight.ADMIN)) return
            choosing = true
            try {
                this@AdminActivity.chooseApp.launch(arrayOf("*/*")) // hardly any app knows the types of these files
            } catch (_: ActivityNotFoundException) {
                choosing = false
            }
        }

        override fun installApp() {
            if (!may(AdminRight.ADMIN)) return
            graph.scope.launch { graph.handInstall.install() }
        }

        override fun dismissApp() {
            graph.scope.launch {
                graph.handInstall.dismiss()
                reload.update { it + 1 }
            }
        }

        override fun arrange() {
            if (!may(AdminRight.ADMIN)) return
            lifecycleScope.launch { arranging.value = arrangement() }
        }

        override fun startKiosk(packages: Set<String>) {
            if (!may(AdminRight.ADMIN)) return
            runCatching { graph.kiosk.startTemporary(packages.toList(), minutes = 60) }
            graph.showHome()
        }

        override fun stopKiosk() {
            if (may(AdminRight.ADMIN)) graph.kiosk.endTemporary()
        }

        override fun setUsbOpen(open: Boolean) {
            if (!may(AdminRight.MAIN)) return
            lifecycleScope.launch(Dispatchers.IO) {
                if (open) graph.policies.openUsb() else graph.policies.lockUsb()
                reload.update { it + 1 }
            }
        }

        override fun runTest() {
            if (may(AdminRight.ADMIN)) whileTesting { graph.deviceTest.run() }
        }

        private var peer: Peer? = null

        override suspend fun inspectServer(address: String): Pair<String?, String?> {
            if (!may(AdminRight.MAIN)) return null to needsMain
            return try {
                graph.server.inspect(address).let {
                    peer = it
                    it.code to null
                }
            } catch (e: ServerException) {
                null to getString(e.problem.text())
            }
        }

        override suspend fun pairServer(password: CharArray): String? {
            if (!may(AdminRight.MAIN)) return needsMain
            return try {
                peer?.let { graph.server.pair(it, password) }
                null
            } catch (e: ServerException) {
                getString(e.problem.text())
            }
        }

        override suspend fun unpairServer() {
            if (may(AdminRight.MAIN)) graph.server.unpair()
        }

        override suspend fun syncServer() {
            if (may(AdminRight.ADMIN)) graph.server.run()
        }

        // In the scope of the app: a half made account must not stay because this page closes.
        override suspend fun addAccount(name: String, password: String): String? =
            if (!may(AdminRight.MAIN)) needsMain else graph.scope.async { graph.accounts.add(name, password) }.await()?.let { getString(it.text()) }

        override suspend fun removeAccount(name: String): String? {
            if (!may(AdminRight.MAIN)) return needsMain
            val account = graph.accounts.list.value.find { it.name == name } ?: return null
            return if (graph.scope.async { graph.accounts.remove(account) }.await()) null else getString(R.string.accounts_not_removed)
        }

        /** Opens the page of Android on which the admin can give the right. */
        override fun askRight(right: MissingRight) {
            if (!may(AdminRight.MAIN)) return
            graph.openSettingsForAdmin()
            val switch = when (right) {
                MissingRight.INPUT -> GuidedSwitch.REMOTE_CONTROL
                MissingRight.NOTICES -> GuidedSwitch.NOTIFICATIONS
                else -> null
            }
            switch?.let(graph::returnWhenOn)
            startActivity(
                switch?.open(this@AdminActivity)
                    ?: Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.fromParts("package", packageName, null)),
            )
        }

        override fun openAndroidUpdates() {
            if (!may(AdminRight.MAIN)) return
            graph.openSettingsForAdmin()
            try {
                startActivity(Intent("android.settings.SYSTEM_UPDATE_SETTINGS")) // no constant in the SDK, and not every maker has the page
            } catch (e: RuntimeException) {
                Log.i("Guppy", "no page for Android's updates: ${e.javaClass.simpleName}")
                startActivity(Intent(Settings.ACTION_DEVICE_INFO_SETTINGS))
            }
        }

        override fun openSettings() {
            if (!may(AdminRight.MAIN)) return
            graph.openSettingsForAdmin()
            startActivity(Intent(Settings.ACTION_SETTINGS))
        }

        override fun noteTest(item: TestItem, ok: Boolean) {
            if (!may(AdminRight.ADMIN)) return
            graph.deviceTest.note(item, ok)
            reload.update { it + 1 }
        }

        override fun showLockPage() {
            if (!may(AdminRight.ADMIN)) return
            whileTesting {
                graph.setScreenLocked(true)
                delay(LOCK_TEST_MS)
                graph.setScreenLocked(false)
            }
        }

        private fun whileTesting(action: suspend () -> Unit) {
            testing = true
            reload.update { it + 1 }
            // In the scope of the app: the lock page must end even if this page is gone.
            graph.scope.launch {
                try {
                    action()
                } finally {
                    delay(1_000) // until this page is in front again
                    testing = false
                    reload.update { it + 1 }
                }
            }
        }

        override fun reset() {
            if (!may(AdminRight.ADMIN)) return
            graph.reset.start()
            finish()
        }

        override fun reboot() {
            if (may(AdminRight.ADMIN)) graph.control.reboot()
        }

        override suspend fun removeManagement(): Boolean = withContext(Dispatchers.IO) {
            if (!may(AdminRight.MAIN)) return@withContext false
            try {
                if (!graph.accounts.removeAll()) return@withContext false
                graph.removeManagement()
                graph.showHome()
                withContext(Dispatchers.Main) { finish() }
                true
            } catch (_: RuntimeException) {
                false
            }
        }
    }

    private companion object {
        const val LOCK_TEST_MS = 15_000L

        /** Enough to find a folder and to type a name. */
        const val DIALOG_MS = 3 * 60_000L
        val RULES = listOf(
            UserManager.DISALLOW_FACTORY_RESET to R.string.rule_factory_reset,
            UserManager.DISALLOW_SAFE_BOOT to R.string.rule_safe_boot,
            UserManager.DISALLOW_ADD_USER to R.string.rule_users,
            UserManager.DISALLOW_MODIFY_ACCOUNTS to R.string.rule_accounts,
            UserManager.DISALLOW_DEBUGGING_FEATURES to R.string.rule_usb,
            UserManager.DISALLOW_INSTALL_APPS to R.string.rule_install,
            UserManager.DISALLOW_UNINSTALL_APPS to R.string.rule_uninstall,
        )
    }
}

/** The first bytes, at most [limit]: nobody knows how large a chosen file is. */
private fun InputStream.readUpTo(limit: Int): ByteArray {
    val buffer = ByteArray(limit)
    var size = 0
    while (size < limit) {
        val count = read(buffer, size, limit - size)
        if (count < 0) break
        size += count
    }
    return buffer.copyOf(size)
}
