package com.example.kbell.debug

import com.example.kbell.core.counting.SessionEngine
import com.example.kbell.core.counting.SignalFeed
import com.example.kbell.core.model.RepRule
import com.example.kbell.core.pose.BodySignals

/**
 * Turns what happens during an exercise into the lines of a session report. It remembers when the
 * previous frame came and which exercise is counted, so a frame needs nothing but itself.
 */
class SessionJournal(private val originElapsedMs: Long) {
    private var lastFrameAtMs: Long? = null
    private var lastFrameSize: Pair<Int, Int>? = null

    /** The rule of the exercise being counted: it says which raw signal stands next to the smoothed one. */
    var rule: RepRule? = null

    /** The exercise is done with one arm and the rule follows the working one. */
    var unilateral: Boolean = false

    /** Time of an engine clock reading, in milliseconds since the session began. */
    fun t(nowMs: Long): Long = nowMs - originElapsedMs

    fun event(nowMs: Long, kind: String, text: String) = SessionReport.event(t(nowMs), kind, text)

    /** The lines that start every report. */
    fun legend(): List<String> = listOf(
        SessionReport.header("events", "E t kind text"),
        SessionReport.header("frames", SessionReport.FRAME_COLUMNS),
    )

    /**
     * The line of a frame, and before it an event when the size of the camera frame has changed.
     * [signals] is null when no person was found. [engine] is null while the exercise is still
     * being recognised.
     */
    fun frame(
        atMs: Long,
        width: Int,
        height: Int,
        signals: BodySignals?,
        engine: SessionEngine?,
        stage: Char,
        fps: Int,
    ): List<String> {
        val dtMs = lastFrameAtMs?.let { (atMs - it).coerceAtLeast(0L) } ?: 0L
        lastFrameAtMs = atMs

        val lines = mutableListOf<String>()
        val size = width to height
        if (width > 0 && height > 0 && size != lastFrameSize) {
            lastFrameSize = size
            lines += SessionReport.event(t(atMs), "frame", "${width}x${height}")
        }
        if (signals == null) {
            lines += SessionReport.frame(FrameRow.noPose(t(atMs), dtMs, fps))
            return lines
        }

        val sample = engine?.lastSample
        val snapshot = engine?.snapshot()
        lines += SessionReport.frame(
            FrameRow(
                tMs = t(atMs),
                dtMs = dtMs,
                pose = true,
                stage = stage,
                side = sample?.side,
                armed = engine?.armed,
                set = snapshot?.setNumber ?: 0,
                reps = snapshot?.repsInSet ?: 0,
                smooth = sample?.value,
                ruleRaw = rule?.let { SignalFeed.rawValue(it, unilateral, sample?.side, signals) },
                signals = signals,
                fps = fps,
            ),
        )
        return lines
    }
}
