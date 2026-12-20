package com.example.kbell.core.counting

import com.example.kbell.core.model.RepRule
import com.example.kbell.core.model.SignalId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RepCounterTest {
    /** Extreme is a low point: a squat counted on the way down and back up. */
    private val lowRule = RepRule(SignalId.KNEE_ANGLE, enter = 115.0, exit = 145.0)

    /** Extreme is a high point: a press counted on the way up and back down. */
    private val highRule = RepRule(SignalId.WRIST_HEIGHT, enter = 1.6, exit = 1.2)

    /** Time of the next sample; it only runs forward within a test. */
    private var clock = 0L

    /** Feeds the values, one every 100 ms. */
    private fun run(counter: RepCounter, vararg values: Double): Int {
        var reps = 0
        values.forEach {
            if (counter.process(it, clock)) reps++
            clock += 100
        }
        return reps
    }

    @Test
    fun `counts one rep per full cycle`() {
        val counter = RepCounter(lowRule)
        var reps = 0
        // A repetition a second apart, as a person squats.
        repeat(10) {
            reps += run(counter, 175.0, 120.0, 80.0, 130.0, 175.0)
            clock += 700
        }
        assertEquals(10, reps)
        assertEquals(10, counter.count)
    }

    @Test
    fun `jitter between the thresholds never counts`() {
        val counter = RepCounter(lowRule)
        val reps = run(counter, 175.0, 130.0, 118.0, 140.0, 120.0, 144.0, 175.0)
        assertEquals(0, reps)
        assertFalse(counter.armed)
    }

    @Test
    fun `a shallow rep that misses the extreme is not counted`() {
        val counter = RepCounter(lowRule)
        val reps = run(counter, 175.0, 116.0, 175.0, 175.0, 118.0, 175.0)
        assertEquals(0, reps)
    }

    @Test
    fun `reaching the extreme only arms the counter until the way back`() {
        val counter = RepCounter(lowRule)
        assertFalse(counter.process(120.0, nowMs = 0))
        assertFalse(counter.process(110.0, nowMs = 100))
        assertTrue(counter.armed)
        assertFalse(counter.process(140.0, nowMs = 200))
        assertTrue(counter.process(146.0, nowMs = 300))
        assertFalse(counter.armed)
        assertEquals(1, counter.count)
    }

    @Test
    fun `counts a high-extreme exercise on the return down`() {
        val counter = RepCounter(highRule)
        val reps = run(counter, 1.0, 1.3, 1.7, 1.9, 1.4, 1.1)
        assertEquals(1, reps)
    }

    @Test
    fun `a press that stops below the top is not counted`() {
        val counter = RepCounter(highRule)
        val reps = run(counter, 1.0, 1.5, 1.0, 1.55, 1.0)
        assertEquals(0, reps)
    }

    @Test
    fun `a whole cycle that follows a counted rep at once is a bounce, not a rep`() {
        val counter = RepCounter(lowRule, minRepIntervalMs = 400)
        var t = 0L
        fun next(v: Double): Boolean = counter.process(v, t).also { t += 100 }

        next(175.0)
        next(120.0)
        next(80.0)
        assertTrue(next(150.0))

        // Within the refractory period the signal makes another full cycle: a tremor at the top.
        assertFalse(next(175.0))
        assertFalse(next(110.0))
        assertFalse(next(160.0))
        assertFalse(counter.armed)

        // Once it is over, a full cycle counts again.
        assertFalse(next(110.0))
        assertTrue(next(160.0))
        assertEquals(2, counter.count)
    }

    @Test
    fun `a cycle that begins once the refractory period is over counts as usual`() {
        val counter = RepCounter(lowRule, minRepIntervalMs = 400)
        // First repetition, counted at 300 ms.
        listOf(175.0, 120.0, 80.0, 150.0).forEachIndexed { i, v -> counter.process(v, nowMs = i * 100L) }
        assertEquals(1, counter.count)

        // The next one reaches the extreme as soon as the period is over and is counted in turn.
        assertFalse(counter.process(110.0, nowMs = 700))
        assertTrue(counter.process(150.0, nowMs = 800))
        assertEquals(2, counter.count)
    }
}
