package com.example.kbell.core.pose

import kotlin.math.acos
import kotlin.math.sqrt

data class Pt(val x: Float, val y: Float, val z: Float)

enum class Posture { UPRIGHT, BENT_OVER, LOW, UNKNOWN }

/**
 * Signals computed from one pose frame, in body-relative units.
 *
 * Heights are measured upwards in torso lengths (the distance between the shoulders and the hips
 * is 1). Wrist heights are relative to the hip centre, hip height to the ankle centre.
 * Angles are in degrees.
 */
data class BodySignals(
    val timestampMs: Long,
    val leftWristHeight: Double,
    val rightWristHeight: Double,
    val leftKneeAngle: Double,
    val rightKneeAngle: Double,
    val leftElbowAngle: Double,
    val rightElbowAngle: Double,
    val hipHeight: Double,
    val torsoLength: Double,
    val posture: Posture,
    /** Distance between the ankles in torso lengths: wide in a lunge, narrow in a squat. */
    val ankleSpread: Double,
)

/** One result of the pose landmarker. */
class PoseFrame(
    val timestampMs: Long,
    /** 33 landmarks in world coordinates: metres, origin between the hips, y points down. */
    val world: List<Pt>,
    /**
     * 33 landmarks in the upright camera image. Both axes are divided by the image height, so
     * y runs 0..1 from top to bottom and x is scaled the same way.
     */
    val image: List<Pt>,
    val imageWidth: Int = 0,
    val imageHeight: Int = 0,
    /**
     * How sure the landmarker is of each point, 0..1. Empty when the source does not say: the
     * demo figure and records made before it was written.
     */
    val visibility: List<Float> = emptyList(),
) {
    val isEmpty: Boolean get() = world.isEmpty()

    companion object {
        const val COUNT = 33

        const val LEFT_SHOULDER = 11
        const val RIGHT_SHOULDER = 12
        const val LEFT_ELBOW = 13
        const val RIGHT_ELBOW = 14
        const val LEFT_WRIST = 15
        const val RIGHT_WRIST = 16
        const val LEFT_HIP = 23
        const val RIGHT_HIP = 24
        const val LEFT_KNEE = 25
        const val RIGHT_KNEE = 26
        const val LEFT_ANKLE = 27
        const val RIGHT_ANKLE = 28

        fun empty(timestampMs: Long, imageWidth: Int = 0, imageHeight: Int = 0) =
            PoseFrame(timestampMs, emptyList(), emptyList(), imageWidth, imageHeight)

        /** Pairs of landmark indices to connect when drawing the skeleton. */
        val CONNECTIONS: List<Pair<Int, Int>> = listOf(
            11 to 12, 11 to 13, 13 to 15, 12 to 14, 14 to 16,
            11 to 23, 12 to 24, 23 to 24, 23 to 25, 25 to 27, 24 to 26, 26 to 28,
            27 to 31, 28 to 32,
        )
    }
}

object SignalComputer {
    fun compute(frame: PoseFrame): BodySignals? {
        if (frame.world.size != PoseFrame.COUNT || frame.image.size != PoseFrame.COUNT) return null
        val world = frame.world
        val useWorld = world.any { it.x != 0f || it.y != 0f || it.z != 0f }
        val p = if (useWorld) world else frame.image
        val i = { index: Int -> p[index] }

        val shoulderMid = mid(i(PoseFrame.LEFT_SHOULDER), i(PoseFrame.RIGHT_SHOULDER))
        val hipMid = mid(i(PoseFrame.LEFT_HIP), i(PoseFrame.RIGHT_HIP))
        val ankleMid = mid(i(PoseFrame.LEFT_ANKLE), i(PoseFrame.RIGHT_ANKLE))
        val torso = dist(shoulderMid, hipMid)
        if (torso < 1e-6) return null

        fun height(point: Pt, reference: Pt) = -(point.y - reference.y) / torso

        val torsoRise = -(shoulderMid.y - hipMid.y) / torso
        val hipHeight = height(hipMid, ankleMid)
        val torsoLean = Math.toDegrees(acos(torsoRise.coerceIn(-1.0, 1.0)))
        val posture = when {
            hipHeight < 0.6 -> Posture.LOW
            torsoLean <= 45.0 -> Posture.UPRIGHT
            else -> Posture.BENT_OVER
        }

        return BodySignals(
            timestampMs = frame.timestampMs,
            leftWristHeight = height(i(PoseFrame.LEFT_WRIST), hipMid),
            rightWristHeight = height(i(PoseFrame.RIGHT_WRIST), hipMid),
            leftKneeAngle = angle(i(PoseFrame.LEFT_HIP), i(PoseFrame.LEFT_KNEE), i(PoseFrame.LEFT_ANKLE), useWorld),
            rightKneeAngle = angle(i(PoseFrame.RIGHT_HIP), i(PoseFrame.RIGHT_KNEE), i(PoseFrame.RIGHT_ANKLE), useWorld),
            leftElbowAngle = angle(i(PoseFrame.LEFT_SHOULDER), i(PoseFrame.LEFT_ELBOW), i(PoseFrame.LEFT_WRIST), useWorld),
            rightElbowAngle = angle(i(PoseFrame.RIGHT_SHOULDER), i(PoseFrame.RIGHT_ELBOW), i(PoseFrame.RIGHT_WRIST), useWorld),
            hipHeight = hipHeight,
            torsoLength = torso,
            posture = posture,
            ankleSpread = dist(i(PoseFrame.LEFT_ANKLE), i(PoseFrame.RIGHT_ANKLE)) / torso,
        )
    }

    private fun mid(a: Pt, b: Pt) = Pt((a.x + b.x) / 2f, (a.y + b.y) / 2f, (a.z + b.z) / 2f)

    private fun dist(a: Pt, b: Pt): Double {
        val dx = (a.x - b.x).toDouble()
        val dy = (a.y - b.y).toDouble()
        val dz = (a.z - b.z).toDouble()
        return sqrt(dx * dx + dy * dy + dz * dz)
    }

    /** Angle at [vertex] in degrees, 0..180. Falls back to a flat angle when built on image points. */
    private fun angle(a: Pt, vertex: Pt, c: Pt, useWorld: Boolean): Double {
        val ux = (a.x - vertex.x).toDouble()
        val uy = (a.y - vertex.y).toDouble()
        val uz = if (useWorld) (a.z - vertex.z).toDouble() else 0.0
        val vx = (c.x - vertex.x).toDouble()
        val vy = (c.y - vertex.y).toDouble()
        val vz = if (useWorld) (c.z - vertex.z).toDouble() else 0.0
        val dot = ux * vx + uy * vy + uz * vz
        val len = sqrt((ux * ux + uy * uy + uz * uz) * (vx * vx + vy * vy + vz * vz))
        if (len < 1e-9) return 180.0
        return Math.toDegrees(acos((dot / len).coerceIn(-1.0, 1.0)))
    }
}
