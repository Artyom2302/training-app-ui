package com.example.kbell.ui.summary

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.kbell.core.model.Ru
import com.example.kbell.core.model.SetRating
import com.example.kbell.core.recommendations.Advice
import com.example.kbell.ui.Labelled
import com.example.kbell.ui.appGraph
import com.example.kbell.ui.formatDateTime
import com.example.kbell.ui.formatDuration
import com.example.kbell.ui.repsOrTime
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SummaryScreen(workoutId: Long, onBack: () -> Unit, onTeach: () -> Unit = {}) {
    val graph = appGraph()
    val vm: SummaryViewModel = viewModel(factory = graph.viewModelFactory)
    val state by vm.ui.collectAsStateWithLifecycle()

    LaunchedEffect(workoutId) { vm.load(workoutId) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Итоги тренировки") },
                navigationIcon = { TextButton(onClick = onBack) { Text("Назад") } },
            )
        },
    ) { padding ->
        when {
            state.loading -> Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }

            state.missing -> Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                Text("Тренировка не найдена")
            }

            else -> Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .verticalScroll(rememberScrollState())
                    .padding(contentPadding),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Labelled(
                    title = formatDateTime(state.startedAt),
                    detail = "Длительность ${formatDuration(state.durationMs)} · ${repsOrTime(state.totalReps)}",
                )

                Text("Упражнения", style = MaterialTheme.typography.titleMedium)
                state.exercises.forEach { ExerciseBlock(it, onRate = vm::rate) }

                Text("Нагрузка по мышцам", style = MaterialTheme.typography.titleMedium)
                Text(
                    "Как распределился объём за период: ${Ru.plural(state.periodWorkouts, "тренировка", "тренировки", "тренировок")}. " +
                        "Объём — вес гири, умноженный на повторения. Упражнения без гири в объём не входят, " +
                        "их время показано отдельно.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                state.muscles.forEach { MuscleBar(it) }
                // Time is all that an exercise without a bell leaves in the journal: it stands apart from the load.
                if (state.withoutBell.isNotEmpty()) {
                    Text("Без гири", style = MaterialTheme.typography.titleSmall)
                    state.withoutBell.forEach { row ->
                        Text("${row.name}: ${formatDuration(row.durationMs)}", style = MaterialTheme.typography.bodyMedium)
                    }
                }

                Text("Советы", style = MaterialTheme.typography.titleMedium)
                val hasAdvice = state.balance.isNotEmpty() || state.sides.isNotEmpty() || state.progression.isNotEmpty()
                if (!hasAdvice) {
                    Text(
                        "Пока нечего советовать. Советы появятся после первых тренировок: какие мышечные группы отстают " +
                            "и какие упражнения пора усложнить.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                state.balance.forEach { AdviceCard(it, onAdd = { vm.addAdvice(it) }, onTeach = onTeach) }
                state.sides.forEach { AdviceCard(it, onAdd = { vm.addAdvice(it) }, onTeach = onTeach) }
                state.progression.forEach { AdviceCard(it, onAdd = { vm.addAdvice(it) }, onTeach = onTeach) }

                state.planMessage?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.secondary) }
                Box(Modifier.height(16.dp))
            }
        }
    }
}

private val contentPadding = PaddingValues(16.dp)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ExerciseBlock(row: ExerciseRow, onRate: (ExerciseRow, SetRating) -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(if (row.withBell) "${row.name} · ${row.weightKg} кг" else "${row.name} · без гири", style = MaterialTheme.typography.titleSmall)
            Text(row.sets.joinToString(", ") { it.text }, style = MaterialTheme.typography.bodyMedium)
            // The phone is in hand only now: one touch rates the whole exercise.
            Text("Как было?", style = MaterialTheme.typography.titleSmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SetRating.entries.forEach { rating ->
                    FilterChip(
                        selected = row.sets.all { it.rating == rating },
                        onClick = { onRate(row, rating) },
                        label = { Text(rating.label) },
                    )
                }
            }
            // Sets rated differently on their own, as on the results of the exercise.
            val rated = row.sets.filter { it.rating != null }
            if (rated.map { it.rating }.distinct().size > 1) {
                Text(
                    "Оценки: " + rated.joinToString(", ") { "${it.text} — ${it.rating?.label?.lowercase()}" },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun MuscleBar(row: MuscleRow) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                row.muscle.label,
                style = MaterialTheme.typography.bodyMedium,
                color = if (row.lagging) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
            )
            Text("${(row.share * 100).roundToInt()}%", style = MaterialTheme.typography.bodyMedium)
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(8.dp)
                .clip(RoundedCornerShape(4.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(row.share.toFloat().coerceIn(0f, 1f))
                    .height(8.dp)
                    .background(if (row.lagging) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.primary),
            )
        }
    }
}

@Composable
private fun AdviceCard(advice: Advice, onAdd: () -> Unit, onTeach: () -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(advice.title, style = MaterialTheme.typography.titleSmall)
            Text(
                advice.detail,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                OutlinedButton(onClick = onAdd, modifier = Modifier.fillMaxWidth()) {
                    Text("В план следующей тренировки")
                }
                // Advice with no exercise of the library behind it is answered by showing one.
                if (advice.exerciseId == null) {
                    OutlinedButton(onClick = onTeach, modifier = Modifier.fillMaxWidth()) {
                        Text("Показать образец")
                    }
                }
            }
        }
    }
}
