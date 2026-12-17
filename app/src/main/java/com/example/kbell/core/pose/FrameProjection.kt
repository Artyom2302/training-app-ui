package com.example.kbell.core.pose

import kotlin.math.max

/**
 * Places a frame on a view the way the camera preview does: the frame is scaled to cover the
 * whole view and centred, so a part of it may stay outside the view.
 */
class FrameProjection(
    private val frameWidth: Float,
    private val frameHeight: Float,
    viewWidth: Float,
    viewHeight: Float,
) {
    private val scale = max(viewWidth / frameWidth, viewHeight / frameHeight)
    private val left = (viewWidth - frameWidth * scale) / 2f
    private val top = (viewHeight - frameHeight * scale) / 2f

    /** The horizontal place of an image point, measured in image heights like [PoseFrame.image]. */
    fun x(point: Pt, mirrored: Boolean = false): Float {
        val across = if (mirrored) frameWidth / frameHeight - point.x else point.x
        return across * frameHeight * scale + left
    }

    /** The vertical place of an image point; 0 is the top of the frame, 1 its bottom. */
    fun y(point: Pt): Float = point.y * frameHeight * scale + top
}
