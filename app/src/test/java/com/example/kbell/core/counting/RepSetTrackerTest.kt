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

    private fun config(
        pauseMs: Long = 10_000,
        restMs: Long = 60_000,
        target: Int? = null,
        unilateral: Boolean = false,
        finishAfterMs: Long? = null,
    ) = RepSetConfig(pauseMs = pauseMs, restMs = restMs, targetReps = target, unilateral = unilateral, finishAfterRestMs = finishAfterMs)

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
    fun `the exercise ends by itself when no set follows the rest`() {
        val tracker = RepSetTracker(swingRule, config(restMs = 20_000, finishAfterMs = 60_000))
        feedSwings(tracker, cycles = 3)
        tracker.onTick(tracker.lastRepAtMs!! + 10_000)
        assertEquals(RepPhase.RESTING, tracker.phase)
        val restEndsAt = tracker.lastRepAtMs!! + 10_000 + 20_000
        assertEquals(0, tracker.finishRemainingMs)

        var events = tracker.onTick(restEndsAt)
        assertTrue(events.filterIsInstance<SetEvent.Ending>().isEmpty())
        assertEquals(60_000, tracker.finishRemainingMs)

        events = tracker.onTick(restEndsAt + 44_999)
        assertTrue(events.filterIsInstance<SetEvent.Ending>().isEmpty())
        assertEquals(RepPhase.RESTING, tracker.phase)

        events = tracker.onTick(restEndsAt + 45_000)
        assertEquals(1, events.filterIsInstance<SetEvent.Ending>().size)
        assertEquals(15_000, tracker.finishRemainingMs)

        events = tracker.onTick(restEndsAt + 59_999)
        assertTrue(events.filterIsInstance<SetEvent.Ended>().isEmpty())

        events = tracker.onTick(restEndsAt + 60_000)
        assertEquals(1, events.filterIsInstance<SetEvent.Ended>().size)
        assertEquals(RepPhase.FINISHED, tracker.phase)
        assertEquals(0, tracker.finishRemainingMs)

        // What moves after the end is not a repetition any more.
        events = feedSwings(tracker, cycles = 1, startMs = restEndsAt + 61_000)
        assertTrue(events.filterIsInstance<SetEvent.Rep>().isEmpty())
        assertEquals(3, tracker.totalReps)
    }

    @Test
    fun `a set after the warning keeps the exercise going`() {
        val tracker = RepSetTracker(swingRule, config(finishAfterMs = 60_000))
        feedSwings(tracker, cycles = 3)
        tracker.onTick(tracker.lastRepAtMs!! + 10_000)
        val restEndsAt = tracker.lastRepAtMs!! + 10_000 + 60_000
        tracker.onTick(restEndsAt)
        assertEquals(1, tracker.onTick(restEndsAt + 50_000).filterIsInstance<SetEvent.Ending>().size)

        val events = feedSwings(tracker, cycles = 2, startMs = restEndsAt + 55_000)
        assertEquals(1, events.filterIsInstance<SetEvent.SetOpened>().size)
        assertEquals(RepPhase.ACTIVE, tracker.phase)
        assertEquals(0, tracker.finishRemainingMs)

        // The next rest is waited out anew, warning included.
        val setEndsAt = tracker.lastRepAtMs!! + 10_000
        tracker.onTick(setEndsAt)
        assertEquals(RepPhase.RESTING, tracker.phase)
        assertEquals(0, tracker.onTick(setEndsAt + 60_000 + 40_000).filterIsInstance<SetEvent.Ending>().size)
        assertEquals(1, tracker.onTick(setEndsAt + 60_000 + 50_000).filterIsInstance<SetEvent.Ending>().size)
        assertTrue(tracker.onTick(setEndsAt + 60_000 + 59_000).filterIsInstance<SetEvent.Ended>().isEmpty())
        assertEquals(1, tracker.onTick(setEndsAt + 60_000 + 60_000).filterIsInstance<SetEvent.Ended>().size)
    }

    @Test
    fun `a stray repetition near the end of the rest does not shorten the wait for a set`() {
        val tracker = RepSetTracker(swingRule, config(finishAfterMs = 60_000))
        feedSwings(tracker, cycles = 3)
        val setEndsAt = tracker.lastRepAtMs!! + 10_000
        val restEndsAt = setEndsAt + 60_000
        tracker.onTick(setEndsAt)

        // One repetition while the rest still runs; after the pause it is forgotten and the rest runs on.
        val top = restEndsAt - 5_000
        tracker.onTick(top)
        tracker.onSample(Sample(0.8, null), top)
        tracker.onSample(Sample(-0.6, null), top + 750)
        tracker.onSample(Sample(0.8, null), top + 1_500)
        val forgottenAt = top + 1_500 + 10_000
        tracker.onTick(forgottenAt)
        assertEquals(1, tracker.sets.size)
        assertEquals(RepPhase.RESTING, tracker.phase)

        // The minute counts from the moment the stray set is forgotten, not from the end of the rest before it.
        assertEquals(60_000, tracker.finishRemainingMs)
        assertTrue(tracker.onTick(forgottenAt + 59_000).filterIsInstance<SetEvent.Ended>().isEmpty())
        assertEquals(1, tracker.onTick(forgottenAt + 60_000).filterIsInstance<SetEvent.Ended>().size)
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

    @Test
    fun `a single repetition that cuts the rest short is forgotten and the rest keeps its end`() {
        val tracker = RepSetTracker(swingRule, config())
        feedSwings(tracker, cycles = 3)
        val restStart = tracker.lastRepAtMs!! + 10_000
        tracker.onTick(restStart)

        // Forty seconds into the rest: one repetition, then silence.
        feedSwings(tracker, cycles = 1, startMs = restStart + 40_000)
        assertEquals(RepPhase.ACTIVE, tracker.phase)
        assertEquals(4, tracker.totalReps)

        val strayAt = tracker.lastRepAtMs!!
        val events = tracker.onTick(strayAt + 10_000)
        assertEquals(2, events.filterIsInstance<SetEvent.StrayRep>().single().setNumber)
        assertTrue(events.filterIsInstance<SetEvent.SetClosed>().isEmpty())
        assertEquals(RepPhase.RESTING, tracker.phase)
        assertEquals(1, tracker.sets.size)
        assertEquals(3, tracker.totalReps)
        assertEquals(1, tracker.setNumber)

        // The rest did not start over: it ends where it was going to.
        assertEquals(restStart + 60_000 - (strayAt + 10_000), tracker.restRemainingMs)
        val later = tracker.onTick(restStart + 60_000)
        assertEquals(1, later.filterIsInstance<SetEvent.RestFinished>().size)
    }

    @Test
    fun `a single repetition after the rest is over is a set`() {
        val tracker = RepSetTracker(swingRule, config())
        feedSwings(tracker, cycles = 3)
        val restStart = tracker.lastRepAtMs!! + 10_000
        tracker.onTick(restStart)
        tracker.onTick(restStart + 60_000)

        feedSwings(tracker, cycles = 1, startMs = restStart + 61_000)
        val events = tracker.onTick(tracker.lastRepAtMs!! + 10_000)
        assertTrue(events.filterIsInstance<SetEvent.StrayRep>().isEmpty())
        assertEquals(1, events.filterIsInstance<SetEvent.SetClosed>().size)
        assertEquals(2, tracker.sets.size)
        assertEquals(4, tracker.totalReps)
    }

    @Test
    fun `a lone first repetition is a set`() {
        val tracker = RepSetTracker(swingRule, config())
        feedSwings(tracker, cycles = 1)
        val events = tracker.onTick(tracker.lastRepAtMs!! + 10_000)
        assertEquals(1, events.filterIsInstance<SetEvent.SetClosed>().size)
        assertEquals(1, tracker.sets.size)
        assertTrue(events.filterIsInstance<SetEvent.RestStarted>().isNotEmpty())
    }

    @Test
    fun `repetitions that cut the rest short make a set when there are several`() {
        val tracker = RepSetTracker(swingRule, config())
        feedSwings(tracker, cycles = 3)
        val restStart = tracker.lastRepAtMs!! + 10_000
        tracker.onTick(restStart)

        val events = feedSwings(tracker, cycles = 5, startMs = restStart + 20_000)
        val reps = events.filterIsInstance<SetEvent.Rep>().size
        assertTrue(reps >= 2)

        val closing = tracker.onTick(tracker.lastRepAtMs!! + 10_000)
        val closed = closing.filterIsInstance<SetEvent.SetClosed>().single().set
        assertEquals(2, closed.setNumber)
        assertEquals(reps, closed.reps)
        assertTrue(closing.filterIsInstance<SetEvent.StrayRep>().isEmpty())
        assertTrue(closing.filterIsInstance<SetEvent.RestStarted>().isNotEmpty())
        assertEquals(RepPhase.RESTING, tracker.phase)
    }

    @Test
    fun `a cycle without the bell at the chest is refused and the next one counts`() {
        val squat = RepRule(SignalId.KNEE_ANGLE, enter = 115.0, exit = 145.0, bellAtChest = true)
        val tracker = RepSetTracker(squat, config())
        var t = 0L
        fun knee(angle: Double, held: Boolean): List<SetEvent> {
            tracker.onTick(t)
            return tracker.onSample(Sample(angle, null, held), t).also { t += FRAME_MS }
        }

        // Sitting down and standing up with empty hands: a full cycle of the knee angle.
        knee(160.0, held = false)
        assertTrue(knee(110.0, held = false).isEmpty())
        assertTrue(knee(150.0, held = false).filterIsInstance<SetEvent.RepRefused>().isNotEmpty())
        assertEquals(0, tracker.totalReps)
        assertEquals(RepPhase.WAITING, tracker.phase)

        // Racking the bell a second later does not complete the refused cycle.
        t += 1_000
        assertTrue(knee(160.0, held = true).isEmpty())
        assertEquals(0, tracker.totalReps)

        knee(110.0, held = true)
        assertEquals(1, knee(150.0, held = true).filterIsInstance<SetEvent.Rep>().size)
        assertEquals(1, tracker.totalReps)
    }

    @Test
    fun `a rule that does not keep the bell at the chest counts any cycle`() {
        val tracker = RepSetTracker(swingRule, config())
        var t = 0L
        fun wrist(height: Double): List<SetEvent> {
            tracker.onTick(t)
            return tracker.onSample(Sample(height, null, held = false), t).also { t += FRAME_MS }
        }

        wrist(0.8)
        assertTrue(wrist(-0.5).isEmpty())
        assertEquals(1, wrist(0.8).filterIsInstance<SetEvent.Rep>().size)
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
        t.onSample(Sample(1.0, null), nowMs = 0)
        t.start(0)
        t.onTick(1_500)
        t.onSample(Sample(1.8, null), nowMs = 1_500)
        t.onTick(3_000)
        // First press: up and down.
        t.onSample(Sample(1.8, null), nowMs = 3_000)
        t.onSample(Sample(1.1, null), nowMs = 3_100)
        // Second press 600 ms later; one that follows at once is not a repetition.
        t.onSample(Sample(1.8, null), nowMs = 3_600)
        t.onSample(Sample(1.1, null), nowMs = 3_700)
        assertEquals(2, t.totalReps)
    }

    @Test
    fun `a round closes with its duration and the rest follows`() {
        val t = tracker(rounds = 2)
        t.start(0)
        t.onTick(3_000)
        t.onSample(Sample(1.8, null), nowMs = 3_000)
        t.onSample(Sample(1.1, null), nowMs = 3_100)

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
        assertEquals("1 упражнение", Ru.exercises(1))
        assertEquals("3 упражнения", Ru.exercises(3))
        assertEquals("5 упражнений", Ru.exercises(5))
    }
}
