package io.github.wi_wissen.goldfish

import android.accessibilityservice.AccessibilityService
import android.os.HandlerThread
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent
import io.github.wi_wissen.goldfish.capture.FieldConnection
import io.github.wi_wissen.goldfish.capture.InputInjector
import io.github.wi_wissen.goldfish.classroom.RemoteInput
import io.github.wi_wissen.goldfish.classroom.SpecialKey
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import java.time.Duration
import java.util.concurrent.CountDownLatch

/**
 * Seen on Android 16: an app began the connection to its field twice after a tap. Guppy learned of the second one a
 * moment later, and a word and Enter that it sent on the first were lost.
 */
@RunWith(RobolectricTestRunner::class)
class TypingAfterTapTest {
    class Service : AccessibilityService() {
        override fun onAccessibilityEvent(event: AccessibilityEvent) = Unit
        override fun onInterrupt() = Unit
    }

    private val got = StringBuilder()

    /** As in Android: what comes on a connection that is over is thrown away without a word. */
    private open inner class Connection : FieldConnection {
        var over = false
        override fun answers() = !over
        override fun commit(text: String) { if (!over) got.append(text) }
        override fun send(event: KeyEvent) { if (!over && event.action == KeyEvent.ACTION_DOWN) got.append("<${event.keyCode}>") }
    }

    private var told: Connection? = null
    private val service = Robolectric.setupService(Service::class.java)
    private val others = hands()
    private val injector = InputInjector(service) { told }
    private val thread = (hands() - others).single()
    private val hand = shadowOf(thread.looper)

    private fun hands() = Thread.getAllStackTraces().keys.filterIsInstance<HandlerThread>().filter { it.name == "remote-input" }.toSet()

    /** The thread ends by itself. Its looper must not be asked for anything after that. */
    @After
    fun close() = injector.close()

    private fun pass(millis: Long) = hand.idleFor(Duration.ofMillis(millis))

    private fun tapAndType() {
        injector.input(RemoteInput.Tap(10, 10))
        injector.input(RemoteInput.Text("a"))
        injector.input(RemoteInput.Text("b"))
        injector.input(RemoteInput.Key(SpecialKey.ENTER))
        // Nothing lies there, so the tap is a gesture. The search for it runs on a thread of its own.
        val android = shadowOf(service)
        for (attempt in 1..200) {
            pass(0)
            if (android.gesturesDispatched.isNotEmpty()) break
            Thread.sleep(10)
        }
        android.gesturesDispatched.single().let { it.callback().onCompleted(it.description()) }
    }

    @Test
    fun `what is typed waits while the connection it knows is over`() {
        told = Connection().apply { over = true }
        tapAndType()
        pass(300) // the app has begun the second one, and we do not know yet
        assertEquals("", got.toString())
        told = Connection()
        pass(100)
        assertEquals("ab<66>", got.toString())
    }

    @Test
    fun `what is typed does not go to a connection that has only just begun`() {
        val first = Connection()
        told = first
        tapAndType()
        pass(130) // the first look
        assertEquals("", got.toString())
        first.over = true
        told = Connection()
        pass(100)
        assertEquals("ab<66>", got.toString())
    }

    @Test
    fun `an app that does not say whether it listens gets it all the same`() {
        told = object : Connection() { override fun answers() = false }
        tapAndType()
        pass(700)
        assertEquals("", got.toString())
        pass(200)
        assertEquals("ab<66>", got.toString())
    }

    @Test
    fun `a tap that comes with the end does nothing`() {
        var fault: Throwable? = null
        thread.setUncaughtExceptionHandler { _, it -> fault = it }
        val busy = CountDownLatch(1)
        told = object : Connection() { override fun commit(text: String) = busy.await() }
        injector.input(RemoteInput.Text("a"))
        injector.close()
        injector.input(RemoteInput.Press(10, 10))
        busy.countDown()
        thread.join(5_000)
        assertFalse(thread.isAlive)
        assertNull(fault)
    }
}
