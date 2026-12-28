package io.github.wi_wissen.goldfish

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isPopup
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.test.core.app.ApplicationProvider
import com.github.takahirom.roborazzi.captureScreenRoboImage
import io.github.wi_wissen.goldfish.config.HomeEntry
import io.github.wi_wissen.goldfish.config.HomeLayout
import io.github.wi_wissen.goldfish.config.HomeList
import io.github.wi_wissen.goldfish.look.Look
import io.github.wi_wissen.goldfish.look.Pictures
import io.github.wi_wissen.goldfish.ui.ArrangeActions
import io.github.wi_wissen.goldfish.ui.Arranger
import io.github.wi_wissen.goldfish.ui.Cells
import io.github.wi_wissen.goldfish.ui.Drop
import io.github.wi_wissen.goldfish.ui.GuppyTheme
import io.github.wi_wissen.goldfish.ui.LocalArranger
import io.github.wi_wissen.goldfish.ui.Piece
import io.github.wi_wissen.goldfish.ui.StartActions
import io.github.wi_wissen.goldfish.ui.StartScreen
import io.github.wi_wissen.goldfish.ui.StartState
import io.github.wi_wissen.goldfish.ui.drop
import io.github.wi_wissen.goldfish.ui.preview
import io.github.wi_wissen.goldfish.ui.shift
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "de-w1280dp-h800dp-land-mdpi")
class ArrangeTest {
    @get:Rule val compose = createComposeRule()
    private val samples = Samples(ApplicationProvider.getApplicationContext())
    private val pictures = Pictures(ApplicationProvider.getApplicationContext())

    private val apps = samples.fewTiles + samples.oldTiles
    private val tiles = apps + samples.pages
    private fun id(label: String) = tiles.first { it.label == label }.id
    private fun item(label: String) = HomeEntry.Item(id(label))

    /** ToonCraft and the website of the school are only in "Alle Apps", and one app is not on this tablet. */
    private val begun = HomeLayout(
        listOf(id("LocalSend")),
        listOf(
            listOf(item("Kamera"), HomeEntry.Item("org.example.gone"), HomeEntry.Folder("Werkzeuge", listOf(id("Rechner"), id("Brave"))), item("Uhr"), item("LernSax")),
            listOf(item("Old round"), item("Old square")),
        ),
    )
    private var now: HomeLayout = begun
    private var end: String? = null
    private lateinit var arranger: Arranger
    private val actions = ArrangeActions({ now = it; end = "done" }, { end = "discard" }, { end = "school" }, { end = "save" })

    /** False: as a pupil sees it. */
    private var arranging by mutableStateOf(true)

    private fun show(layout: HomeLayout = begun, dark: Boolean = false, draft: Boolean = false, files: Boolean = true) {
        now = layout
        val state = StartState("r204-07", apps = apps, bookmarks = samples.pages, files = files, settings = true, backdrop = pictures.backdrop(Look().picture, dark), home = layout)
        compose.setContent {
            GuppyTheme(dark = dark) {
                val scope = rememberCoroutineScope()
                arranger = remember { Arranger(layout, draft, tiles, "Ordner", scope, actions) { now = it } }
                CompositionLocalProvider(LocalArranger provides arranger.takeIf { arranging }) { StartScreen(state, StartActions(), helped = false) }
            }
        }
        compose.mainClock.advanceTimeBy(1_500) // all apps are made in a quiet moment
        compose.waitForIdle()
    }

    private fun tile(label: String): SemanticsNodeInteraction = compose.onNode(hasClickAction() and (hasText(label) or hasContentDescription(label, substring = true)))
    private fun menu(text: String) {
        compose.onNodeWithText(text).performClick()
        compose.waitForIdle()
    }
    private fun place(label: String): Rect = tile(label).fetchSemanticsNode().boundsInRoot
    private val Rect.icon get() = Offset(center.x, top + 30)
    private fun page(at: Int, of: HomeLayout = now) = of.pages[at].map { (it as? HomeEntry.Item)?.item ?: (it as HomeEntry.Folder).name }

    private fun finger(act: androidx.compose.ui.test.TouchInjectionScope.() -> Unit) {
        compose.onAllNodes(isRoot())[0].performTouchInput(act) // a menu is a window of its own
    }

    private fun hold(at: Offset) {
        finger { down(at) }
        compose.mainClock.advanceTimeBy(700)
        compose.waitForIdle()
    }

    private fun go(from: Offset, to: Offset, waitMs: Long = 900) {
        repeat(12) { step ->
            finger { moveTo(from + (to - from) * ((step + 1) / 12f)) }
            compose.mainClock.advanceTimeBy(16)
        }
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(waitMs)
        compose.waitForIdle()
    }

    private fun let() {
        finger { up() }
        compose.mainClock.advanceTimeBy(1_000)
        compose.waitForIdle()
    }

    private fun drag(from: Offset, to: Offset, waitMs: Long = 900) {
        hold(from)
        go(from, to, waitMs)
        let()
    }

    @Test
    fun `an icon is dragged to another place, the others make room, and it can be undone`() {
        show()
        val before = place("Kamera")
        hold(place("LernSax").icon)
        go(place("LernSax").icon, before.icon + Offset(-55f, 0f))
        assertTrue("room while the finger is down", place("Kamera").left > before.left + 50)
        assertEquals("nothing has happened yet", begun, now)
        let()
        assertEquals(listOf(id("LernSax"), id("Kamera"), "org.example.gone", "Werkzeuge", id("Uhr")), page(0))
        menu("Rückgängig")
        assertEquals(begun, now)
        compose.onNodeWithText("Rückgängig").assertIsNotEnabled()
    }

    @Test
    fun `its buttons are there on a tablet whose card is only a name, and nothing jumps while a finger drags`() {
        show(files = false)
        compose.onNodeWithText("Fertig").assertIsDisplayed()
        val before = place("Kamera")
        hold(place("LernSax").icon)
        assertEquals(before, place("Kamera"))
        let()
        compose.onNodeWithText("Fertig").assertIsDisplayed().assertHeightIsAtLeast(40.dp)
    }

    @Test @Config(fontScale = 2f)
    fun `with large text the bar grows, no button is lost`() {
        show(files = false)
        for (text in listOf("Fertig", "Rückgängig")) compose.onNodeWithText(text).assertIsDisplayed()
    }

    @Test
    fun `let go before the others made room counts too`() {
        show()
        drag(place("LernSax").icon, place("Kamera").icon + Offset(-55f, 0f), waitMs = 0)
        assertEquals(id("LernSax"), page(0)[0])
    }

    @Test
    fun `one on another makes a folder, a name is typed where it stands`() {
        show()
        drag(place("LernSax").icon, place("Uhr").icon)
        assertEquals(HomeEntry.Folder("Ordner", listOf(id("Uhr"), id("LernSax"))), now.pages[0].last())
        tile("Ordner Ordner,").performClick()
        compose.waitForIdle()
        compose.onNode(hasSetTextAction() and hasContentDescription("Name des Ordners")).performTextReplacement("werkzeuge")
        compose.onNode(hasSetTextAction() and hasContentDescription("Name des Ordners")).performImeAction()
        compose.waitForIdle()
        assertEquals("a name that is there already is not taken", "Ordner", (now.pages[0].last() as HomeEntry.Folder).name)
        tile("Ordner Ordner,").performClick()
        compose.waitForIdle()
        compose.onNode(hasSetTextAction() and hasContentDescription("Name des Ordners")).performTextReplacement("Lesen")
        captureScreenRoboImage("build/outputs/screenshots/arrange-folder.png")
        compose.onNode(hasSetTextAction() and hasContentDescription("Name des Ordners")).performImeAction()
        compose.waitForIdle()
        assertEquals("Lesen", (now.pages[0].last() as HomeEntry.Folder).name)
    }

    @Test
    fun `into a folder and out of it`() {
        show()
        drag(place("Uhr").icon, place("Werkzeuge").icon)
        assertEquals(3, now.pages[0].filterIsInstance<HomeEntry.Folder>().single().items.size)
        tile("Werkzeuge").performClick()
        compose.waitForIdle()
        val from = place("Rechner").icon
        hold(from)
        go(from, Offset(1100f, 300f))
        assertNull("the folder has closed", arranger.openFolder)
        go(Offset(1100f, 300f), place("Kamera").icon + Offset(-55f, 0f))
        let()
        assertEquals(id("Rechner"), page(0)[0])
        assertEquals(listOf(id("Brave"), id("Uhr")), now.pages[0].filterIsInstance<HomeEntry.Folder>().single().items)
    }

    @Test
    fun `after a drop all apps still come up`() {
        show()
        drag(place("Uhr").icon, place("Werkzeuge").icon, 300)
        assertTrue(now != begun)
        finger { swipe(Offset(640f, 533f), Offset(640f, 133f), 250) }
        compose.waitForIdle()
        assertTrue("all apps are open", arranger.allAppsOpen())
    }

    @Test
    fun `to the next page at the edge, and to a new one beyond the last`() {
        show()
        val from = place("Kamera").icon
        hold(from)
        go(from, Offset(1270f, 300f), waitMs = 1_100)
        assertEquals(1, arranger.page)
        go(Offset(1270f, 300f), place("Old round").icon + Offset(-55f, 0f))
        let()
        assertEquals(listOf(id("Kamera"), id("Old round"), id("Old square")), page(1))
        val again = place("Kamera").icon
        hold(again)
        go(again, Offset(1270f, 300f), waitMs = 1_100)
        go(Offset(1270f, 300f), Offset(600f, 300f))
        let()
        assertEquals(listOf(id("Kamera")), page(2))
    }

    @Test
    fun `into the row at the bottom, and no fifth one`() {
        show()
        val dock = place("LocalSend").icon
        drag(place("Kamera").icon, dock + Offset(110f, 0f))
        assertEquals(listOf(id("LocalSend"), id("Kamera")), now.dock)
        drag(place("Kamera").icon, place("LocalSend").icon + Offset(-50f, 0f))
        assertEquals(listOf(id("Kamera"), id("LocalSend")), now.dock)
        drag(place("Uhr").icon, place("LocalSend").icon + Offset(110f, 0f))
        drag(place("LernSax").icon, place("Uhr").icon + Offset(110f, 0f))
        assertEquals(4, now.dock.size)
        tile("Werkzeuge").performClick()
        compose.waitForIdle()
        val before = now
        val from = place("Rechner").icon
        hold(from)
        go(from, Offset(1100f, 300f))
        go(Offset(1100f, 300f), place("LocalSend").icon + Offset(20f, 0f))
        let()
        assertEquals(before, now)
    }

    @Test
    fun `an app comes from all apps, also from the search, and goes again at the top`() {
        show()
        finger { swipe(Offset(640f, 600f), Offset(640f, 100f), 200) }
        compose.waitForIdle()
        compose.onNode(hasSetTextAction()).performTextInput("toon")
        compose.waitForIdle()
        val from = place("ToonCraft").icon
        hold(from)
        captureScreenRoboImage("build/outputs/screenshots/arrange-menu.png")
        go(from, Offset(400f, 420f))
        captureScreenRoboImage("build/outputs/screenshots/arrange-from-all-apps.png")
        let()
        assertTrue(id("ToonCraft") in page(0))
        val there = place("ToonCraft").icon
        hold(there)
        go(there, Offset(640f, 60f))
        captureScreenRoboImage("build/outputs/screenshots/arrange-away.png")
        let()
        assertEquals(begun, now)
    }

    @Test
    fun `everything goes without dragging`() {
        show()
        tile("Kamera").performClick()
        compose.waitForIdle()
        menu("Verschieben")
        menu("Nach hinten")
        assertEquals("behind the folder, past what is not here", listOf("org.example.gone", "Werkzeuge", id("Kamera"), id("Uhr"), id("LernSax")), page(0))
        tile("Kamera").performClick()
        compose.waitForIdle()
        menu("Verschieben")
        menu("Auf die nächste Seite")
        assertEquals(id("Kamera"), page(1).last())
        tile("Uhr").performClick()
        compose.waitForIdle()
        menu("In einen Ordner")
        compose.onNode(hasText("Werkzeuge") and hasClickAction() and hasAnyAncestor(isPopup())).performClick()
        compose.waitForIdle()
        assertEquals(3, now.pages[0].filterIsInstance<HomeEntry.Folder>().single().items.size)
        tile("LernSax").performClick()
        compose.waitForIdle()
        menu("Vom Startbildschirm nehmen")
        assertTrue(id("LernSax") !in now.items)
        menu("Fertig")
        assertEquals("done", end)
    }

    @Test
    fun `changes are not lost by mistake`() {
        show()
        tile("Kamera").performClick()
        compose.waitForIdle()
        menu("Vom Startbildschirm nehmen")
        compose.onNodeWithContentDescription("Mehr").performClick()
        menu("Verwerfen")
        compose.onNodeWithText("Änderungen verwerfen?").assertExists()
        assertNull(end)
        menu("Abbrechen")
        compose.onNodeWithContentDescription("Mehr").performClick()
        menu("Zur Anordnung der Schule zurück")
        assertNull(end)
    }

    /** Where each icon stands, page by page. */
    private fun seen(layout: HomeLayout): Map<String, Rect> = buildMap {
        val names = layout.pages.map { page -> page.mapNotNull { entry -> (entry as? HomeEntry.Folder)?.name ?: tiles.find { it.id == (entry as HomeEntry.Item).item }?.label } }
        put("the row", place("LocalSend"))
        put("Einstellungen", place("Einstellungen"))
        names.forEachIndexed { at, page ->
            page.forEach { put("$at $it", place(it)) }
            if (at < names.lastIndex) finger { swipeLeft(startX = width * 0.9f, endX = width * 0.1f) }
            compose.waitForIdle()
        }
    }

    private fun sameForPupils(layout: HomeLayout) {
        show(layout)
        val arranged = seen(layout)
        arranging = false
        compose.waitForIdle()
        repeat(layout.pages.size - 1) { finger { swipeRight(startX = width * 0.1f, endX = width * 0.9f) }; compose.waitForIdle() }
        assertEquals(arranged, seen(layout))
        val last = arranged.filterKeys { it.startsWith("0 ") || it == "Einstellungen" }.values.maxOf { it.bottom }
        val row = arranged.getValue("the row").top
        assertTrue("the icons end above the row: $last, $row", last in row - 80..row)
    }

    @Test fun `a pupil finds each icon where it was put, on one page`() = sameForPupils(HomeLayout(listOf(id("LocalSend")), begun.pages.take(1)))

    @Test fun `and on two`() = sameForPupils(begun)

    /** Seven of them: more than a row. */
    @Test fun `and in two rows`() = sameForPupils(HomeLayout(listOf(id("LocalSend")), listOf((apps.drop(1).dropLast(1) + samples.pages).map { HomeEntry.Item(it.id) })))

    @Test
    @Config(qualifiers = "de-w800dp-h1280dp-port-mdpi")
    fun `and upright`() = sameForPupils(begun)

    @Test
    @Config(qualifiers = "de-w360dp-h640dp-port-mdpi")
    fun `and on a phone`() = sameForPupils(begun)

    @Test
    fun `where the finger is`() {
        val cells = Cells(Offset(100f, 100f), 3, 100f, listOf(0f, 100f), 200f, 60f, skip = 1)
        assertEquals("before the first there is one of the row at the bottom", 0, cells.at(Offset(110f, 110f), 4))
        assertEquals(0, cells.at(Offset(210f, 110f), 4))
        assertEquals(2, cells.at(Offset(110f, 210f), 4))
        assertEquals("below the last row", 4, cells.at(Offset(110f, 400f), 4))
        assertEquals("beyond the last one", 4, cells.at(Offset(390f, 250f), 4))
        assertTrue(cells.means(Offset(250f, 130f), 0))
        assertTrue(!cells.means(Offset(205f, 130f), 0))
    }

    @Test
    fun `what is seen keeps its numbers until the finger lets go`() {
        val home = HomeLayout(listOf("d.d"), listOf(listOf(HomeEntry.Item("a.a")), listOf(HomeEntry.Item("b.b"), HomeEntry.Item("c.c"))))
        val a = Piece("a.a")
        val to = Drop.Into(HomeList.Page(1), Piece("c.c"))
        assertEquals(listOf(0, 3), home.preview(a, to).pages.map { it.size })
        assertEquals(listOf("b.b", "a.a", "c.c"), home.drop(a, to, "")!!.items.drop(1))
        assertEquals(1, home.drop(a, to, "")!!.pages.size)
        assertEquals(listOf("a.a", "d.d"), home.preview(a, Drop.Into(HomeList.Dock, Piece("d.d"))).dock)
        assertNull("the first", home.shift(a, HomeList.Page(0), -1) { true })
        assertEquals(listOf("c.c", "b.b"), home.shift(Piece("b.b"), HomeList.Page(1), 1) { true }!!.pages[1].map { (it as HomeEntry.Item).item })
    }

    private fun picture(name: String, dark: Boolean = false, act: () -> Unit = {}) {
        show(dark = dark)
        act()
        captureScreenRoboImage("build/outputs/screenshots/$name.png")
    }

    /** The same start screen, arranged and then as pupils have it. */
    @Test
    fun arrange() {
        picture("arrange")
        arranging = false
        compose.waitForIdle()
        captureScreenRoboImage("build/outputs/screenshots/arrange-for-pupils.png")
    }
    @Test fun arrangeDark() = picture("arrange-dark", true) { hold(place("Kamera").icon) }
    @Test fun arrangeDragged() = picture("arrange-dragged") { place("Kamera").icon.let { hold(it); go(it, place("Uhr").icon + Offset(-55f, 0f)) } }
    @Test fun arrangeOnto() = picture("arrange-onto") { place("Kamera").icon.let { hold(it); go(it, place("Uhr").icon) } }

    @Test
    @Config(qualifiers = "de-w360dp-h640dp-port-mdpi")
    fun arrangePhone() = picture("arrange-phone")
}
