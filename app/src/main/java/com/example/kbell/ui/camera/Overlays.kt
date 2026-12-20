package com.example.kbell.ui.camera

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.net.Uri
import android.os.SystemClock
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.kbell.core.pose.FrameProjection
import com.example.kbell.core.pose.Framing
import com.example.kbell.core.pose.FramingCheck
import com.example.kbell.core.pose.PoseFrame
import com.example.kbell.core.pose.Pt
import com.example.kbell.device.PoseLandmarkerSource
import com.example.kbell.device.PoseStream
import kotlinx.coroutines.delay

private val JOINT_COLOR = Color(0xFFF2B134)
private val OUTLINE_COLOR = Color.Black.copy(alpha = 0.45f)

private val KEY_JOINTS = intArrayOf(
    PoseFrame.LEFT_SHOULDER, PoseFrame.RIGHT_SHOULDER,
    PoseFrame.LEFT_ELBOW, PoseFrame.RIGHT_ELBOW,
    PoseFrame.LEFT_WRIST, PoseFrame.RIGHT_WRIST,
    PoseFrame.LEFT_HIP, PoseFrame.RIGHT_HIP,
    PoseFrame.LEFT_KNEE, PoseFrame.RIGHT_KNEE,
    PoseFrame.LEFT_ANKLE, PoseFrame.RIGHT_ANKLE,
)

/** Draws the detected skeleton on top of the camera preview. */
@Composable
fun SkeletonOverlay(stream: PoseStream, mirrored: Boolean, modifier: Modifier = Modifier) {
    val frame by stream.frames.collectAsState(initial = null)
    Canvas(modifier = Modifier.fillMaxSize().then(modifier)) {
        val f = frame ?: return@Canvas
        if (f.isEmpty || f.imageWidth == 0 || f.imageHeight == 0) return@Canvas

        // Same scaling as the preview's FILL_CENTER, so the skeleton sits on the body.
        val projection = FrameProjection(f.imageWidth.toFloat(), f.imageHeight.toFloat(), size.width, size.height)
        fun point(i: Int): Offset {
            val p = f.image[i]
            return Offset(projection.x(p, mirrored), projection.y(p))
        }

        val outline = 7.dp.toPx()
        val line = 3.5.dp.toPx()
        for ((a, b) in PoseFrame.CONNECTIONS) {
            val from = point(a)
            val to = point(b)
            drawLine(OUTLINE_COLOR, from, to, strokeWidth = outline, cap = StrokeCap.Round)
            drawLine(Color.White, from, to, strokeWidth = line, cap = StrokeCap.Round)
        }
        for (i in KEY_JOINTS) {
            val centre = point(i)
            drawCircle(OUTLINE_COLOR, radius = 8.dp.toPx(), center = centre)
            drawCircle(JOINT_COLOR, radius = 5.5.dp.toPx(), center = centre)
        }
    }
}

/** Share of the frame that stays free around the zone: of its width on each side, of its height above and below. */
private const val ZONE_SIDE = 0.30f
private const val ZONE_MARGIN = 0.08f
private const val DEFAULT_FRAME_WIDTH = 480f
private const val DEFAULT_FRAME_HEIGHT = 640f

/** Dashed zone showing where the whole body should be, coloured by how well it fits. */
@Composable
fun PlacementGuide(framing: Framing, stream: PoseStream, modifier: Modifier = Modifier) {
    val frame by stream.frames.collectAsState(initial = null)
    Canvas(modifier = Modifier.fillMaxSize().then(modifier)) {
        // The zone is a part of the camera frame, so it is cropped like the frame itself. Until the
        // camera has delivered a frame, the upright 4:3 frame it gives by default is assumed.
        val width = frame?.imageWidth?.takeIf { it > 0 }?.toFloat() ?: DEFAULT_FRAME_WIDTH
        val height = frame?.imageHeight?.takeIf { it > 0 }?.toFloat() ?: DEFAULT_FRAME_HEIGHT
        val projection = FrameProjection(width, height, size.width, size.height)
        val left = projection.x(Pt(width / height * ZONE_SIDE, 0f, 0f))
        val right = projection.x(Pt(width / height * (1f - ZONE_SIDE), 0f, 0f))
        val top = projection.y(Pt(0f, ZONE_MARGIN, 0f))
        val bottom = projection.y(Pt(0f, 1f - ZONE_MARGIN, 0f))
        val color = when (framing) {
            Framing.OK -> Color(0xFF4CAF50)
            Framing.PARTLY_OUT -> Color(0xFFFFC107)
            Framing.NO_PERSON, Framing.TOO_FAR -> Color.White
        }
        val stroke = Stroke(
            width = 2.dp.toPx(),
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(14.dp.toPx(), 10.dp.toPx())),
        )
        drawRoundRect(
            color = color.copy(alpha = 0.75f),
            topLeft = Offset(left, top),
            size = Size(right - left, bottom - top),
            cornerRadius = CornerRadius(24.dp.toPx()),
            style = stroke,
        )
    }
}

fun hasCameraPermission(context: Context): Boolean =
    context.checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED

/** How well the person fits the frame, polled a few times a second while they get ready. */
@Composable
fun rememberFraming(stream: PoseStream): State<Framing> = produceState(initialValue = Framing.NO_PERSON) {
    while (true) {
        val frame = stream.latest
        val fresh = frame != null && SystemClock.elapsedRealtime() - frame.timestampMs < FRESH_FRAME_MS
        value = if (fresh) FramingCheck.evaluate(frame) else Framing.NO_PERSON
        delay(500)
    }
}

fun framingTitle(framing: Framing): String = when (framing) {
    Framing.NO_PERSON -> "Встаньте в кадр"
    Framing.PARTLY_OUT -> "Часть тела не в кадре"
    Framing.TOO_FAR -> "Вы слишком далеко"
    Framing.OK -> "Всё в кадре, можно начинать"
}

fun framingHint(framing: Framing): String = when (framing) {
    Framing.NO_PERSON -> "Поставьте телефон на пол в 2–3 метрах так, чтобы было видно всё тело. " +
        "Встаньте боком или вполоборота к камере."
    Framing.PARTLY_OUT -> "Отойдите немного дальше: голова, руки и ноги должны быть внутри пунктирной зоны."
    Framing.TOO_FAR -> "Подойдите ближе: тело должно занимать большую часть кадра, иначе точки будут неточными."
    Framing.OK -> "Возьмите гирю в руки."
}

/** Card of a panel under a camera preview. */
@Composable
fun PanelCard(content: @Composable ColumnScope.() -> Unit) {
    Card(
        modifier = Modifier
            .padding(start = 16.dp, top = 12.dp, end = 16.dp)
            .fillMaxWidth(),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            content()
        }
    }
}

/** Panel of a camera screen: how well the person fits, the errors and what comes next. */
@Composable
fun FramingCard(
    framing: Framing,
    error: String?,
    /** Title once the whole body is in the frame; the default goes with a button that starts. */
    readyTitle: String = framingTitle(Framing.OK),
    content: @Composable ColumnScope.() -> Unit,
) = PanelCard {
    Text(if (framing == Framing.OK) readyTitle else framingTitle(framing), style = MaterialTheme.typography.titleMedium)
    Text(framingHint(framing), style = MaterialTheme.typography.bodyMedium)
    if (error != null) {
        Text(error, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
    }
    content()
}

/** Main button of a camera screen: enabled once the whole body is in the frame. */
@Composable
fun StartButton(framing: Framing, label: String, onStart: () -> Unit) {
    Button(
        onClick = onStart,
        enabled = framing == Framing.OK,
        modifier = Modifier
            .fillMaxWidth()
            .height(52.dp),
    ) {
        Text(label)
    }
    if (framing != Framing.OK) {
        // The framing check can be wrong, for example when the bell hides a hand.
        TextButton(onClick = onStart, modifier = Modifier.fillMaxWidth()) {
            Text("$label без проверки кадра")
        }
    }
}

private const val FRESH_FRAME_MS = 1_500L

/**
 * A camera screen with its explanations in the [panel] and its main buttons in the [action].
 * Upright, the preview keeps the whole width and gives up the height the panel and the action
 * need under it, so nothing of the frame hides behind them. Wide, the panel stands beside the
 * preview, the action stays pinned to the bottom of the screen while the panel scrolls above it,
 * and the preview keeps the 4:3 shape of the camera frame. While the panel is empty the preview
 * takes the whole screen. [content] is drawn over the preview.
 */
@Composable
fun CameraPanelScreen(
    stream: PoseStream,
    model: PoseLandmarkerSource.Model,
    frontCamera: Boolean,
    showSkeleton: Boolean,
    modifier: Modifier = Modifier,
    panel: @Composable () -> Unit = {},
    action: @Composable () -> Unit = {},
    content: @Composable BoxScope.() -> Unit = {},
) {
    val camera: @Composable (Modifier) -> Unit = { cameraModifier ->
        CameraStage(
            stream = stream,
            model = model,
            frontCamera = frontCamera,
            showSkeleton = showSkeleton,
            modifier = cameraModifier,
            content = content,
        )
    }

    if (LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE) {
        Row(modifier.fillMaxSize().safeDrawingPadding()) {
            Box(
                Modifier
                    .weight(1f)
                    .fillMaxHeight(),
                contentAlignment = Alignment.Center,
            ) {
                // The preview keeps the 4:3 shape of the camera frame, so the whole frame stays visible.
                Box(
                    Modifier
                        .fillMaxHeight()
                        .aspectRatio(4f / 3f),
                ) {
                    camera(Modifier)
                }
            }
            Column(
                Modifier
                    .width(WIDE_PANEL_WIDTH)
                    .fillMaxHeight(),
            ) {
                Box(
                    Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState()),
                ) {
                    panel()
                }
                Spacer(Modifier.height(8.dp))
                ActionArea(action)
            }
        }
    } else {
        Column(modifier.fillMaxSize()) {
            Box(
                Modifier
                    .weight(1f)
                    .fillMaxWidth(),
            ) {
                camera(Modifier)
            }
            Column(
                Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .animateContentSize(),
            ) {
                Box(Modifier.padding(bottom = 12.dp)) { panel() }
                ActionArea(action)
            }
        }
    }
}

/** The main buttons of a camera screen and the free space around them. */
@Composable
private fun ActionArea(action: @Composable () -> Unit) {
    Column(
        Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        action()
    }
}

/** Width of the panel that stands beside the preview while the screen is wide. */
private val WIDE_PANEL_WIDTH = 320.dp

/**
 * Camera preview with the skeleton overlay, wrapped in the camera permission flow.
 * [content] is drawn on top once the camera works.
 */
@Composable
fun CameraStage(
    stream: PoseStream,
    model: PoseLandmarkerSource.Model,
    frontCamera: Boolean,
    showSkeleton: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit = {},
) {
    val context = LocalContext.current
    var hasPermission by remember { mutableStateOf(hasCameraPermission(context)) }
    var deniedOnce by remember { mutableStateOf(false) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        hasPermission = granted
        deniedOnce = !granted
    }

    Box(modifier = Modifier.fillMaxSize().then(modifier)) {
        if (hasPermission) {
            CameraPosePreview(stream = stream, model = model, frontCamera = frontCamera)
            if (showSkeleton) SkeletonOverlay(stream = stream, mirrored = frontCamera)
            content()
        } else {
            Column(
                modifier = Modifier.fillMaxSize().padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Text(
                    text = "Приложению нужна камера, чтобы видеть движения и считать повторения. " +
                        "Тренировка обрабатывается на телефоне и никуда не отправляется. В облако уходят " +
                        "только кадры упражнения, которое вы сами показываете, чтобы научить приложение.",
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(16.dp))
                Button(onClick = { launcher.launch(Manifest.permission.CAMERA) }) {
                    Text("Разрешить камеру")
                }
                if (deniedOnce) {
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(onClick = { context.openAppSettings() }) {
                        Text("Открыть настройки приложения")
                    }
                }
            }
        }
    }
}

private fun Context.openAppSettings() {
    val intent = Intent(
        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
        Uri.fromParts("package", packageName, null),
    ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    try {
        startActivity(intent)
    } catch (e: Exception) {
        // No settings app on this device: nothing to open.
    }
}
