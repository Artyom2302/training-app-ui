package com.example.kbell.core.recognition

import com.example.kbell.core.counting.Smoother
import com.example.kbell.core.model.Arms
import com.example.kbell.core.model.BodySide
import com.example.kbell.core.model.SignalId
import com.example.kbell.core.pose.BodySignals
import com.example.kbell.core.pose.Posture
import kotlin.math.roundToInt

/** A raw body signal that can carry the cycle of an exercise. */
enum class Channel(
    val signal: SignalId,
    /** Name for texts shown to the user or sent to the model. */
    val label: String,
    /** True for angles in degrees; otherwise a height in torso lengths. */
    val isAngle: Boolean = false,
    /** Smallest peak-to-peak range that is a movement rather than jitter of the landmarks. */
    val minRange: Double,
) {
    WRIST_L(SignalId.WRIST_HEIGHT, "запястье левое", minRange = 0.25),
    WRIST_R(SignalId.WRIST_HEIGHT, "запястье правое", minRange = 0.25),
    WRIST_AVG(SignalId.WRIST_HEIGHT, "запястья вместе", minRange = 0.25),
    ELBOW_L(SignalId.ELBOW_ANGLE, "локоть левый", isAngle = true, minRange = 15.0),
    ELBOW_R(SignalId.ELBOW_ANGLE, "локоть правый", isAngle = true, minRange = 15.0),
    ELBOW_AVG(SignalId.ELBOW_ANGLE, "локти", isAngle = true, minRange = 15.0),
    KNEE_AVG(SignalId.KNEE_ANGLE, "колени", isAngle = true, minRange = 15.0),
    HIP(SignalId.HIP_HEIGHT, "высота таза", minRange = 0.2),
}

/** Low and high points of a channel over a window, and the full cycles it completed. */
data class ChannelStat(val low: Double, val high: Double, val cycles: Int) {
    val range: Double get() = high - low
}

/** What the body did during a short window, the basis for recognising an exercise. */
data class MotionFeatures(
    val durationMs: Long,
    val channels: Map<Channel, ChannelStat>,
    val arms: Arms,
    /** The arm that moves, for [Arms.ONE]. */
    val workingSide: BodySide?,
    /** Posture kept for at least half of the window; null when there is no such one. */
    val posture: Posture?,
    /** Share of the window spent sitting or lying. */
    val lowShare: Double,
    /** Angle of the working elbow at its most bent and most straight. */
    val elbowMin: Double,
    val elbowMax: Double,
    /** Widest distance between the ankles, in torso lengths. */
    val ankleSpread: Double,
) {
    val maxCycles: Int get() = channels.values.maxOf { it.cycles }

    /** The channel that completed the most full cycles; null until some channel has two. */
    val cyclic: Channel?
        get() = channels.filterValues { it.cycles >= 2 }.maxByOrNull { it.value.cycles }?.key

    val workingWrist: Channel get() = if (workingSide == BodySide.RIGHT) Channel.WRIST_R else Channel.WRIST_L
    val workingElbow: Channel get() = if (workingSide == BodySide.RIGHT) Channel.ELBOW_R else Channel.ELBOW_L

    /**
     * The channel that repeats most clearly and follows the working arm. Ties go to the channel
     * with the larger range relative to what counts as movement.
     */
    fun mostPeriodic(): Channel? {
        val pool = when (arms) {
            Arms.ONE -> listOf(workingWrist, workingElbow, Channel.KNEE_AVG, Channel.HIP)
            Arms.BOTH, Arms.NONE -> listOf(Channel.WRIST_AVG, Channel.ELBOW_AVG, Channel.KNEE_AVG, Channel.HIP)
        }
        return pool.mapNotNull { c -> channels[c]?.takeIf { it.cycles >= 2 }?.let { c to it } }
            .maxByOrNull { (channel, stat) -> stat.cycles * 100 + stat.range / channel.minRange }
            ?.first
    }
}

object MotionAnalyzer {
    /** Smallest wrist movement, in torso lengths, that counts as an arm working. */
    const val ARM_RANGE = 0.35

    /** A posture counts as kept when the window spends at least this share in it. */
    const val POSTURE_SHARE = 0.5

    private const val SMOOTHING_MS = 80.0
    private const val MIN_FRAMES = 10
    private const val CYCLE_CUT = 0.3

    fun analyse(frames: List<BodySignals>): MotionFeatures? {
        if (frames.size < MIN_FRAMES) return null
        fun series(pick: (BodySignals) -> Double): List<Double> {
            val smoother = Smoother(SMOOTHING_MS)
            return frames.map { smoother.push(pick(it), it.timestampMs) }
        }
        val wristL = series { it.leftWristHeight }
        val wristR = series { it.rightWristHeight }
        val elbowL = series { it.leftElbowAngle }
        val elbowR = series { it.rightElbowAngle }

        val channels = linkedMapOf(
            Channel.WRIST_L to stat(wristL, Channel.WRIST_L),
            Channel.WRIST_R to stat(wristR, Channel.WRIST_R),
            Channel.WRIST_AVG to stat(
                wristL.indices.map { (wristL[it] + wristR[it]) / 2 },
                Channel.WRIST_AVG,
            ),
            Channel.ELBOW_L to stat(elbowL, Channel.ELBOW_L),
            Channel.ELBOW_R to stat(elbowR, Channel.ELBOW_R),
            Channel.ELBOW_AVG to stat(
                elbowL.indices.map { (elbowL[it] + elbowR[it]) / 2 },
                Channel.ELBOW_AVG,
            ),
            Channel.KNEE_AVG to stat(series { (it.leftKneeAngle + it.rightKneeAngle) / 2 }, Channel.KNEE_AVG),
            Channel.HIP to stat(series { it.hipHeight }, Channel.HIP),
        )

        val leftRange = channels.getValue(Channel.WRIST_L).range
        val rightRange = channels.getValue(Channel.WRIST_R).range
        val leftWorks = leftRange >= ARM_RANGE
        val rightWorks = rightRange >= ARM_RANGE
        val arms = when {
            leftWorks && rightWorks && maxOf(leftRange, rightRange) <= 2 * minOf(leftRange, rightRange) -> Arms.BOTH
            leftWorks || rightWorks -> Arms.ONE
            else -> Arms.NONE
        }
        val workingSide = when {
            arms != Arms.ONE -> null
            rightRange > leftRange -> BodySide.RIGHT
            else -> BodySide.LEFT
        }

        val elbowSeries = when (workingSide) {
            BodySide.LEFT -> listOf(elbowL)
            BodySide.RIGHT -> listOf(elbowR)
            null -> listOf(elbowL, elbowR)
        }
        val low = frames.map { it.posture == Posture.LOW }.count { it }.toDouble() / frames.size
        return MotionFeatures(
            durationMs = frames.last().timestampMs - frames.first().timestampMs,
            channels = channels,
            arms = arms,
            workingSide = workingSide,
            posture = Posture.entries.firstOrNull { posture -> share(frames, posture) >= POSTURE_SHARE }
                ?.takeUnless { it == Posture.UNKNOWN },
            lowShare = low,
            elbowMin = elbowSeries.minOf { percentile(it, 0.03) },
            elbowMax = elbowSeries.maxOf { percentile(it, 0.97) },
            ankleSpread = frames.maxOf { it.ankleSpread },
        )
    }

    private fun share(frames: List<BodySignals>, posture: Posture): Double =
        frames.count { it.posture == posture }.toDouble() / frames.size

    private fun stat(values: List<Double>, channel: Channel): ChannelStat {
        val low = percentile(values, 0.05)
        val high = percentile(values, 0.95)
        val range = high - low
        val cycles = if (range >= channel.minRange) {
            countCycles(values, low + CYCLE_CUT * range, high - CYCLE_CUT * range)
        } else {
            0
        }
        return ChannelStat(low, high, cycles)
    }

    /**
     * Value below which a share [q] of the values lie, by the nearest rank. The outer five
     * percent are cut off on purpose: a landmark that jumps for one frame must not pass for
     * the lowest point of a movement.
     */
    private fun percentile(values: List<Double>, q: Double): Double =
        values.sorted()[((values.size - 1) * q).roundToInt()]

    /**
     * Counts full cycles: the signal goes from one cut to the other and comes back. Movement
     * between the cuts, where a repetition is already past its first threshold but not yet
     * through its second, is not a cycle.
     */
    internal fun countCycles(values: List<Double>, lowCut: Double, highCut: Double): Int {
        if (values.isEmpty() || highCut <= lowCut) return 0
        val startsLow = values.first() < (lowCut + highCut) / 2
        var away = false
        var cycles = 0
        for (v in values) {
            if (startsLow) {
                if (!away && v >= highCut) away = true else if (away && v <= lowCut) {
                    away = false
                    cycles++
                }
            } else {
                if (!away && v <= lowCut) away = true else if (away && v >= highCut) {
                    away = false
                    cycles++
                }
            }
        }
        return cycles
    }
}
