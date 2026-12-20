package com.example.kbell.core.pose

/**
 * Starts an exercise without a touch. Once the person has stood in the frame for [holdMs], the
 * countdown may begin; while it runs, the start is taken back if there turns out to be nobody in
 * the frame for [goneMs] — a passer-by, or a step through the frame.
 */
class AutoStart(
    private val holdMs: Long = HOLD_MS,
    private val goneMs: Long = GONE_MS,
) {
    private val inFrame = Held(Framing.OK, holdMs)
    private val gone = Held(Framing.NO_PERSON, goneMs)

    /** While the exercise waits for the person: true once the whole body has stayed in the frame. */
    fun stoodInFrame(framing: Framing, nowMs: Long): Boolean = inFrame.update(framing, nowMs)

    /** While the countdown runs: true once nobody has been in the frame for [goneMs]. */
    fun leftFrame(framing: Framing, nowMs: Long): Boolean = gone.update(framing, nowMs)

    /** True once the framing has stayed [target] for [holdMs]; any other framing starts the wait anew. */
    private class Held(private val target: Framing, private val holdMs: Long) {
        private var sinceMs: Long? = null

        fun update(framing: Framing, nowMs: Long): Boolean {
            if (framing != target) {
                sinceMs = null
                return false
            }
            val since = sinceMs ?: nowMs.also { sinceMs = it }
            return nowMs - since >= holdMs
        }
    }

    companion object {
        /** The person stands in the frame this long before the countdown begins, so that a step through it is no start. */
        const val HOLD_MS = 1_000L

        /** Nobody in the frame this long during the countdown undoes the start. */
        const val GONE_MS = 1_000L
    }
}
