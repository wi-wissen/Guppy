package io.github.wi_wissen.goldfish

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.github.takahirom.roborazzi.captureScreenRoboImage
import io.github.wi_wissen.goldfish.apps.AppResult
import io.github.wi_wissen.goldfish.config.HomeEntry
import io.github.wi_wissen.goldfish.config.HomeLayout
import io.github.wi_wissen.goldfish.config.UpdateProgress
import io.github.wi_wissen.goldfish.config.Versions
import io.github.wi_wissen.goldfish.controls.ControlsState
import io.github.wi_wissen.goldfish.look.Choice
import io.github.wi_wissen.goldfish.look.Look
import io.github.wi_wissen.goldfish.look.Pictures
import io.github.wi_wissen.goldfish.ui.*
import java.time.LocalDate
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.GraphicsMode

/** The pages of a pupil and "Geräte-Einrichtung" on the screens of phones. */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PhoneTest(private val name: String, private val qualifiers: String) {
    @get:Rule val compose = createComposeRule()

    private val samples = Samples(ApplicationProvider.getApplicationContext())
    private val backdrop = Pictures(ApplicationProvider.getApplicationContext()).backdrop(Look().picture, false)
    private val controls = ControlsState(sound = 6, brightness = 0.7f, rotates = true, wifi = ControlsState.Wifi.INTERNET, battery = 82, charging = true)
    private val start = StartState(
        deviceName = "r204-07", files = true, settings = true, user = "mia.muster", backdrop = backdrop,
        apps = samples.standardTiles, bookmarks = samples.pages, date = "Montag, 28. Dezember",
    ).arranged()
    private val ids = samples.standardTiles.associate { it.label to it.id }
    private val school = start.copy(
        home = HomeLayout(listOf(ids.getValue("Brave"), ids.getValue("LocalSend")), listOf(listOf(HomeEntry.Folder("Kreativ", ids.values.drop(2)), HomeEntry.Item(samples.pages[0].id), HomeEntry.Item(samples.pages[1].id)))),
    )
    private val calculator = start.copy(kiosk = true, home = null, byTeacher = true, kioskUntil = "10:30", settings = false, bookmarks = emptyList(), apps = start.apps.take(1))
    private val settings = SettingsState(files = true, user = "mia.muster", deviceName = "r204-07", room = "r204", model = "Google Pixel 8a", versions = Versions("Guppy 0.1.0", UpdateProgress.CURRENT, "16", LocalDate.parse("2026-11-05"), UpdateProgress.CURRENT), controls = controls)
    private val admin = AdminState(
        name = "r204-07", room = "r204", number = "07", model = "Google Pixel 8a", version = "0.1.0", versions = Versions("Guppy 0.1.0", UpdateProgress.CURRENT, "16", LocalDate.parse("2026-11-05"), UpdateProgress.WAITING, LocalDate.parse("2026-12-30")), ssid = "Schule",
        apps = listOf(AppRow("a", "LocalSend", "1.17.0", AppResult.CURRENT), AppRow("b", "GeoGebra", "5.2", AppResult.LOADING)), selfUpdate = AppResult.CURRENT,
    )
    private val rows = listOf(FileRow("a", "Physik", true, "18.12.2026, 10:12"), FileRow("b", "Aufsatz.odt", false, "24 kB · 20.12.2026, 09:30"), FileRow("c", "Plakat.pdf", false, "1,8 MB · 21.12.2026, 11:05"))

    private val pages: List<Pair<String, @Composable () -> Unit>> = listOf(
        "start" to { StartScreen(start, StartActions(), helped = false) },
        "all" to { StartScreen(start, StartActions(), allAppsOpen = true, helped = false) },
        "calculator" to { StartScreen(calculator, StartActions(), helped = false) },
        "folder" to { StartScreen(school, StartActions(), helped = false) },
        "settings" to { SettingsScreen(settings, SettingsActions(), start = null) { } },
        "display" to { SettingsScreen(settings, SettingsActions(), start = SettingsSection.LOOK) { AppearancePane(AppearanceState(Choice(), Look(), backdrop = backdrop)) { } } },
        "controls" to { SettingsScreen(settings, SettingsActions(), start = SettingsSection.CONTROLS) { } },
        "lock" to { LockScreen("09:41" to "Montag, 28. Dezember") },
        "sign-in" to { SignInScreen(SignInState(listOf(ServiceChoice("Schulserver", false), ServiceChoice("LernSax", true))), {}) { _, _, _ -> } },
        "files" to { FolderScreen(FolderState("Mein Laufwerk", "mia.muster", rows), object : FolderActions {}) },
        "admin" to { AdminScreen(admin, object : AdminActions {}, AdminSection.APPS) },
        "admin-device" to { AdminScreen(admin, object : AdminActions {}, AdminSection.DEVICE) },
        "users" to { AdminScreen(admin, object : AdminActions {}, AdminSection.USERS) },
        "choose" to { ChooseAccountScreen(listOf("Frau Müller", "Herr Weber"), {}, {}, {}) },
        "login" to { LoginScreen(false, LoginMessage.Wrong, false, {}, {}, {}) },
    )

    @Test
    fun pages() {
        RuntimeEnvironment.setQualifiers(qualifiers)
        var at by mutableStateOf(0)
        compose.setContent { GuppyTheme(false) { key(at) { pages[at].second() } } }
        pages.forEachIndexed { which, (page, _) ->
            at = which
            compose.waitForIdle()
            if (page == "folder") {
                compose.onNodeWithText("Kreativ").performClick()
                compose.waitForIdle()
            }
            captureScreenRoboImage("build/outputs/screenshots/phone-$name-$page.png")
        }
        assertTrue(pages.isNotEmpty())
    }

    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
        fun sizes() = listOf(
            arrayOf("small", "de-w360dp-h640dp-port-mdpi"),
            arrayOf("small-wide", "de-w640dp-h360dp-land-mdpi"),
            arrayOf("large", "de-w411dp-h914dp-port-mdpi"),
            arrayOf("large-wide", "de-w914dp-h411dp-land-mdpi"),
        )
    }
}
