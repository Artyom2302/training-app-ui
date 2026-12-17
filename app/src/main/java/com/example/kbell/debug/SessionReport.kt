package com.example.kbell.debug

import com.example.kbell.core.model.BodySide
import com.example.kbell.core.pose.BodySignals
import java.util.Locale

/** What one frame looked like to the counting. */
data class FrameRow(
    val tMs: Long,
    val dtMs: Long,
    val pose: Boolean,
    /** R while an exercise is counted, D while it is still being recognised. */
    val stage: Char?,
    val side: BodySide?,
    /** Whether the counter waits for the signal to come back past the exit threshold. */
    val armed: Boolean?,
    val set: Int,
    val reps: Int,
    /** The rule's signal after smoothing: what the counter sees. */
    val smooth: Double?,
    /** The same signal before smoothing. */
    val ruleRaw: Double?,
    val signals: BodySignals?,
    val fps: Int,
) {
    companion object {
        fun noPose(tMs: Long, dtMs: Long, fps: Int) =
            FrameRow(tMs, dtMs, false, null, null, null, 0, 0, null, null, null, fps)
    }
}

/**
 * Lines of a session report, the debug record of one exercise. Header lines start with "#", "E"
 * lines are events and "F" lines are frames. Columns are separated by tabs; the second column is
 * the time in milliseconds since the session began.
 */
object SessionReport {
    /** What the columns of a frame line mean, in order; written into every report. */
    const val FRAME_COLUMNS: String =
        "F t dt pose stage side armed set reps smooth ruleRaw wristL wristR elbowL elbowR kneeL kneeR hip torso posture fps"

    fun header(name: String, value: String) = "# $name: ${value.oneLine()}"

    fun event(tMs: Long, kind: String, text: String) = "E\t$tMs\t$kind\t${text.oneLine()}"

    fun frame(row: FrameRow): String {
        val s = row.signals
        val columns = arrayOf(
            "F",
            row.tMs.toString(),
            row.dtMs.toString(),
            if (row.pose) "1" else "0",
            row.stage?.toString() ?: "-",
            row.side?.name?.take(1) ?: "-",
            row.armed?.let { if (it) "1" else "0" } ?: "-",
            row.set.toString(),
            row.reps.toString(),
            num(row.smooth),
            num(row.ruleRaw),
            num(s?.leftWristHeight),
            num(s?.rightWristHeight),
            num(s?.leftElbowAngle),
            num(s?.rightElbowAngle),
            num(s?.leftKneeAngle),
            num(s?.rightKneeAngle),
            num(s?.hipHeight),
            num(s?.torsoLength),
            s?.posture?.name ?: "-",
            row.fps.toString(),
        )
        return columns.joinToString("\t")
    }

    private fun num(v: Double?): String = v?.let { String.format(Locale.ROOT, "%.3f", it) } ?: "-"

    private fun String.oneLine() = replace('\t', ' ').replace('\n', ' ').replace('\r', ' ')
}
