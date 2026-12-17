package com.example.kbell.core.recognition

import com.example.kbell.core.model.Arms
import com.example.kbell.core.model.BodySide
import com.example.kbell.core.pose.Posture
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MotionAnalyzerTest {
    @Test
    fun `every moving signal counts its full cycles`() {
        val f = MotionAnalyzer.analyse(FakeMotion.swing(0, 5.0))!!
        assertEquals(3, f.maxCycles)
        assertEquals(3, f.channels.getValue(Channel.WRIST_AVG).cycles)
        assertEquals(3, f.channels.getValue(Channel.WRIST_L).cycles)
        assertEquals(0, f.channels.getValue(Channel.KNEE_AVG).cycles)
        assertEquals(0, f.channels.getValue(Channel.HIP).cycles)
    }

    @Test
    fun `low and high points sit near the ends of the movement`() {
        val f = MotionAnalyzer.analyse(FakeMotion.swing(0, 5.0))!!
        val wrist = f.channels.getValue(Channel.WRIST_AVG)
        assertEquals(-0.5, wrist.low, 0.06)
        assertEquals(0.7, wrist.high, 0.06)
    }

    @Test
    fun `one working arm is told from two`() {
        assertEquals(Arms.BOTH, MotionAnalyzer.analyse(FakeMotion.swing(0, 5.0))!!.arms)

        val one = MotionAnalyzer.analyse(FakeMotion.swing(0, 5.0, oneHand = true))!!
        assertEquals(Arms.ONE, one.arms)
        assertEquals(BodySide.RIGHT, one.workingSide)
        assertEquals(Channel.WRIST_R, one.mostPeriodic())
    }

    @Test
    fun `the posture kept for most of the window is reported`() {
        val row = MotionAnalyzer.analyse(FakeMotion.row(0, 5.0))!!
        assertEquals(Posture.BENT_OVER, row.posture)
        assertEquals(0.0, row.lowShare, 0.0)

        val getUp = MotionAnalyzer.analyse(FakeMotion.getUp(0, 16.0))!!
        assertEquals(0.75, getUp.lowShare, 0.03)
    }

    @Test
    fun `elbow range follows the working arm`() {
        val clean = MotionAnalyzer.analyse(FakeMotion.clean(0, 5.0))!!
        assertEquals(35.0, clean.elbowMin, 8.0)
        assertEquals(172.0, clean.elbowMax, 8.0)
    }

    @Test
    fun `the widest stride of the window is kept`() {
        assertEquals(2.1, MotionAnalyzer.analyse(FakeMotion.lunge(0, 5.0))!!.ankleSpread, 0.01)
    }

    @Test
    fun `too few frames give no features`() {
        assertNull(MotionAnalyzer.analyse(FakeMotion.still(0, 0.2)))
    }

    @Test
    fun `wobbling between the cuts is not a cycle`() {
        val values = listOf(0.0, 0.8, 0.5, 0.9, 0.2, 0.75, 0.6, 0.8, 0.1)
        assertEquals(2, MotionAnalyzer.countCycles(values, lowCut = 0.3, highCut = 0.7))
    }
}
