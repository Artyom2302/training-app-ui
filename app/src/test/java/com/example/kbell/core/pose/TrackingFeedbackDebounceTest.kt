package com.example.kbell.core.pose

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** When a lost key point is worth a word: once the loss has lasted, and only while the counter counts. */
class TrackingFeedbackDebounceTest {
    private val stepMs = 50L

    private val arms = TrackingHint("Не видно рук", "Отойдите на шаг назад")
    private val legs = TrackingHint("Не видно ног", "Отойдите на шаг назад")

    private val feedback = TrackingFeedback()

    /** Frames every 50 ms from [fromMs] to [toMs], all showing [observed]. */
    private fun frames(fromMs: Long, toMs: Long, observed: TrackingHint?, counting: Boolean = true) {
        for (t in fromMs..toMs step stepMs) feedback.update(observed, counting, t)
    }

    @Test
    fun `a loss is told once it has lasted its time`() {
        frames(0L, TrackingFeedback.LOST_MS - stepMs, arms)
        assertNull(feedback.hint)
        feedback.update(arms, counting = true, nowMs = TrackingFeedback.LOST_MS)
        assertEquals(arms, feedback.hint)
    }

    @Test
    fun `a brief loss is not told`() {
        // A hand above the frame at the top of a repetition, then back.
        frames(0L, 1_400L, arms)
        frames(1_450L, 10_000L, null)
        assertNull(feedback.hint)
    }

    @Test
    fun `a loss that keeps coming back for a moment is never told`() {
        var t = 0L
        repeat(25) {
            frames(t, t + 700L, arms)
            // Seen for longer than a moment: the loss is over, and the next one starts from nothing.
            frames(t + 750L, t + 1_350L, null)
            t += 1_400L
        }
        assertNull(feedback.hint)
    }

    @Test
    fun `a point seen for a single frame neither holds the hint back nor blinks it`() {
        frames(0L, 1_400L, arms)
        feedback.update(null, counting = true, nowMs = 1_450L)
        assertNull(feedback.hint)
        feedback.update(arms, counting = true, nowMs = TrackingFeedback.LOST_MS)
        assertEquals(arms, feedback.hint)

        feedback.update(null, counting = true, nowMs = 1_550L)
        assertEquals(arms, feedback.hint)
    }

    @Test
    fun `the wait is measured by the clock, not by the frames`() {
        // A slow landmarker that gives a frame a second and a half apart is still believed.
        feedback.update(arms, counting = true, nowMs = 0L)
        assertNull(feedback.hint)
        feedback.update(arms, counting = true, nowMs = TrackingFeedback.LOST_MS)
        assertEquals(arms, feedback.hint)
    }

    @Test
    fun `the hint goes only once everything has been seen again for a moment`() {
        frames(0L, 2_000L, arms)
        assertEquals(arms, feedback.hint)

        // The person is back: the hint stays a moment longer, then goes.
        frames(2_050L, 2_500L, null)
        assertEquals(arms, feedback.hint)
        feedback.update(null, counting = true, nowMs = 2_550L)
        assertNull(feedback.hint)
    }

    @Test
    fun `a point seen for a moment does not blink the hint`() {
        frames(0L, 3_000L, arms)
        // The wrist flickers into the frame for 400 ms and out again.
        for (t in 3_050L..6_000L step stepMs) {
            feedback.update(if (t <= 3_450L) null else arms, counting = true, nowMs = t)
            assertEquals("at $t", arms, feedback.hint)
        }
    }

    @Test
    fun `once the hint has gone, a new loss waits its whole time`() {
        frames(0L, 2_000L, arms)
        frames(2_050L, 2_600L, null)
        assertNull(feedback.hint)

        frames(2_650L, 4_100L, arms)
        assertNull(feedback.hint)
        feedback.update(arms, counting = true, nowMs = 4_150L)
        assertEquals(arms, feedback.hint)
    }

    @Test
    fun `the text changes only for a loss that lasts`() {
        frames(0L, 2_000L, arms)
        assertEquals(arms, feedback.hint)

        // Something else is lost for a moment, then the hands again: the text stands still.
        frames(2_050L, 3_000L, legs)
        frames(3_050L, 5_000L, arms)
        assertEquals(arms, feedback.hint)

        frames(5_050L, 6_500L, legs)
        assertEquals(arms, feedback.hint)
        feedback.update(legs, counting = true, nowMs = 6_550L)
        assertEquals(legs, feedback.hint)
    }

    @Test
    fun `a loss broken for a moment still lasts long enough to change the text`() {
        frames(0L, 2_000L, arms)
        frames(2_050L, 3_400L, legs)
        // One frame in which everything is seen does not start the wait of the legs anew.
        feedback.update(null, counting = true, nowMs = 3_450L)
        feedback.update(legs, counting = true, nowMs = 3_500L)
        assertEquals(arms, feedback.hint)
        feedback.update(legs, counting = true, nowMs = 3_550L)
        assertEquals(legs, feedback.hint)
    }

    @Test
    fun `somebody walking out of the frame is not kept waiting twice`() {
        // The hands leave first, then there is nobody at all: the wait began with the hands.
        frames(0L, 300L, arms)
        frames(350L, 1_450L, TrackingFeedback.NO_PERSON)
        assertNull(feedback.hint)
        feedback.update(TrackingFeedback.NO_PERSON, counting = true, nowMs = 1_500L)
        assertEquals(TrackingFeedback.NO_PERSON, feedback.hint)
    }

    @Test
    fun `somebody walking in is told what is still missing once it has lasted`() {
        frames(0L, 3_000L, TrackingFeedback.NO_PERSON)
        assertEquals(TrackingFeedback.NO_PERSON, feedback.hint)

        // Back in the frame, hands above it: first the old text stays, then the new one.
        frames(3_050L, 4_500L, arms)
        assertEquals(TrackingFeedback.NO_PERSON, feedback.hint)
        feedback.update(arms, counting = true, nowMs = 4_550L)
        assertEquals(arms, feedback.hint)
    }

    @Test
    fun `a loss that keeps changing is told with one steady text`() {
        var shown: TrackingHint? = null
        for (t in 0L..10_000L step stepMs) {
            feedback.update(if ((t / 200L) % 2 == 0L) arms else legs, counting = true, nowMs = t)
            if (t < TrackingFeedback.LOST_MS) {
                assertNull("at $t", feedback.hint)
            } else if (shown == null) {
                // Whichever loss the frame of the moment shows, it is one of the two and it stays.
                shown = feedback.hint
                assertTrue(shown == arms || shown == legs)
            } else {
                assertEquals("at $t", shown, feedback.hint)
            }
        }
        assertNotNull(shown)
    }

    @Test
    fun `a rest is not interrupted`() {
        frames(0L, 3_000L, TrackingFeedback.NO_PERSON)
        assertEquals(TrackingFeedback.NO_PERSON, feedback.hint)

        // The set closes for silence while nobody is in the frame: the rest begins, the hint goes at once.
        for (t in 3_050L..63_000L step 250L) feedback.update(TrackingFeedback.NO_PERSON, counting = false, nowMs = t)
        assertNull(feedback.hint)
    }

    @Test
    fun `a loss carried over from a rest waits its whole time once the count is on again`() {
        frames(0L, 10_000L, TrackingFeedback.NO_PERSON, counting = false)
        assertNull(feedback.hint)

        // "Пора": the counter listens again, and the person is still away.
        frames(10_250L, 11_700L, TrackingFeedback.NO_PERSON)
        assertNull(feedback.hint)
        feedback.update(TrackingFeedback.NO_PERSON, counting = true, nowMs = 11_750L)
        assertEquals(TrackingFeedback.NO_PERSON, feedback.hint)
    }

    @Test
    fun `nothing is told before the count is on`() {
        // The countdown before the exercise, with nobody in the frame yet.
        frames(0L, 10_000L, TrackingFeedback.NO_PERSON, counting = false)
        assertNull(feedback.hint)

        // The count begins while all is seen: nothing comes of the earlier absence.
        frames(10_050L, 12_000L, null)
        assertNull(feedback.hint)
    }

    @Test
    fun `a timer without a counter is told nothing`() {
        for (t in 0L..120_000L step stepMs) feedback.update(TrackingFeedback.NO_PERSON, counting = false, nowMs = t)
        assertNull(feedback.hint)
    }
}
