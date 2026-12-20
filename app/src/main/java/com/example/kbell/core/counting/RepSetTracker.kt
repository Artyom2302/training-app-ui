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
    /**
     * With a set behind it, the exercise ends by itself once its rest is over and this long has
     * passed without a new set; null keeps it running until it is stopped.
     */
    val finishAfterRestMs: Long? = null,
) {
    companion object {
        /** How long before that end the person is told, so that a set can still come. */
        const val ENDING_WARNING_MS = 15_000L
    }
}

enum class RepPhase { WAITING, ACTIVE, RESTING, FINISHED }

sealed interface SetEvent {
    data class SetOpened(val setNumber: Int, val side: BodySide?) : SetEvent

    data class Rep(val setNumber: Int, val count: Int) : SetEvent

    /** A cycle of the signal completed, but the bell was not where the exercise holds it. */
    data object RepRefused : SetEvent

    data class TargetReached(val setNumber: Int, val target: Int) : SetEvent

    data class SetClosed(val set: FinishedSet) : SetEvent

    /** The one repetition of a set was not followed by another and had cut a rest short: it is forgotten. */
    data class StrayRep(val setNumber: Int) : SetEvent

    data class RestStarted(val durationMs: Long) : SetEvent

    data class RestProgress(val remainingMs: Long) : SetEvent

    data object RestFinished : SetEvent

    /** No new set came after the rest and the exercise is about to end by itself; a repetition still keeps it going. */
    data object Ending : SetEvent

    /** The exercise ended by itself: no new set came for long enough after the rest. */
    data object Ended : SetEvent
}

/**
 * Follows repetitions of one exercise and groups them into sets.
 *
 * A set opens with the first repetition and closes when no repetition follows for [RepSetConfig.pauseMs].
 * For one-arm exercises switching the working side closes the current set and opens the next one.
 *
 * Two things keep the rest between sets from being disturbed by a movement that only looks like a
 * repetition. When the rule keeps the bell at the chest, a cycle without it is refused. A set of
 * one repetition that cut a rest short is forgotten when the silence closes it, and the rest runs
 * on to where it was going.
 *
 * With [RepSetConfig.finishAfterRestMs] set, the exercise ends by itself when no new set comes
 * for that long after a rest; the person is warned [RepSetConfig.ENDING_WARNING_MS] before.
 */
class RepSetTracker(
    rule: RepRule,
    private val config: RepSetConfig,
) {
    private class Active(
        val number: Int,
        val side: BodySide?,
        val startedAtMs: Long,
        /** End of the rest this set interrupted; null when there was none to interrupt. */
        val interruptedRestEndMs: Long?,
    ) {
        var reps = 0
        var lastRepAtMs = startedAtMs
        var targetAnnounced = false
    }

    private val needsHold = rule.bellAtChest
    private val counter = RepCounter(rule)
    private val closed = mutableListOf<FinishedSet>()
    private var current: Active? = null

    private var restEndMs = 0L
    private var restDoneAnnounced = false
    private var lastAnnouncedRestSec = -1
    private var lastTickMs = 0L

    /** When the wait for a new set began: the end of the last rest, or a stray set forgotten after it. */
    private var idleSinceMs = 0L
    private var endingAnnounced = false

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

    /** Time left before the exercise ends by itself for want of a new set; 0 when it is not about to. */
    val finishRemainingMs: Long
        get() {
            val finishAfterMs = config.finishAfterRestMs ?: return 0L
            return if (phase == RepPhase.RESTING && idleSinceMs > 0L) {
                (finishAfterMs - (lastTickMs - idleSinceMs)).coerceAtLeast(0L)
            } else {
                0L
            }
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
        if (!counter.process(value, nowMs)) return emptyList()
        // The signal made a cycle, but the bell was not where the exercise holds it: a bend for
        // the bell or a step with empty hands. The counter has already let the cycle go.
        if (needsHold && !sample.held) return listOf(SetEvent.RepRefused)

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
                // A rest still running is interrupted; one that is over is not.
                interruptedRestEndMs = if (phase == RepPhase.RESTING && nowMs < restEndMs) restEndMs else null,
            )
            current = set
            restDoneAnnounced = false
            endingAnnounced = false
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
            current = null
            val resumeRest = set.interruptedRestEndMs
            if (set.reps == 1 && resumeRest != null) {
                // One repetition that cut the rest short, and nothing after it: not a set. The
                // rest runs on to where it was going, as if the repetition had not happened.
                restEndMs = resumeRest
                phase = RepPhase.RESTING
                // The person moved a moment ago: the wait for a set starts here, not at the end of the rest.
                idleSinceMs = nowMs
                events += SetEvent.StrayRep(set.number)
                return events
            }

            val done = finished(set, set.lastRepAtMs + config.pauseMs)
            closed += done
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

            // Nobody came back to the bell after the rest: in time the exercise is over by itself.
            val finishAfterMs = config.finishAfterRestMs
            if (finishAfterMs != null) {
                // The wait counts from the end of the rest, or from a stray set forgotten after it.
                if (remaining == 0L && idleSinceMs < restEndMs) idleSinceMs = restEndMs
                val idleMs = nowMs - idleSinceMs
                if (idleSinceMs > 0L) {
                    if (!endingAnnounced && idleMs >= finishAfterMs - RepSetConfig.ENDING_WARNING_MS) {
                        endingAnnounced = true
                        events += SetEvent.Ending
                    }
                    if (idleMs >= finishAfterMs) {
                        phase = RepPhase.FINISHED
                        events += SetEvent.Ended
                    }
                }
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
