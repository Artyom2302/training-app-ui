package com.example.kbell.device

import android.graphics.Bitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * Turns camera frames into small JPEG stills at a fixed rate. The camera thread only hands the
 * frames over; scaling and compression happen on a thread of their own.
 */
class FrameStills(
    private val everyMs: Long = 1_000,
    private val maxWidth: Int = 360,
    private val quality: Int = 72,
) : FrameSink {
    private val executor: ExecutorService = Executors.newSingleThreadExecutor()
    private val stills = CopyOnWriteArrayList<ByteArray>()

    @Volatile
    private var lastTakenMs: Long? = null

    /** True while frames are still being taken. */
    @Volatile
    var isClosed: Boolean = false
        private set

    @Volatile
    private var discarded = false

    override fun onFrame(bitmap: Bitmap, timestampMs: Long) {
        val last = lastTakenMs
        if (isClosed || last != null && timestampMs - last < everyMs) return
        lastTakenMs = timestampMs
        executor.execute {
            if (discarded) return@execute
            val scaled = if (bitmap.width <= maxWidth) {
                bitmap
            } else {
                Bitmap.createScaledBitmap(bitmap, maxWidth, bitmap.height * maxWidth / bitmap.width, true)
            }
            val out = ByteArrayOutputStream()
            if (scaled.compress(Bitmap.CompressFormat.JPEG, quality, out)) stills += out.toByteArray()
        }
    }

    /** Stops taking frames, waits for the pending ones and returns the stills in order. */
    suspend fun finish(): List<ByteArray> {
        isClosed = true
        return withContext(Dispatchers.IO) {
            try {
                executor.submit<List<ByteArray>> { stills.toList() }.get()
            } finally {
                executor.shutdown()
            }
        }
    }

    /** Drops everything that was taken; the frames still queued are skipped. */
    fun discard() {
        isClosed = true
        discarded = true
        stills.clear()
        executor.shutdown()
    }
}
