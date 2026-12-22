package com.example.kbell.demo

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.os.SystemClock
import androidx.core.content.ContextCompat
import com.example.kbell.AppGraph
import com.example.kbell.core.pose.PoseFrame
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Debug builds only. Shows a synthetic person doing a chosen movement instead of the camera, so
 * the whole app can be tried with nobody in front of the phone:
 *
 *     adb shell am broadcast -a com.example.kbell.demo.GO --es motion swing
 *
 * `--ez wide true` gives the frame of a phone lying on its side, for the landscape screen.
 * Movements: still, swing, swing1, squat, lunge, clean, press, snatch, row, circle, curl, bentclean, getup,
 * and for the exercises counted by time: rack (the bell held at the chest), march, plank, sideplank.
 * While a clip is recorded, the figure is also handed to the recorder as stills. `…demo.OFF`
 * hands the frames back to the camera. Typing into the settings is slow on an emulator, so the
 * AI provider can be set the same way:
 *
 *     adb shell am broadcast -a com.example.kbell.demo.PROVIDER --es url … --es model … --es key …
 */
object DemoHooks {
    private const val ACTION = "com.example.kbell.demo"
    private const val FRAME_MS = 33L
    private const val STILL_MS = 1_000L
    private const val STILL_HEIGHT = 480

    private val BONES = listOf(
        11 to 12, 11 to 13, 13 to 15, 12 to 14, 14 to 16,
        11 to 23, 12 to 24, 23 to 24,
        23 to 25, 25 to 27, 24 to 26, 26 to 28,
        27 to 31, 28 to 32, 27 to 29, 28 to 30,
    )

    private var job: Job? = null

    fun install(context: Context, graph: AppGraph) {
        ContextCompat.registerReceiver(
            context,
            object : BroadcastReceiver() {
                override fun onReceive(context: Context, intent: Intent) {
                    when (intent.action) {
                        "$ACTION.OFF" -> stop(graph)
                        "$ACTION.PROVIDER" -> graph.scope.launch {
                            graph.settings.update { s ->
                                s.copy(
                                    providerBaseUrl = intent.getStringExtra("url") ?: s.providerBaseUrl,
                                    providerModel = intent.getStringExtra("model") ?: s.providerModel,
                                    providerKey = intent.getStringExtra("key") ?: s.providerKey,
                                )
                            }
                        }
                        else -> start(graph, intent.getStringExtra("motion") ?: "still", intent.getBooleanExtra("wide", false))
                    }
                }
            },
            IntentFilter("$ACTION.GO").apply {
                addAction("$ACTION.OFF")
                addAction("$ACTION.PROVIDER")
            },
            ContextCompat.RECEIVER_EXPORTED,
        )
    }

    private fun start(graph: AppGraph, motion: String, wide: Boolean) {
        stop(graph)
        graph.poseStream.externalSource = true
        job = graph.scope.launch {
            val startedAt = SystemClock.elapsedRealtime()
            var stillAt = startedAt - STILL_MS
            while (isActive) {
                val now = SystemClock.elapsedRealtime()
                val frame = DemoBody.frame(now, motion, (now - startedAt) / 1000.0, wide)
                graph.poseStream.push(frame)
                // The camera would hand its frames to the clip recorder once a second; the figure stands in.
                if (now - stillAt >= STILL_MS) {
                    graph.poseStream.frameSink?.onFrame(stillOf(frame), now)
                    stillAt = now
                }
                delay(FRAME_MS)
            }
        }
    }

    /** The figure drawn on a dark background, as the camera would see it. */
    private fun stillOf(frame: PoseFrame): Bitmap {
        val height = STILL_HEIGHT
        val bitmap = Bitmap.createBitmap(height * 3 / 4, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.rgb(28, 28, 28))
        val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            strokeWidth = 8f
            strokeCap = Paint.Cap.ROUND
            color = Color.rgb(255, 196, 0)
        }
        for ((from, to) in BONES) {
            val a = frame.image[from]
            val b = frame.image[to]
            canvas.drawLine(a.x * height, a.y * height, b.x * height, b.y * height, line)
        }
        return bitmap
    }

    private fun stop(graph: AppGraph) {
        job?.cancel()
        job = null
        graph.poseStream.externalSource = false
    }
}
