package io.github.wi_wissen.goldfish

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.test.core.app.ApplicationProvider
import com.github.takahirom.roborazzi.captureScreenRoboImage
import io.github.wi_wissen.goldfish.config.HomeEntry
import io.github.wi_wissen.goldfish.config.HomeLayout
import io.github.wi_wissen.goldfish.config.HomeList
import io.github.wi_wissen.goldfish.look.Look
import io.github.wi_wissen.goldfish.look.Pictures
import io.github.wi_wissen.goldfish.ui.ArrangeActions
import io.github.wi_wissen.goldfish.ui.ArrangeScreen
import io.github.wi_wissen.goldfish.ui.ArrangeState
import io.github.wi_wissen.goldfish.ui.Drop
import io.github.wi_wissen.goldfish.ui.GuppyTheme
import io.github.wi_wissen.goldfish.ui.Piece
import io.github.wi_wissen.goldfish.ui.Spot
import io.github.wi_wissen.goldfish.ui.StartTile
import io.github.wi_wissen.goldfish.ui.beginning
import io.github.wi_wissen.goldfish.ui.drop
import io.github.wi_wissen.goldfish.ui.dropAt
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

    private val tiles = samples.tiles + samples.oldTiles + samples.pages + samples.page("Moodle")
    private fun id(label: String) = tiles.first { it.label == label }.id
    private fun item(label: String) = HomeEntry.Item(id(label))
    private val labels = tiles.map { it.label }

    /** The first is in the dock, the third and fourth in a folder, and one app is not on this tablet. */
    private val begun = HomeLayout(
        listOf(id(labels[0])),
        listOf(item(labels[1]), HomeEntry.Item("org.example.gone"), HomeEntry.Folder("Mathe", listOf(id(labels[2]), id(labels[3]))), item(labels[4]), item(labels[5])),
    )
    private var now: HomeLayout = begun
    private var end: String? = null
    private val actions = object : ArrangeActions {
        override fun changed(layout: HomeLayout) { now = layout }
        override fun done(layout: HomeLayout) { now = layout; end = "done" }
        override fun discard() { end = "discard" }
        override fun backToSchool() { end = "school" }
    }

    private fun show(state: ArrangeState = ArrangeState(begun, tiles, byHand = true), dark: Boolean = false) {
        compose.setContent { GuppyTheme(dark = dark) { ArrangeScreen(state, actions) } }
        compose.waitForIdle()
    }

    private fun tile(label: String): SemanticsNodeInteraction = compose.onNode(hasText(label) and hasClickAction())
    private fun menu(text: String) = compose.onNodeWithText(text).performClick()

    private fun drag(from: SemanticsNodeInteraction, to: Offset, hold: Boolean = false) {
        val start = from.fetchSemanticsNode().boundsInRoot.center
        compose.onRoot().performTouchInput {
            down(start)
            advanceEventTime(viewConfiguration.longPressTimeoutMillis + 100)
            repeat(10) { moveTo(start + (to - start) * ((it + 1) / 10f), 30) }
            if (!hold) up()
        }
        compose.waitForIdle()
    }

    private fun place(label: String) = tile(label).fetchSemanticsNode().boundsInRoot

    @Test
    fun `an app is dragged before another one, and undone`() {
        show()
        drag(tile(labels[5]), place(labels[1]).let { Offset(it.left + 6, it.center.y) })
        assertEquals(id(labels[5]), (now.grid[0] as HomeEntry.Item).item)
        assertTrue("what is not here keeps its place", now.grid[2] == HomeEntry.Item("org.example.gone"))
        menu("Rückgängig")
        assertEquals(begun, now)
        compose.onNodeWithText("Rückgängig").assertIsNotEnabled()
    }

    @Test
    fun `one on another makes a folder, which gets a name`() {
        show()
        drag(tile(labels[5]), place(labels[4]).center)
        assertEquals(HomeEntry.Folder("Ordner", listOf(id(labels[4]), id(labels[5]))), now.grid.last())
        compose.onNode(hasSetTextAction()).performTextReplacement("mathe")
        compose.onNodeWithText("1 bis 40 Zeichen, und kein anderer Ordner darf so heißen.").assertExists()
        compose.onNode(hasSetTextAction()).performTextReplacement("Karten")
        compose.onNode(hasSetTextAction()).assertExists()
        captureScreenRoboImage("build/outputs/screenshots/arrange-folder.png")
        compose.onAllNodes(hasText("Fertig") and hasClickAction())[1].performClick()
        assertEquals("Karten", (now.grid.last() as HomeEntry.Folder).name)
    }

    @Test
    fun `into the dock, off the start screen and out of a folder`() {
        show()
        drag(tile(labels[5]), place(labels[5]).let { Offset(it.center.x, compose.onNodeWithContentDescription("Reihe unten", substring = true).fetchSemanticsNode().boundsInRoot.center.y) })
        assertEquals(listOf(id(labels[0]), id(labels[5])), now.dock)
        drag(tile(labels[4]), Offset(900f, 760f))
        assertTrue(id(labels[4]) !in now.items)
        menu("Mathe, Ordner mit 2 Symbolen".takeIf { compose.onAllNodes(hasText(it)).fetchSemanticsNodes().isNotEmpty() } ?: "Mathe")
        menu("Öffnen und umbenennen")
        drag(tile(labels[2]), place(labels[1]).let { Offset(it.left + 6, it.center.y) })
        assertEquals(id(labels[2]), (now.grid[0] as HomeEntry.Item).item)
        compose.onNode(hasSetTextAction()).assertDoesNotExist()
    }

    @Test
    fun `everything goes without dragging`() {
        show()
        tile(labels[1]).performClick()
        menu("Nach hinten")
        assertEquals("behind the folder, past what is not here", item(labels[1]), now.grid[2])
        tile(labels[1]).performClick()
        menu("In die Reihe unten legen")
        assertEquals(2, now.dock.size)
        tile(labels[4]).performClick()
        menu("In einen Ordner legen …")
        compose.onNode(hasText("Mathe") and hasClickAction() and !androidx.compose.ui.test.hasContentDescription("Mathe", substring = true)).performClick()
        assertEquals(3, (now.grid.first { it is HomeEntry.Folder } as HomeEntry.Folder).items.size)
        tile(labels[5]).performClick()
        menu("Vom Startbildschirm nehmen")
        assertTrue(id(labels[5]) !in now.items)
        tile(labels[5]).performClick()
        menu("Auf die Seiten legen")
        assertEquals(item(labels[5]), now.grid.last())
        compose.onNodeWithText("Fertig").performClick()
        assertEquals("done", end)
    }

    @Test
    fun `changes are not lost by mistake`() {
        show()
        tile(labels[1]).performClick()
        menu("Nach hinten")
        menu("Verwerfen")
        compose.onNodeWithText("Änderungen verwerfen?").assertExists()
        assertNull(end)
        menu("Abbrechen")
        menu("Zur Anordnung der Schule zurück")
        assertNull(end)
    }

    @Test
    fun `where the finger lets go`() {
        val a = Piece("a.a"); val b = Piece("b.b"); val folder = Piece("Mathe", isFolder = true)
        val spots = mapOf(Spot(HomeList.Grid, a) to Rect(0f, 0f, 100f, 100f), Spot(HomeList.Grid, folder) to Rect(100f, 0f, 200f, 100f), Spot(HomeList.Dock, b) to Rect(0f, 300f, 60f, 360f))
        val areas = listOf(HomeList.Dock to Rect(0f, 300f, 600f, 360f), null to Rect(0f, 360f, 600f, 500f), HomeList.Grid to Rect(0f, 0f, 600f, 300f))
        fun at(x: Float, y: Float, what: Piece = b) = dropAt(Offset(x, y), what, spots, areas)
        assertEquals(Drop.Onto(a), at(50f, 50f))
        assertEquals(Drop.Beside(HomeList.Grid, a, after = false), at(10f, 50f))
        assertEquals(Drop.Beside(HomeList.Grid, a, after = true), at(90f, 50f))
        assertEquals("a folder goes beside", Drop.Beside(HomeList.Grid, a, after = false), at(49f, 50f, folder))
        assertEquals("below the last", Drop.Beside(HomeList.Grid, folder, after = true), at(500f, 200f))
        assertEquals(Drop.Beside(HomeList.Dock, b, after = true), at(400f, 330f, a))
        assertNull("no folder in the dock", at(400f, 330f, folder))
        assertEquals(Drop.Away, at(400f, 400f))
        assertNull(at(700f, 700f))
        val home = HomeLayout(listOf("d.d"), listOf(HomeEntry.Item("a.a"), HomeEntry.Item("g.g"), HomeEntry.Item("b.b")))
        assertNull("the first", home.shift(a, HomeList.Grid, -1) { true })
        assertEquals(listOf("g.g", "b.b", "a.a"), home.shift(a, HomeList.Grid, 1) { it.name != "g.g" }!!.items.drop(1))
        assertEquals(home, home.drop(a, Drop.Beside(HomeList.Grid, a, after = true), ""))
    }

    @Test
    fun `it begins with what the tablet shows`() {
        val (a, b, c, d, e) = samples.tiles // LocalSend, Kiwix, phyphox, AnkiDroid, VLC
        val home = beginning(listOf(a, b, d, c, e), first = 1, samples.pages, browser = e.id)
        assertEquals(listOf(a.id, b.id, d.id), home.dock)
        assertEquals("the rest by name, with the pages", listOf(samples.pages[1].id, c.id, samples.pages[0].id, e.id), home.grid.map { (it as HomeEntry.Item).item })
        assertEquals("without an app of the school the browser stands first", listOf(e.id, a.id, b.id), beginning(listOf(a, b, c, e), 0, emptyList(), e.id).dock)
    }

    @Test
    @Config(qualifiers = "de-w360dp-h640dp-port-mdpi")
    fun `a phone shows at least three rows of the pages`() {
        val many = HomeLayout(grid = tiles.dropLast(1).map { HomeEntry.Item(it.id) })
        show(ArrangeState(many, tiles, listOf(StartTile("Meine Dateien", R.drawable.ic_folder)), byHand = true))
        val third = tile(tiles[2 * 4].label).fetchSemanticsNode().boundsInRoot // four in a row
        val dock = compose.onNodeWithContentDescription("Reihe unten", substring = true).fetchSemanticsNode().boundsInRoot
        assertTrue("$third $dock", third.bottom <= dock.top)
        drag(tile(tiles[1].label), place(tiles[0].label).let { Offset(it.left + 3, it.center.y) })
        assertEquals(tiles[1].id, now.items.first())
        compose.onNodeWithText("Symbol halten", substring = true).assertDoesNotExist()
        compose.onNodeWithContentDescription("Mehr").performClick()
        menu("Rückgängig")
        assertEquals(many, now)
        menu("Nicht auf dem Startbildschirm: 1")
        drag(tile(tiles.last().label), place(tiles[0].label).let { Offset(it.left + 3, it.center.y) })
        assertEquals(tiles.last().id, now.items.first())
    }

    private fun picture(name: String, dark: Boolean, state: ArrangeState, act: () -> Unit = {}) {
        show(state, dark)
        act()
        captureScreenRoboImage("build/outputs/screenshots/$name.png")
    }

    private fun full(dark: Boolean = false) = ArrangeState(
        begun.copy(grid = begun.grid + tiles.drop(6).dropLast(3).map { HomeEntry.Item(it.id) }), tiles,
        listOf(StartTile("Meine Dateien", R.drawable.ic_folder)), byHand = true, backdrop = pictures.backdrop(Look().picture, dark),
    )

    @Test fun arrange() = picture("arrange", false, full())
    @Test fun arrangeDragged() = picture("arrange-dragged", false, full()) { drag(tile(labels[5]), place(labels[1]).center, hold = true) }
    @Test fun arrangeDark() = picture("arrange-dark", true, full(true)) { tile(labels[4]).performClick() }

    @Test
    @Config(qualifiers = "de-w800dp-h1280dp-port-mdpi")
    fun arrangePortrait() = picture("arrange-portrait", false, full())

    @Test
    @Config(qualifiers = "de-w360dp-h640dp-port-mdpi")
    fun arrangePhone() = picture("arrange-phone", false, full())
}
