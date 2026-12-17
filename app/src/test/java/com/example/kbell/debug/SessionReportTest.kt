package com.example.kbell.debug

import com.example.kbell.core.counting.SessionConfig
import com.example.kbell.core.counting.SessionEngine
import com.example.kbell.core.counting.SignalFeed
import com.example.kbell.core.model.BodySide
import com.example.kbell.core.model.BuiltInExercises
import com.example.kbell.core.model.RepRule
import com.example.kbell.core.model.SignalId
import com.example.kbell.core.pose.BodySignals
import com.example.kbell.core.pose.Posture
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.cos

/** The session report is read without the app, so its lines must keep their exact shape. */
class SessionReportTest {
    private fun signals(tMs: Long, wrist: Double) = BodySignals(
        timestampMs = tMs,
        leftWristHeight = wrist,
        rightWristHeight = wrist,
        leftKneeAngle = 175.0,
        rightKneeAngle = 175.0,
        leftElbowAngle = 175.0,
        rightElbowAngle = 175.0,
        hipHeight = 1.8,
        torsoLength = 0.5,
        posture = Posture.UPRIGHT,
        ankleSpread = 0.7,
    )

    @Test
    fun `a frame line has one column for every name of the legend`() {
        val line = SessionReport.frame(
            FrameRow(1_000, 33, true, 'R', BodySide.LEFT, true, 2, 5, 0.5125, 0.5, signals(1_000, 0.5), 14),
        )
        val columns = line.split('\t')
        assertEquals(SessionReport.FRAME_COLUMNS.split(' ').size, columns.size)
        assertEquals(listOf("F", "1000", "33", "1", "R", "L", "1", "2", "5", "0.513", "0.500"), columns.take(11))
        assertEquals("UPRIGHT", columns[columns.size - 2])
        assertEquals("14", columns.last())
    }

    @Test
    fun `a frame without a person keeps its time and says so`() {
        val columns = SessionReport.frame(FrameRow.noPose(2_000, 33, 14)).split('\t')
        assertEquals(listOf("F", "2000", "33", "0", "-", "-", "-", "0", "0"), columns.take(9))
        assertTrue(columns.subList(9, columns.size - 1).all { it == "-" })
        assertEquals("14", columns.last())
    }

    @Test
    fun `a tab or a line break never splits a line`() {
        assertEquals("# note: one two  three", SessionReport.header("note", "one\ttwo\n three"))
        assertEquals("E\t5\tsay\tдва слова", SessionReport.event(5, "say", "два\nслова"))
    }

    @Test
    fun `times count from the start of the session and the frame size is told once`() {
        val journal = SessionJournal(originElapsedMs = 10_000)

        val first = journal.frame(10_500, 640, 480, signals(10_500, 0.5), null, 'D', 0)
        assertEquals(
            listOf(
                "E\t500\tframe\t640x480",
                "F\t500\t0\t1\tD\t-\t-\t0\t0\t-\t-\t0.500\t0.500\t175.000\t175.000\t175.000\t175.000\t1.800\t0.500\tUPRIGHT\t0",
            ),
            first,
        )

        val gone = journal.frame(10_533, 640, 480, null, null, 'D', 0)
        assertEquals(listOf("F\t533\t33\t0\t-\t-\t-\t0\t0\t-\t-\t-\t-\t-\t-\t-\t-\t-\t-\t-\t0"), gone)

        val turned = journal.frame(10_600, 480, 640, signals(10_600, 0.5), null, 'D', 15)
        assertEquals("E\t600\tframe\t480x640", turned[0])
        assertTrue(turned[1].startsWith("F\t600\t67\t1\t"))
        assertTrue(turned[1].endsWith("\t15"))
    }

    @Test
    fun `a frame shows what the counter made of it`() {
        val swing = BuiltInExercises.byId(BuiltInExercises.SWING_TWO_HANDS)!!
        val engine = SessionEngine(swing, SessionConfig(pauseMs = 10_000, restMs = 60_000))
        val journal = SessionJournal(0).also { it.rule = swing.rule }

        val rows = mutableListOf<List<String>>()
        for (i in 0..135) {
            val tMs = i * 33L
            val value = -0.06 + 0.84 * cos(2 * Math.PI * tMs / 1_500)
            engine.onFrame(signals(tMs, value))
            val line = journal.frame(tMs, 640, 480, signals(tMs, value), engine, 'R', 14).last()
            rows += line.split('\t')
        }

        // Three swings in, three repetitions are counted, and the rows say when the counter was armed.
        assertEquals(3, engine.snapshot().repsInSet)
        assertEquals("3", rows.last()[8])
        assertEquals("R", rows.last()[4])
        assertEquals(setOf("0", "1"), rows.map { it[6] }.toSet())
        assertEquals(String.format(java.util.Locale.ROOT, "%.3f", engine.lastSample!!.value), rows.last()[9])
        // The smoothed value follows the raw one, with the lag of the smoothing.
        assertTrue(rows.last()[9] != rows.last()[10])
    }

    @Test
    fun `the raw value of a rule follows the working side only for a one-arm exercise`() {
        val s = signals(0, 0.3).copy(leftWristHeight = 0.3, rightWristHeight = 0.9)
        val wrist = RepRule(SignalId.WRIST_HEIGHT, -0.3, 0.2)

        assertEquals(0.3, SignalFeed.rawValue(wrist, unilateral = true, BodySide.LEFT, s), 1e-9)
        assertEquals(0.9, SignalFeed.rawValue(wrist, unilateral = true, BodySide.RIGHT, s), 1e-9)
        assertEquals(0.6, SignalFeed.rawValue(wrist, unilateral = true, null, s), 1e-9)
        assertEquals(0.6, SignalFeed.rawValue(wrist, unilateral = false, BodySide.LEFT, s), 1e-9)
        assertEquals(1.8, SignalFeed.rawValue(RepRule(SignalId.HIP_HEIGHT, 0.8, 1.3), true, BodySide.LEFT, s), 1e-9)
    }
}
