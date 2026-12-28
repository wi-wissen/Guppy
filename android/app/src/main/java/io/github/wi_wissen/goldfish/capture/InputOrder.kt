package io.github.wi_wissen.goldfish.capture

import java.util.ArrayDeque

/**
 * Everything in the order in which the teacher did it. Android runs one gesture at a time and cancels the running one
 * when the next arrives, and an app shows a letter a moment after it got it: the next one builds on what the field says.
 * So each waits for the one before. To be used on one thread; [later] runs on it as well.
 */
class InputOrder(
    private val later: (Long, () -> Unit) -> Unit,
    private val now: () -> Long,
    private val hasField: () -> Boolean,
) {
    private val actions = ArrayDeque<() -> Unit>()
    private var waitingTouches = 0
    private var touchedAt = -FIELD_MAX_MS
    private var steps = 0

    /** Since the last touch. The connection to a field can begin a second time right after the first. */
    private var fieldSeen = false

    /** The step that everything waits for, or 0. */
    @Volatile
    private var running = 0

    /** Something that takes its time. */
    inner class Step(private val number: Int, private val touch: Boolean) {
        /** False once it is over or forgotten: then it must not do anything any more. Can be asked on every thread. */
        val current: Boolean get() = running == number

        fun done() {
            if (!current) return
            running = 0
            if (touch) {
                touchedAt = now()
                fieldSeen = false
            }
            next()
        }
    }

    fun add(action: () -> Unit) {
        if (actions.size >= MAX_ACTIONS) return
        actions += action
        next()
    }

    /** Only from within an action: the next one waits until it is done. */
    fun step(): Step = begin(touch = false)

    /** [start] has to end its step. If it does not within [limitMs], because the screen went off, the others go on. */
    fun touch(limitMs: Long, start: (Step) -> Unit) {
        if (waitingTouches >= MAX_TOUCHES || actions.size >= MAX_ACTIONS) return
        waitingTouches++
        add {
            waitingTouches--
            val step = begin(touch = true)
            later(limitMs, step::done)
            start(step)
        }
    }

    /** A tap brings a text field to life only after a moment. What was typed right behind it would be lost, or go to the field before. */
    fun typed(action: () -> Unit) = add { onceThereIsAField(action) }

    private fun onceThereIsAField(action: () -> Unit) {
        val since = now() - touchedAt
        if (since >= FIELD_MAX_MS) return action()
        if (since >= FIELD_MIN_MS) {
            val before = fieldSeen
            fieldSeen = hasField()
            // After a slow answer the control may have ended meanwhile: whatever arrived in between comes first.
            val quick = now() - touchedAt - since < FIELD_LOOK_MS
            if (before && fieldSeen && quick) return action()
        }
        val step = step()
        later(FIELD_LOOK_MS) {
            if (step.current) {
                running = 0
                onceThereIsAField(action)
                next()
            }
        }
    }

    /** The teacher has stopped: what still waits would go to whatever is in front now. */
    fun forget() {
        actions.clear()
        waitingTouches = 0
        running = 0
        touchedAt = now() - FIELD_MAX_MS
    }

    private fun begin(touch: Boolean): Step {
        running = ++steps
        return Step(running, touch)
    }

    private fun next() {
        while (running == 0) (actions.poll() ?: return)()
    }

    private companion object {
        const val MAX_ACTIONS = 200
        const val MAX_TOUCHES = 20
        const val FIELD_MIN_MS = 100L
        const val FIELD_MAX_MS = 800L
        const val FIELD_LOOK_MS = 40L
    }
}
