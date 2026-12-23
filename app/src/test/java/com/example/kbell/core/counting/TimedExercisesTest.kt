package com.example.kbell.core.counting

import com.example.kbell.core.model.BodySide
import com.example.kbell.core.model.BuiltInExercises
import com.example.kbell.core.model.Exercise
import com.example.kbell.core.model.SetKind
import com.example.kbell.core.model.Sides
import com.example.kbell.core.pose.BodySignals
import com.example.kbell.core.pose.Posture
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.cos
import kotlin.math.max

/** The exercises that have no repetitions: holds, marching and planks are counted by time alone. */
class TimedExercisesTest {
    private val frameMs = 33L

    private val timed = listOf(
        BuiltInExercises.RACKED_HOLD_TWO_HANDS,
        BuiltInExercises.RACKED_HOLD_ONE_HAND,
        BuiltInExercises.SUITCASE_HOLD,
        BuiltInExercises.MARCH_IN_PLACE,
        BuiltInExercises.FOREARM_PLANK,
        BuiltInExercises.SIDE_PLANK,
        BuiltInExercises.DEADLIFT,
        BuiltInExercises.ROMANIAN_DEADLIFT,
        BuiltInExercises.FLOOR_PRESS,
        BuiltInExercises.WALL_SIT,
    ).map { BuiltInExercises.byId(it)!! }

    /** A person holding the bell at the chest and stepping in place: the knees bend one after the other. */
    private fun stepping(tMs: Long): BodySignals {
        val c = cos(2 * Math.PI * (tMs % 1_500) / 1_500)
        return BodySignals(
            timestampMs = tMs,
            leftWristHeight = 0.5,
            rightWristHeight = 0.5,
            leftKneeAngle = 175.0 - 80.0 * max(0.0, c),
            rightKneeAngle = 175.0 - 80.0 * max(0.0, -c),
            leftElbowAngle = 80.0,
            rightElbowAngle = 80.0,
            hipHeight = 1.78,
            torsoLength = 0.5,
            posture = Posture.UPRIGHT,
            ankleSpread = 0.3,
        )
    }

    /** A plank: low to the ground on bent arms, without a bell, and still. */
    private fun plank(tMs: Long): BodySignals {
        val wobble = 0.01 * cos(2 * Math.PI * (tMs % 3_000) / 3_000)
        return BodySignals(
            timestampMs = tMs,
            leftWristHeight = 0.0,
            rightWristHeight = 0.0,
            leftKneeAngle = 178.0,
            rightKneeAngle = 178.0,
            leftElbowAngle = 90.0,
            rightElbowAngle = 90.0,
            hipHeight = 0.56 + wobble,
            torsoLength = 0.5,
            posture = Posture.LOW,
            ankleSpread = 0.3,
        )
    }

    /** Feeds frames with a tick every 250 ms for [durationMs], as the app does. */
    private fun drive(engine: SessionEngine, durationMs: Long, signal: (Long) -> BodySignals): List<SessionEvent> {
        val events = mutableListOf<SessionEvent>()
        var t = 0L
        while (t < durationMs) {
            if (t % 250 < frameMs) events += engine.onTick(t)
            events += engine.onFrame(signal(t))
            t += frameMs
        }
        return events
    }

    private fun config(rounds: Int) = SessionConfig(
        pauseMs = 10_000,
        restMs = 60_000,
        workMs = 4_000,
        timedRestMs = 2_000,
        rounds = rounds,
    )

    private fun rounds(exercise: Exercise, rounds: Int, signal: (Long) -> BodySignals): Pair<SessionEngine, List<SessionEvent>> {
        val engine = SessionEngine(exercise, config(rounds))
        val events = engine.startRounds(0, countdown = false).toMutableList()
        events += drive(engine, 20_000, signal)
        return engine to events
    }

    @Test
    fun `steps in place never make a repetition or an extra round`() {
        for (exercise in timed) {
            val (engine, events) = rounds(exercise, rounds = 2, signal = ::stepping)

            assertEquals(exercise.name, 0, engine.totalReps)
            val sets = events.filterIsInstance<SessionEvent.SetClosed>().map { it.set }
            assertEquals(exercise.name, 2, sets.size)
            assertTrue(exercise.name, sets.all { it.reps == 0 && it.kind == SetKind.TIMED && it.durationMs == 4_000L })
            assertTrue(exercise.name, events.any { it is SessionEvent.AllRoundsDone })
            assertTrue(exercise.name, engine.isDone)
            // The timer, not the movement, ends a round: nothing is counted aloud at any time.
            // (The first round has no countdown of its own; the later ones do, and those count seconds.)
            val spoken = events.filterIsInstance<SessionEvent.Speech>().map { it.text }
            assertEquals(exercise.name, "Старт", spoken.first())
            assertTrue(exercise.name, spoken.none { it.toIntOrNull() != null && it !in listOf("1", "2", "3") })
        }
    }

    @Test
    fun `a plank is timed the same, from its low position and without a bell`() {
        for (exercise in timed.filter { it.noEquipment }) {
            val (engine, events) = rounds(exercise, rounds = 2, signal = ::plank)

            assertEquals(0, engine.totalReps)
            assertEquals(2, events.filterIsInstance<SessionEvent.SetClosed>().size)
            assertEquals(Posture.LOW, engine.lastSignals?.posture)
        }
    }

    @Test
    fun `a one-sided exercise begins with the side chosen and changes sides every round`() {
        for (exercise in timed.filter { it.sides == Sides.UNILATERAL }) {
            val engine = SessionEngine(exercise, config(rounds = 3).copy(workMs = 2_000, timedRestMs = 1_000))

            // The side of the first round is chosen before the start.
            assertEquals(BodySide.LEFT, engine.upcomingSide())
            engine.toggleNextSide()
            assertEquals(BodySide.RIGHT, engine.upcomingSide())

            val events = engine.startRounds(0, countdown = false).toMutableList()
            events += drive(engine, 20_000, ::stepping)

            assertEquals(exercise.name, listOf(BodySide.RIGHT, BodySide.LEFT, BodySide.RIGHT), events.filterIsInstance<SessionEvent.SetClosed>().map { it.set.side })
            assertEquals(0, engine.totalReps)
        }
    }
}
