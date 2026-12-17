package com.example.kbell.ui.pick

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.kbell.AppGraph
import com.example.kbell.core.model.CountingMode
import com.example.kbell.core.model.Exercise
import com.example.kbell.workout.ExerciseSelection
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update

/** Choosing the next exercise of a workout: the exercise, the kettlebell and the set-up. */
class PickViewModel(private val graph: AppGraph) : ViewModel() {
    data class Selection(
        val exercise: Exercise? = null,
        /** True when the exercise should be recognised from the movement instead of being chosen. */
        val auto: Boolean = false,
        val weightKg: Int = 0,
        val targetReps: Int? = null,
        val workSeconds: Int = 40,
        val restSeconds: Int = 20,
        val rounds: Int = DEFAULT_ROUNDS,
    )

    private val _selection = MutableStateFlow(Selection())

    /** The exercise tapped in the list together with its options. */
    val selection: StateFlow<Selection> = _selection.asStateFlow()

    val exercises: StateFlow<List<Exercise>> = graph.repository.observeExercises()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** Available kettlebell weights in kilograms, ascending. */
    val kettlebells: StateFlow<List<Int>> = graph.repository.observeKettlebells()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun choose(exercise: Exercise) {
        _selection.update { current ->
            current.copy(
                auto = false,
                exercise = exercise,
                weightKg = current.weightKg.inInventory(),
                targetReps = null,
                workSeconds = exercise.workSeconds,
                restSeconds = exercise.restSeconds,
                rounds = DEFAULT_ROUNDS,
            )
        }
    }

    /** The exercise will be recognised from the movement; only the weight is chosen here. */
    fun chooseAuto() {
        _selection.update { current ->
            current.copy(auto = true, exercise = null, weightKg = current.weightKg.inInventory())
        }
    }

    private fun Int.inInventory(): Int = if (this in kettlebells.value) this else kettlebells.value.firstOrNull() ?: FALLBACK_WEIGHT

    fun setWeight(weightKg: Int) = _selection.update { it.copy(weightKg = weightKg) }

    /** Null means no target: the set ends only by the pause. */
    fun setTargetReps(reps: Int?) = _selection.update { it.copy(targetReps = reps) }

    fun setWorkSeconds(seconds: Int) = _selection.update { it.copy(workSeconds = seconds.coerceIn(10, 600)) }

    fun setRestSeconds(seconds: Int) = _selection.update { it.copy(restSeconds = seconds.coerceIn(0, 600)) }

    /** Zero means unlimited rounds. */
    fun setRounds(rounds: Int) = _selection.update { it.copy(rounds = rounds.coerceIn(0, 50)) }

    /** Stores the choice for the workout screen. Returns false if nothing is selected. */
    fun confirm(): Boolean {
        val current = _selection.value
        if (current.auto) {
            graph.session.chooseAuto(current.weightKg)
            return true
        }
        val exercise = current.exercise ?: return false
        if (exercise.mode == CountingMode.TIME && current.workSeconds <= 0) return false
        graph.session.choose(
            ExerciseSelection(
                exercise = exercise,
                weightKg = current.weightKg,
                targetReps = current.targetReps,
                workSeconds = current.workSeconds,
                restSeconds = current.restSeconds,
                rounds = current.rounds,
            ),
        )
        return true
    }

    companion object {
        const val DEFAULT_ROUNDS = 5
        private const val FALLBACK_WEIGHT = 16
    }
}
