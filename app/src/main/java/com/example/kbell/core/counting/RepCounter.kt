package com.example.kbell.core.counting

import com.example.kbell.core.model.RepRule

/**
 * Counts repetitions of one cyclic signal with two thresholds (hysteresis).
 *
 * The counter arms when the signal crosses the [RepRule.enter] threshold towards the working
 * extreme and counts a rep when the signal crosses [RepRule.exit] on the way back. Jitter that
 * stays between the two thresholds never produces a rep.
 */
class RepCounter(private val rule: RepRule) {
    /** True while the signal has reached the working extreme and the rep is pending. */
    var armed = false
        private set

    var count = 0
        private set

    /** @return true exactly when a rep is completed. */
    fun process(value: Double): Boolean {
        val extremeIsLow = rule.enter < rule.exit
        if (!armed) {
            if (extremeIsLow && value <= rule.enter || !extremeIsLow && value >= rule.enter) armed = true
            return false
        }
        if (extremeIsLow && value >= rule.exit || !extremeIsLow && value <= rule.exit) {
            armed = false
            count++
            return true
        }
        return false
    }
}
