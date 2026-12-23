package com.example.kbell.demo

import com.example.kbell.core.model.BuiltInExercises
import com.example.kbell.core.model.CountingMode
import com.example.kbell.core.pose.Framing
import com.example.kbell.core.pose.FramingCheck
import com.example.kbell.core.pose.Posture
import com.example.kbell.core.pose.SignalComputer
import com.example.kbell.core.recognition.Channel
import com.example.kbell.core.recognition.MotionAnalyzer
import com.example.kbell.core.recognition.MotionFeatures
import com.example.kbell.core.recognition.TemplateMatcher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The synthetic person must look to the app like a real one doing the movement it stands for. */
class DemoBodyTest {
    private fun features(motion: String, seconds: Double): MotionFeatures {
        val frames = (0 until (seconds * 1000 / 33).toInt()).map { i ->
            SignalComputer.compute(DemoBody.frame(i * 33L, motion, i * 0.033))!!
        }
        return MotionAnalyzer.analyse(frames)!!
    }

    @Test
    fun `every demonstration movement is recognised as its exercise`() {
        val cases = listOf(
            "swing" to BuiltInExercises.SWING_TWO_HANDS,
            "swing1" to BuiltInExercises.SWING_ONE_HAND,
            "squat" to BuiltInExercises.GOBLET_SQUAT,
            "lunge" to BuiltInExercises.LUNGE,
            "clean" to BuiltInExercises.CLEAN,
            "press" to BuiltInExercises.PRESS,
            "snatch" to BuiltInExercises.SNATCH,
            "row" to BuiltInExercises.ROW,
        )
        for ((motion, id) in cases) {
            val f = features(motion, 9.0)
            val ranked = TemplateMatcher.rank(f, BuiltInExercises.all)
            assertEquals("$motion is recognised: $f", id, ranked.first().exercise.id)
            assertTrue("$motion is confident: $ranked", ranked.first().score >= TemplateMatcher.CONFIDENT_SCORE)
        }
    }

    @Test
    fun `the circle is unlike every built-in exercise`() {
        val ranked = TemplateMatcher.rank(features("circle", 9.0), BuiltInExercises.all)
        assertTrue("no confident match: $ranked", ranked.isEmpty() || ranked.first().score < TemplateMatcher.CONFIDENT_SCORE)
    }

    @Test
    fun `a curl is no exercise the app knows`() {
        val ranked = TemplateMatcher.rank(features("curl", 9.0), BuiltInExercises.all)
        assertTrue("no candidate: $ranked", ranked.isEmpty())
    }

    @Test
    fun `a clean with the elbow not tucked in is a guess, not a sure match`() {
        val ranked = TemplateMatcher.rank(features("bentclean", 9.0), BuiltInExercises.all)
        assertTrue("some candidates: $ranked", ranked.isNotEmpty())
        assertTrue("none of them sure: $ranked", ranked.first().score < TemplateMatcher.CONFIDENT_SCORE)
    }

    @Test
    fun `the still figure stands upright and repeats nothing`() {
        val f = features("still", 5.0)
        assertEquals(Posture.UPRIGHT, f.posture)
        assertEquals(0, f.maxCycles)
        assertTrue(f.channels.getValue(Channel.WRIST_AVG).range < Channel.WRIST_AVG.minRange)
        assertEquals(1.8, f.channels.getValue(Channel.HIP).low, 0.1)
    }

    @Test
    fun `the whole figure fits the frame in every position`() {
        val motions = listOf(
            "still", "swing", "squat", "lunge", "clean", "press", "snatch", "row", "circle", "curl", "bentclean", "getup",
            "rack", "march", "plank", "sideplank",
        )
        for (motion in motions) {
            // The upright frame and the wide frame of a phone lying on its side.
            for (wide in listOf(false, true)) {
                for (step in 0 until 50) {
                    val frame = DemoBody.frame(step * 100L, motion, step * 0.1, wide)
                    assertEquals("$motion at ${step * 0.1} s, wide = $wide", Framing.OK, FramingCheck.evaluate(frame))
                }
            }
        }
    }

    @Test
    fun `a get-up spends most of its time low`() {
        assertTrue(features("getup", 16.0).lowShare >= 0.3)
    }

    @Test
    fun `a hold and a plank repeat nothing that could be counted`() {
        for (motion in listOf("rack", "plank", "sideplank")) {
            val f = features(motion, 6.0)
            assertEquals("$motion repeats nothing: $f", 0, f.maxCycles)
        }
        // Low to the ground, as a plank is: the exercise starts from a low position.
        assertEquals(Posture.LOW, features("plank", 2.0).posture)
    }

    @Test
    fun `marching in place is mistaken for no exercise with repetitions`() {
        val f = features("march", 9.0)
        // The knees bend one after the other, so something repeats; no exercise with repetitions fits it.
        val ranked = TemplateMatcher.rank(f, BuiltInExercises.all)
        assertTrue("no exercise with repetitions: $ranked", ranked.all { it.exercise.mode == CountingMode.TIME })
        assertTrue("nothing sure: $ranked", ranked.isEmpty() || ranked.first().score < TemplateMatcher.CONFIDENT_SCORE)
    }
}
