package com.example.kbell.core.recognition

import com.example.kbell.core.model.BuiltInExercises
import com.example.kbell.core.pose.BodySignals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.cos

class ExerciseRecognizerTest {
    private fun verdictsOf(motion: List<BodySignals>): List<Pair<Long, Verdict>> {
        val recognizer = ExerciseRecognizer(BuiltInExercises.all)
        return motion.map { it.timestampMs to recognizer.onFrame(it) }
    }

    @Test
    fun `a swing is named by its third repetition`() {
        val verdicts = verdictsOf(FakeMotion.still(0, 3.0) + FakeMotion.swing(3_000, 12.0))

        val (matchedAt, verdict) = verdicts.first { it.second is Verdict.Matched }
        // The movement is noticed after two seconds, three cycles take four and a half,
        // and the match must hold for a moment before it is taken.
        assertTrue("matched at $matchedAt", matchedAt in 7_000..10_000)
        assertEquals(BuiltInExercises.SWING_TWO_HANDS, (verdict as Verdict.Matched).exercise.id)

        // Nothing is claimed while the person stands still or has done fewer than three cycles.
        assertTrue(verdicts.filter { it.first < 7_000 }.all { it.second == Verdict.Waiting })
    }

    @Test
    fun `a one-arm movement is named by its working hand`() {
        val verdicts = verdictsOf(FakeMotion.swing(0, 12.0, oneHand = true))
        assertEquals(BuiltInExercises.SWING_ONE_HAND, (verdicts.last().second as Verdict.Matched).exercise.id)
    }

    @Test
    fun `nothing is judged while the person stands still`() {
        assertTrue(verdictsOf(FakeMotion.still(0, 20.0)).all { it.second == Verdict.Waiting })
    }

    @Test
    fun `an unfamiliar movement is reported instead of guessed`() {
        val verdicts = verdictsOf(
            (0 until 360).map { i ->
                FakeMotion.frame(i * 33L, wristL = 3.5 + 0.5 * cos(i * 0.14))
            },
        )
        assertEquals(Verdict.Unknown, verdicts.last().second)
    }

    @Test
    fun `a get-up is named after a longer observation`() {
        val verdicts = verdictsOf(FakeMotion.getUp(0, 16.0))
        val (matchedAt, verdict) = verdicts.first { it.second is Verdict.Matched }

        assertTrue("matched at $matchedAt", matchedAt in 10_000..13_000)
        assertEquals(BuiltInExercises.GET_UP, (verdict as Verdict.Matched).exercise.id)
    }
}
