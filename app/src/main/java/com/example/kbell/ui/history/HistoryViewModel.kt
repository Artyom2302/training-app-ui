package com.example.kbell.ui.history

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.kbell.AppGraph
import com.example.kbell.data.db.WorkoutWithSets
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class HistoryViewModel(private val graph: AppGraph) : ViewModel() {
    data class Row(
        val id: Long,
        val startedAt: Long,
        val exerciseCount: Int,
        val totalReps: Int,
    )

    val workouts: StateFlow<List<Row>> = graph.repository.observeHistory()
        .map { list ->
            list.map { w ->
                Row(
                    id = w.workout.id,
                    startedAt = w.workout.startedAt,
                    exerciseCount = w.sets.map { it.exerciseId }.distinct().size,
                    totalReps = w.sets.sumOf { it.reps },
                )
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun delete(workoutId: Long) {
        viewModelScope.launch { graph.repository.deleteWorkout(workoutId) }
    }
}
