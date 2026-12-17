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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.kbell.core.model.Ru
import com.example.kbell.ui.appGraph
import com.example.kbell.ui.repsOrTime
import kotlinx.coroutines.launch

@Composable
fun HomeScreen(
    onStartWorkout: () -> Unit,
    onContinueWorkout: () -> Unit,
    onFinishWorkout: (workoutId: Long) -> Unit,
    onHistory: () -> Unit,
    onSettings: () -> Unit,
    onTeach: () -> Unit,
) {
    val graph = appGraph()
    val vm: HomeViewModel = viewModel(factory = graph.viewModelFactory)
    val groups by vm.groups.collectAsStateWithLifecycle()
    val plan by vm.plan.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()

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
        } else {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Тренировка идёт", style = MaterialTheme.typography.titleMedium)
                    groups.forEach { group ->
                        Text(
                            "${group.exercise.name}, ${group.weightKg} кг: ${Ru.sets(group.sets.size)} · " +
                                repsOrTime(group.totalReps),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                    Spacer(Modifier.height(4.dp))
                    Button(onClick = onContinueWorkout, modifier = Modifier.fillMaxWidth()) {
                        Text("Ещё упражнение")
                    }
                    OutlinedButton(
                        onClick = {
                            scope.launch {
                                val id = graph.saveCurrentWorkout()
                                if (id != null) onFinishWorkout(id)
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Завершить тренировку")
                    }
                    TextButton(onClick = vm::discardWorkout) {
                        Text("Отменить, не сохраняя")
                    }
                }
            }
        }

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
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = onHistory, modifier = Modifier.weight(1f)) { Text("История") }
            OutlinedButton(onClick = onSettings, modifier = Modifier.weight(1f)) { Text("Настройки") }
        }
    }
}
