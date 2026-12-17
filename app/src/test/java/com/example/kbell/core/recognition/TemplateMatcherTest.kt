package com.example.kbell.core.recognition

import com.example.kbell.core.model.Arms
import com.example.kbell.core.model.BuiltInExercises
import com.example.kbell.core.model.Exercise
import com.example.kbell.core.model.SignalId
import com.example.kbell.core.pose.BodySignals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.cos

class TemplateMatcherTest {
    private val catalog: List<Exercise> = BuiltInExercises.all

    private fun features(motion: List<BodySignals>) = MotionAnalyzer.analyse(motion)!!

    private fun templateOf(id: Long) = BuiltInExercises.byId(id)!!.template!!

    @Test
    fun `every built-in movement is recognised as itself`() {
        val cases = listOf(
            FakeMotion.swing(0, 8.0) to BuiltInExercises.SWING_TWO_HANDS,
            FakeMotion.swing(0, 8.0, oneHand = true) to BuiltInExercises.SWING_ONE_HAND,
            FakeMotion.squat(0, 8.0) to BuiltInExercises.GOBLET_SQUAT,
            FakeMotion.lunge(0, 8.0) to BuiltInExercises.LUNGE,
            FakeMotion.clean(0, 8.0) to BuiltInExercises.CLEAN,
            FakeMotion.press(0, 8.0) to BuiltInExercises.PRESS,
            FakeMotion.snatch(0, 8.0) to BuiltInExercises.SNATCH,
            FakeMotion.row(0, 8.0) to BuiltInExercises.ROW,
        )
        for ((motion, id) in cases) {
            val ranked = TemplateMatcher.rank(features(motion), catalog)
            val name = BuiltInExercises.byId(id)!!.name
            assertEquals("$name comes first", id, ranked.first().exercise.id)
            assertTrue("$name is a confident match: $ranked", ranked.first().score >= TemplateMatcher.CONFIDENT_SCORE)
            assertTrue(
                "$name leads the rest: $ranked",
                ranked.size == 1 || ranked[0].score - ranked[1].score >= TemplateMatcher.MIN_MARGIN,
            )
        }
    }

    @Test
    fun `a squat and a lunge are told apart by the stride`() {
        val stride = templateOf(BuiltInExercises.GOBLET_SQUAT).ankleSpread
        assertTrue(TemplateMatcher.score(features(FakeMotion.lunge(0, 8.0)), templateOf(BuiltInExercises.GOBLET_SQUAT)) < TemplateMatcher.MIN_SCORE)
        assertTrue(TemplateMatcher.score(features(FakeMotion.squat(0, 8.0)), templateOf(BuiltInExercises.LUNGE)) < TemplateMatcher.MIN_SCORE)
        assertEquals(0.8, stride!!, 0.0)
    }

    @Test
    fun `a template taken from a clip fits that clip perfectly`() {
        val swing = features(FakeMotion.swing(0, 8.0))
        val template = ExerciseRecognizer.templateOf(swing, SignalId.WRIST_HEIGHT)
        assertEquals(SignalId.WRIST_HEIGHT, template.signal)
        assertEquals(Arms.BOTH, template.arms)
        assertEquals(1.0, TemplateMatcher.score(swing, template), 0.0)
    }

    @Test
    fun `a get-up is recognised by being low without repetitions`() {
        val template = templateOf(BuiltInExercises.GET_UP)
        assertEquals(1.0, TemplateMatcher.score(features(FakeMotion.getUp(0, 16.0)), template), 0.0)
        assertEquals(0.0, TemplateMatcher.score(features(FakeMotion.swing(0, 8.0)), template), 0.0)
    }

    @Test
    fun `a movement unlike anything in the catalog has no candidates`() {
        val overhead = (0 until 240).map { i -> FakeMotion.frame(i * 33L, wristL = 3.5 + 0.5 * cos(i * 0.14)) }
        assertTrue(TemplateMatcher.rank(features(overhead), catalog).isEmpty())
    }
}
