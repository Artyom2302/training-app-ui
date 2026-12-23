package com.example.kbell.core.pose

import com.example.kbell.core.counting.SessionPhase
import com.example.kbell.core.counting.SignalFeed
import com.example.kbell.core.model.BodySide
import com.example.kbell.core.model.BuiltInExercises
import com.example.kbell.core.model.CountingMode
import com.example.kbell.core.model.Exercise
import com.example.kbell.core.model.RepRule
import com.example.kbell.core.model.Sides
import com.example.kbell.core.model.SignalId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** What the counter of an exercise needs to see, and what a frame says about it. */
class TrackingFeedbackTest {
    private fun exercise(id: Long): Exercise = BuiltInExercises.byId(id)!!

    /** Both wrists, the height of which is counted. */
    private val swing = exercise(BuiltInExercises.SWING_TWO_HANDS)

    /** One wrist, that of the working side. */
    private val press = exercise(BuiltInExercises.PRESS)

    /** The elbow of the working arm. */
    private val row = exercise(BuiltInExercises.ROW)

    /** Both knees, and both wrists for the bell at the chest. */
    private val squat = exercise(BuiltInExercises.GOBLET_SQUAT)

    /** The hips above the ankles, and both wrists for the bell. */
    private val lunge = exercise(BuiltInExercises.LUNGE)

    private val sides = listOf(null, BodySide.LEFT, BodySide.RIGHT)

    /**
     * A person standing in the middle of a frame, each point in shares of the frame's width
     * and height: 0..1 is inside the frame.
     */
    private val standing: Array<Pair<Float, Float>> = Array(PoseFrame.COUNT) { 0.5f to 0.5f }.apply {
        this[0] = 0.50f to 0.08f
        this[PoseFrame.LEFT_SHOULDER] = 0.47f to 0.25f
        this[PoseFrame.RIGHT_SHOULDER] = 0.53f to 0.25f
        this[PoseFrame.LEFT_ELBOW] = 0.45f to 0.40f
        this[PoseFrame.RIGHT_ELBOW] = 0.55f to 0.40f
        this[PoseFrame.LEFT_WRIST] = 0.44f to 0.52f
        this[PoseFrame.RIGHT_WRIST] = 0.56f to 0.52f
        this[PoseFrame.LEFT_HIP] = 0.48f to 0.50f
        this[PoseFrame.RIGHT_HIP] = 0.52f to 0.50f
        this[PoseFrame.LEFT_KNEE] = 0.48f to 0.72f
        this[PoseFrame.RIGHT_KNEE] = 0.52f to 0.72f
        this[PoseFrame.LEFT_ANKLE] = 0.48f to 0.93f
        this[PoseFrame.RIGHT_ANKLE] = 0.52f to 0.93f
    }

    /** A frame of the given size, upright by default, with some points moved: in shares of its width and height. */
    private fun frame(
        width: Int = 480,
        height: Int = 640,
        moved: Map<Int, Pair<Float, Float>> = emptyMap(),
    ): PoseFrame {
        // Image x comes in image heights: the same share of the width is another number in a wide frame.
        val across = width.toDouble() / height
        val image = Array(PoseFrame.COUNT) { i ->
            val (x, y) = moved[i] ?: standing[i]
            Pt((x * across).toFloat(), y, 0f)
        }
        val world = List(PoseFrame.COUNT) { Pt(0f, 0f, 0f) }
        return PoseFrame(1_000, world, image.toList(), width, height)
    }

    private fun points(exercise: Exercise, side: BodySide? = null) =
        TrackingFeedback.keyPoints(exercise.rule, exercise.sides == Sides.UNILATERAL, side)

    private fun lost(exercise: Exercise, moved: Map<Int, Pair<Float, Float>>, side: BodySide? = null) =
        TrackingFeedback.lost(frame(moved = moved), points(exercise, side))

    // ---------------------------------------------------------------------------------------------
    // What the counter reads
    // ---------------------------------------------------------------------------------------------

    @Test
    fun `an exercise without a rule needs no points`() {
        assertTrue(TrackingFeedback.keyPoints(null, unilateral = false, side = null).isEmpty())
        assertTrue(BuiltInExercises.all.any { it.mode == CountingMode.TIME && it.rule == null })
    }

    @Test
    fun `wrist height is read from the torso and both wrists`() {
        assertEquals(
            setOf(11, 12, 23, 24, 15, 16),
            TrackingFeedback.keyPoints(swing.rule, unilateral = false, side = null).toSet(),
        )
        // The side of an exercise done with both arms changes nothing.
        assertEquals(
            TrackingFeedback.keyPoints(swing.rule, unilateral = false, side = null),
            TrackingFeedback.keyPoints(swing.rule, unilateral = false, side = BodySide.LEFT),
        )
    }

    @Test
    fun `a one-arm exercise reads both wrists until its side is known, then the working one`() {
        assertEquals(setOf(11, 12, 23, 24, 15, 16), TrackingFeedback.keyPoints(press.rule, unilateral = true, side = null).toSet())
        assertEquals(setOf(11, 12, 23, 24, 15), TrackingFeedback.keyPoints(press.rule, unilateral = true, side = BodySide.LEFT).toSet())
        assertEquals(setOf(11, 12, 23, 24, 16), TrackingFeedback.keyPoints(press.rule, unilateral = true, side = BodySide.RIGHT).toSet())
    }

    @Test
    fun `the elbow angle reads the shoulder, the elbow and the wrist of its arm, and no hip`() {
        // The angle is taken in metres: the length of the torso is of no account here.
        assertEquals(setOf(11, 12, 13, 15, 14, 16), TrackingFeedback.keyPoints(row.rule, unilateral = true, side = null).toSet())
        assertEquals(setOf(11, 13, 15), TrackingFeedback.keyPoints(row.rule, unilateral = true, side = BodySide.LEFT).toSet())
        assertEquals(setOf(12, 14, 16), TrackingFeedback.keyPoints(row.rule, unilateral = true, side = BodySide.RIGHT).toSet())
    }

    @Test
    fun `the knee angle reads hips, knees and ankles, and the hip height the torso and the ankles`() {
        // With the bell at the chest, both wrists are read as well.
        assertEquals(setOf(23, 24, 25, 26, 27, 28, 15, 16), TrackingFeedback.keyPoints(squat.rule, unilateral = false, side = null).toSet())
        assertEquals(setOf(11, 12, 23, 24, 27, 28, 15, 16), TrackingFeedback.keyPoints(lunge.rule, unilateral = false, side = null).toSet())

        val knees = RepRule(SignalId.KNEE_ANGLE, enter = 115.0, exit = 145.0)
        val hips = RepRule(SignalId.HIP_HEIGHT, enter = 1.4, exit = 1.7)
        assertEquals(setOf(23, 24, 25, 26, 27, 28), TrackingFeedback.keyPoints(knees, unilateral = false, side = null).toSet())
        assertEquals(setOf(11, 12, 23, 24, 27, 28), TrackingFeedback.keyPoints(hips, unilateral = true, side = BodySide.LEFT).toSet())
    }

    /**
     * A standing figure in world coordinates, as in the tests of the signals: torso 0.5 m,
     * arms hanging straight, hip centre at the origin.
     */
    private fun figure(change: (Array<Pt>) -> Unit = {}): List<Pt> {
        val p = Array(PoseFrame.COUNT) { Pt(0f, 0f, 0f) }
        fun set(i: Int, x: Float, y: Float, z: Float = 0f) {
            p[i] = Pt(x, y, z)
        }
        set(PoseFrame.LEFT_SHOULDER, -0.2f, -0.5f, -0.1f)
        set(PoseFrame.RIGHT_SHOULDER, 0.2f, -0.5f, 0.1f)
        set(PoseFrame.LEFT_HIP, -0.15f, 0f, -0.1f)
        set(PoseFrame.RIGHT_HIP, 0.15f, 0f, 0.1f)
        set(PoseFrame.LEFT_KNEE, -0.15f, 0.45f, -0.1f)
        set(PoseFrame.RIGHT_KNEE, 0.15f, 0.45f, 0.1f)
        set(PoseFrame.LEFT_ANKLE, -0.15f, 0.9f, -0.1f)
        set(PoseFrame.RIGHT_ANKLE, 0.15f, 0.9f, 0.1f)
        set(PoseFrame.LEFT_ELBOW, -0.2f, -0.2f, -0.1f)
        set(PoseFrame.RIGHT_ELBOW, 0.2f, -0.2f, 0.1f)
        set(PoseFrame.LEFT_WRIST, -0.2f, 0.1f, -0.1f)
        set(PoseFrame.RIGHT_WRIST, 0.2f, 0.1f, 0.1f)
        change(p)
        return p.toList()
    }

    /**
     * The landmarks the value of the rule really reads: every one whose move changes that value,
     * with the signals computed exactly as the workout computes them.
     */
    private fun readByValue(rule: RepRule, unilateral: Boolean, side: BodySide?): Set<Int> {
        fun value(points: List<Pt>): Double {
            val signals = SignalComputer.compute(PoseFrame(1_000, points, points, 480, 640))!!
            return SignalFeed.rawValue(rule, unilateral, side, signals)
        }

        val still = value(figure())
        return buildSet {
            for (i in 0 until PoseFrame.COUNT) {
                val moved = figure().toMutableList()
                moved[i] = Pt(3f, -5f, 2f)
                if (value(moved) != still) add(i)
            }
        }
    }

    @Test
    fun `the key points are exactly the landmarks the value of every built-in rule reads`() {
        for (exercise in BuiltInExercises.all) {
            val rule = exercise.rule ?: continue
            val unilateral = exercise.sides == Sides.UNILATERAL
            for (side in sides) {
                // The bell at the chest is not part of the value: it is read from both wrists on its own.
                val read = readByValue(rule, unilateral, side) + if (rule.bellAtChest) setOf(15, 16) else emptySet<Int>()
                assertEquals("${exercise.name}, side $side", read, TrackingFeedback.keyPoints(rule, unilateral, side).toSet())
            }
        }
    }

    @Test
    fun `the key points are exactly the landmarks the value of any other rule reads`() {
        val rules = listOf(
            RepRule(SignalId.WRIST_HEIGHT, enter = -0.3, exit = 0.2),
            RepRule(SignalId.WRIST_HEIGHT, enter = -0.2, exit = 0.35, bellAtChest = true),
            RepRule(SignalId.ELBOW_ANGLE, enter = 110.0, exit = 145.0),
            RepRule(SignalId.ELBOW_ANGLE, enter = 110.0, exit = 145.0, bellAtChest = true),
            RepRule(SignalId.KNEE_ANGLE, enter = 115.0, exit = 145.0),
            RepRule(SignalId.HIP_HEIGHT, enter = 1.4, exit = 1.7),
        )
        for (rule in rules) {
            for (unilateral in listOf(false, true)) {
                for (side in sides) {
                    val read = readByValue(rule, unilateral, side) + if (rule.bellAtChest) setOf(15, 16) else emptySet<Int>()
                    assertEquals("$rule, one arm $unilateral, side $side", read, TrackingFeedback.keyPoints(rule, unilateral, side).toSet())
                }
            }
        }
    }

    @Test
    fun `the bell is at the chest only while both wrists are high`() {
        val feed = SignalFeed()
        fun signals(tMs: Long, leftWrist: Double, rightWrist: Double) = BodySignals(
            timestampMs = tMs,
            leftWristHeight = leftWrist,
            rightWristHeight = rightWrist,
            leftKneeAngle = 175.0,
            rightKneeAngle = 175.0,
            leftElbowAngle = 175.0,
            rightElbowAngle = 175.0,
            hipHeight = 1.8,
            torsoLength = 0.5,
            posture = Posture.UPRIGHT,
            ankleSpread = 0.7,
        )

        feed.update(signals(0, 0.6, 0.6))
        assertTrue(feed.bellAtChest)
        // The other hand lets go of the bell: after the short memory of the peak it is not at the chest.
        for (tMs in 100L..400L step 100) feed.update(signals(tMs, 0.6, 0.0))
        assertFalse(feed.bellAtChest)
    }

    // ---------------------------------------------------------------------------------------------
    // What a frame says
    // ---------------------------------------------------------------------------------------------

    @Test
    fun `a frame that shows the whole body gives no hint`() {
        for (exercise in BuiltInExercises.all) {
            if (exercise.rule == null) continue
            for (side in sides) {
                assertNull(exercise.name, TrackingFeedback.lost(frame(), points(exercise, side)))
            }
        }
    }

    @Test
    fun `the very edge of the frame is still seen`() {
        val edge = mapOf(
            PoseFrame.LEFT_WRIST to (0f to 0f),
            PoseFrame.RIGHT_WRIST to (1f to 0f),
            PoseFrame.LEFT_ANKLE to (0f to 1f),
            PoseFrame.RIGHT_ANKLE to (1f to 1f),
        )
        for (exercise in listOf(swing, squat, lunge)) {
            assertNull(exercise.name, TrackingFeedback.lost(frame(moved = edge), points(exercise)))
        }
    }

    @Test
    fun `a hand above the frame is named, with the way back`() {
        val one = mapOf(PoseFrame.LEFT_WRIST to (0.5f to -0.05f))
        assertEquals(TrackingHint("Не видно левой руки", "Отойдите на шаг назад"), lost(swing, one))

        val both = mapOf(PoseFrame.LEFT_WRIST to (0.4f to -0.05f), PoseFrame.RIGHT_WRIST to (0.6f to -0.3f))
        assertEquals(TrackingHint("Не видно рук", "Отойдите на шаг назад"), lost(swing, both))
    }

    @Test
    fun `feet below the frame are named, with the way back`() {
        val feet = mapOf(PoseFrame.LEFT_ANKLE to (0.48f to 1.1f), PoseFrame.RIGHT_ANKLE to (0.52f to 1.1f))
        assertEquals(TrackingHint("Не видно ног", "Отойдите на шаг назад"), lost(squat, feet))
    }

    @Test
    fun `a point the counter does not read is not missed`() {
        // The head, the elbows, the knees and the feet leave the frame: the wrists are measured all the same.
        val away = mapOf(
            0 to (0.5f to -0.3f),
            PoseFrame.LEFT_ELBOW to (0.45f to -0.2f),
            PoseFrame.RIGHT_ELBOW to (0.55f to -0.2f),
            PoseFrame.LEFT_KNEE to (0.48f to 1.2f),
            PoseFrame.RIGHT_KNEE to (0.52f to 1.2f),
            PoseFrame.LEFT_ANKLE to (0.48f to 1.3f),
            PoseFrame.RIGHT_ANKLE to (0.52f to 1.3f),
        )
        assertNull(lost(swing, away))
        assertNull(lost(press, away))
        // A squat is counted at the knee, in metres: the head, the shoulders and the elbows are of no account.
        val upper = mapOf(
            0 to (0.5f to -0.3f),
            PoseFrame.LEFT_SHOULDER to (0.47f to -0.3f),
            PoseFrame.RIGHT_SHOULDER to (0.53f to -0.3f),
            PoseFrame.LEFT_ELBOW to (0.45f to -0.2f),
            PoseFrame.RIGHT_ELBOW to (0.55f to -0.2f),
        )
        assertNull(lost(squat, upper))
        // A row is counted at the elbow: the hips and the feet are not.
        assertNull(
            lost(
                row,
                mapOf(
                    PoseFrame.LEFT_HIP to (0.48f to 1.3f),
                    PoseFrame.RIGHT_HIP to (0.52f to 1.3f),
                    PoseFrame.LEFT_ANKLE to (0.48f to 1.4f),
                ),
                side = BodySide.LEFT,
            ),
        )
    }

    @Test
    fun `a hip above the frame is missed for a squat, and not for a row`() {
        val hips = mapOf(PoseFrame.LEFT_HIP to (0.48f to -0.1f))
        assertEquals(TrackingHint("Не видно корпуса", "Отойдите на шаг назад"), lost(squat, hips))
        // The same hip is nothing to a row, whose angle is taken at the elbow alone.
        assertNull(lost(row, hips, side = BodySide.LEFT))
    }

    @Test
    fun `the free arm of a one-arm exercise may leave the frame`() {
        val free = mapOf(PoseFrame.LEFT_WRIST to (0.5f to -0.2f), PoseFrame.LEFT_ELBOW to (0.5f to -0.2f))
        assertNull(lost(press, free, side = BodySide.RIGHT))
        // Until the side is known both wrists are averaged: the left one counts as much.
        assertEquals("Не видно левой руки", lost(press, free, side = null)?.title)

        val working = mapOf(PoseFrame.RIGHT_WRIST to (0.5f to -0.2f))
        assertEquals(TrackingHint("Не видно правой руки", "Отойдите на шаг назад"), lost(press, working, side = BodySide.RIGHT))
        assertNull(lost(press, working, side = BodySide.LEFT))
    }

    @Test
    fun `an elbow out of frame is missed for the row, not for the press`() {
        val elbows = mapOf(PoseFrame.LEFT_ELBOW to (0.5f to 1.2f))
        assertNull(lost(press, elbows, side = BodySide.LEFT))
        assertEquals(TrackingHint("Не видно левой руки", "Отойдите на шаг назад"), lost(row, elbows, side = BodySide.LEFT))
    }

    @Test
    fun `a body that left by a side is called towards the middle of the frame`() {
        val step = mapOf(PoseFrame.RIGHT_ANKLE to (1.04f to 0.93f))
        assertEquals(TrackingHint("Не видно правой ноги", "Встаньте ближе к центру кадра"), lost(squat, step))
    }

    @Test
    fun `whatever left, and wherever, is named in one line`() {
        val handAndFoot = mapOf(PoseFrame.LEFT_WRIST to (0.4f to -0.1f), PoseFrame.RIGHT_ANKLE to (1.1f to 0.93f))
        assertEquals(
            TrackingHint("Не видно левой руки и правой ноги", "Отойдите на шаг назад и встаньте ближе к центру кадра"),
            lost(lunge, handAndFoot),
        )

        val all = handAndFoot + (PoseFrame.LEFT_SHOULDER to (0.4f to -0.3f))
        assertEquals(
            TrackingHint("Не видно корпуса, левой руки и правой ноги", "Отойдите на шаг назад и встаньте ближе к центру кадра"),
            lost(lunge, all),
        )

        val low = mapOf(PoseFrame.LEFT_HIP to (0.48f to 1.1f), PoseFrame.RIGHT_HIP to (0.52f to 1.1f))
        assertEquals(TrackingHint("Не видно корпуса", "Отойдите на шаг назад"), lost(lunge, low))
    }

    @Test
    fun `the same place in the frame is judged the same upright and wide`() {
        val points = points(swing)
        // Image x is measured in image heights: 98% of a wide frame is 1.31 there, and still inside.
        assertNull(TrackingFeedback.lost(frame(width = 480, height = 640, moved = mapOf(PoseFrame.RIGHT_WRIST to (0.98f to 0.5f))), points))
        assertNull(TrackingFeedback.lost(frame(width = 640, height = 480, moved = mapOf(PoseFrame.RIGHT_WRIST to (0.98f to 0.5f))), points))

        val out = mapOf(PoseFrame.RIGHT_WRIST to (1.02f to 0.5f))
        val expected = TrackingHint("Не видно правой руки", "Встаньте ближе к центру кадра")
        assertEquals(expected, TrackingFeedback.lost(frame(width = 480, height = 640, moved = out), points))
        assertEquals(expected, TrackingFeedback.lost(frame(width = 640, height = 480, moved = out), points))
    }

    @Test
    fun `without the size of the frame only the top and the bottom are known`() {
        val world = List(PoseFrame.COUNT) { Pt(0f, 0f, 0f) }
        fun unknown(x: Float, y: Float): PoseFrame {
            val image = frame().image.toMutableList()
            image[PoseFrame.LEFT_WRIST] = Pt(x, y, 0f)
            return PoseFrame(1_000, world, image, 0, 0)
        }

        assertNull(TrackingFeedback.lost(unknown(x = 9f, y = 0.5f), points(swing)))
        assertEquals(TrackingHint("Не видно левой руки", "Отойдите на шаг назад"), TrackingFeedback.lost(unknown(x = 9f, y = -0.2f), points(swing)))
    }

    @Test
    fun `a frame without a whole skeleton counts as nobody`() {
        val short = PoseFrame(1_000, emptyList(), List(10) { Pt(0.5f, 0.5f, 0f) }, 480, 640)
        assertEquals(TrackingFeedback.NO_PERSON, TrackingFeedback.lost(PoseFrame.empty(1_000), points(swing)))
        assertEquals(TrackingFeedback.NO_PERSON, TrackingFeedback.lost(short, points(swing)))
    }

    // ---------------------------------------------------------------------------------------------
    // When a hint may be shown at all
    // ---------------------------------------------------------------------------------------------

    @Test
    fun `a hint belongs only to the phases in which repetitions are counted`() {
        val counted = setOf(SessionPhase.WAITING, SessionPhase.ACTIVE, SessionPhase.WORK)
        for (exercise in BuiltInExercises.all) {
            for (phase in SessionPhase.entries) {
                val expected = exercise.rule != null && phase in counted
                assertEquals("${exercise.name} in $phase", expected, TrackingFeedback.counts(exercise.rule, phase))
            }
        }
    }

    @Test
    fun `a rest is never interrupted`() {
        for (exercise in BuiltInExercises.all) {
            assertFalse(exercise.name, TrackingFeedback.counts(exercise.rule, SessionPhase.RESTING))
            assertFalse(exercise.name, TrackingFeedback.counts(exercise.rule, SessionPhase.DONE))
        }
    }

    @Test
    fun `a timer without a counter gets no hint, whatever the phase`() {
        val timers = BuiltInExercises.all.filter { it.mode == CountingMode.TIME }
        assertTrue(timers.isNotEmpty())
        for (exercise in timers) {
            assertNull(exercise.name, exercise.rule)
            for (phase in SessionPhase.entries) {
                assertFalse("${exercise.name} in $phase", TrackingFeedback.counts(exercise.rule, phase))
            }
        }
    }

    @Test
    fun `nothing is lost for a timer, and so nothing is said`() {
        val plank = exercise(BuiltInExercises.FOREARM_PLANK)
        val out = mapOf(PoseFrame.LEFT_WRIST to (0.5f to -0.5f), PoseFrame.LEFT_ANKLE to (0.5f to 1.5f))
        assertNull(TrackingFeedback.lost(frame(moved = out), points(plank)))
    }
}
