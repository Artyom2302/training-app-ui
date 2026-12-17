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

    private fun run(counter: RepCounter, vararg values: Double): Int {
        var reps = 0
        values.forEach { if (counter.process(it)) reps++ }
        return reps
    }

    @Test
    fun `counts one rep per full cycle`() {
        val counter = RepCounter(lowRule)
        var reps = 0
        repeat(10) { reps += run(counter, 175.0, 120.0, 80.0, 130.0, 175.0) }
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
        assertFalse(counter.process(120.0))
        assertFalse(counter.process(110.0))
        assertTrue(counter.armed)
        assertFalse(counter.process(140.0))
        assertTrue(counter.process(146.0))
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
}
