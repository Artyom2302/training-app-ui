package com.example.kbell.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.kbell.AppGraph
import com.example.kbell.data.db.PlanItemEntity
import com.example.kbell.workout.ExerciseGroup
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class HomeViewModel(graph: AppGraph) : ViewModel() {
    /** Exercises finished in the workout that is still in progress. */
    val groups: StateFlow<List<ExerciseGroup>> = graph.session.groups

    val plan: StateFlow<List<PlanItemEntity>> = graph.repository.observePlan()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val repository = graph.repository
    private val session = graph.session

    fun removeFromPlan(id: Long) {
        viewModelScope.launch { repository.removeFromPlan(id) }
    }

    /** Discards the workout in progress without saving it. */
    fun discardWorkout() = session.reset()
}
