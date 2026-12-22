package com.example.kbell.ui.teach

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.kbell.ai.ExerciseDraft
import com.example.kbell.core.model.CountingMode
import com.example.kbell.core.model.Muscle
import com.example.kbell.core.model.RepRule
import com.example.kbell.core.model.Ru
import com.example.kbell.core.model.SignalId
import com.example.kbell.core.model.Sides
import com.example.kbell.core.pose.Framing
import com.example.kbell.data.AppSettings
import com.example.kbell.ui.Caption
import com.example.kbell.ui.NumberChosen
import com.example.kbell.ui.Stepper
import com.example.kbell.ui.TARGET_REP_CHOICES
import com.example.kbell.ui.appGraph
import com.example.kbell.ui.camera.CameraPanelScreen
import com.example.kbell.ui.camera.FramingCard
import com.example.kbell.ui.camera.PanelCard
import com.example.kbell.ui.camera.PlacementGuide
import com.example.kbell.ui.camera.StartButton
import com.example.kbell.ui.camera.rememberFraming
import java.util.Locale

/**
 * Teaching the app an exercise it does not know: a short clip is recorded, analysed and what
 * came out of it is confirmed before it joins the library.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun TeachScreen(onBack: () -> Unit, onSaved: () -> Unit) {
    val graph = appGraph()
    val vm: TeachViewModel = viewModel(factory = graph.viewModelFactory)
    val state by vm.ui.collectAsStateWithLifecycle()
    val settings by graph.settings.settings.collectAsStateWithLifecycle(initialValue = AppSettings())
    val framing by rememberFraming(graph.poseStream)

    LaunchedEffect(state.stage) {
        if (state.stage == TeachViewModel.Stage.SAVED) onSaved()
    }
    // Both ways back do the same: a step back while there is one, otherwise out of the screen.
    fun back() {
        if (state.stage == TeachViewModel.Stage.ANALYSING || state.stage == TeachViewModel.Stage.CONFIRM) {
            vm.showAgain()
        } else {
            onBack()
        }
    }

    BackHandler(enabled = state.stage == TeachViewModel.Stage.RECORDING) { vm.discard() }
    BackHandler(
        enabled = state.stage == TeachViewModel.Stage.CONFIRM || state.stage == TeachViewModel.Stage.ANALYSING,
    ) { back() }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (state.stage == TeachViewModel.Stage.CONFIRM) "Проверьте упражнение" else "Новое упражнение") },
                navigationIcon = { TextButton(onClick = ::back) { Text("Назад") } },
            )
        },
    ) { padding ->
        when (state.stage) {
            TeachViewModel.Stage.READY, TeachViewModel.Stage.RECORDING -> CameraPanelScreen(
                stream = graph.poseStream,
                model = settings.model,
                frontCamera = settings.frontCamera,
                showSkeleton = settings.showSkeleton,
                // The bar above has already taken its insets: the screen must not keep that place twice.
                modifier = Modifier
                    .padding(padding)
                    .consumeWindowInsets(padding),
                panel = {
                    if (state.stage == TeachViewModel.Stage.READY) {
                        ReadyPanel(
                            framing = framing,
                            error = state.error,
                            usesModel = settings.providerConfigured,
                        )
                    } else {
                        RecordingPanel(seconds = state.secondsRecorded, personVisible = state.personVisible)
                    }
                },
                action = {
                    if (state.stage == TeachViewModel.Stage.READY) {
                        StartButton(framing = framing, label = "Начать запись", onStart = vm::startRecording)
                    } else {
                        Button(onClick = vm::stopRecording, modifier = Modifier.fillMaxWidth().height(52.dp)) {
                            Text("Закончить")
                        }
                    }
                },
            ) {
                val ready = state.stage == TeachViewModel.Stage.READY
                if (ready) PlacementGuide(framing, graph.poseStream)
                Column(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (ready) {
                        state.note?.let { Caption(it, align = TextAlign.Center) }
                    } else {
                        Caption("Идёт запись", align = TextAlign.Center)
                    }
                }
            }

            TeachViewModel.Stage.ANALYSING -> AnalysingPane(Modifier.padding(padding))

            TeachViewModel.Stage.CONFIRM -> state.draft?.let { draft ->
                ConfirmForm(draft, note = state.note, vm = vm, modifier = Modifier.padding(padding))
            }

            TeachViewModel.Stage.SAVED -> Unit
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Recording
// ---------------------------------------------------------------------------------------------

/** Panel of the screen before a clip is recorded: how to show the exercise, and where the clip goes. */
@Composable
private fun ReadyPanel(
    framing: Framing,
    error: String?,
    usesModel: Boolean,
) = FramingCard(framing = framing, error = error) {
    Text(
        "Запись длится до ${TeachViewModel.MAX_RECORD_SECONDS} секунд. Сделайте 5–8 повторений " +
            "в спокойном темпе, начиная из исходного положения, и снимайте с того же ракурса, " +
            "с которого будете тренироваться.",
        style = MaterialTheme.typography.bodySmall,
    )
    Text(
        if (usesModel) {
            "Кадры записи уйдут нейросети, чтобы она назвала упражнение и подобрала мышцы. " +
                "На телефоне остаётся только результат."
        } else {
            "Ключ нейросети не задан: упражнение сохранится со счётом по записи, " +
                "а название и мышцы придётся заполнить вручную."
        },
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

/** Panel while a clip is recorded, so the person stays in view the whole time. */
@Composable
private fun RecordingPanel(seconds: Int, personVisible: Boolean) {
    val progress = (seconds.toFloat() / TeachViewModel.MAX_RECORD_SECONDS).coerceIn(0f, 1f)
    PanelCard {
        Text("Идёт запись · $seconds с", style = MaterialTheme.typography.titleMedium)
        if (!personVisible) {
            Text(
                "Человека нет в кадре",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error,
            )
        }
        LinearProgressIndicator(
            progress = { progress },
            modifier = Modifier.fillMaxWidth(),
        )
        Text(
            "Делайте упражнение в спокойном темпе и закончите в исходном положении.",
            style = MaterialTheme.typography.bodySmall,
        )
    }
}

@Composable
private fun AnalysingPane(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            CircularProgressIndicator()
            Text("Разбираю запись…", style = MaterialTheme.typography.titleMedium)
            Text(
                "Нейросеть смотрит кадры и измерения скелета. Это может занять до минуты.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Confirming the exercise
// ---------------------------------------------------------------------------------------------

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ConfirmForm(draft: ExerciseDraft, note: String?, vm: TeachViewModel, modifier: Modifier = Modifier) {
    val timed = draft.mode == CountingMode.TIME
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        note?.let { NoticeCard(it) }
        draft.warning?.let { NoticeCard(it, warning = true) }

        OutlinedTextField(
            value = draft.name,
            onValueChange = vm::setName,
            label = { Text("Название") },
            singleLine = true,
            isError = draft.name.isBlank(),
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = draft.description,
            onValueChange = vm::setDescription,
            label = { Text("Как выполнять") },
            minLines = 2,
            maxLines = 4,
            modifier = Modifier.fillMaxWidth(),
        )

        Text("Счёт", style = MaterialTheme.typography.titleMedium)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(
                selected = !timed,
                onClick = { vm.setMode(CountingMode.REPS) },
                label = { Text("По повторениям") },
            )
            FilterChip(
                selected = timed,
                onClick = { vm.setMode(CountingMode.TIME) },
                label = { Text("По времени") },
            )
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(
                selected = draft.sides == Sides.BILATERAL,
                onClick = { vm.setSides(Sides.BILATERAL) },
                label = { Text("Обе стороны сразу") },
            )
            FilterChip(
                selected = draft.sides == Sides.UNILATERAL,
                onClick = { vm.setSides(Sides.UNILATERAL) },
                label = { Text("По одной стороне") },
            )
            // Done with the body alone: no kettlebell is chosen for it later.
            FilterChip(
                selected = draft.noEquipment,
                onClick = vm::toggleNoEquipment,
                label = { Text("Без инвентаря") },
            )
        }

        if (timed) {
            Stepper("Работа, секунд", draft.workSeconds, step = 5, range = 10..600, onChange = vm::setWorkSeconds)
            Stepper("Отдых, секунд", draft.restSeconds, step = 5, range = 0..600, onChange = vm::setRestSeconds)
        } else {
            Text("Сигнал, по которому считаются повторения", style = MaterialTheme.typography.titleSmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SignalId.entries.forEach { signal ->
                    FilterChip(
                        selected = draft.rule?.signal == signal,
                        onClick = { vm.setSignal(signal) },
                        label = { Text(signal.label) },
                    )
                }
            }
            if (draft.rule == null) {
                Text(
                    "В записи не видно повторений по этому сигналу. Выберите другой сигнал или считайте по времени.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            draft.rule?.let { rule ->
                ThresholdFields(rule = rule, onChange = vm::setThresholds)
                Text(
                    "Проверка на записи: ${Ru.reps(draft.countedReps)}" +
                        (draft.expectedReps?.let { " · нейросеть ожидала ${Ru.reps(it)}" } ?: ""),
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            Text("Цель по повторениям в подходе", style = MaterialTheme.typography.titleSmall)
            NumberChosen(TARGET_REP_CHOICES, draft.targetReps, onPick = vm::setTargetReps)
        }

        Text("Мышцы", style = MaterialTheme.typography.titleMedium)
        Text("Основные", style = MaterialTheme.typography.titleSmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Muscle.entries.forEach { muscle ->
                FilterChip(
                    selected = muscle in draft.primaryMuscles,
                    onClick = { vm.toggleMuscle(primary = true, muscle = muscle) },
                    label = { Text(muscle.label) },
                )
            }
        }
        Text("Второстепенные", style = MaterialTheme.typography.titleSmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Muscle.entries.forEach { muscle ->
                FilterChip(
                    selected = muscle in draft.secondaryMuscles,
                    onClick = { vm.toggleMuscle(primary = false, muscle = muscle) },
                    label = { Text(muscle.label) },
                )
            }
        }

        Button(
            onClick = vm::save,
            enabled = draft.name.isNotBlank(),
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp),
        ) {
            Text("Сохранить в библиотеку")
        }
        OutlinedButton(onClick = vm::showAgain, modifier = Modifier.fillMaxWidth()) {
            Text("Записать ещё раз")
        }
    }
}

/** Text a reader should not miss: where the draft came from, or what does not add up in it. */
@Composable
private fun NoticeCard(text: String, warning: Boolean = false) {
    Card(Modifier.fillMaxWidth()) {
        Text(
            text,
            style = MaterialTheme.typography.bodyMedium,
            color = if (warning) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.padding(16.dp),
        )
    }
}

/** The two thresholds of the counting rule, editable. A change recounts the clip at once. */
@Composable
private fun ThresholdFields(rule: RepRule, onChange: (enter: Double, exit: Double) -> Unit) {
    var enter by remember(rule.signal) { mutableStateOf(rule.enter.thresholdText(rule)) }
    var exit by remember(rule.signal) { mutableStateOf(rule.exit.thresholdText(rule)) }

    fun commit(enterText: String, exitText: String) {
        val newEnter = enterText.numberOrNull() ?: return
        val newExit = exitText.numberOrNull() ?: return
        onChange(newEnter, newExit)
    }

    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = enter,
                onValueChange = {
                    enter = it
                    commit(it, exit)
                },
                label = { Text("Нижний порог") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                singleLine = true,
                modifier = Modifier.weight(1f),
            )
            OutlinedTextField(
                value = exit,
                onValueChange = {
                    exit = it
                    commit(enter, it)
                },
                label = { Text("Верхний порог") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                singleLine = true,
                modifier = Modifier.weight(1f),
            )
        }
        Text(
            if (rule.signal == SignalId.KNEE_ANGLE || rule.signal == SignalId.ELBOW_ANGLE) {
                "Пороги — угол в градусах. Повторение: угол ушёл ниже нижнего порога и вернулся выше верхнего."
            } else {
                "Пороги — высота в долях длины торса, ноль на уровне таза. Повторение: сигнал ушёл ниже " +
                    "нижнего порога и вернулся выше верхнего."
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

private fun Double.thresholdText(rule: RepRule): String =
    if (rule.signal == SignalId.KNEE_ANGLE || rule.signal == SignalId.ELBOW_ANGLE) {
        String.format(Locale.ROOT, "%.0f", this)
    } else {
        String.format(Locale.ROOT, "%.2f", this)
    }

/** Accepts a decimal comma as well as a point. */
private fun String.numberOrNull(): Double? = trim().replace(',', '.').toDoubleOrNull()
