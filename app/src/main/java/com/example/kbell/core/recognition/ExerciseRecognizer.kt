package com.example.kbell.core.recognition

import com.example.kbell.core.counting.RangeWindow
import com.example.kbell.core.counting.Smoother
import com.example.kbell.core.model.Arms
import com.example.kbell.core.model.Exercise
import com.example.kbell.core.model.MotionTemplate
import com.example.kbell.core.model.SignalId
import com.example.kbell.core.pose.BodySignals
import com.example.kbell.core.pose.Posture

sealed interface Verdict {
    /** There is not enough movement to judge. */
    data object Waiting : Verdict

    /** One exercise fits clearly better than the rest. */
    data class Matched(val exercise: Exercise, val score: Double) : Verdict

    /** The movement is clear, but the best match is weak or two exercises look alike. */
    data class Unsure(val candidates: List<Scored>) : Verdict

    /** The movement is clear and nothing in the catalog looks like it. */
    data object Unknown : Verdict
}

/**
 * Watches the body signals of an exercise that has not been chosen yet and names it from its
 * first repetitions.
 *
 * Analysis starts once some signal has been moving for [onsetMs] and covers the last [windowMs]
 * since then. Frames must arrive with increasing timestamps.
 */
class ExerciseRecognizer(
    private val catalog: List<Exercise>,
    private val windowMs: Long = 12_000,
    /** Full cycles of a signal before an exercise is judged. */
    private val minCycles: Int = 3,
    private val onsetMs: Long = 2_000,
    /** Time after which an exercise without a cycle, such as a get-up, is judged. */
    private val slowAfterMs: Long = 10_000,
    private val evaluateEveryMs: Long = 300,
    /** How long the best match must lead before it is taken without asking. */
    private val stableMs: Long = 800,
) {
    private val onsetSmoother = Channel.entries.associateWith { Smoother(80.0) }
    private val onsetRange = Channel.entries.associateWith { RangeWindow(onsetMs) }
    private val buffer = ArrayDeque<BodySignals>()

    private var movingSinceMs: Long? = null
    private var motionStartedAtMs: Long? = null
    private var lastEvaluatedMs: Long? = null
    private var lastVerdict: Verdict = Verdict.Waiting
    private var pendingMatchId: Long? = null
    private var pendingSinceMs = 0L

    /** Features of the latest evaluation, for the screen and the clip analysis. */
    var features: MotionFeatures? = null
        private set

    fun onFrame(s: BodySignals): Verdict {
        detectOnset(s)
        buffer.addLast(s)
        // Once the movement has begun, the window opens at its start so no repetition is missed.
        val from = motionStartedAtMs ?: s.timestampMs - windowMs
        while (buffer.isNotEmpty() && buffer.first().timestampMs < from) buffer.removeFirst()
        if (motionStartedAtMs == null) return Verdict.Waiting

        val last = lastEvaluatedMs
        if (last != null && s.timestampMs - last < evaluateEveryMs) return lastVerdict
        lastEvaluatedMs = s.timestampMs
        return evaluate(s.timestampMs).also { lastVerdict = it }
    }

    fun reset() {
        buffer.clear()
        movingSinceMs = null
        motionStartedAtMs = null
        lastEvaluatedMs = null
        lastVerdict = Verdict.Waiting
        pendingMatchId = null
        features = null
    }

    private fun detectOnset(s: BodySignals) {
        var moving = false
        for (channel in Channel.entries) {
            val value = onsetSmoother.getValue(channel).push(valueOf(channel, s), s.timestampMs)
            onsetRange.getValue(channel).add(s.timestampMs, value)
            if (onsetRange.getValue(channel).range >= channel.minRange) moving = true
        }
        val since = movingSinceMs
        if (!moving) {
            movingSinceMs = null
        } else if (since == null) {
            movingSinceMs = s.timestampMs
        } else if (motionStartedAtMs == null && s.timestampMs - since >= onsetMs) {
            motionStartedAtMs = since
        }
    }

    private fun valueOf(channel: Channel, s: BodySignals): Double = when (channel) {
        Channel.WRIST_L -> s.leftWristHeight
        Channel.WRIST_R -> s.rightWristHeight
        Channel.WRIST_AVG -> (s.leftWristHeight + s.rightWristHeight) / 2
        Channel.ELBOW_L -> s.leftElbowAngle
        Channel.ELBOW_R -> s.rightElbowAngle
        Channel.ELBOW_AVG -> (s.leftElbowAngle + s.rightElbowAngle) / 2
        Channel.KNEE_AVG -> (s.leftKneeAngle + s.rightKneeAngle) / 2
        Channel.HIP -> s.hipHeight
    }

    private fun evaluate(nowMs: Long): Verdict {
        val f = MotionAnalyzer.analyse(buffer.toList()) ?: return Verdict.Waiting
        features = f
        // An exercise is judged on its repetitions; without any, only after a longer observation.
        if (f.maxCycles < minCycles && f.durationMs < slowAfterMs) return Verdict.Waiting

        val ranked = TemplateMatcher.rank(f, catalog)
        val best = ranked.firstOrNull() ?: return Verdict.Unknown
        val leads = best.score >= TemplateMatcher.CONFIDENT_SCORE &&
            (ranked.size == 1 || best.score - ranked[1].score >= TemplateMatcher.MIN_MARGIN)
        if (leads) {
            if (pendingMatchId != best.exercise.id) {
                pendingMatchId = best.exercise.id
                pendingSinceMs = nowMs
            } else if (nowMs - pendingSinceMs >= stableMs) {
                return Verdict.Matched(best.exercise, best.score)
            }
        } else {
            pendingMatchId = null
        }
        // Until the match has settled, the candidates stay on the screen, so a tap is never ignored.
        return Verdict.Unsure(ranked.take(MAX_CANDIDATES))
    }

    companion object {
        const val MAX_CANDIDATES = 3

        /**
         * The template of a newly shown exercise: what its clip looked like on the signal it will
         * be counted by. An exercise without a signal is recognised by being low to the ground.
         */
        fun templateOf(features: MotionFeatures, signal: SignalId?): MotionTemplate {
            val stat = signal?.let { features.channels[channelFor(it, features)] }
            val movingArms = features.arms.takeIf { it != Arms.NONE }
            return MotionTemplate(
                signal = signal,
                low = stat?.low,
                high = stat?.high,
                arms = if (signal == SignalId.WRIST_HEIGHT || signal == SignalId.ELBOW_ANGLE) movingArms else null,
                // Standing upright is not distinctive; a bent-over or low posture is.
                posture = if (signal == null) {
                    if (features.lowShare >= TemplateMatcher.LOW_SHARE) Posture.LOW else null
                } else {
                    features.posture?.takeUnless { it == Posture.UPRIGHT }
                },
                elbowMin = if (signal == SignalId.WRIST_HEIGHT) features.elbowMin else null,
                elbowMax = if (signal == SignalId.WRIST_HEIGHT) features.elbowMax else null,
                ankleSpread = if (signal == SignalId.KNEE_ANGLE || signal == SignalId.HIP_HEIGHT) features.ankleSpread else null,
            )
        }
    }
}
