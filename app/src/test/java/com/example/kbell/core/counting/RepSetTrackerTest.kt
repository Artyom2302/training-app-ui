package com.example.kbell.core.counting

import com.example.kbell.core.model.BodySide
import com.example.kbell.core.model.RepRule
import com.example.kbell.core.model.Ru
import com.example.kbell.core.model.SetKind
import com.example.kbell.core.model.SignalId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RepSetTrackerTest {
    private val swingRule = RepRule(SignalId.WRIST_HEIGHT, enter = -0.3, exit = 0.2)
    private val FRAME_MS = 33L
    private val CYCLE_MS = 1500L

    private fun config(pauseMs: Long = 10_000, restMs: Long = 60_000, target: Int? = null, unilateral: Boolean = false) =
        RepSetConfig(pauseMs = pauseMs, restMs = restMs, targetReps = target, unilateral = unilateral)

    /** Wrist height of a swing that starts and ends at the top of the arc. */
    private fun swingValue(tMs: Long): Double {
        val phase = 2 * Math.PI * (tMs % CYCLE_MS) / CYCLE_MS
        return -0.06 + 0.84 * Math.cos(phase)
    }

    /** Feeds [cycles] swings starting at [startMs], returning the events. */
    private fun feedSwings(tracker: RepSetTracker, cycles: Int, startMs: Long = 0, side: BodySide? = null): List<SetEvent> {
        val events = mutableListOf<SetEvent>()
        var t = startMs
        repeat(cycles * (CYCLE_MS / FRAME_MS).toInt()) {
            tracker.onTick(t)
            events += tracker.onSample(Sample(swingValue(t), side), t)
            t += FRAME_MS
        }
        return events
    }

    @Test
    fun `ten swings give ten reps in one open set`() {
        val tracker = RepSetTracker(swingRule, config())
        val events = feedSwings(tracker, cycles = 10)
        val reps = events.filterIsInstance<SetEvent.Rep>()
        assertEquals((1..10).toList(), reps.map { it.count })
        assertEquals(10, tracker.totalReps)
        assertEquals(1, tracker.setNumber)
        assertEquals(0, tracker.sets.size)
        assertEquals(RepPhase.ACTIVE, tracker.phase)
    }

    @Test
    fun `a pause closes the set and starts the rest`() {
        val tracker = RepSetTracker(swingRule, config(pauseMs = 10_000, restMs = 60_000))
        feedSwings(tracker, cycles = 10)
        val lastRepAt = tracker.lastRepAtMs!!

        var events = tracker.onTick(lastRepAt + 9_999)
        assertTrue(events.filterIsInstance<SetEvent.SetClosed>().isEmpty())
        assertEquals(RepPhase.ACTIVE, tracker.phase)

        events = tracker.onTick(lastRepAt + 10_000)
        val closed = events.filterIsInstance<SetEvent.SetClosed>().single().set
        assertEquals(10, closed.reps)
        assertEquals(SetKind.REPS, closed.kind)
        assertEquals(1, closed.setNumber)
        assertTrue(events.filterIsInstance<SetEvent.RestStarted>().any { it.durationMs == 60_000L })
        assertEquals(RepPhase.RESTING, tracker.phase)

        tracker.onTick(lastRepAt + 10_000 + 30_000)
        assertEquals(30_000, tracker.restRemainingMs)
        assertTrue(events.filterIsInstance<SetEvent.RestFinished>().isEmpty())

        events = tracker.onTick(lastRepAt + 10_000 + 60_000)
        assertEquals(1, events.filterIsInstance<SetEvent.RestFinished>().size)
        assertEquals(0, tracker.restRemainingMs)
    }

    @Test
    fun `the time left before the silence closes the set counts down from the last repetition`() {
        val tracker = RepSetTracker(swingRule, config(pauseMs = 10_000))
        assertEquals(0, tracker.pauseRemainingMs)
        feedSwings(tracker, cycles = 3)
        val lastRepAt = tracker.lastRepAtMs!!

        tracker.onTick(lastRepAt + 4_000)
        assertEquals(6_000, tracker.pauseRemainingMs)

        // A new repetition starts the count anew.
        feedSwings(tracker, cycles = 3, startMs = lastRepAt + 4_000)
        val againAt = tracker.lastRepAtMs!!
        tracker.onTick(againAt + 1_000)
        assertEquals(9_000, tracker.pauseRemainingMs)

        tracker.onTick(againAt + 10_000)
        assertEquals(RepPhase.RESTING, tracker.phase)
        assertEquals(0, tracker.pauseRemainingMs)
    }

    @Test
    fun `reps after the rest open the second set`() {
        val tracker = RepSetTracker(swingRule, config())
        feedSwings(tracker, cycles = 3)
        val restStart = tracker.lastRepAtMs!! + 10_000
        tracker.onTick(restStart)
        assertEquals(1, tracker.sets.size)

        val events = feedSwings(tracker, cycles = 5, startMs = restStart + FRAME_MS)
        assertEquals(2, events.filterIsInstance<SetEvent.SetOpened>().single().setNumber)
        assertEquals(2, tracker.setNumber)
        assertEquals(5, tracker.repsInSet)
        assertEquals(8, tracker.totalReps)
        assertEquals(RepPhase.ACTIVE, tracker.phase)
    }

    @Test
    fun `switching the working side closes the set and opens the next one`() {
        val tracker = RepSetTracker(swingRule, config(unilateral = true))
        feedSwings(tracker, cycles = 4, side = BodySide.LEFT)
        assertEquals(4, tracker.repsInSet)

        val events = feedSwings(tracker, cycles = 6, startMs = 4 * CYCLE_MS, side = BodySide.RIGHT)
        val closed = events.filterIsInstance<SetEvent.SetClosed>().single().set
        assertEquals(4, closed.reps)
        assertEquals(BodySide.LEFT, closed.side)

        val opened = events.filterIsInstance<SetEvent.SetOpened>().single()
        assertEquals(2, opened.setNumber)
        assertEquals(BodySide.RIGHT, opened.side)
        assertEquals(10, tracker.totalReps)
    }

    @Test
    fun `target is announced once per set and does not close it`() {
        val tracker = RepSetTracker(swingRule, config(target = 5))
        val events = feedSwings(tracker, cycles = 8)
        val reached = events.filterIsInstance<SetEvent.TargetReached>()
        assertEquals(1, reached.size)
        assertEquals(5, reached.single().target)
        assertEquals(8, tracker.repsInSet)
        assertEquals(RepPhase.ACTIVE, tracker.phase)
    }

    @Test
    fun `finish keeps the set in progress`() {
        val tracker = RepSetTracker(swingRule, config())
        feedSwings(tracker, cycles = 7)
        val events = tracker.finish(nowMs = 7 * CYCLE_MS + 2_000)
        assertEquals(7, events.filterIsInstance<SetEvent.SetClosed>().single().set.reps)
        assertEquals(7, tracker.sets.single().reps)
        assertEquals(RepPhase.FINISHED, tracker.phase)

        // Nothing is counted after the exercise is finished.
        feedSwings(tracker, cycles = 2, startMs = 8 * CYCLE_MS)
        assertEquals(7, tracker.totalReps)
    }

    @Test
    fun `missing samples are ignored`() {
        val tracker = RepSetTracker(swingRule, config())
        assertTrue(tracker.onSample(null, nowMs = 0).isEmpty())
        assertEquals(0, tracker.totalReps)
    }
}

class TimedRoundTrackerTest {
    private val rule = RepRule(SignalId.WRIST_HEIGHT, enter = 1.6, exit = 1.2)

    private fun tracker(rounds: Int = 0, unilateral: Boolean = false) =
        TimedRoundTracker(TimedConfig(workMs = 40_000, restMs = 20_000, rounds = rounds, unilateral = unilateral), rule)

    @Test
    fun `start announces the countdown and work begins after it`() {
        val t = tracker()
        val events = mutableListOf<TimedEvent>()
        events += t.start(nowMs = 0)
        events += t.onTick(1_000)
        events += t.onTick(2_000)
        events += t.onTick(3_000)

        assertEquals(listOf(3, 2, 1, 0), events.filterIsInstance<TimedEvent.Countdown>().map { it.secondsLeft })
        assertEquals(TimedPhase.WORK, t.phase)
        assertEquals(1, events.filterIsInstance<TimedEvent.WorkStarted>().single().round)
        assertEquals(40_000, t.onTick(3_000).filterIsInstance<TimedEvent.WorkProgress>().single().remainingMs)
    }

    @Test
    fun `reps are counted only inside the work interval`() {
        val t = tracker()
        t.onSample(Sample(1.0, null))
        t.start(0)
        t.onTick(1_500)
        t.onSample(Sample(1.8, null))
        t.onTick(3_000)
        // First press: up and down.
        t.onSample(Sample(1.8, null))
        t.onSample(Sample(1.1, null))
        t.onSample(Sample(1.8, null))
        t.onSample(Sample(1.1, null))
        assertEquals(2, t.totalReps)
    }

    @Test
    fun `a round closes with its duration and the rest follows`() {
        val t = tracker(rounds = 2)
        t.start(0)
        t.onTick(3_000)
        t.onSample(Sample(1.8, null))
        t.onSample(Sample(1.1, null))

        val events = t.onTick(43_000)
        val closed = events.filterIsInstance<TimedEvent.RoundClosed>().single().set
        assertEquals(SetKind.TIMED, closed.kind)
        assertEquals(40_000, closed.durationMs)
        assertEquals(1, closed.reps)
        assertTrue(events.filterIsInstance<TimedEvent.RestStarted>().any { it.durationMs == 20_000L })
        assertEquals(TimedPhase.REST, t.phase)
        assertEquals(20_000, t.restRemainingMs)

        val next = t.onTick(63_000)
        assertEquals(TimedPhase.COUNTDOWN, t.phase)
        assertEquals(2, next.filterIsInstance<TimedEvent.Countdown>().first().round)
    }

    @Test
    fun `all rounds done ends the session`() {
        val t = tracker(rounds = 1)
        t.start(0)
        t.onTick(3_000)
        val events = t.onTick(43_000)
        assertEquals(1, events.filterIsInstance<TimedEvent.AllRoundsDone>().size)
        assertEquals(TimedPhase.DONE, t.phase)
        assertEquals(1, t.roundNumber)
        assertTrue(t.onTick(50_000).isEmpty())
    }

    @Test
    fun `sides alternate every round for one-arm exercises`() {
        val t = tracker(unilateral = true)
        t.start(0)
        assertEquals(BodySide.LEFT, t.side)
        t.onTick(3_000)
        assertEquals(BodySide.LEFT, t.side)
        val closed = t.onTick(43_000).filterIsInstance<TimedEvent.RoundClosed>().single().set
        assertEquals(BodySide.LEFT, closed.side)

        t.onTick(63_000)
        assertEquals(BodySide.RIGHT, t.side)
    }

    @Test
    fun `skipping rest starts the next countdown immediately`() {
        val t = tracker()
        t.start(0)
        t.onTick(3_000)
        t.onTick(43_000)
        assertEquals(TimedPhase.REST, t.phase)

        val events = t.skipRest(50_000)
        assertEquals(TimedPhase.COUNTDOWN, t.phase)
        assertEquals(3, events.filterIsInstance<TimedEvent.Countdown>().first().secondsLeft)
    }

    @Test
    fun `finish keeps a work interval that lasted at least three seconds`() {
        val t = tracker()
        t.start(0)
        t.onTick(3_000)
        val short = tracker()
        short.start(0)
        short.onTick(3_000)
        short.onTick(5_000)
        short.finish(5_000)
        assertEquals(0, short.sets.size)

        t.finish(30_000)
        assertEquals(27_000, t.sets.single().durationMs)
        assertEquals(TimedPhase.DONE, t.phase)
    }
}

class RuTest {
    @Test
    fun `russian plural forms`() {
        assertEquals("1 повторение", Ru.reps(1))
        assertEquals("2 повторения", Ru.reps(2))
        assertEquals("5 повторений", Ru.reps(5))
        assertEquals("11 повторений", Ru.reps(11))
        assertEquals("21 повторение", Ru.reps(21))
        assertEquals("60 секунд", Ru.seconds(60))
        assertEquals("3 подхода", Ru.sets(3))
    }
}
