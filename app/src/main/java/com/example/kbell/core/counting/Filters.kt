package com.example.kbell.core.counting

import kotlin.math.exp

/** Exponential smoothing with a time constant, so the result does not depend on the frame rate. */
class Smoother(private val timeConstantMs: Double) {
    private var value: Double? = null
    private var lastTs: Long = -1

    fun push(v: Double, ts: Long): Double {
        val prev = value
        val out = if (prev == null || lastTs < 0) {
            v
        } else {
            val dt = (ts - lastTs).toDouble().coerceIn(0.0, 250.0)
            val alpha = 1.0 - exp(-dt / timeConstantMs)
            prev + alpha * (v - prev)
        }
        value = out
        lastTs = ts
        return out
    }
}

/** Remembers values of the last [windowMs] and reports their peak-to-peak range. */
class RangeWindow(private val windowMs: Long) {
    private val items = ArrayDeque<Pair<Long, Double>>()

    fun add(ts: Long, v: Double) {
        items.addLast(ts to v)
        val oldest = ts - windowMs
        while (items.isNotEmpty() && items.first().first < oldest) items.removeFirst()
    }

    val range: Double
        get() {
            if (items.size < 2) return 0.0
            var lo = Double.MAX_VALUE
            var hi = -Double.MAX_VALUE
            for ((_, v) in items) {
                if (v < lo) lo = v
                if (v > hi) hi = v
            }
            return hi - lo
        }

    /** The largest value of the window; negative infinity while it is empty. */
    val max: Double
        get() = if (items.isEmpty()) Double.NEGATIVE_INFINITY else items.maxOf { it.second }
}
