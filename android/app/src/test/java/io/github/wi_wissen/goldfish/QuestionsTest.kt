package io.github.wi_wissen.goldfish

import io.github.wi_wissen.goldfish.capture.Questions
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.util.concurrent.CountDownLatch

@RunWith(RobolectricTestRunner::class)
class QuestionsTest {
    @Test
    fun `Android's silence holds nobody up`() = runBlocking {
        val here = Thread.currentThread()
        assertNotEquals("asked on another thread", here, Questions.ask { Thread.currentThread() })
        assertNull("refused", Questions.ask<Int> { throw SecurityException() })

        val never = CountDownLatch(1)
        val begun = System.nanoTime()
        assertNull("no answer", Questions.ask(200) { never.await() })
        assertTrue("and nobody waits for it", System.nanoTime() - begun < 3_000_000_000)
        assertEquals("the next question is not behind it", 7, Questions.ask { 7 })
        never.countDown()
    }
}
