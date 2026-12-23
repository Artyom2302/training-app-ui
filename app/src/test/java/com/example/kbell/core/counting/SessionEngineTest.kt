package com.example.kbell.core.counting

import com.example.kbell.core.model.BodySide
import com.example.kbell.core.model.BuiltInExercises
import com.example.kbell.core.model.CountingMode
import com.example.kbell.core.pose.BodySignals
import com.example.kbell.core.pose.Posture
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SessionEngineTest {
    private val FRAME_MS = 33L
    private val CYCLE_MS = 1500L
    private val FRAMES_PER_CYCLE = (CYCLE_MS / FRAME_MS).toInt()

    private fun config() = SessionConfig(pauseMs = 10_000, restMs = 60_000)

    /** Signals of a person standing still whose wrists follow the given height. */
    private fun signals(tMs: Long, leftWrist: Double, rightWrist: Double = leftWrist) = BodySignals(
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

    /** 0 at the start of the cycle, 2*PI at its end. */
    private fun phaseOf(tMs: Long) = 2 * Math.PI * (tMs % CYCLE_MS) / CYCLE_MS

    /** Wrist height of a swing that starts and ends at the top of the arc. */
    private fun swingValue(tMs: Long) = -0.06 + 0.84 * Math.cos(phaseOf(tMs))

    /** Feeds frames with a tick every 250 ms, like the app does. */
    private fun drive(engine: SessionEngine, startMs: Long, frames: Int, signal: (Long) -> BodySignals): List<SessionEvent> {
        val events = mutableListOf<SessionEvent>()
        var t = startMs
        repeat(frames) {
            if (t % 250 < FRAME_MS) events += engine.onTick(t)
            events += engine.onFrame(signal(t))
            t += FRAME_MS
        }
        return events
    }

    private fun List<SessionEvent>.spokenNumbers() =
        filterIsInstance<SessionEvent.Speech>().filter { it.flush }.map { it.text }

    /** The state the screen ends up with after a call. */
    private fun List<SessionEvent>.lastState(): SessionSnapshot =
        filterIsInstance<SessionEvent.State>().last().snapshot

    @Test
    fun `every second of a work interval and of a rest reaches the screen`() {
        val engine = SessionEngine(
            BuiltInExercises.byId(BuiltInExercises.GET_UP)!!,
            SessionConfig(pauseMs = 10_000, restMs = 60_000, workMs = 10_000, timedRestMs = 5_000),
        )
        engine.startRounds(0)
        engine.onTick(3_000)

        // The round runs from 3 s to 13 s.
        assertEquals(9_000, engine.onTick(4_000).lastState().workRemainingMs)
        assertEquals(6_000, engine.onTick(7_000).lastState().workRemainingMs)
        assertEquals(1_000, engine.onTick(12_000).lastState().workRemainingMs)

        engine.onTick(13_000)
        assertEquals(3_000, engine.onTick(15_000).lastState().restRemainingMs)
    }

    @Test
    fun `the rest countdown after a set reaches the screen`() {
        val engine = SessionEngine(BuiltInExercises.byId(BuiltInExercises.SWING_TWO_HANDS)!!, config())
        drive(engine, startMs = 0, frames = 2 * FRAMES_PER_CYCLE) { signals(it, swingValue(it)) }
        val restStart = engine.lastSignals!!.timestampMs + 20_000

        assertEquals(60_000, engine.onTick(restStart).lastState().restRemainingMs)
        assertEquals(50_000, engine.onTick(restStart + 10_000).lastState().restRemainingMs)
    }

    @Test
    fun `air squats count with lowered hands while goblet squats still require the bell`() {
        for (id in listOf(BuiltInExercises.AIR_SQUAT, BuiltInExercises.GOBLET_SQUAT)) {
            val engine = SessionEngine(BuiltInExercises.byId(id)!!, config())
            drive(engine, 0, 5 * FRAMES_PER_CYCLE) { t ->
                val knee = 132.0 + 43.0 * Math.cos(phaseOf(t))
                signals(t, -0.2).copy(leftKneeAngle = knee, rightKneeAngle = knee)
            }
            assertEquals(if (id == BuiltInExercises.AIR_SQUAT) 5 else 0, engine.totalReps)
        }
    }

    @Test
    fun `curls count full cycles of both elbows and ignore shallow bends`() {
        val engine = SessionEngine(BuiltInExercises.byId(BuiltInExercises.BICEPS_CURL)!!, config())
        drive(engine, 0, 6 * FRAMES_PER_CYCLE) { t ->
            val elbow = if (t < 2 * CYCLE_MS) 150.0 + 20.0 * Math.cos(phaseOf(t))
                else 115.0 + 55.0 * Math.cos(phaseOf(t))
            signals(t, 0.3).copy(leftElbowAngle = elbow, rightElbowAngle = elbow)
        }
        assertEquals(4, engine.totalReps)
    }

    @Test
    fun `ten swings are counted aloud from one to ten`() {
        val engine = SessionEngine(BuiltInExercises.byId(BuiltInExercises.SWING_TWO_HANDS)!!, config())
        val events = drive(engine, startMs = 0, frames = 10 * FRAMES_PER_CYCLE) { signals(it, swingValue(it)) }
        assertEquals((1..10).map { it.toString() }, events.spokenNumbers())
        assertEquals(10, engine.totalReps)
        assertEquals(SessionPhase.ACTIVE, engine.snapshot().phase)
        assertEquals(1, engine.snapshot().setNumber)
    }

    @Test
    fun `a closed set is announced with its repetitions and the rest starts`() {
        val engine = SessionEngine(BuiltInExercises.byId(BuiltInExercises.SWING_TWO_HANDS)!!, config())
        drive(engine, startMs = 0, frames = 4 * FRAMES_PER_CYCLE) { signals(it, swingValue(it)) }
        val lastFrameAt = engine.lastSignals!!.timestampMs

        val events = engine.onTick(lastFrameAt + 20_000)
        assertEquals(1, events.filterIsInstance<SessionEvent.SetClosed>().size)
        assertEquals(1, engine.sets.size)
        assertEquals(4, engine.sets.single().reps)
        assertTrue(events.filterIsInstance<SessionEvent.Speech>().any { it.text.startsWith("Подход 1 завершён. 4 повторения") })
        assertEquals(SessionPhase.RESTING, engine.snapshot().phase)
    }

    @Test
    fun `one-arm press follows the moving arm only`() {
        val engine = SessionEngine(BuiltInExercises.byId(BuiltInExercises.PRESS)!!, config())
        // The right arm presses between the rack (1.0) and overhead (2.2), the left arm hangs.
        val events = drive(engine, startMs = 0, frames = 5 * FRAMES_PER_CYCLE) { t ->
            signals(t, leftWrist = 0.0, rightWrist = 1.6 - 0.6 * Math.cos(phaseOf(t)))
        }
        assertEquals((1..5).map { it.toString() }, events.spokenNumbers())
        assertEquals(5, engine.totalReps)
        assertEquals(BodySide.RIGHT, engine.snapshot().side)
    }

    @Test
    fun `goblet squats are counted from the knee angle`() {
        val engine = SessionEngine(BuiltInExercises.byId(BuiltInExercises.GOBLET_SQUAT)!!, config())
        // Standing (175) -> bottom (80) -> standing; the bell stays at the chest.
        drive(engine, startMs = 0, frames = 4 * FRAMES_PER_CYCLE) { t ->
            val knee = 127.5 + 47.5 * Math.cos(phaseOf(t))
            signals(t, 0.8).copy(leftKneeAngle = knee, rightKneeAngle = knee)
        }
        // Each rep completes shortly after the way back up, so four cycles give four reps.
        assertEquals(4, engine.totalReps)
        assertEquals(1, engine.snapshot().setNumber)
    }

    @Test
    fun `a squat cycle without the bell at the chest is refused`() {
        val engine = SessionEngine(BuiltInExercises.byId(BuiltInExercises.GOBLET_SQUAT)!!, config())
        // Standing -> bottom -> standing with empty hands, as when sitting down and getting up.
        val events = drive(engine, startMs = 0, frames = 4 * FRAMES_PER_CYCLE) { t ->
            val knee = 127.5 + 47.5 * Math.cos(phaseOf(t))
            signals(t, 0.0).copy(leftKneeAngle = knee, rightKneeAngle = knee)
        }
        assertEquals(0, engine.totalReps)
        assertEquals(4, events.filterIsInstance<SessionEvent.RepRefused>().size)
        assertEquals(SessionPhase.WAITING, engine.snapshot().phase)
    }

    @Test
    fun `a lone repetition during the rest is not a set and the rest goes on`() {
        val engine = SessionEngine(BuiltInExercises.byId(BuiltInExercises.SWING_TWO_HANDS)!!, config())
        drive(engine, startMs = 0, frames = 3 * FRAMES_PER_CYCLE) { signals(it, swingValue(it)) }
        val restStart = engine.lastSignals!!.timestampMs + 20_000
        engine.onTick(restStart)

        // Thirty seconds into the rest: one repetition, then silence.
        drive(engine, startMs = restStart + 30_000, frames = FRAMES_PER_CYCLE) { signals(it, swingValue(it)) }
        assertEquals(4, engine.totalReps)

        val strayAt = engine.lastSignals!!.timestampMs
        val events = engine.onTick(strayAt + 20_000)
        assertTrue(events.filterIsInstance<SessionEvent.SetClosed>().isEmpty())
        assertEquals(1, events.filterIsInstance<SessionEvent.StrayRep>().size)
        assertTrue(events.filterIsInstance<SessionEvent.Speech>().any { it.text == "Не считаю. Отдых продолжается" })
        assertEquals(1, engine.sets.size)
        assertEquals(3, engine.totalReps)

        val state = events.lastState()
        assertEquals(SessionPhase.RESTING, state.phase)
        assertEquals(restStart + 60_000 - (strayAt + 20_000), state.restRemainingMs)
    }

    @Test
    fun `time mode without a rule counts rounds instead of reps`() {
        val exercise = BuiltInExercises.byId(BuiltInExercises.GET_UP)!!
        assertEquals(CountingMode.TIME, exercise.mode)
        val engine = SessionEngine(
            exercise,
            SessionConfig(pauseMs = 10_000, restMs = 60_000, workMs = 60_000, timedRestMs = 30_000),
        )
        val events = mutableListOf<SessionEvent>()
        events += engine.startRounds(0)
        assertEquals(listOf("3"), events.spokenNumbers())
        assertEquals(SessionPhase.COUNTDOWN, engine.snapshot().phase)

        events += engine.onTick(3_000)
        assertEquals(SessionPhase.WORK, engine.snapshot().phase)
        assertEquals(BodySide.LEFT, engine.snapshot().side)

        repeat(60) { second -> events += engine.onTick(3_000L + (second + 1) * 1_000L) }
        assertEquals(1, events.filterIsInstance<SessionEvent.SetClosed>().size)
        assertEquals(0, engine.totalReps)
        assertEquals(60_000, engine.sets.single().durationMs)
        assertEquals(BodySide.LEFT, engine.sets.single().side)
        assertEquals(SessionPhase.RESTING, engine.snapshot().phase)
    }

    @Test
    fun `the first round can begin without a countdown of its own`() {
        val exercise = BuiltInExercises.byId(BuiltInExercises.GET_UP)!!
        val engine = SessionEngine(
            exercise,
            SessionConfig(pauseMs = 10_000, restMs = 60_000, workMs = 60_000, timedRestMs = 30_000),
        )
        val events = engine.startRounds(5_000, countdown = false)
        assertEquals(listOf("Старт"), events.filterIsInstance<SessionEvent.Speech>().map { it.text })
        val state = events.lastState()
        assertEquals(SessionPhase.WORK, state.phase)
        assertEquals(1, state.round)
        assertEquals(BodySide.LEFT, state.side)
    }

    @Test
    fun `the exercise ends by itself when nobody comes back after the rest`() {
        val engine = SessionEngine(
            BuiltInExercises.byId(BuiltInExercises.SWING_TWO_HANDS)!!,
            SessionConfig(pauseMs = 10_000, restMs = 60_000, finishAfterRestMs = 60_000),
        )
        var events = drive(engine, startMs = 0, frames = 2 * FRAMES_PER_CYCLE) { signals(it, swingValue(it)) }
        assertEquals(2, engine.totalReps)

        // A tick a second until the silence closes the set: that tick starts the rest.
        var t = 3_000L
        while (engine.snapshot().phase != SessionPhase.RESTING) {
            events += engine.onTick(t)
            t += 1_000
        }
        val restEndsAt = t - 1_000 + 60_000

        events += engine.onTick(restEndsAt)
        assertEquals("Пора", events.filterIsInstance<SessionEvent.Speech>().last().text)
        assertEquals(60_000, engine.snapshot().finishRemainingMs)

        events += engine.onTick(restEndsAt + 45_000)
        assertEquals("Заканчиваю упражнение", events.filterIsInstance<SessionEvent.Speech>().last().text)
        assertTrue(events.filterIsInstance<SessionEvent.ExerciseOver>().isEmpty())

        events += engine.onTick(restEndsAt + 60_000)
        assertEquals(1, events.filterIsInstance<SessionEvent.ExerciseOver>().size)
        assertEquals(SessionPhase.DONE, engine.snapshot().phase)
    }

    @Test
    fun `finish keeps the set in progress and reports done`() {
        val engine = SessionEngine(BuiltInExercises.byId(BuiltInExercises.SWING_TWO_HANDS)!!, config())
        val lastFrameAt = 3 * FRAMES_PER_CYCLE * FRAME_MS - FRAME_MS
        drive(engine, startMs = 0, frames = 3 * FRAMES_PER_CYCLE) { signals(it, swingValue(it)) }
        assertEquals(3, engine.totalReps)
        assertTrue(engine.sets.isEmpty())

        engine.finish(lastFrameAt + 1_000)
        assertTrue(engine.isDone)
        assertEquals(3, engine.sets.single().reps)
        assertEquals(SessionPhase.DONE, engine.snapshot().phase)

        // Nothing is counted after the exercise is finished.
        drive(engine, startMs = lastFrameAt + 2_000, frames = 2 * FRAMES_PER_CYCLE) { signals(it, swingValue(it)) }
        assertEquals(3, engine.totalReps)
    }
}
