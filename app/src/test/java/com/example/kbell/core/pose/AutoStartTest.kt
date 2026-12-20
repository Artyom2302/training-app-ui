package com.example.kbell.core.pose

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AutoStartTest {
    @Test
    fun `the person must stand in the frame for a second`() {
        val start = AutoStart()
        assertFalse(start.stoodInFrame(Framing.OK, 0))
        assertFalse(start.stoodInFrame(Framing.OK, 999))
        assertTrue(start.stoodInFrame(Framing.OK, 1_000))
        assertTrue(start.stoodInFrame(Framing.OK, 2_500))
    }

    @Test
    fun `a break in the framing starts the wait anew`() {
        val start = AutoStart()
        start.stoodInFrame(Framing.OK, 0)
        start.stoodInFrame(Framing.OK, 600)
        assertFalse(start.stoodInFrame(Framing.PARTLY_OUT, 700))
        assertFalse(start.stoodInFrame(Framing.OK, 1_500))
        assertTrue(start.stoodInFrame(Framing.OK, 2_500))
    }

    @Test
    fun `the start is given up once nobody has been in the frame for a second`() {
        val start = AutoStart()
        assertFalse(start.leftFrame(Framing.NO_PERSON, 0))
        assertFalse(start.leftFrame(Framing.NO_PERSON, 999))
        assertTrue(start.leftFrame(Framing.NO_PERSON, 1_000))
    }

    @Test
    fun `a person cut by the frame edge keeps the start`() {
        val start = AutoStart()
        start.leftFrame(Framing.NO_PERSON, 0)
        start.leftFrame(Framing.NO_PERSON, 700)
        // Bending for the bell takes the head out of the frame, but the person is still there.
        assertFalse(start.leftFrame(Framing.PARTLY_OUT, 800))
        assertFalse(start.leftFrame(Framing.NO_PERSON, 1_500))
        assertTrue(start.leftFrame(Framing.NO_PERSON, 2_500))
    }
}
