package com.example.kbell.device

import android.content.Context
import android.os.SystemClock
import android.util.Log
import androidx.camera.core.ImageProxy
import com.example.kbell.core.pose.PoseFrame
import com.example.kbell.core.pose.Pt
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.framework.image.MPImage
import com.google.mediapipe.tasks.components.containers.Landmark
import com.google.mediapipe.tasks.components.containers.NormalizedLandmark
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.core.Delegate
import com.google.mediapipe.tasks.core.ErrorListener
import com.google.mediapipe.tasks.core.OutputHandler
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.poselandmarker.PoseLandmarker
import com.google.mediapipe.tasks.vision.poselandmarker.PoseLandmarkerResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicLong

/**
 * Owns the MediaPipe pose landmarker and turns camera frames into [PoseFrame]s.
 *
 * [analyze] is called on the camera analyser thread and returns immediately; the result
 * arrives later on a MediaPipe thread through [onFrame]. Frames are sent at most every
 * [MIN_FRAME_INTERVAL_MS], which keeps the phone cool without making the count lag.
 */
class PoseLandmarkerSource(
    private val onFrame: (PoseFrame) -> Unit,
    /** Called with a message when the landmarker fails at runtime. */
    private val onError: (String) -> Unit,
    /** Receives every analysed frame while a clip is being recorded; null the rest of the time. */
    private val frameSink: () -> FrameSink? = { null },
    /** True while frames come from another source; the camera then keeps quiet. */
    private val externalSource: () -> Boolean = { false },
) {
    /** Models of the MediaPipe pose landmarker, all with the same person detector; the networks for the 33 points differ. */
    enum class Model(val assetPath: String, val label: String) {
        FULL("pose_landmarker_full.task", "Точная"),
        HEAVY("pose_landmarker_heavy.task", "Тяжёлая"),
        LITE("pose_landmarker_lite.task", "Быстрая"),
    }

    private var landmarker: PoseLandmarker? = null

    @Volatile
    private var gpuInUse = false

    @Volatile
    private var lastWidth = 0

    @Volatile
    private var lastHeight = 0

    private val lastSentMs = AtomicLong(0)

    /** Results per second, refreshed about once a second. */
    @Volatile
    var fps = 0f
        private set

    private val resultListener = OutputHandler.ResultListener<PoseLandmarkerResult, MPImage> { result, _ ->
        val ts = result.timestampMs()
        val poses = result.landmarks()
        val worlds = result.worldLandmarks()
        val w = lastWidth
        val h = lastHeight
        if (poses.isEmpty() || worlds.isEmpty()) {
            onFrame(PoseFrame.empty(ts, w, h))
        } else {
            val pose = poses[0]
            // A point without an estimate counts as seen.
            val visibility = pose.map { it.visibility().orElse(1f) }
            onFrame(PoseFrame(ts, toWorld(worlds[0]), toImage(pose, w, h), w, h, visibility))
        }
        countResult()
    }

    private val errorListener = ErrorListener { error ->
        Log.e(TAG, "Pose landmarker error", error)
        onError(error.message ?: "Ошибка распознавания позы")
    }

    /** True while the GPU delegate is in use, so a failure can be retried on the CPU. */
    val onGpu: Boolean get() = gpuInUse

    /**
     * Loads the model on a background thread, replacing any previous landmarker.
     * If the GPU delegate cannot be created, the CPU one is used instead.
     */
    suspend fun start(context: Context, model: Model, tryGpu: Boolean = true) = withContext(Dispatchers.IO) {
        stop()
        val appContext = context.applicationContext
        var delegate = if (tryGpu) Delegate.GPU else Delegate.CPU
        var created = create(appContext, model, delegate)
        if (created == null && delegate == Delegate.GPU) {
            Log.w(TAG, "GPU delegate is not available, falling back to the CPU")
            delegate = Delegate.CPU
            created = create(appContext, model, delegate)
        }
        checkNotNull(created) { "Распознавание позы не удалось запустить на этом устройстве" }
        gpuInUse = delegate == Delegate.GPU
        landmarker = created
        lastSentMs.set(0L)
        fps = 0f
        windowStartMs = 0L
        windowResults = 0
    }

    fun stop() {
        landmarker?.close()
        landmarker = null
        gpuInUse = false
    }

    val isRunning: Boolean get() = landmarker != null

    private fun create(context: Context, model: Model, delegate: Delegate): PoseLandmarker? = try {
        val base = BaseOptions.builder()
            .setModelAssetPath(model.assetPath)
            .setDelegate(delegate)
            .build()
        val options = PoseLandmarker.PoseLandmarkerOptions.builder()
            .setBaseOptions(base)
            .setRunningMode(RunningMode.LIVE_STREAM)
            .setNumPoses(1)
            .setMinPoseDetectionConfidence(0.5f)
            .setMinPosePresenceConfidence(0.5f)
            .setMinTrackingConfidence(0.5f)
            .setOutputSegmentationMasks(false)
            .setResultListener(resultListener)
            .setErrorListener(errorListener)
            .build()
        PoseLandmarker.createFromOptions(context, options)
    } catch (e: LinkageError) {
        // The MediaPipe native library is not shipped for this CPU architecture (x86_64 emulators).
        Log.e(TAG, "Pose landmarker native libraries failed to load with delegate $delegate", e)
        null
    } catch (e: Exception) {
        Log.e(TAG, "Failed to create the pose landmarker with delegate $delegate", e)
        null
    }

    /** Consumes the proxy in all cases. */
    fun analyze(proxy: ImageProxy) {
        val lm = landmarker
        val now = SystemClock.elapsedRealtime()
        if (lm == null || externalSource() || now - lastSentMs.get() < MIN_FRAME_INTERVAL_MS) {
            proxy.close()
            return
        }
        val bitmap = try {
            FrameBitmaps.toUprightBitmap(proxy)
        } finally {
            proxy.close()
        }
        if (bitmap == null) return

        lastWidth = bitmap.width
        lastHeight = bitmap.height
        lastSentMs.set(now)
        // The sink only reads the frame, so the landmarker can use it meanwhile.
        try {
            frameSink()?.onFrame(bitmap, now)
        } catch (e: Exception) {
            Log.w(TAG, "Saving a still failed", e)
        }
        try {
            lm.detectAsync(BitmapImageBuilder(bitmap).build(), now)
        } catch (e: Exception) {
            Log.e(TAG, "detectAsync failed", e)
        }
    }

    private var windowStartMs = 0L
    private var windowResults = 0

    /** Runs on the MediaPipe callback thread only. */
    private fun countResult() {
        val now = SystemClock.elapsedRealtime()
        if (windowStartMs == 0L) windowStartMs = now
        windowResults++
        val elapsed = now - windowStartMs
        if (elapsed >= 1000) {
            fps = windowResults * 1000f / elapsed
            windowStartMs = now
            windowResults = 0
        }
    }

    private fun toWorld(list: List<Landmark>) = list.map { Pt(it.x(), it.y(), it.z()) }

    /** Image landmarks are normalised by width; keep both axes in units of the image height. */
    private fun toImage(list: List<NormalizedLandmark>, w: Int, h: Int): List<Pt> {
        val aspect = if (h == 0) 1f else w.toFloat() / h
        return list.map { Pt(it.x() * aspect, it.y(), it.z()) }
    }

    companion object {
        private const val TAG = "PoseLandmarkerSource"
        private const val MIN_FRAME_INTERVAL_MS = 45L
    }
}
