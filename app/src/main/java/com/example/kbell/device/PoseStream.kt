package com.example.kbell.device

import android.graphics.Bitmap
import com.example.kbell.core.pose.PoseFrame
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow

/** Receives the upright camera frames, to save stills of a clip. */
fun interface FrameSink {
    /** Called on the camera thread with a frame that stays valid only until the call returns. */
    fun onFrame(bitmap: Bitmap, timestampMs: Long)
}

/**
 * Latest pose frames from the camera, shared between the workout engine and the skeleton
 * overlay. Slow consumers never block the camera: they just miss intermediate frames.
 */
class PoseStream {
    private val _frames = MutableSharedFlow<PoseFrame>(
        replay = 0,
        extraBufferCapacity = 4,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )

    /** Frames as they are recognised; an empty frame means no person was found. */
    val frames: SharedFlow<PoseFrame> = _frames.asSharedFlow()

    private val _lastError = MutableStateFlow<String?>(null)

    /** The last camera or landmarker error, shown on screen until it is cleared. */
    val lastError: StateFlow<String?> = _lastError.asStateFlow()

    /** Results per second, written by the camera preview about once a second. */
    @Volatile
    var fps = 0f

    /** The most recent frame, an empty one included, for anything that only polls. */
    @Volatile
    var latest: PoseFrame? = null
        private set

    /** Set while a clip is being recorded; the camera hands every frame it analyses to it. */
    @Volatile
    var frameSink: FrameSink? = null

    /** True while frames come from somewhere else than the camera, which then stays quiet. */
    @Volatile
    var externalSource: Boolean = false

    fun push(frame: PoseFrame) {
        latest = frame
        _frames.tryEmit(frame)
    }

    fun reportError(message: String) {
        _lastError.value = message
    }

    fun clearError() {
        _lastError.value = null
    }
}
