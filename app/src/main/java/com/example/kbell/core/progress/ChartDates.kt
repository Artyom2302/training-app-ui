package com.example.kbell.core.progress

/**
 * Which dates go under the chart. Each date belongs under its own point; on a narrow screen or
 * with long dates they would run into each other. So they are measured: the most that fit
 * without touching are spread evenly, the first and the last always among them.
 */
object ChartDates {

    /**
     * The points whose dates to draw. [widths] are the widths of the dates and [centres] the
     * horizontal places of their points, in the same pixels as [canvasWidth]; [gap] is the
     * space left between two dates.
     */
    fun fitting(widths: List<Float>, centres: List<Float>, canvasWidth: Float, gap: Float): List<Int> {
        val last = widths.lastIndex
        if (last < 1) return widths.indices.toList()

        // Where each date would be drawn. One at an edge is moved in to stay on the chart.
        val left = FloatArray(widths.size)
        val right = FloatArray(widths.size)
        for (index in widths.indices) {
            val room = (canvasWidth - widths[index]).coerceAtLeast(0f)
            left[index] = (centres[index] - widths[index] / 2f).coerceIn(0f, room)
            right[index] = left[index] + widths[index]
        }

        // From all the dates down to the first and the last: the first count that fits is the most that do.
        for (count in widths.size downTo 2) {
            val spread = (0 until count)
                .map { step -> Math.round(step * last.toFloat() / (count - 1)) }
                .distinct()
            if (spread.size == count && spread.zipWithNext().all { (before, after) -> right[before] + gap <= left[after] }) {
                return spread
            }
        }
        // Nothing fits between the first and the last. They stay all the same: the ends of the line are what it is read by.
        return listOf(0, last)
    }
}
