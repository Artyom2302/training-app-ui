package com.example.kbell.core.counting

import com.example.kbell.core.model.BodySide
import com.example.kbell.core.model.RepRule
import com.example.kbell.core.model.SetKind

/** One completed set or timed round. */
data class FinishedSet(
    val setNumber: Int,
    val side: BodySide?,
    val kind: SetKind,
    val reps: Int,
    val durationMs: Long,
    val startedAtMs: Long,
    val endedAtMs: Long,
)

// ---------------------------------------------------------------------------------------------
// Sets by repetitions
// ---------------------------------------------------------------------------------------------

data class RepSetConfig(
    /** Silence after the last repetition that closes the set. */
    val pauseMs: Long,
    /** Length of the rest announced after a set. */
    val restMs: Long,
    /** Optional repetitions per set; reaching it is announced but does not close the set. */
    val targetReps: Int? = null,
    val unilateral: Boolean = false,
)

enum class RepPhase { WAITING, ACTIVE, RESTING, FINISHED }

sealed interface SetEvent {
    data class SetOpened(val setNumber: Int, val side: BodySide?) : SetEvent

    data class Rep(val setNumber: Int, val count: Int) : SetEvent

    data class TargetReached(val setNumber: Int, val target: Int) : SetEvent

    data class SetClosed(val set: FinishedSet) : SetEvent

    data class RestStarted(val durationMs: Long) : SetEvent

    data class RestProgress(val remainingMs: Long) : SetEvent

    data object RestFinished : SetEvent
}

/**
 * Follows repetitions of one exercise and groups them into sets.
 *
 * A set opens with the first repetition and closes when no repetition follows for [RepSetConfig.pauseMs].
 * For one-arm exercises switching the working side closes the current set and opens the next one.
 */
class RepSetTracker(
    rule: RepRule,
    private val config: RepSetConfig,
) {
    private class Active(
        val number: Int,
        val side: BodySide?,
        val startedAtMs: Long,
    ) {
        var reps = 0
        var lastRepAtMs = startedAtMs
        var targetAnnounced = false
    }

    private val counter = RepCounter(rule)
    private val closed = mutableListOf<FinishedSet>()
    private var current: Active? = null

    private var restEndMs = 0L
    private var restDoneAnnounced = false
    private var lastAnnouncedRestSec = -1
    private var lastTickMs = 0L

    var phase = RepPhase.WAITING
        private set

    val sets: List<FinishedSet> get() = closed

    val totalReps: Int
        get() = closed.sumOf { it.reps } + (current?.reps ?: 0)

    /** Number of the set in progress, or of the last one during rest. */
    val setNumber: Int
        get() = current?.number ?: closed.lastOrNull()?.setNumber ?: 0

    val repsInSet: Int
        get() = current?.reps ?: closed.lastOrNull()?.reps ?: 0

    val side: BodySide?
        get() = current?.side ?: closed.lastOrNull()?.side

    /** When the last repetition was counted, in the caller's clock. */
    var lastRepAtMs: Long? = null
        private set

    /** True while the counter waits for the signal to come back past the exit threshold. */
    val isArmed: Boolean get() = counter.armed

    val restRemainingMs: Long
        get() = if (phase == RepPhase.RESTING) (restEndMs - lastTickMs).coerceAtLeast(0L) else 0L

    /** Time left before the silence after the last repetition closes the set in progress. */
    val pauseRemainingMs: Long
        get() {
            val set = current ?: return 0L
            return (config.pauseMs - (lastTickMs - set.lastRepAtMs)).coerceAtLeast(0L)
        }

    private fun finished(set: Active, endedAtMs: Long) = FinishedSet(
        setNumber = set.number,
        side = set.side,
        kind = SetKind.REPS,
        reps = set.reps,
        durationMs = endedAtMs - set.startedAtMs,
        startedAtMs = set.startedAtMs,
        endedAtMs = endedAtMs,
    )

    fun onSample(sample: Sample?, nowMs: Long): List<SetEvent> {
        if (phase == RepPhase.FINISHED) return emptyList()
        val value = sample?.value ?: return emptyList()
        if (!counter.process(value)) return emptyList()

        val events = mutableListOf<SetEvent>()
        var set = current
        if (set != null && config.unilateral && sample.side != null && set.side != null && sample.side != set.side) {
            val done = finished(set, nowMs)
            closed += done
            events += SetEvent.SetClosed(done)
            set = null
        }
        if (set == null) {
            set = Active(
                number = closed.size + 1,
                side = if (config.unilateral) sample.side else null,
                startedAtMs = nowMs,
            )
            current = set
            restDoneAnnounced = false
            phase = RepPhase.ACTIVE
            events += SetEvent.SetOpened(set.number, set.side)
        }
        set.reps++
        set.lastRepAtMs = nowMs
        lastRepAtMs = nowMs
        events += SetEvent.Rep(set.number, set.reps)

        val target = config.targetReps
        if (target != null && set.reps >= target && !set.targetAnnounced) {
            set.targetAnnounced = true
            events += SetEvent.TargetReached(set.number, target)
        }
        return events
    }

    fun onTick(nowMs: Long): List<SetEvent> {
        lastTickMs = nowMs
        if (phase == RepPhase.FINISHED) return emptyList()
        val events = mutableListOf<SetEvent>()

        val set = current
        if (set != null && nowMs - set.lastRepAtMs >= config.pauseMs) {
            val done = finished(set, set.lastRepAtMs + config.pauseMs)
            closed += done
            current = null
            events += SetEvent.SetClosed(done)

            restEndMs = nowMs + config.restMs
            restDoneAnnounced = false
            lastAnnouncedRestSec = -1
            phase = RepPhase.RESTING
            events += SetEvent.RestStarted(config.restMs)
            return events
        }

        if (phase == RepPhase.RESTING) {
            val remaining = (restEndMs - nowMs).coerceAtLeast(0L)
            val sec = ((remaining + 999) / 1000).toInt()
            if (sec != lastAnnouncedRestSec) {
                lastAnnouncedRestSec = sec
                events += SetEvent.RestProgress(remaining)
            }
            if (remaining == 0L && !restDoneAnnounced) {
                restDoneAnnounced = true
                events += SetEvent.RestFinished
            }
        }
        return events
    }

    /** Closes the set in progress, if any. */
    fun finish(nowMs: Long): List<SetEvent> {
        val events = mutableListOf<SetEvent>()
        val set = current
        if (set != null && phase != RepPhase.FINISHED) {
            val done = finished(set, nowMs)
            closed += done
            current = null
            events += SetEvent.SetClosed(done)
        }
        phase = RepPhase.FINISHED
        return events
    }
}
