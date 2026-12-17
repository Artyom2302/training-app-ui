package com.example.kbell.core.recognition

import com.example.kbell.core.counting.SessionConfig
import com.example.kbell.core.model.BuiltInExercises
import com.example.kbell.core.model.Exercise
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DetectingSessionTest {
    private fun config(exercise: Exercise) = SessionConfig(
        pauseMs = 10_000,
        restMs = 60_000,
        workMs = exercise.workSeconds * 1000L,
        timedRestMs = exercise.restSeconds * 1000L,
    )

    @Test
    fun `repetitions made before the exercise was named are kept`() {
        val session = DetectingSession(BuiltInExercises.all, ::config)
        val motion = FakeMotion.still(0, 3.0) + FakeMotion.swing(3_000, 12.0)

        var matched: Verdict.Matched? = null
        for (frame in motion) {
            session.onTick(frame.timestampMs)
            val verdict = session.onFrame(frame)
            if (verdict is Verdict.Matched) {
                matched = verdict
                assertTrue(session.adopt(verdict.exercise))
                break
            }
        }

        val verdict = matched ?: throw AssertionError("the swing was never named")
        assertEquals(BuiltInExercises.SWING_TWO_HANDS, verdict.exercise.id)
        // The swing is named on its third repetition, and those repetitions are already counted.
        val countedAtNaming = session.engine!!.totalReps
        assertTrue("counted $countedAtNaming", countedAtNaming in 3..4)

        // Afterwards the call reports nothing and only the adopted engine is fed: a frame at the
        // bottom of the swing does not complete a repetition.
        assertNull(session.onFrame(FakeMotion.frame(99_000, -0.5)))
        assertEquals(countedAtNaming, session.engine!!.totalReps)
    }

    @Test
    fun `an exercise outside the catalog cannot be adopted`() {
        val session = DetectingSession(BuiltInExercises.all, ::config)
        val stranger = BuiltInExercises.byId(BuiltInExercises.CARRY)!!.copy(id = 999)
        assertFalse(session.adopt(stranger))
        assertNull(session.engine)
    }
}
