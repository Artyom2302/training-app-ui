package com.example.kbell.core.recognition

import com.example.kbell.core.model.Arms
import com.example.kbell.core.model.Exercise
import com.example.kbell.core.model.MotionTemplate
import com.example.kbell.core.model.SignalId
import com.example.kbell.core.pose.Posture
import kotlin.math.abs

/** An exercise together with how well its template fits what the body is doing. */
data class Scored(val exercise: Exercise, val score: Double)

/** The channel a signal is measured on: the working arm when only one arm moves. */
internal fun channelFor(signal: SignalId, f: MotionFeatures): Channel = when (signal) {
    SignalId.WRIST_HEIGHT -> if (f.arms == Arms.ONE) f.workingWrist else Channel.WRIST_AVG
    SignalId.ELBOW_ANGLE -> if (f.arms == Arms.ONE) f.workingElbow else Channel.ELBOW_AVG
    SignalId.KNEE_ANGLE -> Channel.KNEE_AVG
    SignalId.HIP_HEIGHT -> Channel.HIP
}

/**
 * Compares what the body is doing with the motion template of each exercise. A template only
 * lists the features that characterise its exercise; the score is the weighted mean of how well
 * those few features fit, from 0 to 1.
 */
object TemplateMatcher {
    /** How far a measured low or high point may lie from the template's before it stops fitting. */
    const val HEIGHT_TOLERANCE = 0.35
    const val ANGLE_TOLERANCE = 25.0
    const val ELBOW_TOLERANCE = 35.0
    const val SPREAD_TOLERANCE = 0.7

    /** Share of the time spent low that lets a get-up be recognised, even if half of it is upright. */
    const val LOW_SHARE = 0.3

    /** Lowest score at which an exercise is offered as a candidate. */
    const val MIN_SCORE = 0.5

    /** From this score the best match is taken without asking, if it leads the next one by [MIN_MARGIN]. */
    const val CONFIDENT_SCORE = 0.8
    const val MIN_MARGIN = 0.15

    private const val W_ARMS = 1.5
    private const val W_ELBOW_MIN = 1.5
    private const val W_ELBOW_MAX = 0.5
    private const val W_POSTURE = 2.0
    private const val W_ANKLE_SPREAD = 1.5

    /** A posture is no longer a sign of an exercise without a cycle once a signal has repeated this often. */
    private const val REPEATED = 3

    /** Exercises with a template that fits, best first. */
    fun rank(features: MotionFeatures, catalog: List<Exercise>): List<Scored> =
        catalog.mapNotNull { exercise ->
            val template = exercise.template ?: return@mapNotNull null
            val score = score(features, template)
            if (score >= MIN_SCORE) Scored(exercise, score) else null
        }.sortedByDescending { it.score }

    fun score(f: MotionFeatures, t: MotionTemplate): Double {
        val signal = t.signal ?: return scoreWithoutCycle(f, t)
        val stat = f.channels[channelFor(signal, f)] ?: return 0.0
        // An exercise is only considered once its own signal has repeated.
        if (stat.cycles < 2) return 0.0

        val tolerance = if (isHeight(signal)) HEIGHT_TOLERANCE else ANGLE_TOLERANCE
        val lowFit = t.low?.let { similarity(stat.low, it, tolerance) }
        val highFit = t.high?.let { similarity(stat.high, it, tolerance) }
        // An extreme far from the template means a different exercise, whatever else agrees.
        if (lowFit == 0.0 || highFit == 0.0) return 0.0

        var weightSum = 0.0
        var sum = 0.0
        fun add(weight: Double, fit: Double) {
            weightSum += weight
            sum += weight * fit
        }
        lowFit?.let { add(1.0, it) }
        highFit?.let { add(1.0, it) }
        t.arms?.let { add(W_ARMS, if (f.arms == it) 1.0 else 0.0) }
        t.posture?.let { add(W_POSTURE, if (postureFits(f, it)) 1.0 else 0.0) }
        t.elbowMin?.let { add(W_ELBOW_MIN, similarity(f.elbowMin, it, ELBOW_TOLERANCE)) }
        t.elbowMax?.let { add(W_ELBOW_MAX, similarity(f.elbowMax, it, ELBOW_TOLERANCE)) }
        t.ankleSpread?.let { add(W_ANKLE_SPREAD, similarity(f.ankleSpread, it, SPREAD_TOLERANCE)) }
        return if (weightSum == 0.0) 1.0 else sum / weightSum
    }

    /** An exercise without a cycle is recognised by its posture, as long as nothing is being repeated. */
    private fun scoreWithoutCycle(f: MotionFeatures, t: MotionTemplate): Double {
        if (f.maxCycles >= REPEATED) return 0.0
        val posture = t.posture ?: return 0.0
        return if (postureFits(f, posture)) 1.0 else 0.0
    }

    private fun postureFits(f: MotionFeatures, posture: Posture): Boolean = when (posture) {
        Posture.LOW -> f.lowShare >= LOW_SHARE
        else -> f.posture == posture
    }

    private fun isHeight(signal: SignalId) = signal == SignalId.WRIST_HEIGHT || signal == SignalId.HIP_HEIGHT

    /** 1 when the values are equal, falling linearly to 0 at [tolerance]. */
    private fun similarity(measured: Double, expected: Double, tolerance: Double): Double =
        (1.0 - abs(measured - expected) / tolerance).coerceAtLeast(0.0)
}
