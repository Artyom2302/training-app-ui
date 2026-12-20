package com.example.kbell.core.counting

import com.example.kbell.core.model.RepRule

/**
 * Counts repetitions of one cyclic signal with two thresholds (hysteresis).
 *
 * The counter arms when the signal crosses the [RepRule.enter] threshold towards the working
 * extreme and counts a rep when the signal crosses [RepRule.exit] on the way back. Jitter that
 * stays between the two thresholds never produces a rep.
 *
 * After a cycle is counted the signal is left alone for [minRepIntervalMs]: a second cycle that
 * follows at once is a bounce, not a repetition.
 */
class RepCounter(
    private val rule: RepRule,
    private val minRepIntervalMs: Long = MIN_REP_INTERVAL_MS,
) {
    /** True while the signal has reached the working extreme and the rep is pending. */
    var armed = false
        private set

    var count = 0
        private set

    private var lastCountAtMs: Long? = null

    /** @return true exactly when a rep is completed. [nowMs] is the time of the sample. */
    fun process(value: Double, nowMs: Long): Boolean {
        val last = lastCountAtMs
        if (last != null && nowMs - last < minRepIntervalMs) return false
        val extremeIsLow = rule.enter < rule.exit
        if (!armed) {
            if (extremeIsLow && value <= rule.enter || !extremeIsLow && value >= rule.enter) armed = true
            return false
        }
        if (extremeIsLow && value >= rule.exit || !extremeIsLow && value <= rule.exit) {
            armed = false
            count++
            lastCountAtMs = nowMs
            return true
        }
        return false
    }

    companion object {
        /**
         * Faster than any repetition of a kettlebell exercise: the counted repetitions of the
         * first phone record came 2 seconds apart. It only stops a second cycle that follows a
         * counted one at once.
         */
        const val MIN_REP_INTERVAL_MS = 400L
    }
}
