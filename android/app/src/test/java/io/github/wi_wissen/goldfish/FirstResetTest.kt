package io.github.wi_wissen.goldfish

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.wi_wissen.goldfish.apps.UpdateState
import io.github.wi_wissen.goldfish.reset.FirstReset
import io.github.wi_wissen.goldfish.store.LocalState
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
class FirstResetTest {
    private val state = LocalState(ApplicationProvider.getApplicationContext<Context>())
    private val installed = mutableSetOf("clock")
    private val updates = MutableStateFlow(UpdateState())
    private val settingUp = MutableStateFlow(false)
    private var unused = true
    private var resets = 0
    private val first = FirstReset(state, { listOf("clock", "music") }, { it in installed }, updates, settingUp, { unused }) { resets++ }

    private fun TestScope.search(vararg arrives: String) {
        updates.value = UpdateState(running = true)
        runCurrent()
        installed += arrives
        updates.value = UpdateState(running = true, results = emptyMap())
        runCurrent()
        assertEquals("never while an app may be half installed", 0, resets)
        updates.value = UpdateState()
        runCurrent()
    }

    @Test
    fun `resets once when all apps are there`() = runTest {
        first.begin()
        backgroundScope.launch { first.follow() }
        search()
        assertEquals("one is missing", 0, resets)
        search("music")
        assertEquals(1, resets)
        first.follow()
        assertEquals("only once, also after a start", 1, resets)
    }

    @Test
    fun `a dead address does not hold it up for ever`() = runTest {
        first.begin()
        backgroundScope.launch { first.follow() }
        search()
        advanceTimeBy(FirstReset.GIVE_UP_MS + 1)
        assertEquals(1, resets)
    }

    @Test
    fun `not under somebody's hands`() = runTest {
        first.begin()
        backgroundScope.launch { first.follow() }
        first.touched()
        search("music")
        assertEquals("the next reset does it", 0, resets)

        installed -= "music"
        first.begin()
        unused = false
        backgroundScope.launch { first.follow() }
        search("music")
        assertEquals("somebody is signed in", 0, resets)
        assertFalse(state.firstResetDue)
    }

    @Test
    fun `waits for whoever still sets the tablet up`() = runTest {
        settingUp.value = true
        first.begin()
        backgroundScope.launch { first.follow() }
        first.touched()
        assertTrue("that is no use yet", state.firstResetDue)
        search("music")
        advanceTimeBy(2 * FirstReset.GIVE_UP_MS)
        assertEquals("perhaps on a page of Android's settings", 0, resets)
        settingUp.value = false
        runCurrent()
        assertEquals(1, resets)
    }

    @Test
    fun `not if every app was there before`() = runTest {
        installed += "music"
        first.begin()
        assertFalse(state.firstResetDue)
        first.follow()
        assertEquals(0, resets)
    }
}
