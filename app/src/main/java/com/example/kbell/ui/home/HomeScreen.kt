package com.example.kbell.ui.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.kbell.ai.PlannedExercise
import com.example.kbell.core.model.CountingMode
import com.example.kbell.core.model.Ru
import com.example.kbell.ui.appGraph
import com.example.kbell.ui.formatDateTime
import com.example.kbell.ui.repsOrTime
import com.example.kbell.workout.ExerciseGroup

@Composable
fun HomeScreen(
    onStartWorkout: () -> Unit,
    onContinueWorkout: () -> Unit,
    onFinishWorkout: (workoutId: Long) -> Unit,
    onHistory: () -> Unit,
    onSettings: () -> Unit,
    onTeach: () -> Unit,
    /** The set proposed by the model starts right away. */
    onStartProposed: () -> Unit = {},
    /** The set proposed by the model opens in the list, to be edited first. */
    onEditProposed: () -> Unit = {},
) {
    val graph = appGraph()
    val vm: HomeViewModel = viewModel(factory = graph.viewModelFactory)
    val groups by vm.groups.collectAsStateWithLifecycle()
    val plan by vm.plan.collectAsStateWithLifecycle()
    val advisor by vm.advisor.collectAsStateWithLifecycle()
    val lastWorkout by vm.lastWorkout.collectAsStateWithLifecycle()
    val draft by vm.draft.collectAsStateWithLifecycle()
    val finishing by vm.finishing.collectAsStateWithLifecycle()
    val finishError by vm.finishError.collectAsStateWithLifecycle()

    /** The proposed set becomes the workout's set and the screen moves on; false when there is none. */
    fun startProposed(edit: Boolean): Boolean {
        if (!vm.startWorkout()) return false
        if (edit) {
            vm.workoutBackToList()
            onEditProposed()
        } else {
            onStartProposed()
        }
        return true
    }

    /** A set that is ready, from the plan or from the last workout, starts with its first exercise. */
    fun startReady(with: () -> Boolean) {
        if (with()) onStartProposed()
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .safeDrawingPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text("Тренер с гирей", style = MaterialTheme.typography.headlineMedium)
        Text(
            "Камера считает повторения и подходы и подсказывает, какие упражнения добавить.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        if (groups.isEmpty()) {
            Button(onClick = onStartWorkout, modifier = Modifier.fillMaxWidth().height(56.dp)) {
                Text("Начать тренировку", style = MaterialTheme.typography.titleMedium)
            }
            // The shortest way to a workout: the one done last time, kettlebells included.
            lastWorkout?.let { last ->
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("В прошлый раз", style = MaterialTheme.typography.titleMedium)
                        Text(last.summary, style = MaterialTheme.typography.bodyMedium)
                        OutlinedButton(
                            onClick = { startReady(vm::repeatLast) },
                            modifier = Modifier.fillMaxWidth().height(52.dp),
                        ) {
                            Text("Повторить")
                        }
                    }
                }
            }
        } else {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Тренировка идёт", style = MaterialTheme.typography.titleMedium)
                    DoneLines(groups)
                    Spacer(Modifier.height(4.dp))
                    Button(onClick = onContinueWorkout, modifier = Modifier.fillMaxWidth()) {
                        Text("Ещё упражнение")
                    }
                    // Disabled while the save runs: a second tap would finish the workout twice.
                    OutlinedButton(
                        onClick = { vm.finishWorkout(onFinishWorkout) },
                        enabled = !finishing,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(if (finishing) "Сохраняю…" else if (finishError == null) "Завершить тренировку" else "Повторить сохранение")
                    }
                    finishError?.let {
                        Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    }
                    TextButton(onClick = vm::discardWorkout) {
                        Text("Отменить, не сохраняя")
                    }
                }
            }
        }

        // The app was stopped before the workout was finished: what was done is still there.
        draft?.let { draft ->
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Тренировка не завершена", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Приложение было остановлено ${formatDateTime(draft.draft.startedAtMs)}. Сделанное сохранилось:",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    DoneLines(draft.groups)
                    Button(onClick = vm::continueDraft, modifier = Modifier.fillMaxWidth().height(52.dp)) {
                        Text("Продолжить")
                    }
                    OutlinedButton(onClick = vm::saveDraft, modifier = Modifier.fillMaxWidth()) {
                        Text("Сохранить сделанное")
                    }
                    TextButton(onClick = vm::deleteDraft) { Text("Удалить") }
                }
            }
        }

        AdvisorCard(
            advisor = advisor,
            onAsk = vm::askAdvisor,
            onDismiss = vm::dismissAdvisor,
            onStart = { startProposed(edit = false) },
            onEdit = { startProposed(edit = true) },
            onSettings = onSettings,
        )

        Card(onClick = onTeach, modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Научить новому упражнению", style = MaterialTheme.typography.titleMedium)
                Text(
                    "Покажите упражнение на камеру за несколько повторений. Нейросеть назовёт его, " +
                        "приложение настроит подсчёт и будет узнавать это упражнение само.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        if (plan.isNotEmpty()) {
            Text("План на следующую тренировку", style = MaterialTheme.typography.titleMedium)
            plan.forEach { item ->
                Card(Modifier.fillMaxWidth()) {
                    Row(
                        Modifier.padding(start = 16.dp, top = 8.dp, bottom = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(item.title, style = MaterialTheme.typography.titleSmall)
                            Text(
                                item.detail,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        IconButton(onClick = { vm.removeFromPlan(item.id) }) {
                            Text("✕", textAlign = TextAlign.Center)
                        }
                    }
                }
            }
            // Advice kept for this workout, as far as it names exercises of the library.
            if (plan.any { it.exerciseId != null }) {
                OutlinedButton(
                    onClick = { startReady(vm::startPlan) },
                    modifier = Modifier.fillMaxWidth().height(52.dp),
                ) {
                    Text("Собрать тренировку")
                }
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = onHistory, modifier = Modifier.weight(1f)) { Text("История") }
            OutlinedButton(onClick = onSettings, modifier = Modifier.weight(1f)) { Text("Настройки") }
        }
    }
}

/** One line per exercise of a workout in progress or of its draft: the kettlebell and what was done. */
@Composable
private fun DoneLines(groups: List<ExerciseGroup>) {
    groups.forEach { group ->
        Text(
            listOf("${group.exercise.name}${withBell(group.weightKg)}", "${Ru.sets(group.sets.size)} · ${repsOrTime(group.totalReps)}")
                .joinToString(": "),
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

/** The kettlebell of an exercise, as a line names it; empty when the exercise goes without one. */
private fun withBell(weightKg: Int): String = if (weightKg > 0) ", $weightKg кг" else ""

/** Asks the model for a set of exercises and shows the answer; nothing leaves the phone before the tap. */
@Composable
private fun AdvisorCard(
    advisor: HomeViewModel.Advisor,
    onAsk: () -> Unit,
    onDismiss: () -> Unit,
    onStart: () -> Unit,
    onEdit: () -> Unit,
    onSettings: () -> Unit,
) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            when (advisor) {
                HomeViewModel.Advisor.Idle -> {
                    Text("Тренировка от нейросети", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Нейросеть посмотрит последние 12 тренировок и составит набор упражнений на сегодня: " +
                            "упражнения, гири и цель по повторениям.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Button(onClick = onAsk, modifier = Modifier.fillMaxWidth()) {
                        Text("Составить тренировку")
                    }
                    Text(
                        "По нажатию в облако уходят журнал тренировок, список гирь и библиотека упражнений. " +
                            "Видео и записи отладки не отправляются.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                HomeViewModel.Advisor.Loading -> {
                    Text("Нейросеть составляет тренировку…", style = MaterialTheme.typography.titleMedium)
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                    Text(
                        "Обычно это 10–30 секунд.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                HomeViewModel.Advisor.NeedsSettings -> {
                    Text("Нейросеть не подключена", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Чтобы она составила тренировку, укажите адрес, модель и ключ в настройках.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedButton(onClick = onSettings, modifier = Modifier.fillMaxWidth()) {
                        Text("Открыть настройки")
                    }
                    TextButton(onClick = onDismiss, modifier = Modifier.fillMaxWidth()) { Text("Закрыть") }
                }

                is HomeViewModel.Advisor.Ready -> {
                    val workout = advisor.workout
                    Text("Тренировка от нейросети", style = MaterialTheme.typography.labelMedium)
                    Text(workout.title, style = MaterialTheme.typography.titleMedium)
                    if (workout.reason.isNotEmpty()) Text(workout.reason, style = MaterialTheme.typography.bodyMedium)
                    workout.exercises.forEachIndexed { index, item -> PlannedLine(index + 1, item) }
                    workout.advice?.let {
                        Text(
                            it,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Button(onClick = onStart, modifier = Modifier.fillMaxWidth().height(52.dp)) {
                        Text("Начать набор")
                    }
                    OutlinedButton(onClick = onEdit, modifier = Modifier.fillMaxWidth()) {
                        Text("Изменить список")
                    }
                    Row {
                        TextButton(onClick = onAsk) { Text("Ещё вариант") }
                        TextButton(onClick = onDismiss) { Text("Закрыть") }
                    }
                }

                is HomeViewModel.Advisor.Failed -> {
                    Text("Не получилось", style = MaterialTheme.typography.titleMedium)
                    Text(advisor.message, style = MaterialTheme.typography.bodyMedium)
                    OutlinedButton(onClick = onAsk, modifier = Modifier.fillMaxWidth()) {
                        Text("Попробовать ещё раз")
                    }
                    TextButton(onClick = onDismiss, modifier = Modifier.fillMaxWidth()) { Text("Закрыть") }
                }
            }
        }
    }
}

/** One exercise of the proposed set: its place, the kettlebell and what is expected of it. */
@Composable
private fun PlannedLine(number: Int, item: PlannedExercise) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            "$number. ${item.exercise.name}${withBell(item.weightKg)} · ${expectedOf(item)}",
            style = MaterialTheme.typography.bodyMedium,
        )
        item.note?.let {
            Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** Sets and repetitions for an exercise by repetitions; rounds and seconds for one by time. */
private fun expectedOf(item: PlannedExercise): String =
    if (item.exercise.mode == CountingMode.REPS) {
        val target = item.targetReps
        if (target == null) Ru.sets(item.setsHint) else "${item.setsHint}×$target"
    } else if (item.rounds == 0) {
        "по ${item.workSeconds} с, без ограничения кругов"
    } else {
        "${Ru.plural(item.rounds, "круг", "круга", "кругов")} по ${item.workSeconds} с"
    }
