package com.example.kbell.ui.camera

import android.util.Log
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import android.content.res.Configuration
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.kbell.device.PoseLandmarkerSource
import com.example.kbell.device.PoseStream
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

private const val TAG = "CameraPosePreview"

/** Waits for a [ListenableFuture] without blocking the main thread. */
private suspend fun <T> ListenableFuture<T>.await(): T = suspendCancellableCoroutine { cont ->
    addListener(
        {
            try {
                cont.resume(get())
            } catch (e: Exception) {
                cont.resumeWithException(e)
            }
        },
        Executor { it.run() },
    )
    cont.invokeOnCancellation { cancel(false) }
}

/**
 * Live camera preview that feeds every frame to the pose landmarker and publishes the
 * results to [stream]. If the GPU delegate fails, the landmarker is restarted on the CPU.
 */
@Composable
fun CameraPosePreview(
    stream: PoseStream,
    model: PoseLandmarkerSource.Model,
    frontCamera: Boolean,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val appContext = context.applicationContext
    val lifecycleOwner = LocalLifecycleOwner.current
    val source = remember(stream) {
        PoseLandmarkerSource(
            onFrame = stream::push,
            onError = stream::reportError,
            frameSink = { stream.frameSink },
            externalSource = { stream.externalSource },
        )
    }
    val previewView = remember {
        PreviewView(context).apply {
            scaleType = PreviewView.ScaleType.FILL_CENTER
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
        }
    }
    val analysisExecutor = remember { Executors.newSingleThreadExecutor() }
    val imageAnalysis = remember {
        ImageAnalysis.Builder()
            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
            .build()
    }
    val preview = remember { Preview.Builder().build().also { it.setSurfaceProvider(previewView.surfaceProvider) } }
    val orientation = LocalConfiguration.current.orientation

    // The frames must turn with the screen; without it the person lies sideways once the phone is turned.
    LaunchedEffect(orientation) {
        val rotation = context.display?.rotation ?: return@LaunchedEffect
        preview.targetRotation = rotation
        imageAnalysis.targetRotation = rotation
    }
    var provider by remember { mutableStateOf<ProcessCameraProvider?>(null) }
    var tryGpu by remember { mutableStateOf(true) }

    // Errors belong to the screen that raised them; this one starts without the old ones.
    LaunchedEffect(Unit) { stream.clearError() }

    LaunchedEffect(model, tryGpu) {
        try {
            source.start(appContext, model, tryGpu = tryGpu)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Cannot start the pose landmarker", e)
            stream.reportError("Не удалось загрузить распознавание позы")
        }
    }

    // A runtime error on the GPU is retried once on the CPU.
    val lastError by stream.lastError.collectAsState()
    LaunchedEffect(lastError) {
        if (lastError != null && tryGpu && source.onGpu) {
            stream.clearError()
            tryGpu = false
        }
    }

    LaunchedEffect(Unit) {
        // Publish the recognition rate for the debug overlay.
        while (true) {
            stream.fps = source.fps
            delay(1_000)
        }
    }

    LaunchedEffect(Unit) {
        provider = try {
            ProcessCameraProvider.getInstance(context).await()
        } catch (e: Exception) {
            Log.e(TAG, "Camera provider is not available", e)
            stream.reportError("Камера недоступна")
            null
        }
    }

    LaunchedEffect(provider, frontCamera) {
        val cameraProvider = provider ?: return@LaunchedEffect
        imageAnalysis.clearAnalyzer()
        imageAnalysis.setAnalyzer(analysisExecutor, ImageAnalysis.Analyzer { proxy -> source.analyze(proxy) })
        val selector = if (frontCamera) CameraSelector.DEFAULT_FRONT_CAMERA else CameraSelector.DEFAULT_BACK_CAMERA
        try {
            cameraProvider.unbindAll()
            cameraProvider.bindToLifecycle(lifecycleOwner, selector, preview, imageAnalysis)
        } catch (e: Exception) {
            Log.e(TAG, "Cannot bind the camera", e)
            stream.reportError("Не удалось включить камеру")
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            imageAnalysis.clearAnalyzer()
            analysisExecutor.shutdown()
            source.stop()
            // Only what this screen bound. While it fades out, the screen that replaces it, as the
            // next exercise of a set does, has usually bound the camera already; unbinding everything
            // here left that screen with a black preview and no frames.
            provider?.unbind(preview, imageAnalysis)
        }
    }

    AndroidView(factory = { previewView }, modifier = modifier.fillMaxSize())
}
