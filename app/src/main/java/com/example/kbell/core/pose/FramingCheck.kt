package com.example.kbell.core.pose

import kotlin.math.max
import kotlin.math.min

/** How well the person is placed in the frame before a workout. */
enum class Framing {
    NO_PERSON,
    /** A head, hands or feet are at the edge of the frame or outside it. */
    PARTLY_OUT,
    /** The whole body is visible but small: the skeleton will be inaccurate. */
    TOO_FAR,
    OK,
}

object FramingCheck {
    private val KEY_POINTS = intArrayOf(
        0, // nose
        PoseFrame.LEFT_SHOULDER, PoseFrame.RIGHT_SHOULDER,
        PoseFrame.LEFT_HIP, PoseFrame.RIGHT_HIP,
        PoseFrame.LEFT_WRIST, PoseFrame.RIGHT_WRIST,
        PoseFrame.LEFT_ANKLE, PoseFrame.RIGHT_ANKLE,
    )

    /** Share of the frame a key point may touch before it counts as cut off. */
    private const val EDGE = 0.03

    /** Smallest head-to-feet span, as a share of the frame height, that still works. */
    private const val MIN_BODY_SPAN = 0.45

    fun evaluate(frame: PoseFrame): Framing {
        if (frame.isEmpty || frame.image.size != PoseFrame.COUNT) return Framing.NO_PERSON
        val width = frame.imageWidth
        val height = frame.imageHeight
        if (width <= 0 || height <= 0) return Framing.NO_PERSON

        // Image x is measured in image heights; bring both axes to 0..1 of the frame.
        val aspect = height.toDouble() / width
        var minX = Double.MAX_VALUE
        var maxX = -Double.MAX_VALUE
        var minY = Double.MAX_VALUE
        var maxY = -Double.MAX_VALUE
        for (i in KEY_POINTS) {
            val x = frame.image[i].x * aspect
            val y = frame.image[i].y.toDouble()
            minX = min(minX, x)
            maxX = max(maxX, x)
            minY = min(minY, y)
            maxY = max(maxY, y)
        }
        if (minX < EDGE || maxX > 1 - EDGE || minY < EDGE || maxY > 1 - EDGE) return Framing.PARTLY_OUT
        // The body lies along one axis of the frame: upright it is tall, in a plank it is wide.
        // Both are measured in image heights, the unit the landmarks come in.
        val span = max(maxY - minY, (maxX - minX) / aspect)
        if (span < MIN_BODY_SPAN) return Framing.TOO_FAR
        return Framing.OK
    }
}
