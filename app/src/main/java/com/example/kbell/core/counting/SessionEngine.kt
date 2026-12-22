package com.example.kbell.core.counting

import com.example.kbell.core.model.BodySide
import com.example.kbell.core.model.CountingMode
import com.example.kbell.core.model.Exercise
import com.example.kbell.core.model.Ru
import com.example.kbell.core.model.Sides
import com.example.kbell.core.pose.BodySignals

enum class SessionPhase { WAITING, ACTIVE, RESTING, READY, COUNTDOWN, WORK, DONE }

/** Everything the workout screen needs to show. */
data class SessionSnapshot(
    val phase: SessionPhase,
    val setNumber: Int,
    val repsInSet: Int,
    val totalReps: Int,
    val side: BodySide?,
    val restRemainingMs: Long,
    val workRemainingMs: Long,
    val round: Int,
    val roundsTotal: Int,
    val lastClosedSet: FinishedSet?,
    /** Whole seconds left in the countdown before a timed round; 0 outside the countdown. */
    val countdownSecondsLeft: Int = 0,
    /** Time left before a silence closes the set in progress; 0 when the set is not about to close. */
    val pauseRemainingMs: Long = 0,
    /** Time left before the exercise ends by itself for want of a new set; 0 when it is not about to. */
    val finishRemainingMs: Long = 0,
)

sealed interface SessionEvent {
    /** Text for the voice coach. [flush] interrupts whatever is being said. */
    data class Speech(val text: String, val flush: Boolean = false) : SessionEvent

    data class State(val snapshot: SessionSnapshot) : SessionEvent

    data class SetClosed(val set: FinishedSet) : SessionEvent

    /** A cycle of the signal looked like a repetition, but the bell was not where the exercise holds it. */
    data object RepRefused : SessionEvent

    /** A lone repetition that cut a rest short was forgotten; the rest goes on. */
    data class StrayRep(val setNumber: Int) : SessionEvent

    data object RestFinished : SessionEvent

    data object AllRoundsDone : SessionEvent

    /** The exercise ended by itself: no new set came for long enough after a rest. */
    data object ExerciseOver : SessionEvent
}

data class SessionConfig(
    val pauseMs: Long,
    val restMs: Long,
    val targetReps: Int? = null,
    val workMs: Long = 40_000,
    val timedRestMs: Long = 20_000,
    /** Rounds for time-mode exercises; 0 means unlimited. */
    val rounds: Int = 0,
    /** See [RepSetConfig.finishAfterRestMs]; null keeps the exercise running until it is stopped. */
    val finishAfterRestMs: Long? = null,
)

/**
 * One exercise session: turns body signals into repetitions, sets and voice lines.
 *
 * The engine is synchronous and driven by explicit timestamps, so it can be tested without
 * a clock. Frames and ticks must arrive in non-decreasing time order.
 */
class SessionEngine(
    val exercise: Exercise,
    /** How this exercise is counted: the pauses, the target, the intervals. */
    val config: SessionConfig,
) {
    private val rule = exercise.rule
    private val unilateral = exercise.sides == Sides.UNILATERAL
    private val feed = SignalFeed()

    private val repTracker: RepSetTracker? =
        if (exercise.mode == CountingMode.REPS && rule != null) {
            RepSetTracker(rule, RepSetConfig(config.pauseMs, config.restMs, config.targetReps, unilateral, config.finishAfterRestMs))
        } else null

    private val timedTracker: TimedRoundTracker? =
        if (exercise.mode == CountingMode.TIME) {
            TimedRoundTracker(TimedConfig(config.workMs, config.timedRestMs, config.rounds, unilateral), rule)
        } else null

    /** Value of the exercise's signal on the latest frame, for the debug overlay. */
    var lastSample: Sample? = null
        private set

    var lastSignals: BodySignals? = null
        private set

    /** Whether the counter waits for the signal to come back; null when the exercise is counted by time. */
    val armed: Boolean? get() = repTracker?.isArmed

    val sets: List<FinishedSet>
        get() = repTracker?.sets ?: timedTracker?.sets ?: emptyList()

    val totalReps: Int
        get() = repTracker?.totalReps ?: timedTracker?.totalReps ?: 0

    val isDone: Boolean
        get() = repTracker?.phase == RepPhase.FINISHED || timedTracker?.phase == TimedPhase.DONE

    fun onFrame(signals: BodySignals): List<SessionEvent> {
        lastSignals = signals
        val sm = feed.update(signals)
        var sample: Sample? = null
        if (rule != null) sample = feed.sample(rule, unilateral, sm)
        lastSample = sample

        val events = mutableListOf<SessionEvent>()
        repTracker?.onSample(sample, signals.timestampMs)?.forEach { events += translate(it) }
        timedTracker?.onSample(sample, signals.timestampMs)?.forEach { events += translate(it) }
        return events.withState()
    }

    /** Call regularly (every 200-300 ms) so pauses, rests and intervals are noticed. */
    fun onTick(nowMs: Long): List<SessionEvent> {
        val events = mutableListOf<SessionEvent>()
        repTracker?.onTick(nowMs)?.forEach { events += translate(it) }
        timedTracker?.onTick(nowMs)?.forEach { events += translate(it) }
        return events.withState()
    }

    /** Time mode: starts the first round, with a countdown of its own unless [countdown] is false. */
    fun startRounds(nowMs: Long, countdown: Boolean = true): List<SessionEvent> {
        val events = mutableListOf<SessionEvent>()
        timedTracker?.start(nowMs, countdown)?.forEach { events += translate(it) }
        return events.withState()
    }

    /** Time mode: swaps the side of the rounds that have not started yet. */
    fun toggleNextSide() = timedTracker?.toggleNextSide()

    /** Time mode: side of the next round for one-arm exercises, null otherwise. */
    fun upcomingSide(): BodySide? = timedTracker?.upcomingSide

    /** Time mode: ends the rest and starts the countdown of the next round. */
    fun skipRest(nowMs: Long): List<SessionEvent> {
        val events = mutableListOf<SessionEvent>()
        timedTracker?.skipRest(nowMs)?.forEach { events += translate(it) }
        return events.withState()
    }

    /** Ends the exercise. The set in progress is kept. */
    fun finish(nowMs: Long): List<SessionEvent> {
        val events = mutableListOf<SessionEvent>()
        repTracker?.finish(nowMs)?.forEach { events += it.toSessionEvent() }
        timedTracker?.finish(nowMs)?.forEach { events += it.toSessionEvent() }
        return events.withState()
    }

    private var lastPublished: SessionSnapshot? = null

    /**
     * Appends the current state whenever it differs from the last one handed out. Seconds of
     * a running interval or rest produce no events of their own, so this is what keeps the
     * timers on the screen moving.
     */
    private fun MutableList<SessionEvent>.withState(): List<SessionEvent> {
        val current = snapshot()
        if (current != lastPublished) {
            lastPublished = current
            this += SessionEvent.State(current)
        }
        return this
    }

    fun snapshot(): SessionSnapshot {
        val r = repTracker
        val t = timedTracker
        return if (r != null) {
            SessionSnapshot(
                phase = when (r.phase) {
                    RepPhase.WAITING -> SessionPhase.WAITING
                    RepPhase.ACTIVE -> SessionPhase.ACTIVE
                    RepPhase.RESTING -> SessionPhase.RESTING
                    RepPhase.FINISHED -> SessionPhase.DONE
                },
                setNumber = r.setNumber,
                repsInSet = r.repsInSet,
                totalReps = r.totalReps,
                side = r.side,
                restRemainingMs = r.restRemainingMs,
                workRemainingMs = 0,
                round = 0,
                roundsTotal = 0,
                lastClosedSet = r.sets.lastOrNull(),
                pauseRemainingMs = r.pauseRemainingMs,
                finishRemainingMs = r.finishRemainingMs,
            )
        } else {
            checkNotNull(t)
            SessionSnapshot(
                phase = when (t.phase) {
                    TimedPhase.READY -> SessionPhase.READY
                    TimedPhase.COUNTDOWN -> SessionPhase.COUNTDOWN
                    TimedPhase.WORK -> SessionPhase.WORK
                    TimedPhase.REST -> SessionPhase.RESTING
                    TimedPhase.DONE -> SessionPhase.DONE
                },
                setNumber = t.roundNumber,
                repsInSet = t.repsInRound,
                totalReps = t.totalReps,
                side = t.side,
                restRemainingMs = t.restRemainingMs,
                workRemainingMs = t.workRemainingMs,
                round = t.roundNumber,
                roundsTotal = t.roundsTotal,
                lastClosedSet = t.sets.lastOrNull(),
                countdownSecondsLeft = t.countdownSecondsLeft,
            )
        }
    }

    private fun SetEvent.toSessionEvent(): SessionEvent = when (this) {
        is SetEvent.SetClosed -> SessionEvent.SetClosed(set)
        is SetEvent.Rep -> SessionEvent.Speech(count.toString(), flush = true)
        else -> SessionEvent.State(snapshot())
    }

    private fun TimedEvent.toSessionEvent(): SessionEvent = when (this) {
        is TimedEvent.RoundClosed -> SessionEvent.SetClosed(set)
        else -> SessionEvent.State(snapshot())
    }

    private fun translate(e: SetEvent): List<SessionEvent> = when (e) {
        is SetEvent.SetOpened -> emptyList()
        is SetEvent.Rep -> listOf(SessionEvent.Speech(e.count.toString(), flush = true))
        SetEvent.RepRefused -> listOf(SessionEvent.RepRefused)
        is SetEvent.TargetReached -> listOf(SessionEvent.Speech("Цель выполнена"))
        is SetEvent.SetClosed -> listOf(
            SessionEvent.Speech(
                "Подход ${e.set.setNumber} завершён. ${Ru.reps(e.set.reps)}${sideSuffix(e.set.side)}.",
            ),
            SessionEvent.SetClosed(e.set),
        )

        is SetEvent.StrayRep -> listOf(
            SessionEvent.Speech("Не считаю. Отдых продолжается"),
            SessionEvent.StrayRep(e.setNumber),
        )

        SetEvent.Ending -> listOf(SessionEvent.Speech("Заканчиваю упражнение", flush = true))

        SetEvent.Ended -> listOf(SessionEvent.ExerciseOver)

        is SetEvent.RestStarted -> listOf(
            SessionEvent.Speech("Отдых ${Ru.seconds((e.durationMs / 1000).toInt())}"),
        )

        is SetEvent.RestProgress -> emptyList()
        SetEvent.RestFinished -> listOf(SessionEvent.Speech("Пора", flush = true), SessionEvent.RestFinished)
    }

    private fun translate(e: TimedEvent): List<SessionEvent> = when (e) {
        is TimedEvent.Countdown ->
            if (e.secondsLeft > 0) listOf(SessionEvent.Speech(e.secondsLeft.toString(), flush = true)) else emptyList()

        is TimedEvent.WorkStarted -> listOf(SessionEvent.Speech("Старт", flush = true))
        is TimedEvent.WorkProgress -> emptyList()
        is TimedEvent.Rep -> listOf(SessionEvent.Speech(e.count.toString(), flush = true))
        is TimedEvent.RoundClosed -> listOf(SessionEvent.SetClosed(e.set))
        is TimedEvent.RestStarted -> listOf(
            SessionEvent.Speech("Стоп. Отдых ${Ru.seconds((e.durationMs / 1000).toInt())}", flush = true),
        )

        is TimedEvent.RestProgress -> emptyList()
        TimedEvent.AllRoundsDone -> listOf(
            SessionEvent.Speech("Все круги выполнены", flush = true),
            SessionEvent.AllRoundsDone,
        )
    }

    /** The side as the exercise means it: the working one, or the one the body rests on. */
    private fun sideSuffix(side: BodySide?): String =
        if (side == null) "" else ", ${exercise.sideRole.labelOf(side)}"
}
