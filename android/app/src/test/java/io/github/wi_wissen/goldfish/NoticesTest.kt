package io.github.wi_wissen.goldfish

import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.wi_wissen.goldfish.kiosk.ScreenRule
import io.github.wi_wissen.goldfish.notices.Notice
import io.github.wi_wissen.goldfish.notices.NoticeSound
import io.github.wi_wissen.goldfish.notices.NoticeSource
import io.github.wi_wissen.goldfish.notices.Notices
import io.github.wi_wissen.goldfish.config.ConfigFile
import io.github.wi_wissen.goldfish.store.ConfigStore
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
class NoticesTest {
    @get:Rule val folder = TemporaryFolder()
    private val kiosk = setOf("org.chat", "org.game", "org.unknown")
    private val screen = MutableStateFlow(ScreenRule())
    private val barClosed = MutableStateFlow(true)
    private var sounds = 0

    private fun settings(role: String = "pupil", allowed: Boolean = true) = ConfigStore(folder.newFolder(), testBox()).apply {
        fill(
            ConfigFile.DEVICE to """{"version": 1, "room": "r1", "number": "01", "role": "$role"}""",
            ConfigFile.ANDROID to """{"version": 1, "apps": [{"package": "org.chat", "source": "fdroid", "notifications": $allowed}, {"package": "org.game", "source": "fdroid"}]}""",
        )
    }.settings()!!

    private fun TestScope.notices() = Notices(screen, barClosed, backgroundScope) { sounds++ }.also { it.follow(settings()) }

    private fun notice(key: String, app: String = "org.chat", text: String = "Hello", at: Long = 0) =
        Notice(key, app, "Anna", text, at, listOf(Notice.Action(1, "Answer")), opens = true)

    @Test
    fun `only allowed apps, calls and alarms may open a page of their own`() = runTest {
        val notices = notices()
        assertEquals(listOf(true, false, true, true), listOf("org.chat" to null, "org.game" to "msg", "org.game" to "call", "org.game" to "alarm").map { (app, kind) -> notices.mayComeForward(app, kind) })
        notices.follow(settings("teacher"))
        assertFalse("on a teacher's tablet too", notices.mayComeForward("org.game", null))
    }

    @Test
    fun `only apps the school allows get a card, a sound and a place in the list`() = runTest {
        val notices = notices()
        notices.post(notice("a", "org.game"), alert = true)
        notices.post(notice("b", "org.unknown"), alert = true)
        runCurrent()
        assertEquals(emptyList<Notice>(), notices.list.value)
        assertEquals(0, sounds)
        notices.post(notice("c"), alert = true)
        runCurrent()
        assertEquals("c", notices.card.value?.key)
        assertEquals(1, sounds)
        advanceTimeBy(Notices.CARD_WITH_ACTIONS_MS + 1)
        runCurrent()
        assertNull("after some seconds", notices.card.value)
        assertEquals("the list keeps it", listOf("c"), notices.list.value.map { it.key })
    }

    @Test
    fun `while Android's bar is open, Android shows it, so Guppy does not say it twice`() = runTest {
        val notices = notices()
        barClosed.value = false
        notices.post(notice("a"), alert = true)
        runCurrent()
        assertNull(notices.card.value)
        assertEquals(0, sounds)
        screen.value = ScreenRule(kiosk = kiosk)
        notices.post(notice("b"), alert = true)
        runCurrent()
        assertEquals("in a kiosk Android shows none", "b", notices.card.value?.key)
    }

    @Test
    fun `an update changes it in place, and a removal removes it`() = runTest {
        val notices = notices()
        notices.post(notice("a"), alert = true)
        notices.post(notice("a", text = "Hello again"), alert = false)
        runCurrent()
        assertEquals("Hello again", notices.card.value?.text)
        assertEquals(listOf("Hello again"), notices.list.value.map { it.text })
        assertEquals("without a second sound", 1, sounds)
        notices.remove("a")
        runCurrent()
        assertNull(notices.card.value)
        assertEquals(emptyList<Notice>(), notices.list.value)
    }

    @Test
    fun `nothing lies over the lock page, a shown screen or a reset, and no sound comes`() = runTest {
        val notices = notices()
        for (rule in listOf(ScreenRule(kiosk = kiosk, screenLocked = true), ScreenRule(kiosk = kiosk, showing = true), ScreenRule(kiosk = kiosk, covered = true))) {
            screen.value = ScreenRule(kiosk = kiosk)
            notices.post(notice("before"), alert = true)
            sounds = 0
            screen.value = rule
            runCurrent()
            assertNull("the card goes, $rule", notices.card.value)
            notices.post(notice("while"), alert = true)
            runCurrent()
            assertNull(notices.card.value)
            assertEquals(0, sounds)
            notices.clear()
        }
    }

    @Test
    fun `the kiosk shows only what comes from its apps`() = runTest {
        val notices = notices()
        screen.value = ScreenRule(kiosk = setOf("org.game"))
        notices.post(notice("a"), alert = true)
        runCurrent()
        assertNull(notices.card.value)
        assertEquals(emptyList<Notice>(), notices.list.value)
        screen.value = ScreenRule(kiosk = setOf("org.chat"))
        notices.post(notice("b"), alert = true)
        runCurrent()
        assertEquals("b", notices.card.value?.key)
    }

    @Test
    fun `nothing is left for the next person, or when the school takes the app off`() = runTest {
        val notices = notices()
        notices.post(notice("a"), alert = true)
        notices.clear()
        runCurrent()
        assertNull(notices.card.value)
        assertEquals(emptyList<Notice>(), notices.list.value)
        notices.post(notice("b"), alert = true)
        assertTrue(notices.follow(settings(allowed = false)))
        runCurrent()
        assertNull(notices.card.value)
        assertEquals(emptyList<Notice>(), notices.list.value)
        assertEquals("the same for teachers", setOf("org.chat"), Notices.allowedApps(settings(role = "teacher")))
    }

    @Test
    fun `a tap, a button and a swipe reach the app`() = runTest {
        val notices = notices()
        val calls = mutableListOf<String>()
        notices.source = object : NoticeSource {
            override fun open(key: String) { calls += "open $key" }
            override fun press(key: String, action: Int) { calls += "press $key $action" }
            override fun remove(key: String) { calls += "remove $key" }
        }
        val notice = notice("a")
        notices.post(notice, alert = true)
        notices.press(notice, notice.actions.single())
        notices.open(notice)
        notices.dismiss(notice)
        runCurrent()
        assertEquals(listOf("press a 1", "open a", "remove a"), calls)
        assertEquals(emptyList<Notice>(), notices.list.value)
    }

    @Test
    fun `all at once goes what the list shows, but nothing that is going on`() = runTest {
        val notices = notices()
        val removed = mutableListOf<String>()
        notices.source = object : NoticeSource {
            override fun open(key: String) = Unit
            override fun press(key: String, action: Int) = Unit
            override fun remove(key: String) { removed += key }
        }
        listOf(notice("a"), notice("b"), notice("going on").copy(stays = true)).forEach { notices.post(it, alert = false) }
        screen.value = ScreenRule(kiosk = setOf("org.game"))
        runCurrent()
        notices.dismissAll()
        assertEquals("the kiosk hides them", emptyList<String>(), removed)
        screen.value = ScreenRule()
        runCurrent()
        notices.dismissAll()
        runCurrent()
        assertEquals(setOf("a", "b"), removed.toSet())
        assertEquals(listOf("going on"), notices.list.value.map { it.key })
    }

    @Test
    fun `the sound is short and quiet at both ends`() {
        val samples = NoticeSound.samples
        assertTrue(samples.size < 22_050 / 2)
        assertEquals(0, samples.first().toInt())
        assertTrue(samples.any { it > 3_000 } && samples.takeLast(20).all { it in -1_000..1_000 })
    }
}
