package com.example.kbell.core.recognition

import com.example.kbell.core.pose.BodySignals
import com.example.kbell.core.pose.Posture
import kotlin.math.PI
import kotlin.math.cos

/**
 * Signals of a person repeating a movement, 30 frames per second. Every movement starts at the
 * top of its cycle, so the first repetition is complete when the signal returns there.
 */
object FakeMotion {
    private const val FRAME_MS = 33L
    private const val PERIOD_MS = 1500.0

    private fun phase(tMs: Long) = 2 * PI * (tMs % PERIOD_MS.toLong()) / PERIOD_MS

    private fun frames(fromMs: Long, seconds: Double, body: (Long) -> BodySignals): List<BodySignals> {
        val count = (seconds * 1000 / FRAME_MS).toInt()
        return List(count) { i -> body(fromMs + i * FRAME_MS) }
    }

    fun frame(
        tMs: Long,
        wristL: Double,
        wristR: Double = wristL,
        elbowL: Double = 175.0,
        elbowR: Double = 175.0,
        knee: Double = 175.0,
        hip: Double = 1.8,
        posture: Posture = Posture.UPRIGHT,
        ankleSpread: Double = 0.7,
    ) = BodySignals(
        timestampMs = tMs,
        leftWristHeight = wristL,
        rightWristHeight = wristR,
        leftKneeAngle = knee,
        rightKneeAngle = knee,
        leftElbowAngle = elbowL,
        rightElbowAngle = elbowR,
        hipHeight = hip,
        torsoLength = 0.5,
        posture = posture,
        ankleSpread = ankleSpread,
    )

    /** Standing still with the arms down. */
    fun still(fromMs: Long, seconds: Double): List<BodySignals> = frames(fromMs, seconds) { frame(it, 0.0) }

    /** Hands travel from between the knees (-0.5) to chest height (0.7); the right arm if [oneHand]. */
    fun swing(fromMs: Long, seconds: Double, oneHand: Boolean = false): List<BodySignals> = frames(fromMs, seconds) { t ->
        val c = cos(phase(t))
        if (oneHand) frame(t, wristL = 0.05 * c, wristR = 0.1 + 0.6 * c, elbowR = 172.0)
        else frame(t, wristL = 0.1 + 0.6 * c, wristR = 0.1 + 0.6 * c, elbowL = 172.0, elbowR = 172.0)
    }

    /** The bell goes from the backswing to the rack (-0.45 to 0.8); the elbow folds at the top. */
    fun clean(fromMs: Long, seconds: Double): List<BodySignals> = frames(fromMs, seconds) { t ->
        val c = cos(phase(t))
        frame(t, wristL = 0.0, wristR = 0.175 - 0.625 * c, elbowR = 103.5 + 68.5 * c)
    }

    /** The bell goes from the rack (0.85) to overhead (2.15); the elbow straightens at the top. */
    fun press(fromMs: Long, seconds: Double): List<BodySignals> = frames(fromMs, seconds) { t ->
        val c = cos(phase(t))
        frame(t, wristL = 0.0, wristR = 1.5 - 0.65 * c, elbowR = 103.5 - 68.5 * c)
    }

    /** The bell goes from the backswing to overhead (-0.5 to 2.15); the arm stays nearly straight. */
    fun snatch(fromMs: Long, seconds: Double): List<BodySignals> = frames(fromMs, seconds) { t ->
        val c = cos(phase(t))
        frame(t, wristL = 0.0, wristR = 0.825 - 1.325 * c, elbowR = 163.0 - 13.0 * c)
    }

    /** The bell stays at the chest while the hips drop to 0.9 and the knees bend to 90. */
    fun squat(fromMs: Long, seconds: Double): List<BodySignals> = frames(fromMs, seconds) { t ->
        val c = cos(phase(t))
        frame(t, wristL = 0.9, wristR = 0.9, elbowL = 75.0, elbowR = 75.0, knee = 131.0 + 41.0 * c, hip = 1.34 + 0.44 * c)
    }

    /** A wide stride: the ankles spread to 2.1 torso lengths and the hips drop to 1.07. */
    fun lunge(fromMs: Long, seconds: Double): List<BodySignals> = frames(fromMs, seconds) { t ->
        val c = cos(phase(t))
        frame(
            t,
            wristL = 0.9,
            wristR = 0.9,
            elbowL = 75.0,
            elbowR = 75.0,
            knee = 135.5 + 33.5 * c,
            hip = 1.46 + 0.39 * c,
            ankleSpread = 1.4 - 0.7 * c,
        )
    }

    /** Bent over, the right elbow closes from 168 to 50 degrees as the hand rises to the waist. */
    fun row(fromMs: Long, seconds: Double): List<BodySignals> = frames(fromMs, seconds) { t ->
        val c = cos(phase(t))
        frame(t, wristL = 0.0, wristR = -0.2 - 0.25 * c, elbowR = 109.0 + 59.0 * c, hip = 1.4, posture = Posture.BENT_OVER)
    }

    /**
     * A slow repetition of 17 seconds: one second down, twelve on the ground, one up, three
     * upright. The bell hand stays above the chest, lower when the person is on the ground.
     */
    fun getUp(fromMs: Long, seconds: Double): List<BodySignals> = frames(fromMs, seconds) { t ->
        val phase = ((t - fromMs) % 17_000).toInt()
        val hip = when (phase) {
            in 0 until 1_000 -> 1.8 - 1.4 * phase / 1000.0
            in 1_000 until 13_000 -> 0.4
            in 13_000 until 14_000 -> 0.4 + 1.4 * (phase - 13_000) / 1000.0
            else -> 1.8
        }
        val posture = if (hip < 0.6) Posture.LOW else Posture.UPRIGHT
        val wrist = 1.3 + 0.4 * (hip - 0.4) / 1.4
        frame(t, wristL = 0.0, wristR = wrist, elbowR = 175.0, hip = hip, posture = posture)
    }
}
