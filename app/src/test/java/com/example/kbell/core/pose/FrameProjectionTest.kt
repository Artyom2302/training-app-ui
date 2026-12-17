package com.example.kbell.core.pose

import org.junit.Assert.assertEquals
import org.junit.Test

class FrameProjectionTest {
    /** A portrait frame on a portrait view of the same shape. */
    private val frame = FrameProjection(frameWidth = 480f, frameHeight = 640f, viewWidth = 1080f, viewHeight = 1440f)

    @Test
    fun `the middle of the frame lands in the middle of the view`() {
        val centre = Pt(0.375f, 0.5f, 0f)
        assertEquals(540f, frame.x(centre), 0.01f)
        assertEquals(720f, frame.y(centre), 0.01f)
        assertEquals(540f, frame.x(centre, mirrored = true), 0.01f)
    }

    @Test
    fun `the edges of the frame land on the edges of the view`() {
        assertEquals(0f, frame.x(Pt(0f, 0f, 0f)), 0.01f)
        assertEquals(1080f, frame.x(Pt(0.75f, 0f, 0f)), 0.01f)
        assertEquals(0f, frame.y(Pt(0f, 0f, 0f)), 0.01f)
        assertEquals(1440f, frame.y(Pt(0f, 1f, 0f)), 0.01f)
    }

    @Test
    fun `x is measured in frame heights, not in frame widths`() {
        // A point a quarter of the frame height from the left edge: 160 px of 640.
        val point = Pt(0.25f, 0f, 0f)
        assertEquals(360f, frame.x(point), 0.01f)
        assertEquals(720f, frame.x(point, mirrored = true), 0.01f)
    }

    @Test
    fun `a frame wider than the view is cropped on both sides`() {
        val wide = FrameProjection(frameWidth = 640f, frameHeight = 480f, viewWidth = 1080f, viewHeight = 1920f)
        // Scaled to the view height, the frame is 2560 px wide: 185 frame px stay hidden on each side.
        assertEquals(0f, wide.x(Pt(185f / 480f, 0f, 0f)), 0.01f)
        assertEquals(1080f, wide.x(Pt(455f / 480f, 0f, 0f)), 0.01f)
        assertEquals(540f, wide.x(Pt(320f / 480f, 0f, 0f)), 0.01f)
        assertEquals(0f, wide.y(Pt(0f, 0f, 0f)), 0.01f)
        assertEquals(1920f, wide.y(Pt(0f, 1f, 0f)), 0.01f)
    }

    @Test
    fun `a frame taller than the view is cropped at the top and the bottom`() {
        val tall = FrameProjection(frameWidth = 480f, frameHeight = 640f, viewWidth = 1080f, viewHeight = 1080f)
        // Scaled to the view width, the frame is 1440 px high: 180 view px stay hidden above and below.
        assertEquals(-180f, tall.y(Pt(0f, 0f, 0f)), 0.01f)
        assertEquals(1260f, tall.y(Pt(0f, 1f, 0f)), 0.01f)
        assertEquals(540f, tall.x(Pt(0.375f, 0f, 0f)), 0.01f)
    }
}
