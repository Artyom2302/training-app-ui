package com.example.kbell.ui.workout

import android.content.res.Configuration
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.kbell.core.counting.RepSetConfig
import com.example.kbell.core.counting.SessionPhase
import com.example.kbell.core.counting.SessionSnapshot
import com.example.kbell.core.model.BodySide
import com.example.kbell.core.model.CountingMode
import com.example.kbell.core.model.Ru
import com.example.kbell.core.model.SetKind
import com.example.kbell.core.model.SetRating
import com.example.kbell.core.model.SideRole
import com.example.kbell.core.pose.TrackingHint
import com.example.kbell.data.AppSettings
import com.example.kbell.ui.Caption
import com.example.kbell.ui.appGraph
import com.example.kbell.ui.camera.CameraPanelScreen
import com.example.kbell.ui.camera.FramingCard
import com.example.kbell.ui.camera.PanelCard
import com.example.kbell.ui.camera.PlacementGuide
import com.example.kbell.workout.RecordedSet

@Composable
fun WorkoutScreen(
    onAnotherExercise: () -> Unit,
    onNextExercise: () -> Unit,
    onWorkoutSaved: (workoutId: Long) -> Unit,
    onDiscard: () -> Unit,
    onTeach: () -> Unit = {},
) {
    val graph = appGraph()
    val vm: WorkoutViewModel = viewModel(factory = graph.viewModelFactory)
    val state by vm.ui.collectAsStateWithLifecycle()
    val settings by graph.settings.settings.collectAsStateWithLifecycle(initialValue = AppSettings())
    val view = LocalView.current

    // The person is away from the phone: the screen must not turn off mid-set.
    DisposableEffect(Unit) {
        val previous = view.keepScreenOn
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = previous }
    }

    val framing = state.framing
    val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    val snapshot = state.snapshot
    val runningButtons: @Composable (SessionSnapshot) -> Unit = { current ->
        RunningButtons(
            state = state,
            snapshot = current,
            onFinish = vm::finishExercise,
            onSkipRest = vm::skipRest,
        )
    }

    fun leaveExercise() {
        vm.commitToWorkout()
        onAnotherExercise()
    }

    /**
     * The exercise is over and the next one of the chosen set starts. With [aloud] it follows by
     * itself: the workout screen then speaks its name, as nobody is at the phone to read it.
     */
    fun nextExercise(aloud: Boolean = false) {
        vm.commitToWorkout()
        graph.session.advance(spoken = aloud)
        onNextExercise()
    }

    /** [byItself]: the last exercise of the set ended without a touch, so the end of the workout is told. */
    fun finishWorkout(byItself: Boolean = false) {
        vm.finishWorkout { workoutId ->
            if (workoutId == null) {
                onDiscard()
            } else {
                if (byItself) graph.voice.speak("Тренировка завершена", flush = true)
                onWorkoutSaved(workoutId)
            }
        }
    }

    // An exercise that ended by itself takes the workout on without a touch: to the next exercise
    // of the set or, after the last one, to the workout as saved.
    LaunchedEffect(state.autoOver) {
        if (state.autoOver) {
            if (state.next != null) {
                nextExercise(aloud = true)
            } else if (state.inSet) {
                finishWorkout(byItself = true)
            }
        }
    }

    BackHandler(enabled = state.stage == WorkoutViewModel.Stage.DETECTING) { leaveExercise() }
    BackHandler(enabled = state.stage == WorkoutViewModel.Stage.RUNNING) { vm.finishExercise() }
    // At the results, "back" does what the main button does: the next exercise of the set, or the list.
    BackHandler(enabled = state.stage == WorkoutViewModel.Stage.FINISH) {
        if (state.next != null) nextExercise() else leaveExercise()
    }

    Box(Modifier.fillMaxSize()) {
        CameraPanelScreen(
            stream = graph.poseStream,
            model = settings.model,
            frontCamera = settings.frontCamera,
            showSkeleton = settings.showSkeleton,
            panel = {
                when (state.stage) {
                    WorkoutViewModel.Stage.PREP -> FramingCard(
                        framing = framing,
                        error = state.error,
                        readyTitle = "Всё в кадре — начинаем",
                    ) {
                        Text(
                            listOfNotNull(state.setProgress, state.exerciseName, state.weightKg.takeIf { it > 0 }?.let { "$it кг" })
                                .joinToString(" · "),
                            style = MaterialTheme.typography.titleSmall,
                        )
                        Text(state.description, style = MaterialTheme.typography.bodySmall)
                        // The rounds of a one-sided exercise take turns: this is the last moment to choose where to begin.
                        if (state.unilateral && state.mode == CountingMode.TIME) {
                            state.nextSide?.let { side ->
                                // For a side plank the side is the one the body rests on, and the button says so.
                                val what = if (state.sideRole == SideRole.SUPPORT) "опора" else "сторона"
                                OutlinedButton(onClick = vm::toggleNextSide, modifier = Modifier.fillMaxWidth()) {
                                    Text("Первая $what: ${side.label}")
                                }
                            }
                        }
                        Text(
                            "Начнётся само, как только вы встанете в кадр целиком: отсчёт три секунды — " +
                                (if (state.mode == CountingMode.TIME) "и первый круг." else "и счёт."),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    WorkoutViewModel.Stage.DETECTING -> DetectingPanel(
                        state = state,
                        onChoose = vm::chooseCandidate,
                        onPickManually = ::leaveExercise,
                        onTeach = onTeach,
                    )

                    // Wide, the status and the buttons stand beside the preview, so that nothing covers the person.
                    WorkoutViewModel.Stage.RUNNING ->
                        if (landscape && snapshot != null) RunningPanel(state, snapshot) { vm.rate(state.sets.lastIndex, it) } else Unit

                    else -> Unit
                }
            },
            action = {
                when (state.stage) {
                    // For a frame the check never accepts, for example when the bell hides a hand.
                    WorkoutViewModel.Stage.PREP ->
                        OutlinedButton(onClick = vm::startCountdown, modifier = Modifier.fillMaxWidth().height(52.dp)) {
                            Text("Начать вручную")
                        }

                    WorkoutViewModel.Stage.RUNNING ->
                        if (landscape && snapshot != null) runningButtons(snapshot) else Unit

                    else -> Unit
                }
            },
        ) {
            when (state.stage) {
                WorkoutViewModel.Stage.PREP -> PlacementGuide(framing, graph.poseStream)

                WorkoutViewModel.Stage.COUNTDOWN -> CountdownOverlay(state.countdown)

                WorkoutViewModel.Stage.DETECTING -> DetectingStatus(state)

                WorkoutViewModel.Stage.RUNNING -> snapshot?.let {
                    RunningOverlay(
                        state = state,
                        snapshot = it,
                        wide = landscape,
                        onRate = { rating -> vm.rate(state.sets.lastIndex, rating) },
                        buttons = { runningButtons(it) },
                    )
                }

                WorkoutViewModel.Stage.FINISH -> Unit
            }
        }

        // Over the whole screen, not only over the preview: the person has stepped away by now.
        if (state.stage == WorkoutViewModel.Stage.FINISH) {
            FinishSheet(
                state = state,
                next = state.next,
                onRate = vm::rate,
                onRateAll = vm::rateAll,
                onNote = vm::setDebugNote,
                onNext = ::nextExercise,
                onSkipNext = vm::skipNext,
                onAnother = ::leaveExercise,
                onFinishWorkout = ::finishWorkout,
            )
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Getting into the frame
// ---------------------------------------------------------------------------------------------

@Composable
private fun BoxScope.CountdownOverlay(secondsLeft: Int) {
    Column(
        modifier = Modifier.align(Alignment.Center),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            "$secondsLeft",
            style = MaterialTheme.typography.displayLarge,
            color = Color.White,
            textAlign = TextAlign.Center,
        )
        Caption("Приготовьтесь", align = TextAlign.Center)
    }
}

// ---------------------------------------------------------------------------------------------
// Recognising an exercise that was not chosen
// ---------------------------------------------------------------------------------------------

@Composable
private fun BoxScope.DetectingStatus(state: WorkoutViewModel.UiState) {
    Column(
        modifier = Modifier
            .align(Alignment.TopStart)
            .statusBarsPadding()
            .padding(12.dp)
            .fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Caption("Определение упражнения")
            state.weightKg.takeIf { it > 0 }?.let { Caption("$it кг") }
        }
        if (!state.personVisible) Caption("Человека нет в кадре")
        state.error?.let { message ->
            Text(message, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        }
    }

    if (state.candidates.isEmpty()) {
        Column(
            modifier = Modifier
                .align(Alignment.Center)
                .padding(horizontal = 24.dp)
                .fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (state.detectionNote != null) {
                Text(
                    state.detectionNote,
                    style = MaterialTheme.typography.titleLarge,
                    color = Color.White,
                    textAlign = TextAlign.Center,
                )
            } else {
                Text(
                    "Покажите упражнение",
                    style = MaterialTheme.typography.headlineMedium,
                    color = Color.White,
                    textAlign = TextAlign.Center,
                )
                Caption("Начните выполнять — узнаю по первым повторениям", align = TextAlign.Center)
            }
        }
    }
}

/** What the movement looks like, and the ways out when it does not; shown under the preview. */
@Composable
private fun DetectingPanel(
    state: WorkoutViewModel.UiState,
    onChoose: (exerciseId: Long) -> Unit,
    onPickManually: () -> Unit,
    onTeach: () -> Unit,
) = PanelCard {
    if (state.candidates.isNotEmpty()) {
        Text("Похоже на:", style = MaterialTheme.typography.titleMedium)
        state.candidates.forEach { exercise ->
            Button(
                onClick = { onChoose(exercise.id) },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(56.dp),
            ) {
                Text(exercise.name, style = MaterialTheme.typography.titleMedium)
            }
        }
    }
    // A movement nobody has shown yet is taught by showing a clip of it.
    if (state.detectionNote != null) {
        OutlinedButton(onClick = onTeach, modifier = Modifier.fillMaxWidth()) {
            Text("Показать образец на камеру")
        }
    }
    OutlinedButton(onClick = onPickManually, modifier = Modifier.fillMaxWidth()) {
        Text("Выбрать из списка")
    }
}

// ---------------------------------------------------------------------------------------------
// Counting
// ---------------------------------------------------------------------------------------------

@Composable
private fun BoxScope.RunningOverlay(
    state: WorkoutViewModel.UiState,
    snapshot: SessionSnapshot,
    wide: Boolean,
    onRate: (SetRating) -> Unit,
    buttons: @Composable () -> Unit,
) {
    Column(
        modifier = Modifier
            .align(Alignment.TopStart)
            .statusBarsPadding()
            .padding(12.dp)
            .fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Caption(state.exerciseName)
            // Nothing is said of a bell for an exercise that goes without one.
            state.weightKg.takeIf { it > 0 }?.let { Caption("$it кг") }
        }
        state.lastSpoken?.let { Caption("Сказано: $it") }
        // Once the hint says why the counter sees nothing, the plain line would only repeat it.
        if (!state.personVisible && state.trackingHint == null) Caption("Человека нет в кадре")
        state.error?.let { message ->
            Text(message, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        }
    }

    // Wide, the status and the buttons stand in the panel beside the preview.
    if (wide) return

    Column(
        modifier = Modifier
            .align(Alignment.Center)
            .padding(12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            bigText(state, snapshot),
            style = MaterialTheme.typography.displayLarge,
            color = Color.White,
            textAlign = TextAlign.Center,
        )
        Caption(subText(state, snapshot), align = TextAlign.Center)
        // Under the count, where the person looks for it: why it stands still.
        TrackingNotice(state.trackingHint, overCamera = true)
        pauseWarning(snapshot)?.let { Caption(it, align = TextAlign.Center) }
        endingWarning(snapshot)?.let { Caption(it, align = TextAlign.Center) }

        if (asksRating(state, snapshot)) {
            Spacer(Modifier.height(8.dp))
            Text("Как было?", color = Color.White, style = MaterialTheme.typography.titleMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SetRating.entries.forEach { rating ->
                    FilterChip(
                        selected = false,
                        onClick = { onRate(rating) },
                        label = { Text(rating.label) },
                    )
                }
            }
        }
    }

    Column(
        modifier = Modifier
            .align(Alignment.BottomStart)
            .navigationBarsPadding()
            .padding(12.dp)
            .fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        state.debug?.let { Caption(debugText(it)) }
        buttons()
    }
}

private fun asksRating(state: WorkoutViewModel.UiState, snapshot: SessionSnapshot): Boolean =
    state.mode != CountingMode.TIME &&
        snapshot.phase == SessionPhase.RESTING &&
        state.sets.lastOrNull()?.rating == null

/** The count or the time left and what is going on, in the panel beside the preview. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RunningPanel(
    state: WorkoutViewModel.UiState,
    snapshot: SessionSnapshot,
    onRate: (SetRating) -> Unit,
) = PanelCard {
    Text(
        bigText(state, snapshot),
        style = MaterialTheme.typography.displayLarge,
        textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth(),
    )
    Text(
        subText(state, snapshot),
        style = MaterialTheme.typography.titleSmall,
        textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth(),
    )

    TrackingNotice(state.trackingHint, overCamera = false)

    pauseWarning(snapshot)?.let {
        Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
    }
    endingWarning(snapshot)?.let {
        Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
    }

    if (asksRating(state, snapshot)) {
        Text("Как было?", style = MaterialTheme.typography.titleSmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SetRating.entries.forEach { rating ->
                FilterChip(
                    selected = false,
                    onClick = { onRate(rating) },
                    label = { Text(rating.label) },
                )
            }
        }
    }

    state.debug?.let { Text(debugText(it), style = MaterialTheme.typography.bodySmall) }
}

/**
 * Why the counter sees nothing, and the way back into the frame. Over the camera it stands on a
 * dark panel of its own, to be read from a couple of steps away; in the panel beside the preview
 * it is two lines among the others. It opens and closes smoothly, so the count it stands under
 * moves instead of jumping.
 */
@Composable
private fun TrackingNotice(hint: TrackingHint?, overCamera: Boolean) {
    // While the notice closes, the hint that has just gone away is still drawn.
    val last = remember { mutableStateOf(hint) }
    LaunchedEffect(hint) { if (hint != null) last.value = hint }
    AnimatedVisibility(
        visible = hint != null,
        enter = fadeIn() + expandVertically(),
        exit = fadeOut() + shrinkVertically(),
    ) {
        val shown = last.value ?: return@AnimatedVisibility
        if (overCamera) {
            Surface(
                modifier = Modifier
                    .padding(horizontal = 24.dp)
                    .widthIn(max = 360.dp),
                color = Color.Black.copy(alpha = 0.72f),
                contentColor = Color.White,
                shape = RoundedCornerShape(12.dp),
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        shown.title,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.primary,
                        textAlign = TextAlign.Center,
                    )
                    Text(shown.advice, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
                }
            }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(shown.title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                Text(shown.advice, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

/** Buttons that steer the exercise while it is counted. */
@Composable
private fun RunningButtons(
    state: WorkoutViewModel.UiState,
    snapshot: SessionSnapshot,
    onFinish: () -> Unit,
    onSkipRest: () -> Unit,
) {
    val timed = state.mode == CountingMode.TIME

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (timed && snapshot.phase == SessionPhase.RESTING) {
            OutlinedButton(onClick = onSkipRest, modifier = Modifier.fillMaxWidth()) {
                Text("Пропустить отдых")
            }
        }

        if (snapshot.phase == SessionPhase.DONE) {
            Button(onClick = onFinish, modifier = Modifier.fillMaxWidth().height(52.dp)) {
                Text("Готово")
            }
        } else {
            OutlinedButton(onClick = onFinish, modifier = Modifier.fillMaxWidth()) {
                Text("Завершить упражнение")
            }
        }
    }
}

private fun secondsLeft(milliseconds: Long): Int = ((milliseconds + 999) / 1000).toInt()

/** How long before a silence closes the set its countdown appears on the screen. */
private const val PAUSE_WARNING_MS = 5_000L

/** The set is about to be closed for silence: shown so that the switch to rest does not come as a surprise. */
private fun pauseWarning(snapshot: SessionSnapshot): String? {
    val left = snapshot.pauseRemainingMs
    if (snapshot.phase != SessionPhase.ACTIVE || left <= 0L || left > PAUSE_WARNING_MS) return null
    return "До конца подхода ${Ru.seconds(secondsLeft(left))}"
}

/** The exercise is about to end by itself for want of a new set: the last chance to start one. */
private fun endingWarning(snapshot: SessionSnapshot): String? {
    val left = snapshot.finishRemainingMs
    if (left <= 0L || left > RepSetConfig.ENDING_WARNING_MS) return null
    return "До конца упражнения ${Ru.seconds(secondsLeft(left))} — начните подход, чтобы продолжить"
}

/** The side of the set or round as the exercise means it: «левая сторона», or «опора на левую сторону». */
private fun sideLabel(state: WorkoutViewModel.UiState, side: BodySide?): String =
    side?.let { " · ${state.sideRole.labelOf(it)}" } ?: ""

private fun bigText(state: WorkoutViewModel.UiState, snapshot: SessionSnapshot): String =
    when (snapshot.phase) {
        SessionPhase.WAITING, SessionPhase.ACTIVE -> "${snapshot.repsInSet}"
        SessionPhase.RESTING -> "${secondsLeft(snapshot.restRemainingMs)}"
        SessionPhase.READY -> "Готовы?"
        SessionPhase.COUNTDOWN -> "${snapshot.countdownSecondsLeft}"
        SessionPhase.WORK -> "${secondsLeft(snapshot.workRemainingMs)}"
        SessionPhase.DONE -> "${snapshot.totalReps}"
    }

private fun subText(state: WorkoutViewModel.UiState, snapshot: SessionSnapshot): String =
    when (snapshot.phase) {
        SessionPhase.WAITING -> "Начинайте — считаю повторения"

        SessionPhase.ACTIVE ->
            "Подход ${snapshot.setNumber} · всего ${Ru.reps(snapshot.totalReps)}${sideLabel(state, snapshot.side)}"

        SessionPhase.RESTING ->
            if (state.mode == CountingMode.TIME) {
                "Отдых · следующий круг начнётся сам"
            } else {
                "Подход ${snapshot.setNumber} завершён: ${Ru.reps(snapshot.repsInSet)}${sideLabel(state, snapshot.side)}. Отдых"
            }

        SessionPhase.READY -> "Приготовьтесь"

        SessionPhase.COUNTDOWN -> "Приготовьтесь · круг ${snapshot.round}${sideLabel(state, snapshot.side)}"

        SessionPhase.WORK -> {
            val of = if (snapshot.roundsTotal > 0) " из ${snapshot.roundsTotal}" else ""
            "Круг ${snapshot.round}$of${sideLabel(state, snapshot.side)} · ${Ru.reps(snapshot.repsInSet)}"
        }

        SessionPhase.DONE ->
            if (state.mode == CountingMode.TIME) "Все круги выполнены" else "Упражнение завершено"
    }

private fun debugText(info: WorkoutViewModel.DebugInfo): String =
    "${info.signal}: ${info.value} · пороги ${info.thresholds} · ${info.fps} кадров/с\n${info.raw}"

// ---------------------------------------------------------------------------------------------
// Results of the exercise
// ---------------------------------------------------------------------------------------------

@Composable
private fun FinishSheet(
    state: WorkoutViewModel.UiState,
    /** The exercise of the chosen set that starts next; null when this was the last one or there was no set. */
    next: WorkoutViewModel.NextExercise?,
    onRate: (Int, SetRating?) -> Unit,
    onRateAll: (SetRating) -> Unit,
    onNote: (String) -> Unit,
    onNext: () -> Unit,
    onSkipNext: () -> Unit,
    onAnother: () -> Unit,
    onFinishWorkout: () -> Unit,
) {
    // Wide, the screen is short: the results and the buttons stand side by side, so the buttons
    // stay in view next to the note.
    val wide = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.75f)),
        contentAlignment = Alignment.Center,
    ) {
        Card(
            modifier = Modifier
                .safeDrawingPadding()
                .padding(16.dp)
                // Tall, the screen is larger than a form should be.
                .widthIn(max = if (wide) 720.dp else 560.dp)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
        ) {
            val results: @Composable ColumnScope.() -> Unit = {
                Text("Упражнение завершено", style = MaterialTheme.typography.headlineSmall)
                Text(
                    listOf(state.exerciseName, state.weightKg.takeIf { it > 0 }?.let { "$it кг" } ?: "без гири")
                        .joinToString(" · "),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (state.sets.isEmpty()) {
                    Text("Повторений не засчитано.", style = MaterialTheme.typography.bodyMedium)
                } else {
                    // One touch for the whole exercise; a set that deserves its own rating is corrected below.
                    Text("Как было?", style = MaterialTheme.typography.titleSmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SetRating.entries.forEach { rating ->
                            FilterChip(
                                selected = state.sets.all { it.rating == rating },
                                onClick = { onRateAll(rating) },
                                label = { Text(rating.label) },
                            )
                        }
                    }
                }
                state.sets.forEachIndexed { index, set ->
                    FinishSetLine(state.sideRole, set, onRate = { rating -> onRate(index, rating) })
                }
                // The person's own account is the surest way to see a wrong count.
                if (state.debugRecording) {
                    OutlinedTextField(
                        value = state.debugNote,
                        onValueChange = onNote,
                        label = { Text("Заметка для отладки") },
                        placeholder = { Text("Сколько повторений вышло на самом деле и что было не так") },
                        minLines = 2,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
            val actions: @Composable ColumnScope.() -> Unit = {
                if (next != null) {
                    // The name may not fit one line, so the button grows instead of clipping it.
                    Button(
                        onClick = onNext,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 52.dp),
                    ) {
                        Text(
                            listOf("Следующее: ${next.exerciseName}", next.weightKg.takeIf { it > 0 }?.let { "$it кг" } ?: "")
                                .filter { it.isNotEmpty() }.joinToString(" · "),
                            textAlign = TextAlign.Center,
                        )
                    }
                    TextButton(onClick = onSkipNext, modifier = Modifier.fillMaxWidth()) {
                        Text("Пропустить ${next.exerciseName}", textAlign = TextAlign.Center)
                    }
                } else {
                    Button(
                        onClick = onAnother,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp),
                    ) {
                        Text(if (state.sets.isEmpty()) "Выбрать другое" else "Ещё упражнение")
                    }
                }
                if (state.sets.isNotEmpty()) {
                    // Disabled while the save runs: a second tap would finish the workout twice.
                    OutlinedButton(
                        onClick = onFinishWorkout,
                        enabled = !state.saving,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            when {
                                state.saving -> "Сохраняю…"
                                state.saveError != null -> "Повторить сохранение"
                                else -> "Завершить тренировку"
                            },
                        )
                    }
                    state.saveError?.let {
                        Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    }
                }
            }
            if (wide) {
                Row(Modifier.padding(20.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp), content = results)
                    Column(Modifier.width(224.dp), verticalArrangement = Arrangement.spacedBy(4.dp), content = actions)
                }
            } else {
                Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    results()
                    actions()
                }
            }
        }
    }
}

@Composable
private fun FinishSetLine(sideRole: SideRole, set: RecordedSet, onRate: (SetRating) -> Unit) {
    val value = if (set.kind == SetKind.TIMED) {
        "${set.durationMs / 1000} с"
    } else {
        Ru.reps(set.reps)
    }
    val side = set.side?.let { " · ${sideRole.shortOf(it)}" } ?: ""
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("Подход ${set.setNumber}$side: $value", style = MaterialTheme.typography.bodyLarge)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SetRating.entries.forEach { rating ->
        FilterChip(
            selected = set.rating == rating,
            onClick = { onRate(rating) },
            label = { Text(rating.label) },
        )
            }
        }
    }
}
