package com.example.kbell.core.counting

import com.example.kbell.core.model.BodySide
import com.example.kbell.core.model.RepRule
import com.example.kbell.core.model.SignalId
import com.example.kbell.core.pose.BodySignals

/**
 * A value of the rule's signal together with the body side that produced it. [held] says that the
 * bell is where the exercise holds it at the top of a repetition: both wrists at the chest.
 */
data class Sample(val value: Double, val side: BodySide?, val held: Boolean = true)

/** All smoothed raw signals of one frame. */
class Smoothed(
    val timestampMs: Long,
    val wristL: Double,
    val wristR: Double,
    val elbowL: Double,
    val elbowR: Double,
    val kneeL: Double,
    val kneeR: Double,
    val hip: Double,
)

/**
 * Smooths raw body signals and picks the value a counting rule should follow.
 *
 * For one-arm exercises the working side is found from which wrist (or elbow) moves noticeably
 * more than the other over a short window. Until a side is known the average of both arms is
 * used, so the first repetitions are not lost.
 *
 * The feed also tells whether the bell is held at the chest: both wrists were above
 * [BELL_AT_CHEST] at some moment of the last [chestPeakMs], so a wrist that dips for a frame at
 * the top of a squat does not refuse the repetition.
 */
class SignalFeed(
    smoothingMs: Double = 90.0,
    sideWindowMs: Long = 2500,
    chestPeakMs: Long = 300,
) {
    private val wristL = Smoother(smoothingMs)
    private val wristR = Smoother(smoothingMs)
    private val elbowL = Smoother(smoothingMs)
    private val elbowR = Smoother(smoothingMs)
    private val kneeL = Smoother(smoothingMs)
    private val kneeR = Smoother(smoothingMs)
    private val hip = Smoother(smoothingMs)

    private val wristRangeL = RangeWindow(sideWindowMs)
    private val wristRangeR = RangeWindow(sideWindowMs)
    private val elbowRangeL = RangeWindow(sideWindowMs)
    private val elbowRangeR = RangeWindow(sideWindowMs)
    private val wristPeakL = RangeWindow(chestPeakMs)
    private val wristPeakR = RangeWindow(chestPeakMs)

    private var wristSide: BodySide? = null
    private var elbowSide: BodySide? = null

    fun update(s: BodySignals): Smoothed {
        val ts = s.timestampMs
        val wl = wristL.push(s.leftWristHeight, ts)
        val wr = wristR.push(s.rightWristHeight, ts)
        val el = elbowL.push(s.leftElbowAngle, ts)
        val er = elbowR.push(s.rightElbowAngle, ts)
        val kl = kneeL.push(s.leftKneeAngle, ts)
        val kr = kneeR.push(s.rightKneeAngle, ts)
        val h = hip.push(s.hipHeight, ts)

        wristRangeL.add(ts, wl)
        wristRangeR.add(ts, wr)
        elbowRangeL.add(ts, el)
        elbowRangeR.add(ts, er)
        wristPeakL.add(ts, wl)
        wristPeakR.add(ts, wr)
        wristSide = pickSide(wristSide, wristRangeL.range, wristRangeR.range, minRange = 0.3)
        elbowSide = pickSide(elbowSide, elbowRangeL.range, elbowRangeR.range, minRange = 40.0)

        return Smoothed(ts, wl, wr, el, er, kl, kr, h)
    }

    val activeWristSide: BodySide? get() = wristSide

    /** The bell at the chest: both wrists were high enough a moment ago. */
    val bellAtChest: Boolean
        get() = minOf(wristPeakL.max, wristPeakR.max) >= BELL_AT_CHEST

    fun sample(rule: RepRule, unilateral: Boolean, sm: Smoothed): Sample {
        val sample = when (rule.signal) {
            SignalId.WRIST_HEIGHT ->
                if (unilateral) fromSide(wristSide, sm.wristL, sm.wristR)
                else Sample((sm.wristL + sm.wristR) / 2, null)

            SignalId.ELBOW_ANGLE ->
                if (unilateral) fromSide(elbowSide, sm.elbowL, sm.elbowR)
                else Sample((sm.elbowL + sm.elbowR) / 2, null)

            SignalId.KNEE_ANGLE -> Sample((sm.kneeL + sm.kneeR) / 2, null)
            SignalId.HIP_HEIGHT -> Sample(sm.hip, null)
        }
        return sample.copy(held = bellAtChest)
    }

    private fun fromSide(side: BodySide?, left: Double, right: Double): Sample = when (side) {
        BodySide.LEFT -> Sample(left, BodySide.LEFT)
        BodySide.RIGHT -> Sample(right, BodySide.RIGHT)
        null -> Sample((left + right) / 2, null)
    }

    /**
     * Keeps [current] until the other side moves clearly more: its range must exceed [minRange]
     * and be at least 1.5 times the range of the current side.
     */
    private fun pickSide(current: BodySide?, left: Double, right: Double, minRange: Double): BodySide? {
        val leading = if (left >= right) BodySide.LEFT else BodySide.RIGHT
        val leadingRange = if (leading == BodySide.LEFT) left else right
        val trailingRange = if (leading == BodySide.LEFT) right else left
        if (leadingRange < minRange) return current
        if (current == null || leading == current) return leading
        return if (leadingRange >= trailingRange * 1.5) leading else current
    }

    companion object {
        /**
         * Both wrists at least this far above the hips, in torso lengths, mean a bell held at the
         * chest. From the first phone record: the top of every goblet squat had at least 0.47,
         * the bends for the bell at most 0.16.
         */
        const val BELL_AT_CHEST = 0.35

        /**
         * The value a rule follows in the raw signals: of the working side for a one-arm exercise,
         * the average of both sides otherwise.
         */
        fun rawValue(rule: RepRule, unilateral: Boolean, side: BodySide?, s: BodySignals): Double = when (rule.signal) {
            SignalId.WRIST_HEIGHT -> ofSide(unilateral, side, s.leftWristHeight, s.rightWristHeight)
            SignalId.ELBOW_ANGLE -> ofSide(unilateral, side, s.leftElbowAngle, s.rightElbowAngle)
            SignalId.KNEE_ANGLE -> (s.leftKneeAngle + s.rightKneeAngle) / 2
            SignalId.HIP_HEIGHT -> s.hipHeight
        }

        private fun ofSide(unilateral: Boolean, side: BodySide?, left: Double, right: Double): Double =
            if (unilateral && side != null) {
                if (side == BodySide.LEFT) left else right
            } else {
                (left + right) / 2
            }
    }
}
