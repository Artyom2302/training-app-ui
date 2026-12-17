package com.example.kbell.core.pose

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SignalComputerTest {
    private fun frame(points: List<Pt>, world: List<Pt> = points) =
        SignalComputer.compute(PoseFrame(1000, world, points, 480, 640))!!

    /**
     * A standing figure in world coordinates. Torso length 0.5 m, arms hanging straight,
     * hip centre at the origin, y points down.
     */
    private fun figure(change: (Array<Pt>) -> Unit = {}): List<Pt> {
        val p = Array(PoseFrame.COUNT) { Pt(0f, 0f, 0f) }
        fun set(i: Int, x: Float, y: Float, z: Float = 0f) {
            p[i] = Pt(x, y, z)
        }
        set(PoseFrame.LEFT_SHOULDER, -0.2f, -0.5f, -0.1f)
        set(PoseFrame.RIGHT_SHOULDER, 0.2f, -0.5f, 0.1f)
        set(PoseFrame.LEFT_HIP, -0.15f, 0f, -0.1f)
        set(PoseFrame.RIGHT_HIP, 0.15f, 0f, 0.1f)
        set(PoseFrame.LEFT_KNEE, -0.15f, 0.45f, -0.1f)
        set(PoseFrame.RIGHT_KNEE, 0.15f, 0.45f, 0.1f)
        set(PoseFrame.LEFT_ANKLE, -0.15f, 0.9f, -0.1f)
        set(PoseFrame.RIGHT_ANKLE, 0.15f, 0.9f, 0.1f)
        set(PoseFrame.LEFT_ELBOW, -0.2f, -0.2f, -0.1f)
        set(PoseFrame.RIGHT_ELBOW, 0.2f, -0.2f, 0.1f)
        set(PoseFrame.LEFT_WRIST, -0.2f, 0.1f, -0.1f)
        set(PoseFrame.RIGHT_WRIST, 0.2f, 0.1f, 0.1f)
        change(p)
        return p.toList()
    }

    @Test
    fun `standing figure has straight joints and upright posture`() {
        val s = frame(figure())
        assertEquals(180.0, s.leftKneeAngle, 0.01)
        assertEquals(180.0, s.leftElbowAngle, 0.01)
        assertEquals(0.5, s.torsoLength, 0.0001)
        assertEquals(Posture.UPRIGHT, s.posture)
        assertEquals(s.leftWristHeight, s.rightWristHeight, 0.0001)
    }

    @Test
    fun `wrist height is measured in torso lengths above the hips`() {
        val handsAtKnees = frame(figure { it[PoseFrame.LEFT_WRIST] = Pt(-0.2f, 0.5f, 0f) })
        assertEquals(-1.0, handsAtKnees.leftWristHeight, 0.001)

        val handsUp = frame(figure { it[PoseFrame.LEFT_WRIST] = Pt(-0.2f, -1.1f, 0f) })
        assertEquals(2.2, handsUp.leftWristHeight, 0.001)
    }

    @Test
    fun `hip height is measured above the ankles`() {
        assertEquals(1.8, frame(figure()).hipHeight, 0.001)

        val crouched = frame(figure {
            it[PoseFrame.LEFT_HIP] = Pt(-0.15f, 0.4f, -0.1f)
            it[PoseFrame.RIGHT_HIP] = Pt(0.15f, 0.4f, 0.1f)
            it[PoseFrame.LEFT_KNEE] = Pt(-0.15f, 0.4f, -0.1f)
            it[PoseFrame.RIGHT_KNEE] = Pt(0.15f, 0.4f, 0.1f)
            it[PoseFrame.LEFT_SHOULDER] = Pt(-0.2f, -0.1f, -0.1f)
            it[PoseFrame.RIGHT_SHOULDER] = Pt(0.2f, -0.1f, 0.1f)
        })
        assertEquals(1.0, crouched.hipHeight, 0.001)
    }

    @Test
    fun `knee bent 90 degrees gives a 90 degree angle`() {
        val bent = frame(figure { it[PoseFrame.LEFT_ANKLE] = Pt(0.3f, 0.45f, -0.1f) })
        assertEquals(90.0, bent.leftKneeAngle, 0.01)
        assertEquals(180.0, bent.rightKneeAngle, 0.01)
    }

    @Test
    fun `torso horizontal above the hips is bent over`() {
        val bent = frame(figure {
            it[PoseFrame.LEFT_SHOULDER] = Pt(0.5f, 0f, -0.1f)
            it[PoseFrame.RIGHT_SHOULDER] = Pt(0.5f, 0f, 0.1f)
        })
        assertEquals(Posture.BENT_OVER, bent.posture)
    }

    @Test
    fun `body on the floor is reported as low`() {
        val lying = frame(figure {
            it[PoseFrame.LEFT_SHOULDER] = Pt(0.5f, 0.85f, -0.1f)
            it[PoseFrame.RIGHT_SHOULDER] = Pt(0.5f, 0.85f, 0.1f)
            it[PoseFrame.LEFT_HIP] = Pt(-0.15f, 0.85f, -0.1f)
            it[PoseFrame.RIGHT_HIP] = Pt(0.15f, 0.85f, 0.1f)
        })
        assertEquals(Posture.LOW, lying.posture)
    }

    @Test
    fun `falls back to image landmarks when world landmarks are empty`() {
        val image = figure()
        val zeros = List(PoseFrame.COUNT) { Pt(0f, 0f, 0f) }
        val s = SignalComputer.compute(PoseFrame(1000, zeros, image, 480, 640))!!
        assertEquals(180.0, s.leftKneeAngle, 0.01)
        assertEquals(1.8, s.hipHeight, 0.001)
    }

    @Test
    fun `returns nothing for an empty or incomplete frame`() {
        assertNull(SignalComputer.compute(PoseFrame.empty(1)))
        val short = List(10) { Pt(0f, 0f, 0f) }
        assertNull(SignalComputer.compute(PoseFrame(1, short, short)))
    }
}
