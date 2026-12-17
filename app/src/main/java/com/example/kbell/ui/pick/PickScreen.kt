package com.example.kbell.ui.pick

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardColors
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.kbell.core.model.CountingMode
import com.example.kbell.core.model.Exercise
import com.example.kbell.ui.NumberChosen
import com.example.kbell.ui.Stepper
import com.example.kbell.ui.appGraph
import com.example.kbell.ui.TARGET_REP_CHOICES



@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PickScreen(onBack: () -> Unit, onNext: () -> Unit) {
    val graph = appGraph()
    val vm: PickViewModel = viewModel(factory = graph.viewModelFactory)
    val exercises by vm.exercises.collectAsStateWithLifecycle()
    val kettlebells by vm.kettlebells.collectAsStateWithLifecycle()
    val selection by vm.selection.collectAsStateWithLifecycle()

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Выбор упражнения") },
                navigationIcon = { TextButton(onClick = onBack) { Text("Назад") } },
            )
        },
        bottomBar = {
            Surface(shadowElevation = 8.dp) {
                Button(
                    onClick = { if (vm.confirm()) onNext() },
                    enabled = selection.exercise != null || selection.auto,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp)
                        .height(52.dp),
                ) {
                    Text(if (selection.auto) "Далее: показать движение" else "Далее: постановка в кадр")
                }
            }
        },
    ) { padding ->
        val builtIn = exercises.filter { it.builtIn }
        val byReps = builtIn.filter { it.mode == CountingMode.REPS }
        val byTime = builtIn.filter { it.mode == CountingMode.TIME }
        val shown = exercises.filter { !it.builtIn }
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item { AutoCard(selection, kettlebells, vm) }
            if (exercises.isEmpty()) {
                item { Text("Упражнения загружаются…") }
            }
            if (byReps.isNotEmpty()) {
                item { SectionTitle("По повторениям") }
                items(byReps, key = { it.id }) { ExerciseCard(it, selection, kettlebells, vm) }
            }
            if (byTime.isNotEmpty()) {
                item { SectionTitle("По времени") }
                items(byTime, key = { it.id }) { ExerciseCard(it, selection, kettlebells, vm) }
            }
            if (shown.isNotEmpty()) {
                item { SectionTitle("Показанные вами") }
                items(shown, key = { it.id }) { ExerciseCard(it, selection, kettlebells, vm) }
            }
            if (kettlebells.isEmpty()) {
                item {
                    Text(
                        "Список гирь пуст. Добавьте веса в настройках или продолжите с весом по умолчанию.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.secondary,
        modifier = Modifier.padding(top = 8.dp),
    )
}

/** The first card of the list: let the app name the exercise from the movement itself. */
@Composable
private fun AutoCard(
    selection: PickViewModel.Selection,
    weights: List<Int>,
    vm: PickViewModel,
) {
    val selected = selection.auto
    Card(
        onClick = vm::chooseAuto,
        modifier = Modifier.fillMaxWidth(),
        colors = cardColors(selected),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Определить по движению", style = MaterialTheme.typography.titleMedium)
            Text(
                "Начните делать упражнение — приложение узнаёт его по первым повторениям " +
                    "и сразу посчитает повторения и подходы.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (selected) {
                Text("Гиря", style = MaterialTheme.typography.titleSmall)
                WeightChips(selection.weightKg, weights, vm::setWeight)
            }
        }
    }
}

@Composable
private fun cardColors(selected: Boolean): CardColors = CardDefaults.cardColors(
    containerColor = if (selected) {
        MaterialTheme.colorScheme.primaryContainer
    } else {
        MaterialTheme.colorScheme.surfaceVariant
    },
)

@Composable
private fun WeightChips(selected: Int, weights: List<Int>, onPick: (Int) -> Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        weights.forEach { weightKg ->
            FilterChip(
                selected = selected == weightKg,
                onClick = { onPick(weightKg) },
                label = { Text("$weightKg кг") },
            )
        }
    }
}

@Composable
private fun ExerciseCard(
    exercise: Exercise,
    selection: PickViewModel.Selection,
    weights: List<Int>,
    vm: PickViewModel,
) {
    val selected = selection.exercise?.id == exercise.id
    Card(
        onClick = { vm.choose(exercise) },
        modifier = Modifier.fillMaxWidth(),
        colors = cardColors(selected),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(exercise.name, style = MaterialTheme.typography.titleMedium)
            Text(
                exercise.description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                exercise.primaryMuscles.joinToString(" · ") { it.label },
                style = MaterialTheme.typography.labelMedium,
            )
            if (selected) Options(selection, weights, exercise, vm)
        }
    }
}

@Composable
private fun Options(
    selection: PickViewModel.Selection,
    weights: List<Int>,
    exercise: Exercise,
    vm: PickViewModel,
) {
    Text("Гиря", style = MaterialTheme.typography.titleSmall)
    WeightChips(selection.weightKg, weights, vm::setWeight)

    if (exercise.mode == CountingMode.REPS) {
        Text("Цель по повторениям в подходе", style = MaterialTheme.typography.titleSmall)
        NumberChosen(TARGET_REP_CHOICES, selection.targetReps, onPick = vm::setTargetReps)
    } else {
        Stepper("Работа, секунд", selection.workSeconds, step = 5, range = 10..600, onChange = vm::setWorkSeconds)
        Stepper("Отдых, секунд", selection.restSeconds, step = 5, range = 0..600, onChange = vm::setRestSeconds)
        Stepper(
            "Круги",
            selection.rounds,
            step = 1,
            range = 0..50,
            onChange = vm::setRounds,
            zeroLabel = "Без ограничения",
        )
    }
}
