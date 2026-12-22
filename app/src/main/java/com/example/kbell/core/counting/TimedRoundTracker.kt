package com.example.kbell.core.counting

import com.example.kbell.core.model.BodySide
import com.example.kbell.core.model.RepRule
import com.example.kbell.core.model.SetKind

data class TimedConfig(
    val workMs: Long,
    val restMs: Long,
    /** Number of rounds; 0 means unlimited until the user stops. */
    val rounds: Int = 0,
    val unilateral: Boolean = false,
    val countdownMs: Long = 3000,
)

enum class TimedPhase { READY, COUNTDOWN, WORK, REST, DONE }

sealed interface TimedEvent {
    data class Countdown(val round: Int, val side: BodySide?, val secondsLeft: Int) : TimedEvent

    data class WorkStarted(val round: Int, val side: BodySide?) : TimedEvent

    data class WorkProgress(val remainingMs: Long) : TimedEvent

    data class Rep(val round: Int, val count: Int) : TimedEvent

    data class RoundClosed(val set: FinishedSet) : TimedEvent

    data class RestStarted(val durationMs: Long) : TimedEvent

    data class RestProgress(val remainingMs: Long) : TimedEvent

    data object AllRoundsDone : TimedEvent
}

/**
 * Runs interval rounds: a short countdown, a work interval of [TimedConfig.workMs] and a rest of
 * [TimedConfig.restMs], then the next round. Repetitions are counted inside the work interval
 * when the exercise has a rule. For one-arm exercises sides alternate every round.
 */
class TimedRoundTracker(
    private val config: TimedConfig,
    rule: RepRule?,
) {
    private val counter = rule?.let { RepCounter(it) }
    private val closed = mutableListOf<FinishedSet>()

    private var upcomingRound = 1
    private var nextSide = BodySide.LEFT
    private var countEndMs = 0L
    private var workStartMs = 0L
    private var workEndMs = 0L
    private var restEndMs = 0L
    private var lastCountdownSec = -1
    private var lastWorkSec = -1
    private var lastRestSec = -1
    private var reps = 0
    private var lastTickMs = 0L

    var phase = TimedPhase.READY
        private set

    val sets: List<FinishedSet> get() = closed

    private val inWork: Boolean get() = phase == TimedPhase.WORK

    /** Round shown to the user: the one in progress, or the last completed one. */
    val roundNumber: Int
        get() = when (phase) {
            TimedPhase.READY -> 0
            TimedPhase.COUNTDOWN, TimedPhase.WORK -> upcomingRound
            else -> closed.size
        }

    val roundsTotal: Int get() = config.rounds

    val repsInRound: Int
        get() = if (inWork) reps else closed.lastOrNull()?.reps ?: 0

    val totalReps: Int
        get() = closed.sumOf { it.reps } + if (inWork) reps else 0

    /**
     * Side of the round in progress or announced next. [nextSide] is only flipped after a
     * round closes, so it is the side of the current round during its countdown and work.
     */
    val side: BodySide?
        get() = if (config.unilateral && (inWork || phase == TimedPhase.COUNTDOWN)) nextSide else null

    /** Side the next round will use, shown before the rounds start. */
    val upcomingSide: BodySide?
        get() = if (config.unilateral) nextSide else null

    val workRemainingMs: Long
        get() = if (inWork) (workEndMs - lastTickMs).coerceAtLeast(0L) else 0L

    /** Whole seconds left before the round starts, while the countdown runs. */
    val countdownSecondsLeft: Int
        get() = if (phase == TimedPhase.COUNTDOWN) {
            (((countEndMs - lastTickMs).coerceAtLeast(0L) + 999) / 1000).toInt()
        } else 0

    val restRemainingMs: Long
        get() = if (phase == TimedPhase.REST) (restEndMs - lastTickMs).coerceAtLeast(0L) else 0L

    private fun previousOf(side: BodySide) = if (side == BodySide.LEFT) BodySide.RIGHT else BodySide.LEFT

    /**
     * Starts the first round. Without [countdown] the work begins at once: for an exercise whose
     * own countdown has just run.
     */
    fun start(nowMs: Long, countdown: Boolean = true): List<TimedEvent> =
        if (phase == TimedPhase.READY) beginCountdown(nowMs, if (countdown) config.countdownMs else 0L) else emptyList()

    /** Swaps the side of the rounds that have not started yet. */
    fun toggleNextSide() {
        nextSide = previousOf(nextSide)
    }

    /** Ends the rest immediately and starts the countdown of the next round. */
    fun skipRest(nowMs: Long): List<TimedEvent> =
        if (phase == TimedPhase.REST) beginCountdown(nowMs) else emptyList()

    private fun beginCountdown(nowMs: Long, countdownMs: Long = config.countdownMs): List<TimedEvent> {
        phase = TimedPhase.COUNTDOWN
        countEndMs = nowMs + countdownMs
        lastCountdownSec = -1
        return onTick(nowMs)
    }

    fun onSample(sample: Sample?, nowMs: Long): List<TimedEvent> {
        val c = counter ?: return emptyList()
        val value = sample?.value ?: return emptyList()
        if (!inWork || !c.process(value, nowMs)) return emptyList()
        reps++
        return listOf(TimedEvent.Rep(upcomingRound, reps))
    }

    fun onTick(nowMs: Long): List<TimedEvent> {
        lastTickMs = nowMs
        val events = mutableListOf<TimedEvent>()
        when (phase) {
            TimedPhase.COUNTDOWN -> {
                val left = (countEndMs - nowMs).coerceAtLeast(0L)
                // A round that starts without a countdown of its own announces no last second: the
                // countdown the person just heard was the app's.
                val sec = if (left > 0L) ((left + 999) / 1000).toInt() else 0
                if (sec != lastCountdownSec) {
                    lastCountdownSec = sec
                    events += TimedEvent.Countdown(upcomingRound, side, sec)
                }
                if (nowMs >= countEndMs) {
                    workStartMs = nowMs
                    workEndMs = nowMs + config.workMs
                    lastWorkSec = -1
                    reps = 0
                    phase = TimedPhase.WORK
                    events += TimedEvent.WorkStarted(upcomingRound, side)
                }
            }

            TimedPhase.WORK -> {
                val left = (workEndMs - nowMs).coerceAtLeast(0L)
                val sec = ((left + 999) / 1000).toInt()
                if (sec != lastWorkSec) {
                    lastWorkSec = sec
                    events += TimedEvent.WorkProgress(left)
                }
                if (nowMs >= workEndMs) events += endWork(nowMs)
            }

            TimedPhase.REST -> {
                val left = (restEndMs - nowMs).coerceAtLeast(0L)
                val sec = ((left + 999) / 1000).toInt()
                if (sec != lastRestSec) {
                    lastRestSec = sec
                    events += TimedEvent.RestProgress(left)
                }
                if (nowMs >= restEndMs) events += beginCountdown(nowMs)
            }

            TimedPhase.READY, TimedPhase.DONE -> Unit
        }
        return events
    }

    private fun endWork(nowMs: Long): List<TimedEvent> {
        val done = FinishedSet(
            setNumber = upcomingRound,
            side = side,
            kind = SetKind.TIMED,
            reps = reps,
            durationMs = workEndMs - workStartMs,
            startedAtMs = workStartMs,
            endedAtMs = workEndMs,
        )
        closed += done
        val events = mutableListOf<TimedEvent>(TimedEvent.RoundClosed(done))
        val allDone = config.rounds > 0 && closed.size >= config.rounds
        if (allDone) {
            phase = TimedPhase.DONE
            events += TimedEvent.AllRoundsDone
        } else {
            upcomingRound++
            if (config.unilateral) nextSide = previousOf(nextSide)
            restEndMs = nowMs + config.restMs
            lastRestSec = -1
            phase = TimedPhase.REST
            events += TimedEvent.RestStarted(config.restMs)
        }
        return events
    }

    /** Stops the exercise; a work interval in progress is kept if it lasted at least 3 seconds. */
    fun finish(nowMs: Long): List<TimedEvent> {
        if (phase == TimedPhase.DONE) return emptyList()
        val events = mutableListOf<TimedEvent>()
        if (inWork) {
            workEndMs = nowMs
            if (nowMs - workStartMs >= 3000) events += endWork(nowMs)
        }
        phase = TimedPhase.DONE
        return events
    }
}
