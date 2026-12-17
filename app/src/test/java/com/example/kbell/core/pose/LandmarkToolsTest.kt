package com.example.kbell.core.pose

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FramingCheckTest {
    /** A 480x640 upright frame with a figure whose head and feet are at the given heights. */
    private fun frame(noseY: Float, ankleY: Float, wristX: Float = 0.3f): PoseFrame {
        val world = List(PoseFrame.COUNT) { Pt(0f, 0f, 0f) }
        val image = Array(PoseFrame.COUNT) { Pt(0.35f, 0.5f, 0f) }
        image[0] = Pt(0.35f, noseY, 0f)
        image[PoseFrame.LEFT_ANKLE] = Pt(0.3f, ankleY, 0f)
        image[PoseFrame.RIGHT_ANKLE] = Pt(0.4f, ankleY, 0f)
        image[PoseFrame.LEFT_WRIST] = Pt(0.3f, 0.5f, 0f)
        image[PoseFrame.RIGHT_WRIST] = Pt(wristX, 0.5f, 0f)
        return PoseFrame(1, world, image.toList(), imageWidth = 480, imageHeight = 640)
    }

    @Test
    fun `no person in an empty frame`() {
        assertEquals(Framing.NO_PERSON, FramingCheck.evaluate(PoseFrame.empty(1, 480, 640)))
    }

    @Test
    fun `whole body inside the frame is ok`() {
        assertEquals(Framing.OK, FramingCheck.evaluate(frame(noseY = 0.1f, ankleY = 0.9f)))
    }

    @Test
    fun `head at the top edge is cut off`() {
        assertEquals(Framing.PARTLY_OUT, FramingCheck.evaluate(frame(noseY = 0.0f, ankleY = 0.9f)))
    }

    @Test
    fun `hand reaching outside the frame is cut off`() {
        // x is measured in image heights: 0.74 of the height is 0.987 of the width.
        assertEquals(Framing.PARTLY_OUT, FramingCheck.evaluate(frame(noseY = 0.1f, ankleY = 0.9f, wristX = 0.74f)))
    }

    @Test
    fun `small figure is too far`() {
        assertEquals(Framing.TOO_FAR, FramingCheck.evaluate(frame(noseY = 0.3f, ankleY = 0.65f)))
    }
}

class LandmarkLogTest {
    @Test
    fun `a frame survives a round trip`() {
        val world = List(PoseFrame.COUNT) { i -> Pt(i * 0.01f, -i * 0.02f, i * 0.001f) }
        val image = List(PoseFrame.COUNT) { i -> Pt(0.5f - i * 0.01f, 0.1f + i * 0.02f, 0f) }
        val frame = PoseFrame(1234, world, image, imageWidth = 480, imageHeight = 640)

        val decoded = LandmarkLog.decode(LandmarkLog.encode(frame))!!
        assertEquals(1234, decoded.timestampMs)
        assertEquals(480, decoded.imageWidth)
        assertEquals(640, decoded.imageHeight)
        assertEquals(PoseFrame.COUNT, decoded.world.size)
        for (i in 0 until PoseFrame.COUNT) {
            assertEquals(world[i].x.toDouble(), decoded.world[i].x.toDouble(), 0.0001)
            assertEquals(world[i].y.toDouble(), decoded.world[i].y.toDouble(), 0.0001)
            assertEquals(image[i].y.toDouble(), decoded.image[i].y.toDouble(), 0.0001)
        }
    }

    @Test
    fun `damaged lines are rejected`() {
        assertNull(LandmarkLog.decode(""))
        assertNull(LandmarkLog.decode("   "))
        assertNull(LandmarkLog.decode("12 480 640 not-a-number"))
        val short = LandmarkLog.encode(PoseFrame.empty(1, 480, 640)).split(' ').dropLast(10).joinToString(" ")
        assertNull(LandmarkLog.decode(short))
    }

    @Test
    fun `a line is about a kilobyte`() {
        val frame = PoseFrame(1, List(33) { Pt(0.1f, 0.2f, 0.3f) }, List(33) { Pt(0.4f, 0.5f, 0f) }, 480, 640)
        assertTrue(LandmarkLog.encode(frame).length < 1400)
    }
}
