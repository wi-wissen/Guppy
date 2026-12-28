package io.github.wi_wissen.goldfish

import io.github.wi_wissen.goldfish.capture.InputOrder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class InputOrderTest {
    private var now = 10_000L
    private var field = true
    private val waiting = ArrayList<Pair<Long, () -> Unit>>()
    private val done = ArrayList<String>()
    private var answerMs = 0L
    private val order = InputOrder({ millis, action -> waiting += now + millis to action }, { now }, { now += answerMs; field })

    private fun pass(millis: Long) {
        val end = now + millis
        while (true) {
            val next = waiting.filter { it.first <= end }.minByOrNull { it.first } ?: break
            waiting -= next
            now = next.first
            next.second()
        }
        now = end
    }

    private fun type(text: String) = order.typed { done += text }

    /** A tap that takes 60 ms. */
    private fun tap(name: String = "tap") = order.touch(2_000) { step ->
        waiting += now + 60 to { if (step.current) { done += name; step.done() } }
    }

    @Test
    fun `touches and letters keep their order, and a letter waits for its field`() {
        type("a")
        assertEquals(listOf("a"), done)
        field = false
        tap(); type("b"); type("c"); tap("second")
        pass(300)
        assertEquals(listOf("a", "tap"), done)
        field = true
        pass(200)
        assertEquals(listOf("a", "tap", "b", "c", "second"), done)
    }

    @Test
    fun `without a field the letter does not wait for ever`() {
        field = false
        tap(); type("b")
        pass(850)
        assertEquals(listOf("tap"), done)
        pass(100)
        assertEquals(listOf("tap", "b"), done)
    }

    /** The control ends between a tap and a letter: it would go to whatever is in front then, such as the admin password. */
    @Test
    fun `nothing comes after the control has ended`() {
        field = false
        tap(); type("b"); type("c")
        pass(200) // the tap is done, "b" waits for a field
        order.forget()
        field = true
        pass(5_000)
        assertEquals(listOf("tap"), done)

        tap("late"); type("d")
        order.forget() // in the middle of the tap
        pass(5_000)
        assertEquals(listOf("tap"), done)

        tap("next"); type("e")
        pass(500)
        assertEquals("the next teacher waits for nothing of the last one", listOf("tap", "next", "e"), done)
    }

    @Test
    fun `the control can end while the app takes its time to answer`() {
        answerMs = 300
        tap(); type("b")
        pass(600) // the app has answered twice, slowly
        assertEquals(listOf("tap"), done)
        order.forget()
        pass(5_000)
        assertEquals(listOf("tap"), done)
    }

    @Test
    fun `a touch that never ends does not stop the others, and ends only itself`() {
        lateinit var lost: InputOrder.Step
        order.touch(500) { lost = it }
        type("a")
        pass(400)
        assertTrue(lost.current)
        assertEquals(emptyList<String>(), done)
        pass(300)
        assertFalse(lost.current)
        assertEquals(listOf("a"), done)
        tap()
        lost.done()
        type("b")
        assertEquals(listOf("a"), done)
        pass(300)
        assertEquals(listOf("a", "tap", "b"), done)
    }
}
