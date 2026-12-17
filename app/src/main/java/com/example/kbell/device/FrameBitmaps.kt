package com.example.kbell.device

import android.graphics.Bitmap
import android.graphics.Matrix
import androidx.camera.core.ImageProxy

/** Turns camera frames into upright bitmaps ready for the pose landmarker. */
object FrameBitmaps {
    /**
     * The frame as an upright bitmap, or null when the frame cannot be converted.
     *
     * CameraX converts YUV to RGB without applying the sensor rotation, so the rotation is
     * applied here. The result does not reference the camera buffer and outlives the proxy.
     */
    fun toUprightBitmap(proxy: ImageProxy): Bitmap? {
        val raw = try {
            proxy.toBitmap()
        } catch (e: Exception) {
            return null
        }
        val rotation = proxy.imageInfo.rotationDegrees
        if (rotation == 0) return raw
        val matrix = Matrix().apply { postRotate(rotation.toFloat()) }
        val rotated = Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, matrix, true)
        if (rotated !== raw) raw.recycle()
        return rotated
    }
}
