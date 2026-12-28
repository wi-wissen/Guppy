package io.github.wi_wissen.goldfish

import io.github.wi_wissen.goldfish.classroom.KioskPage
import io.github.wi_wissen.goldfish.classroom.Restriction
import io.github.wi_wissen.goldfish.classroom.TeacherKiosk
import io.github.wi_wissen.goldfish.config.AndroidConfig
import io.github.wi_wissen.goldfish.config.AppSet
import io.github.wi_wissen.goldfish.config.Bookmark
import io.github.wi_wissen.goldfish.config.DesktopConfig
import io.github.wi_wissen.goldfish.config.DeviceConfig
import io.github.wi_wissen.goldfish.config.HomeEntry
import io.github.wi_wissen.goldfish.config.HomeLayout
import io.github.wi_wissen.goldfish.config.OpenIn
import io.github.wi_wissen.goldfish.config.WebApp
import io.github.wi_wissen.goldfish.kiosk.ScreenRule
import io.github.wi_wissen.goldfish.kiosk.TemporaryKiosk
import io.github.wi_wissen.goldfish.store.DeviceSettings
import org.junit.Assert.assertEquals
import org.junit.Test

class TeacherKioskTest {
    private val android = AndroidConfig(
        home = HomeLayout(dock = listOf("com.android.chrome"), pages = listOf(listOf(HomeEntry.Folder("Mathe", listOf("org.geogebra", "https://anton.app"))))),
        appSets = listOf(AppSet("Klassen\u200Barbeit", listOf("org.geogebra", "https://anton.app")), AppSet("Nur ANTON", listOf("https://anton.app"))),
        webApps = listOf(WebApp("https://lernsax.example/", null, emptyList(), OpenIn.BROWSER)),
    )
    private val settings = DeviceSettings(
        DeviceConfig("r204", "07"), android, null,
        DesktopConfig(bookmarks = listOf(Bookmark("ANTON", "https://anton.app/"), Bookmark("LernSax", "https://lernsax.example/"))),
    )
    private val installed = setOf("org.geogebra", "com.android.chrome")

    private fun inForce(wanted: Restriction): Restriction {
        val rule = ScreenRule(TeacherKiosk.entries(settings, wanted).toSet(), kioskUntil = 5, kioskSet = wanted.set, kioskHome = wanted.home)
        return TeacherKiosk.inForce(settings, rule) { it in installed }
    }

    @Test
    fun `every website of the school is offered, also one of the browser`() {
        val offers = TeacherKiosk.offers(settings)
        assertEquals(listOf(KioskPage("https://anton.app/", "ANTON"), KioskPage("https://lernsax.example/", "LernSax")), offers.pages)
        assertEquals(true, offers.home)
        assertEquals(listOf("com.android.chrome", "org.geogebra"), TeacherKiosk.packages(settings))
        assertEquals(false, TeacherKiosk.offers(DeviceSettings(settings.device, AndroidConfig(), null, null)).home)
    }

    @Test
    fun `a website alone brings no browser with it`() {
        for (address in listOf("https://anton.app/", "https://lernsax.example/")) {
            assertEquals(listOf(address), TeacherKiosk.entries(settings, Restriction(addresses = listOf(address))))
            assertEquals(Restriction(addresses = listOf(address)), inForce(Restriction(addresses = listOf(address))))
        }
        assertEquals(Restriction(addresses = listOf("https://anton.app/"), set = "Nur ANTON"), inForce(Restriction(set = "Nur ANTON")))
    }

    @Test
    fun `the start page and the lists of the school`() {
        // The list writes the address without the slash; the teacher hears the one that was offered.
        assertEquals(Restriction(listOf("org.geogebra"), listOf("https://anton.app/"), set = "Klassenarbeit"), inForce(Restriction(set = "Klassenarbeit")))
        assertEquals(Restriction(listOf("com.android.chrome", "org.geogebra"), listOf("https://anton.app/"), home = true), inForce(Restriction(home = true)))
        assertEquals(emptyList<String>(), TeacherKiosk.entries(settings, Restriction(set = "Abitur")))
    }

    @Test
    fun `what the school has set for good is no choice of a teacher`() {
        assertEquals(Restriction.NONE, TeacherKiosk.inForce(settings, ScreenRule(setOf("org.geogebra"))) { true })
        assertEquals(Restriction.NONE, TeacherKiosk.inForce(settings, ScreenRule()) { true })
    }

    @Test
    fun `the name of the list outlives the app`() {
        for (kiosk in listOf(
            TemporaryKiosk(3, 99, setOf("org.a", "https://a.example/?x=1&y=2")), TemporaryKiosk(3, 99, setOf("org.a"), home = true),
            TemporaryKiosk(3, 99, setOf("https://a.example"), set = "Klassenarbeit für 7b @home + mehr"),
        )) assertEquals(kiosk, TemporaryKiosk.parse(kiosk.toString()))
        assertEquals(setOf("org.a", "org.b"), TemporaryKiosk.parse("3 99 org.a org.b")?.packages) // of the version before
    }
}
