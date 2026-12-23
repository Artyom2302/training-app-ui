package com.example.kbell.core.pose

import com.example.kbell.core.counting.SessionPhase
import com.example.kbell.core.model.BodySide
import com.example.kbell.core.model.RepRule
import com.example.kbell.core.model.SignalId

/** What the screen says when the counter cannot see what it counts: what is missing, and the way back. */
data class TrackingHint(val title: String, val advice: String)

/**
 * Feedback for the points a counter has lost: which ones it needs, what a frame says about
 * them, and when a loss has lasted long enough to be worth a word.
 *
 * The counter itself is left alone: it goes on counting with whatever the landmarker guesses
 * for a part that has left the frame. This only tells the person why the count stands still
 * and how to get back into the frame.
 */
class TrackingFeedback(
    private val lostMs: Long = LOST_MS,
    private val backMs: Long = BACK_MS,
) {
    /** The hint for the screen; null while the counter sees all it needs, or counts nothing. */
    var hint: TrackingHint? = null
        private set

    /** The loss seen on the latest frame; null while all key points are in the frame. */
    private var loss: TrackingHint? = null

    /** When the stretch of loss began, in the caller's clock; a moment of seeing everything does not start it anew. */
    private var lostSinceMs = 0L

    /** When the loss last changed; a new loss is shown only once it has lasted on its own. */
    private var sameSinceMs = 0L

    /** When everything was seen again for good; null while something is lost. */
    private var seenSinceMs: Long? = null

    /**
     * Tells the tracker what the latest frame showed. [observed] is the loss of that frame, or
     * null when every key point is in it; a frame without a person is [NO_PERSON].
     *
     * While [counting] is false — a rest, a timer without a counter — nothing is shown and
     * nothing is waited for. Frames and ticks must arrive in non-decreasing time order.
     */
    fun update(observed: TrackingHint?, counting: Boolean, nowMs: Long) {
        if (!counting) {
            hint = null
            loss = null
            seenSinceMs = null
            return
        }
        if (observed == null) {
            // Seen again. A moment of it proves nothing — a point flickering at the edge of the
            // frame — so the hint and the waits stand. Only once everything has been seen for
            // [backMs] is the loss over.
            val since = seenSinceMs ?: nowMs.also { seenSinceMs = it }
            if (nowMs - since < backMs) return
            hint = null
            loss = null
            seenSinceMs = null
            return
        }
        seenSinceMs = null
        if (observed != loss) {
            // The new loss waits for its own time before it is shown or replaces the one shown.
            // The wait of the whole stretch goes on, so someone walking out of the frame — hands
            // first, then nobody at all — is not kept waiting twice.
            if (loss == null) lostSinceMs = nowMs
            loss = observed
            sameSinceMs = nowMs
        }
        if (hint == null) {
            if (nowMs - lostSinceMs >= lostMs) hint = observed
        } else if (observed != hint && nowMs - sameSinceMs >= lostMs) {
            hint = observed
        }
    }

    companion object {
        /**
         * A loss is shown once it has lasted this long: longer than a hand spends above the frame
         * at the top of a repetition, and well shorter than the pause that closes a set.
         */
        const val LOST_MS = 1_500L

        /** Everything must be seen this long, in a row, before the hint goes and a loss counts as over. */
        const val BACK_MS = 500L

        /** Nobody in the frame: nothing reaches the counter at all. */
        val NO_PERSON = TrackingHint("Человека нет в кадре", "Вернитесь в кадр целиком — счёт продолжится")

        /** The phases in which the engine listens for repetitions that are counted. */
        private val LISTENING = setOf(SessionPhase.WAITING, SessionPhase.ACTIVE, SessionPhase.WORK)

        /** The torso: its length is the unit of every height, the shoulders and the hips close it. */
        private val TORSO = listOf(
            PoseFrame.LEFT_SHOULDER, PoseFrame.RIGHT_SHOULDER,
            PoseFrame.LEFT_HIP, PoseFrame.RIGHT_HIP,
        )

        /**
         * True while the hint may be shown for an exercise counted by [rule] in [phase]: a set in
         * progress or still waiting for its first repetition, or a work interval that counts
         * them. Never during a rest, and never for an exercise counted by time alone: its timer
         * needs no point, so there is nothing to come back for.
         */
        fun counts(rule: RepRule?, phase: SessionPhase): Boolean = rule != null && phase in LISTENING

        /**
         * The landmarks the counter of [rule] reads on every frame, as [SignalComputer] measures
         * the signals and [com.example.kbell.core.counting.SignalFeed] picks from them:
         *
         *  - [SignalId.WRIST_HEIGHT]: both shoulders, both hips and the wrists. The height is
         *    measured above the hip centre in torso lengths. Of a one-arm exercise the working
         *    wrist once [side] is known, both until then, as the feed averages them.
         *  - [SignalId.ELBOW_ANGLE]: the shoulder, the elbow and the wrist of the same arms. The
         *    angle is taken in metres, so the torso is of no account.
         *  - [SignalId.KNEE_ANGLE]: both hips, knees and ankles: the angle at each knee, between
         *    the hip and the ankle of its leg.
         *  - [SignalId.HIP_HEIGHT]: both shoulders, both hips and both ankles: the height of the
         *    hip centre above the ankles, in torso lengths.
         *  - with [RepRule.bellAtChest], both wrists whatever the side: the bell is at the chest
         *    only when both are high.
         *
         * Empty for an exercise without a rule.
         */
        fun keyPoints(rule: RepRule?, unilateral: Boolean, side: BodySide?): List<Int> {
            if (rule == null) return emptyList()
            // The arm a one-arm rule follows; null while both arms are read.
            val oneArm = if (unilateral) side else null
            val left = oneArm == null || oneArm == BodySide.LEFT
            val right = oneArm == null || oneArm == BodySide.RIGHT
            val points = mutableListOf<Int>()
            when (rule.signal) {
                SignalId.WRIST_HEIGHT -> {
                    points += TORSO
                    if (left) points += PoseFrame.LEFT_WRIST
                    if (right) points += PoseFrame.RIGHT_WRIST
                }

                SignalId.ELBOW_ANGLE -> {
                    if (left) points += listOf(PoseFrame.LEFT_SHOULDER, PoseFrame.LEFT_ELBOW, PoseFrame.LEFT_WRIST)
                    if (right) points += listOf(PoseFrame.RIGHT_SHOULDER, PoseFrame.RIGHT_ELBOW, PoseFrame.RIGHT_WRIST)
                }

                SignalId.KNEE_ANGLE ->
                    points += listOf(
                        PoseFrame.LEFT_HIP, PoseFrame.RIGHT_HIP,
                        PoseFrame.LEFT_KNEE, PoseFrame.RIGHT_KNEE,
                        PoseFrame.LEFT_ANKLE, PoseFrame.RIGHT_ANKLE,
                    )

                SignalId.HIP_HEIGHT -> {
                    points += TORSO
                    points += listOf(PoseFrame.LEFT_ANKLE, PoseFrame.RIGHT_ANKLE)
                }
            }
            if (rule.bellAtChest) points += listOf(PoseFrame.LEFT_WRIST, PoseFrame.RIGHT_WRIST)
            return points.distinct()
        }

        /**
         * The hint for a frame that does not show some of the [keyPoints]: which parts of the body
         * have left the frame, and by which sides. Null while all of them are in the frame, and
         * [NO_PERSON] for a frame that carries no whole skeleton.
         *
         * A point counts as seen up to the very edge of the frame. The landmarker's guess of
         * where a point outside it lies is what the counter is fed with, and what makes it miss.
         */
        fun lost(frame: PoseFrame, keyPoints: List<Int>): TrackingHint? {
            if (frame.image.size != PoseFrame.COUNT) return NO_PERSON
            // Image x is measured in image heights; bring it to 0..1 of the frame width.
            val across = if (frame.imageWidth > 0 && frame.imageHeight > 0) {
                frame.imageHeight.toDouble() / frame.imageWidth
            } else {
                null
            }
            var torso = false
            var leftArm = false
            var rightArm = false
            var leftLeg = false
            var rightLeg = false
            var edges = 0
            for (i in keyPoints) {
                val p = frame.image[i]
                var e = 0
                if (p.y < 0f) e = e or TOP
                if (p.y > 1f) e = e or BOTTOM
                if (across != null) {
                    val x = p.x * across
                    if (x < 0.0) e = e or LEFT
                    if (x > 1.0) e = e or RIGHT
                }
                if (e == 0) continue
                edges = edges or e
                when (i) {
                    PoseFrame.LEFT_SHOULDER, PoseFrame.RIGHT_SHOULDER,
                    PoseFrame.LEFT_HIP, PoseFrame.RIGHT_HIP,
                    -> torso = true

                    PoseFrame.LEFT_ELBOW, PoseFrame.LEFT_WRIST -> leftArm = true
                    PoseFrame.RIGHT_ELBOW, PoseFrame.RIGHT_WRIST -> rightArm = true
                    PoseFrame.LEFT_KNEE, PoseFrame.LEFT_ANKLE -> leftLeg = true
                    PoseFrame.RIGHT_KNEE, PoseFrame.RIGHT_ANKLE -> rightLeg = true
                }
            }
            if (edges == 0) return null

            // What is not seen, in the genitive, as «не видно» wants it.
            val parts = mutableListOf<String>()
            if (torso) parts += "корпуса"
            when {
                leftArm && rightArm -> parts += "рук"
                leftArm -> parts += "левой руки"
                rightArm -> parts += "правой руки"
            }
            when {
                leftLeg && rightLeg -> parts += "ног"
                leftLeg -> parts += "левой ноги"
                rightLeg -> parts += "правой ноги"
            }
            val missing = when (parts.size) {
                1 -> parts[0]
                2 -> "${parts[0]} и ${parts[1]}"
                else -> parts.dropLast(1).joinToString(", ") + " и " + parts.last()
            }
            return TrackingHint("Не видно $missing", wayBack(edges))
        }

        /**
         * The way back into the frame: away from the phone when the frame is too small for the
         * person, towards its middle when they stand at its side.
         */
        private fun wayBack(edges: Int): String {
            val short = edges and (TOP or BOTTOM) != 0
            val aside = edges and (LEFT or RIGHT) != 0
            return when {
                short && aside -> "Отойдите на шаг назад и встаньте ближе к центру кадра"
                short -> "Отойдите на шаг назад"
                aside -> "Встаньте ближе к центру кадра"
                // A point is lost only once it has left the frame by some side.
                else -> NO_PERSON.advice
            }
        }

        private const val TOP = 1
        private const val BOTTOM = 2
        private const val LEFT = 4
        private const val RIGHT = 8
    }
}
