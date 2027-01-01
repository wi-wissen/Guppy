package io.github.wi_wissen.goldfish

import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Surface
import androidx.compose.ui.res.stringResource
import io.github.wi_wissen.goldfish.config.UpdateProgress
import io.github.wi_wissen.goldfish.config.Versions
import io.github.wi_wissen.goldfish.notices.Notice
import io.github.wi_wissen.goldfish.ui.HandDialog
import io.github.wi_wissen.goldfish.ui.NoticeActions
import io.github.wi_wissen.goldfish.ui.NoticeApp
import io.github.wi_wissen.goldfish.ui.NoticeCard
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.github.takahirom.roborazzi.captureScreenRoboImage
import io.github.wi_wissen.goldfish.admin.FactoryResetProtection
import io.github.wi_wissen.goldfish.apps.AppResult
import io.github.wi_wissen.goldfish.apps.PackageFacts
import io.github.wi_wissen.goldfish.apps.HandState
import io.github.wi_wissen.goldfish.ui.PageProblem
import io.github.wi_wissen.goldfish.ui.UpdateDialog
import io.github.wi_wissen.goldfish.ui.VersionLines
import io.github.wi_wissen.goldfish.ui.WebAppActions
import io.github.wi_wissen.goldfish.ui.WebAppScreen
import io.github.wi_wissen.goldfish.ui.WebAppState
import io.github.wi_wissen.goldfish.webapp.IconPicture
import io.github.wi_wissen.goldfish.drives.DriveProblem
import io.github.wi_wissen.goldfish.files.Unsaved
import io.github.wi_wissen.goldfish.ui.ResetDialog
import io.github.wi_wissen.goldfish.classroom.Block
import io.github.wi_wissen.goldfish.classroom.ShowMode
import io.github.wi_wissen.goldfish.classroom.ShownPicture
import io.github.wi_wissen.goldfish.classroom.Sign
import io.github.wi_wissen.goldfish.devicetest.TestItem
import io.github.wi_wissen.goldfish.devicetest.TestResult
import io.github.wi_wissen.goldfish.devicetest.TestVerdict
import io.github.wi_wissen.goldfish.look.Picture
import io.github.wi_wissen.goldfish.look.Pictures
import io.github.wi_wissen.goldfish.look.Wallpapers
import io.github.wi_wissen.goldfish.reset.ResetState
import io.github.wi_wissen.goldfish.reset.ResetStepId
import io.github.wi_wissen.goldfish.setup.GuidedSwitch
import io.github.wi_wissen.goldfish.ui.AdminActions
import io.github.wi_wissen.goldfish.ui.AdminScreen
import io.github.wi_wissen.goldfish.ui.AdminSection
import io.github.wi_wissen.goldfish.ui.AdminState
import io.github.wi_wissen.goldfish.ui.AppRow
import io.github.wi_wissen.goldfish.ui.BrokenScreen
import io.github.wi_wissen.goldfish.ui.ChooseAccountScreen
import io.github.wi_wissen.goldfish.ui.ClassroomKey
import io.github.wi_wissen.goldfish.ui.CoverScreen
import io.github.wi_wissen.goldfish.ui.PreparingScreen
import io.github.wi_wissen.goldfish.ui.CutOffScreen
import io.github.wi_wissen.goldfish.ui.GuppyTheme
import io.github.wi_wissen.goldfish.ui.KioskChoice
import io.github.wi_wissen.goldfish.ui.LockScreen
import io.github.wi_wissen.goldfish.ui.LoginMessage
import io.github.wi_wissen.goldfish.ui.LoginScreen
import io.github.wi_wissen.goldfish.ui.MissingRight
import io.github.wi_wissen.goldfish.ui.NewPasswordScreen
import io.github.wi_wissen.goldfish.ui.NoticeSheet
import io.github.wi_wissen.goldfish.ui.RaiseState
import io.github.wi_wissen.goldfish.ui.RebootNotice
import io.github.wi_wissen.goldfish.ui.ServerView
import io.github.wi_wissen.goldfish.ui.SetupNeededScreen
import io.github.wi_wissen.goldfish.ui.ShownScreen
import io.github.wi_wissen.goldfish.ui.UnlockKeyScreen
import io.github.wi_wissen.goldfish.ui.ShownWindow
import io.github.wi_wissen.goldfish.ui.SignMenu
import io.github.wi_wissen.goldfish.ui.StartActions
import io.github.wi_wissen.goldfish.ui.StartScreen
import io.github.wi_wissen.goldfish.ui.StartState
import io.github.wi_wissen.goldfish.ui.StuckScreen
import io.github.wi_wissen.goldfish.ui.TeacherSignInScreen
import io.github.wi_wissen.goldfish.ui.NamedScreen
import io.github.wi_wissen.goldfish.ui.StationScreen
import io.github.wi_wissen.goldfish.ui.ViewedPill
import io.github.wi_wissen.goldfish.ui.WithoutDrivesScreen
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private const val TABLET = "de-w1280dp-h800dp-land-mdpi"
private const val TABLET_DARK = "de-w1280dp-h800dp-land-night-mdpi"
private const val PORTRAIT = "de-w600dp-h960dp-port-mdpi"

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = TABLET)
class ScreenshotTest {
    @get:Rule val compose = createComposeRule()

    /** The picture behind the icons has a dark side too. */
    @Composable
    private fun StartState.here() = copy(backdrop = Pictures(ApplicationProvider.getApplicationContext()).backdrop(Picture.Collection(Wallpapers.DEFAULT), isSystemInDarkTheme()))

    private fun shot(name: String, content: @Composable () -> Unit) = compose.bothLooks(name.removeSuffix("-dark"), content)

    private fun save(name: String) {
        compose.waitForIdle()
        captureScreenRoboImage("build/outputs/screenshots/$name.png")
    }

    private val samples = Samples(ApplicationProvider.getApplicationContext())

    private val start = StartState(
        deviceName = "r204-07",
        files = true,
        settings = true,
        backdrop = io.github.wi_wissen.goldfish.look.Pictures(androidx.test.core.app.ApplicationProvider.getApplicationContext())
            .backdrop(Picture.Collection(Wallpapers.DEFAULT), dark = false),
        apps = samples.standardTiles,
        bookmarks = samples.pages,
    ).arranged()

    /** One row of apps: nothing lies under what stands above the start screen. */
    private val oneRow = start.copy(apps = start.apps.take(6)).arranged()

    private val admin = AdminState(
        name = "r204-07", room = "r204", number = "07", schoolKey = "SHA256:9xK2vYFh0example0example0example0example00w",
        model = "samsung SM-X210", accounts = listOf("Frau Müller"), version = "0.1.0", versions = Versions("Guppy 0.1.0", UpdateProgress.CURRENT, "16", LocalDate.parse("2026-11-05"), UpdateProgress.WAITING, LocalDate.parse("2026-12-30")), ssid = "Schule",
        apps = listOf(
            AppRow("a", "LocalSend", "1.17.0", AppResult.CURRENT), AppRow("b", "GeoGebra", "5.2", AppResult.LOADING),
            AppRow("org.example.app", "org.example.app", null, AppResult.WRONG_SIGNER),
        ),
        updating = true, selfUpdate = AppResult.CURRENT,
        homeWithout = listOf("org.example.other", "https://old.example.org"),
        kioskPackages = setOf("a"), kioskEnabled = true,
        kioskChoices = listOf(KioskChoice("a", "LocalSend"), KioskChoice("c", "Chrome"), KioskChoice("b", "GeoGebra")),
        rules = listOf(
            R.string.rule_factory_reset, R.string.rule_safe_boot, R.string.rule_users, R.string.rule_accounts,
            R.string.rule_usb, R.string.rule_install, R.string.rule_uninstall,
        ).map { it to true },
        recovery = FactoryResetProtection.NO_ACCOUNTS,
        settingsGaps = emptyList(),
        server = ServerView("r12-01", "ABCD EFGH IJKL MNOP"),
        lastReset = "28.12.2026, 07:52" to null,
        test = mapOf(
            TestItem.DEVICE_OWNER to TestResult(TestVerdict.OK), TestItem.CAPTURE to TestResult(TestVerdict.OK),
            TestItem.ACCESSIBILITY to TestResult(TestVerdict.OK), TestItem.NOTICES to TestResult(TestVerdict.OK), TestItem.SETTINGS to TestResult(TestVerdict.OK),
            TestItem.CLEAR_APPS to TestResult(TestVerdict.FAILED, "com.example.notes"),
        ),
    )

    @Test fun versionsOld() = shot("versions-old") {
        Surface { Box(Modifier.padding(24.dp)) { VersionLines(Versions("Guppy 0.1.0", UpdateProgress.LOADING, "13", LocalDate.parse("2026-01-05"), UpdateProgress.CURRENT, null, LocalDate.parse("2026-02-02")), LocalDate.parse("2027-01-01")) } }
    }
    @Test fun updateDialog() = shot("update-dialog") { UpdateDialog("r204-07", {}) { } }
    @Test fun updateNotice() = shot("update-notice", above { RebootNotice(stringResource(R.string.update_notice)) })

    @Test fun start() = shot("start") { StartScreen(start.here(), StartActions()) }
    @Test fun startQuickSettings() = shot("start-quick-settings") {
        StartScreen(start.copy(raise = RaiseState(connected = true)).here(), StartActions(), panelOpen = true) { said() }
    }

    /** With the note, which on a tablet is a window of its own. */
    @Composable
    private fun Watched(state: StartState, open: Boolean = false) {
        StartScreen(state.copy(watched = true, blocks = setOf(Block.INTERNET, Block.LOCALSEND), raise = RaiseState(true, Sign.QUESTION)).here(), StartActions(), panelOpen = open) { said() }
        Box(Modifier.fillMaxWidth(), Alignment.TopCenter) { ViewedPill(false, Sign.QUESTION) { } }
    }

    @Composable
    private fun said() = NoticeSheet(
        listOf(
            Notice("a", "chat", "Klasse 7b", "Anna: Das Arbeitsblatt für morgen liegt in „Meine Dateien“.", 2, listOf(Notice.Action(0, "Gelesen")), opens = true),
            Notice("b", "files", "Physik.pdf", "Wird geladen", 1, stays = true),
        ),
        samples::noticeApp, NoticeActions(), { },
    )

    @Test fun startWatched() = shot("start-watched") { Watched(start) }
    @Test fun startWatchedOpen() = shot("start-watched-quick-settings") { Watched(start, open = true) }
    @Test @Config(qualifiers = "de-w360dp-h640dp-port-mdpi") fun phoneWatched() = shot("phone-watched") { Watched(start) }
    @Test @Config(qualifiers = "de-w360dp-h640dp-port-mdpi") fun phoneWatchedOpen() = shot("phone-watched-quick-settings") { Watched(start, open = true) }

    @Test
    @Config(qualifiers = PORTRAIT)
    fun startKiosk() = shot("start-kiosk-portrait") {
        StartScreen(start.copy(kiosk = true, home = null, settings = false, kioskUntil = "10:30", apps = start.apps.take(2), bookmarks = emptyList()).here(), StartActions())
    }

    @Test fun startTeacher() = shot("start-teacher") { StartScreen(start.copy(teacher = true, lockMissing = true, classroom = true).here(), StartActions()) }

    @Test
    fun `a teacher sets the screen lock from the start screen`() {
        var set = 0
        compose.setContent { GuppyTheme { StartScreen(start.copy(teacher = true, lockMissing = true), StartActions(setLock = { set++ })) } }
        compose.onNodeWithText("Einrichten").performClick()
        assertEquals(1, set)
    }

    @Test fun startEmpty() = shot("start-empty") { StartScreen(start.copy(apps = emptyList(), bookmarks = emptyList()).here(), StartActions()) }

    @Test
    fun resetAsksFirst() {
        var resets = 0
        // In the kiosk there are no settings, but an admin finds the way.
        compose.setContent { GuppyTheme { StartScreen(start.copy(kiosk = true, home = null, settings = false), StartActions(reset = { resets++ })) } }
        compose.onNodeWithText("Einstellungen").assertDoesNotExist()
        compose.onNodeWithText("Nur bestimmte Apps").performClick()
        compose.onNodeWithText("Geräte-Einrichtung").assertExists()
        compose.onNodeWithText("Zurücksetzen").performClick()
        compose.onNodeWithText("Tablet zurücksetzen?").assertExists()
        save("reset-dialog")
        compose.onNodeWithText("Abbrechen").performClick()
        assertEquals(0, resets)
    }

    private val refused = Unsaved(2, listOf("Aufsatz.odt", "Bild.png", "Messung.csv", "Plakat.pdf"), DriveProblem.UNREACHABLE)

    @Test fun startUnsaved() = shot("start-unsaved") { StartScreen(start.copy(unsaved = refused).here(), StartActions()) }

    @Test fun startWaiting() = shot("start-unsaved-waiting") { StartScreen(start.copy(unsaved = Unsaved(waiting = 3)).here(), StartActions()) }

    @Test fun startLost() = shot("start-unsaved-lost") { StartScreen(start.copy(lost = true, user = null).here(), StartActions()) }

    @Test fun startCutOff() = shot("start-cut-off") { StartScreen(start.copy(cutOff = true, user = null).here(), StartActions()) }

    @Test fun cutOff() = shot("cut-off") { CutOffScreen({}, {}) }

    @Test
    fun resetSaysWhatIsNotSaved() {
        shot("reset-unsaved") { ResetDialog(3, {}, {}) }
        compose.onNodeWithText("3 Dateien sind noch nicht auf dem Netzlaufwerk", substring = true).assertExists()
    }

    @Test
    fun saveAgain() {
        var again = 0
        compose.setContent { GuppyTheme { StartScreen(start.copy(unsaved = refused), StartActions(saveAgain = { again++ })) } }
        compose.onNodeWithText("Erneut versuchen").performClick()
        assertEquals(1, again)
    }

    @Test fun coverSaving() = shot("cover-saving") { CoverScreen(ResetState.Running(null, 0, 7), saving = true) }

    @Test fun localsendPreparing() = shot("localsend-preparing") { PreparingScreen() }

    @Test fun cover() = shot("cover") { CoverScreen(ResetState.Running(ResetStepId.STORAGE, 1, 7)) }

    @Test fun lock() = shot("lock") { LockScreen("09:41" to "Montag, 28. Dezember") }

    @Test fun station() = shot("station") { StationScreen(null, true, "0.1.0", {}) }

    @Test
    @Config(qualifiers = "de-w600dp-h960dp-port-mdpi")
    fun stationClosed() = shot("station-closed-portrait") { StationScreen(null, false, "0.1.0", {}) }

    @Test fun stationAtWork() = shot("station-name") { StationScreen("r204-07", true, "0.1.0", {}) }

    @Test fun named() = shot("named") { NamedScreen("r204-07", emptyList(), {}, {}) }

    @Test
    @Config(qualifiers = "en-w600dp-h960dp-port-mdpi")
    fun namedEnglish() = shot("named-english-portrait") { NamedScreen("r204-07", GuidedSwitch.entries, {}, {}) }

    @Test fun startNoticesMissing() = shot("start-notices-missing") { StartScreen(start.copy(noticesMissing = true).here(), StartActions()) }

    @Test fun startHelpMissing() = shot("start-help-missing") { StartScreen(start.copy(helpMissing = true).here(), StartActions()) }

    @Test fun setupNeeded() = shot("setup-needed") { SetupNeededScreen("0.1.0", false) }

    @Test fun broken() = shot("broken") { BrokenScreen {} }

    @Test fun withoutDrives() = shot("files-without-drives") { WithoutDrivesScreen("Frau Beyer", null, {}, {}, {}) }

    @Test fun teacherSignIn() = shot("classroom-sign-in") { TeacherSignInScreen(null, {}, {}, {}) }

    @Test
    fun classroomIsAmongAllAppsForEverybody() {
        val opened = mutableListOf<String>()
        val actions = StartActions(classroom = { opened += "classroom" })
        val open = androidx.compose.runtime.mutableStateOf(false)
        compose.setContent { GuppyTheme { androidx.compose.runtime.key(open.value) { StartScreen(start.copy(classroom = false, classroomSignIn = true).here(), actions, allAppsOpen = open.value) } } }
        compose.onNodeWithText("Klassenraum").assertDoesNotExist()
        open.value = true
        compose.onNodeWithText("Klassenraum").performClick()
        assertEquals(listOf("classroom"), opened)
    }

    @Test fun teacherSignInOther() = shot("classroom-sign-in-other") { TeacherSignInScreen("mia.muster", {}, {}, {}) }

    @Test fun stuck() = shot("stuck") { StuckScreen({}, {}) }

    @Test fun accountsChoose() = shot("accounts-choose") { ChooseAccountScreen(listOf("Frau Müller", "Herr Weber"), {}, {}, {}) }

    @Test
    fun aNewUserNeedsAPasswordTwice() {
        val sent = mutableListOf<String>()
        val actions = object : AdminActions {
            override suspend fun addAccount(name: String, password: String): String? {
                sent += "$name $password"
                return null
            }
        }
        compose.setContent { GuppyTheme { AdminScreen(admin.copy(accounts = listOf("Frau Müller")), actions, AdminSection.USERS) } }
        fun type(field: String, text: String) = compose.onNodeWithText(field).performScrollTo().performTextReplacement(text)
        val add = compose.onNodeWithText("Hinzufügen")
        type("Name", "frau müller")
        type("Passwort", "geheim12")
        type("Passwort wiederholen", "geheim12")
        add.assertIsNotEnabled() // the name is taken
        type("Name", "Herr Weber")
        add.assertIsEnabled()
        type("Passwort wiederholen", "geheim13")
        add.assertIsNotEnabled()
        type("Passwort", "abc")
        type("Passwort wiederholen", "abc")
        add.assertIsNotEnabled() // too short
        type("Passwort", "geheim12")
        type("Passwort wiederholen", "geheim12")
        add.performScrollTo().performClick()
        compose.waitUntil(10_000) { sent.isNotEmpty() }
        assertEquals(listOf("Herr Weber geheim12"), sent)
    }

    @Test fun login() = shot("login") { LoginScreen(false, LoginMessage.Wrong, false, {}, {}, {}) }

    @Test
    fun loginSendsThePassword() {
        val sent = mutableListOf<String>()
        compose.setContent { GuppyTheme { LoginScreen(false, null, false, {}, {}, sent::add) } }
        compose.onNodeWithText("Admin-Passwort").performTextInput("secret")
        compose.onNodeWithText("Öffnen").performClick()
        assertEquals(listOf("secret"), sent)
    }

    @Test
    @Config(qualifiers = TABLET_DARK)
    fun loginDark() = shot("login-wait-dark") { LoginScreen(false, LoginMessage.Wait("0:27"), true, {}, {}, {}) }

    private fun above(content: @Composable () -> Unit): @Composable () -> Unit = {
        Box {
            StartScreen(oneRow.copy(blocks = setOf(Block.INTERNET, Block.WEBFILTER, Block.LOCALSEND)), StartActions())
            Column(Modifier.align(Alignment.TopCenter), horizontalAlignment = Alignment.CenterHorizontally) { content() }
        }
    }

    @Test fun viewed() = shot("classroom-viewed", above {
        ViewedPill(false, Sign.QUESTION) {}
        SignMenu(Sign.QUESTION, setOf(Block.INTERNET, Block.WEBFILTER, Block.DRIVES, Block.LOCALSEND, Block.STORAGE, Block.MEDIA)) {}
    })

    @Test
    @Config(qualifiers = TABLET_DARK)
    fun controlled() = shot("classroom-controlled-dark", above {
        RebootNotice(stringResource(R.string.reboot_notice, "42"))
        ViewedPill(true, null) {}
        SignMenu(null, emptySet()) {}
    })

    @Test fun shownFull() = shot("classroom-shown") { ShownScreen(ShownPicture(Lessons.slide(), ShowMode.FULLSCREEN, "r204-00")) }

    @Test fun shownWindow() = shot("classroom-shown-window") {
        Box {
            StartScreen(oneRow.here(), StartActions())
            Box(Modifier.align(Alignment.CenterEnd).size(560.dp, 398.dp)) {
                ShownWindow(ShownPicture(Lessons.slide(), ShowMode.WINDOW, "r204-00"), Modifier) {}
            }
        }
    }

    @Test
    fun signs() {
        val raised = mutableListOf<Sign?>()
        compose.setContent { GuppyTheme { SignMenu(Sign.DONE, emptySet(), raised::add) } }
        compose.onNodeWithText("Bitte langsamer").performClick()
        compose.onNodeWithText("Fertig").performClick()
        assertEquals("the second takes the raised one back", listOf(Sign.SLOWER, null), raised)
    }

    private fun page(section: AdminSection, name: String = "admin-${section.name.lowercase()}") =
        shot(name) { AdminScreen(admin, object : AdminActions {}, section) }

    @Test fun adminServer() = page(AdminSection.SERVER)

    /** With the admin password: what needs the main password is still there, says so and does not react. */
    @Test
    fun adminWithTheAdminPassword() {
        val shown = mutableStateOf(AdminSection.DEVICE)
        var asked = 0
        val actions = object : AdminActions {
            override fun askMain() { asked++ }
            override suspend fun saveDevice(room: String, number: String, teacher: Boolean) = error("not allowed")
            override fun openSettings() = error("not allowed")
        }
        val state = admin.copy(hasMain = false, missing = listOf(MissingRight.INPUT), classroom = ClassroomKey.NEEDS_KEY, server = ServerView("r12-01", "ABCD EFGH IJKL MNOP"))
        compose.setContent { GuppyTheme { key(shown.value) { AdminScreen(state, actions, shown.value) } } }
        for (section in AdminSection.entries) {
            shown.value = section
            compose.waitForIdle()
            val notes = compose.onAllNodesWithText("Was ausgegraut ist, geht nur mit dem Hauptpasswort.").fetchSemanticsNodes().size
            val free = section in setOf(AdminSection.APPS, AdminSection.KIOSK, AdminSection.TEST)
            assertEquals(section.name, if (free) 0 else 1, notes)
            if (!free) save("admin-lessons-${section.name.lowercase()}")
        }
        shown.value = AdminSection.DEVICE
        compose.waitForIdle()
        compose.onNodeWithText("Raum").assertIsNotEnabled()
        compose.onNodeWithText("Datei wählen").assertIsNotEnabled()
        compose.onNodeWithText("Eingeben").performClick()
        assertEquals(1, asked)
        shown.value = AdminSection.MANAGEMENT
        compose.waitForIdle()
        compose.onAllNodesWithText("Neu starten").onLast().assertIsEnabled()
        compose.onNodeWithText("Entfernen").assertIsNotEnabled()
        compose.onNodeWithText("Öffnen").assertIsNotEnabled()
        shown.value = AdminSection.SERVER
        compose.waitForIdle()
        compose.onNodeWithText("Trennen").assertIsNotEnabled()
        compose.onNodeWithText("Einstellungen jetzt holen").assertIsEnabled()
    }

    @Test
    fun aNewNameWithoutASchoolServerNeedsTheKeyAgain() {
        val hint = "Nach dieser Änderung braucht der Klassenraum"
        compose.setContent { GuppyTheme { AdminScreen(admin.copy(renamedNeedsKey = true), object : AdminActions {}, AdminSection.DEVICE) } }
        compose.onAllNodesWithText(hint, substring = true).assertCountEquals(0)
        compose.onNodeWithText("Nummer").performTextReplacement("08")
        compose.onNodeWithText(hint, substring = true).assertExists()
    }

    @Test fun unlockKey() = shot("unlock-key") { UnlockKeyScreen(false, null, {}, {}) }

    @Test fun loginMain() = shot("login-main") { LoginScreen(false, null, true, {}, {}, {}) }

    @Test fun adminMissingRights() = shot("admin-missing-rights") {
        AdminScreen(admin.copy(missing = MissingRight.entries, settingsGaps = listOf("accessibility service"), recovery = FactoryResetProtection.ACTIVE), object : AdminActions {}, AdminSection.PROTECTION)
    }

    @Test
    fun pairingComparesTheCode() {
        val pairs = mutableListOf<String>()
        val actions = object : AdminActions {
            override suspend fun inspectServer(address: String) = if (address == "r12-01") "ABCD EFGH IJKL MNOP" to null else null to "Der Schulserver ist nicht erreichbar."
            override suspend fun pairServer(password: CharArray): String? { pairs += password.concatToString(); return null }
        }
        compose.setContent { GuppyTheme { AdminScreen(admin.copy(server = ServerView()), actions, AdminSection.SERVER) } }
        val address = compose.onNodeWithText("Name oder Adresse des Servers")
        address.performTextInput("r12-01")
        compose.onNodeWithText("Verbinden").performClick()
        compose.onNodeWithText("ABCD EFGH IJKL MNOP").assertExists()
        save("admin-server-compare")
        compose.onNodeWithText("Hauptpasswort des Servers").performTextInput("server password")
        compose.onAllNodesWithText("Verbinden").onLast().performClick()
        compose.waitForIdle()
        assertEquals(listOf("server password"), pairs)
        compose.onNodeWithText("ABCD EFGH IJKL MNOP").assertDoesNotExist()
    }

    @Test fun newPassword() = shot("files-new-password") { NewPasswordScreen(false, null, {}) {} }

    @Test fun adminDevice() = page(AdminSection.DEVICE)
    @Test fun adminWifi() = page(AdminSection.WIFI)
    @Test fun adminApps() = page(AdminSection.APPS)
    @Test fun adminUsers() = page(AdminSection.USERS)
    @Test fun adminAppByHand() = shot("admin-app-by-hand") {
        val facts = PackageFacts("org.example.physik", 42, "4.2", setOf("affdb124d3f4720c2f98dbca9eacba0514fba4306e20a2786c861c3c0d6ff292"))
        HandDialog(HandState.Ready("Physik-Labor", facts, null, false, 3), object : AdminActions {})
    }
    @Test fun adminKiosk() = page(AdminSection.KIOSK)
    @Test fun adminProtection() = page(AdminSection.PROTECTION)
    @Test fun adminTest() = page(AdminSection.TEST)
    @Test fun adminManagement() = page(AdminSection.MANAGEMENT)

    @Test
    @Config(qualifiers = TABLET_DARK)
    fun adminDark() = page(AdminSection.APPS, "admin-apps-dark")

    @Test
    @Config(qualifiers = PORTRAIT)
    fun adminPortrait() = page(AdminSection.DEVICE, "admin-device-portrait")

    /** The measurement itself: grey on white is found. */
    @Test
    fun `pale text is found`() {
        val found = runCatching { compose.bothLooks("pale") { Text("Kaum zu lesen", Modifier.background(Color.White).padding(8.dp), color = Color(0xFF9A9A9A)) } }.exceptionOrNull()
        assertTrue("$found", "light: Kaum zu lesen" in found?.message.orEmpty())
    }
    private val website = WebAppState("ANTON", IconPicture.rounded(IconPicture.letter("ANTON", "https://anton.app/")).asImageBitmap(), color = 0xFF1E7463.toInt())

    private fun website(name: String, state: WebAppState) = shot(name) {
        WebAppScreen(state, WebAppActions()) { modifier -> Box(modifier.background(Color.White)) }
    }

    @Test fun webApp() = website("web-app-splash", website.copy(splash = true))
    @Test fun webAppPull() = website("web-app-pull", website.copy(pull = 0.7f))
    @Test @Config(qualifiers = TABLET_DARK) fun webAppFiltered() = website("web-app-filtered-dark", website.copy(problem = PageProblem.FILTERED))
    @Test @Config(qualifiers = PORTRAIT) fun webAppOffline() = website("web-app-offline-portrait", website.copy(problem = PageProblem.OFFLINE))
    @Test fun webAppSignIn() = website("web-app-sign-in", website.copy(asking = "plan.schule.example"))

    @Test fun webAppNote() = shot("web-app-note") {
        val messages = remember { SnackbarHostState() }
        LaunchedEffect(Unit) { messages.showSnackbar("video.example.org gehört nicht zu ANTON.", duration = SnackbarDuration.Indefinite) }
        WebAppScreen(website, WebAppActions(), messages) { modifier -> Box(modifier.background(Color.White)) }
    }

    private val said = listOf(
        Notice("a", "org.example.chat", "Klasse 7b", "Anna: Das Arbeitsblatt für morgen liegt in „Meine Dateien“.", 2, listOf(Notice.Action(0, "Gelesen")), opens = true),
        Notice("b", "org.example.calendar", "Projektarbeit", "In 10 Minuten, Raum 204", 1, opens = true),
    )

    private fun app(name: String) = NoticeApp(if (name.endsWith("chat")) "Schulnachrichten" else "Kalender", null)

    @Composable
    private fun Notes() = Column(Modifier.width(480.dp).padding(8.dp), verticalArrangement = Arrangement.spacedBy(24.dp)) {
        said.forEach { NoticeCard(it, app(it.app), NoticeActions()) }
    }

    @Test fun notices() = shot("notices") { Notes() }

    @Test
    @Config(qualifiers = TABLET_DARK)
    fun noticesDark() = shot("notices-dark") { Notes() }

    @Test
    @Config(fontScale = 2f)
    fun noticesLarge() = shot("notices-large-text") { Notes() }
}
