package com.example.kbell.demo

import com.example.kbell.core.pose.PoseFrame
import com.example.kbell.core.pose.Pt
import kotlin.math.PI
import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sin

/** One position of the demonstration figure: lengths in metres, angles in degrees. */
internal data class DemoPose(
    /** Hip centre against the middle of the ankles; forward, the way the figure faces, is positive. */
    val hipX: Double,
    /** Negative above the ankles. */
    val hipY: Double,
    /** Torso lean forward from vertical. */
    val lean: Double,
    /** Upper arms, left then right, from hanging straight down; forward is positive. */
    val arm: Pair<Double, Double>,
    /** Elbow joint angles, left then right; 180 is a straight arm. */
    val elbow: Pair<Double, Double>,
    /** Half the stride between the ankles; the left foot is the front one. */
    val stride: Double = 0.0,
    /** Height of the left and the right foot above the ground, for marching in place. */
    val lift: Pair<Double, Double> = 0.0 to 0.0,
    /** The point along the ground that stands in the middle of the image; a plank is long. */
    val shiftX: Double = 0.0,
    /** Size of the figure in the image against the standing one, as a plank is longer than tall. */
    val scale: Double = 1.0,
)

/**
 * A person seen from the side and built from a few joint angles. Every movement starts in the
 * position its repetition starts from and takes [PERIOD_SECONDS]. The left side of the body is
 * the one nearer to the camera.
 */
internal object DemoBody {
    const val PERIOD_SECONDS = 1.5

    private const val THIGH = 0.48
    private const val SHANK = 0.46
    private const val TORSO = 0.50
    private const val UPPER_ARM = 0.33
    private const val FOREARM = 0.27
    private const val SIDE = 0.16
    private const val ANKLE_SIDE = 0.20

    private const val IMAGE_WIDTH = 480
    private const val IMAGE_HEIGHT = 640
    private const val IMAGE_SCALE = 0.84 / 2.10
    private const val IMAGE_GROUND = 0.92

    private val STILL = DemoPose(0.0, -0.939, 0.0, 3.0 to 3.0, 175.0 to 175.0)
    private val TALL = DemoPose(-0.03, -0.939, 5.0, 3.0 to 3.0, 175.0 to 175.0)

    /** The hinge at the back of a swing: hips back, torso at 55 degrees, arms hanging. */
    private val HINGE = DemoPose(-0.28, -0.80, 55.0, 3.0 to 3.0, 175.0 to 175.0)

    /** A plank on the forearms: the body lies along the ground, legs straight, forearms ahead on the ground. */
    private val PLANK = DemoPose(1.01, -0.28, 85.0, 0.0 to 0.0, 90.0 to 90.0, stride = 0.12, shiftX = 0.70, scale = 0.7)

    private fun DemoPose.withArms(left: Double, right: Double, leftElbow: Double, rightElbow: Double = 175.0) =
        copy(arm = left to right, elbow = leftElbow to rightElbow)

    fun poseAt(seconds: Double, motion: String): DemoPose {
        // 1 at the start of a repetition, -1 at its working end.
        val c = cos(2 * PI * seconds / PERIOD_SECONDS)
        fun between(from: DemoPose, to: DemoPose) = DemoPose(
            hipX = mix(from.hipX, to.hipX, c),
            hipY = mix(from.hipY, to.hipY, c),
            lean = mix(from.lean, to.lean, c),
            arm = mix(from.arm.first, to.arm.first, c) to mix(from.arm.second, to.arm.second, c),
            elbow = mix(from.elbow.first, to.elbow.first, c) to mix(from.elbow.second, to.elbow.second, c),
            stride = mix(from.stride, to.stride, c),
            lift = mix(from.lift.first, to.lift.first, c) to mix(from.lift.second, to.lift.second, c),
            shiftX = mix(from.shiftX, to.shiftX, c),
            scale = mix(from.scale, to.scale, c),
        )
        val goblet = 60.0 to 60.0
        val gobletElbow = 80.0 to 80.0
        return when (motion) {
            "swing" -> between(TALL.withArms(75.0, 75.0, 172.0, 172.0), HINGE.withArms(-25.0, -25.0, 172.0, 172.0))
            "swing1" -> between(TALL.withArms(75.0, 3.0, 172.0), HINGE.withArms(-25.0, 3.0, 172.0))
            "squat" -> between(
                STILL.copy(arm = goblet, elbow = gobletElbow),
                DemoPose(-0.14, -0.69, 30.0, goblet, gobletElbow),
            )
            "lunge" -> between(
                DemoPose(-0.10, -0.939, 0.0, goblet, gobletElbow, stride = 0.5),
                DemoPose(-0.05, -0.52, 10.0, goblet, gobletElbow, stride = 0.5),
            )
            "clean" -> between(HINGE.withArms(-20.0, 3.0, 172.0), TALL.withArms(0.0, 3.0, 35.0))
            "press" -> between(TALL.withArms(0.0, 3.0, 35.0), TALL.withArms(175.0, 3.0, 175.0))
            "snatch" -> between(HINGE.withArms(-25.0, 3.0, 170.0), TALL.withArms(175.0, 3.0, 176.0))
            "row" -> between(
                DemoPose(-0.05, -0.88, 75.0, 12.0 to 3.0, 168.0 to 175.0),
                DemoPose(-0.05, -0.88, 75.0, 12.0 to 3.0, 50.0 to 175.0),
            )
            "circle" -> between(TALL.withArms(0.0, 0.0, 172.0, 172.0), TALL.withArms(178.0, 178.0, 172.0, 172.0))

            // Standing still with the bell at the chest, as in a racked hold: nothing repeats.
            "rack" -> STILL.copy(arm = goblet, elbow = gobletElbow)

            // Marching in place: the knees rise one after the other while the hips stay where they are.
            "march" -> STILL.copy(lift = max(0.0, c) * 0.40 to max(0.0, -c) * 0.40)

            // On the floor: a plank on the forearms, and one on its side with the hips higher.
            "plank" -> PLANK
            "sideplank" -> PLANK.copy(hipY = -0.40, shiftX = 0.74)

            // Not a kettlebell exercise the app knows: the app has to ask.
            "curl" -> between(TALL.withArms(5.0, 5.0, 170.0, 170.0), TALL.withArms(20.0, 20.0, 50.0, 50.0))

            // A clean with the elbow not tucked in: close to a clean and to a one-arm swing.
            "bentclean" -> between(HINGE.withArms(-20.0, 3.0, 172.0), TALL.withArms(0.0, 3.0, 75.0))
            "getup" -> {
                // A repetition of 17 seconds, most of it spent on the ground; the bell arm stays overhead.
                val slow = ((cos(2 * PI * seconds / 17.0) + 0.4) / 1.4).coerceIn(0.0, 1.0)
                TALL.withArms(175.0, 3.0, 175.0).copy(hipY = -0.22 - 0.71 * slow)
            }
            else -> STILL
        }
    }

    /** [wide] is the frame of a phone lying on its side: 4:3 instead of 3:4, the figure just as large. */
    fun frame(timestampMs: Long, motion: String, seconds: Double, wide: Boolean = false): PoseFrame {
        val p = poseAt(seconds, motion)
        val width = if (wide) IMAGE_HEIGHT else IMAGE_WIDTH
        val height = if (wide) IMAGE_WIDTH else IMAGE_HEIGHT

        // Both image axes are measured in image heights; the figure stands in the middle.
        val left = width / (2f * height)
        val world = arrayOfNulls<Pt>(PoseFrame.COUNT)
        fun put(index: Int, x: Double, y: Double, z: Double) {
            world[index] = Pt((x - p.hipX).toFloat(), (y - p.hipY).toFloat(), z.toFloat())
        }
        val near = SIDE
        val far = -SIDE

        val ankleL = p.stride to -p.lift.first
        val ankleR = -p.stride to -p.lift.second
        val hip = p.hipX to p.hipY
        val kneeL = knee(hip, ankleL)
        val kneeR = knee(hip, ankleR)
        put(PoseFrame.LEFT_HIP, p.hipX, p.hipY, near)
        put(PoseFrame.RIGHT_HIP, p.hipX, p.hipY, far)
        put(PoseFrame.LEFT_KNEE, kneeL.first, kneeL.second, near)
        put(PoseFrame.RIGHT_KNEE, kneeR.first, kneeR.second, far)
        put(PoseFrame.LEFT_ANKLE, ankleL.first, ankleL.second, ANKLE_SIDE)
        put(PoseFrame.RIGHT_ANKLE, ankleR.first, ankleR.second, -ANKLE_SIDE)
        put(29, ankleL.first - 0.05, ankleL.second + 0.02, ANKLE_SIDE)
        put(30, ankleR.first - 0.05, ankleR.second + 0.02, -ANKLE_SIDE)
        put(31, ankleL.first + 0.14, ankleL.second + 0.03, ANKLE_SIDE)
        put(32, ankleR.first + 0.14, ankleR.second + 0.03, -ANKLE_SIDE)

        val leanRad = Math.toRadians(p.lean)
        val shoulderMid = p.hipX + TORSO * sin(leanRad) to p.hipY - TORSO * cos(leanRad)
        put(PoseFrame.LEFT_SHOULDER, shoulderMid.first, shoulderMid.second, near)
        put(PoseFrame.RIGHT_SHOULDER, shoulderMid.first, shoulderMid.second, far)
        fun arm(z: Double, upper: Double, elbowAngle: Double, shoulder: Int, elbow: Int, wrist: Int, hand: IntProgression) {
            val a = Math.toRadians(upper)
            val elbowX = shoulderMid.first + UPPER_ARM * sin(a)
            val elbowY = shoulderMid.second + UPPER_ARM * cos(a)
            val f = Math.toRadians(upper + 180 - elbowAngle)
            val wristX = elbowX + FOREARM * sin(f)
            val wristY = elbowY + FOREARM * cos(f)
            put(shoulder, shoulderMid.first, shoulderMid.second, z)
            put(elbow, elbowX, elbowY, z)
            put(wrist, wristX, wristY, z)
            hand.forEach { put(it, wristX, wristY, z) }
        }
        arm(near, p.arm.first, p.elbow.first, 11, 13, 15, 17..21 step 2)
        arm(far, p.arm.second, p.elbow.second, 12, 14, 16, 18..22 step 2)

        val head = listOf(
            0.06 to -0.30, 0.075 to -0.345, 0.055 to -0.35, 0.085 to -0.34, 0.065 to -0.345,
            0.02 to -0.35, 0.0 to -0.345, -0.02 to -0.345, -0.01 to -0.35, 0.07 to -0.26, 0.06 to -0.255,
        )
        head.forEachIndexed { i, (dx, dy) ->
            val z = when (i) {
                0 -> 0.0
                1, 2, 3, 7, 9 -> 0.04
                else -> -0.04
            }
            put(i, shoulderMid.first + dx, shoulderMid.second + dy, z)
        }

        val points = world.map { checkNotNull(it) }
        val image = points.map {
            Pt(
                (left + (it.x + p.hipX - p.shiftX) * IMAGE_SCALE * p.scale).toFloat(),
                // The figure stands on the ground whatever its size.
                (IMAGE_GROUND + (it.y + p.hipY) * IMAGE_SCALE * p.scale).toFloat(),
                0f,
            )
        }
        return PoseFrame(timestampMs, points, image, width, height)
    }

    private fun mix(from: Double, to: Double, c: Double) = from + (to - from) * (1 - c) / 2

    /** Where the knee lies for a hip and an ankle: of the two possible positions, the one in front. */
    private fun knee(hip: Pair<Double, Double>, ankle: Pair<Double, Double>): Pair<Double, Double> {
        val dx = hip.first - ankle.first
        val dy = hip.second - ankle.second
        val d = hypot(dx, dy).coerceIn(0.1, THIGH + SHANK - 0.004)
        val toHip = Math.toDegrees(Math.atan2(dy, dx))
        val atAnkle = Math.toDegrees(acos(((SHANK * SHANK + d * d - THIGH * THIGH) / (2 * SHANK * d)).coerceIn(-1.0, 1.0)))
        return listOf(toHip + atAnkle, toHip - atAnkle)
            .map { angle ->
                val rad = Math.toRadians(angle)
                ankle.first + SHANK * cos(rad) to ankle.second + SHANK * sin(rad)
            }
            .maxBy { it.first }
    }
}
