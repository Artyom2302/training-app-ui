package com.example.kbell.workout

import com.example.kbell.core.model.Exercise
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** What the pick screen chose for the exercise about to start. */
data class ExerciseSelection(
    val exercise: Exercise,
    val weightKg: Int,
    /** Announced when reached; the set still ends by the pause. */
    val targetReps: Int? = null,
    val workSeconds: Int = 40,
    val restSeconds: Int = 20,
    /** Rounds for time-mode exercises; 0 means unlimited. */
    val rounds: Int = 0,
)

/** The workout in progress, shared between screens until it is saved. */
class WorkoutSessionManager(
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val _groups = MutableStateFlow<List<ExerciseGroup>>(emptyList())

    /** Exercises finished so far in the current workout. */
    val groups: StateFlow<List<ExerciseGroup>> = _groups.asStateFlow()

    /** The exercise the pick screen chose and the workout screen is about to run. */
    var selection: ExerciseSelection? = null
        private set

    /** Weight of an exercise that the workout screen has to recognise from the movement itself. */
    var autoWeightKg: Int? = null
        private set

    /** Wall-clock time of the first exercise; 0 until the workout begins. */
    var startedAtMs: Long = 0
        private set

    val isEmpty: Boolean get() = _groups.value.isEmpty()

    fun begin() {
        if (startedAtMs == 0L) startedAtMs = clock()
    }

    fun add(group: ExerciseGroup) {
        begin()
        _groups.update { it + group }
    }

    /** The next exercise is known; any pending automatic recognition is dropped. */
    fun choose(selection: ExerciseSelection) {
        begin()
        this.selection = selection
        autoWeightKg = null
    }

    /** The next exercise will be recognised from the movement; only its weight is known. */
    fun chooseAuto(weightKg: Int) {
        begin()
        selection = null
        autoWeightKg = weightKg
    }

    fun reset() {
        _groups.value = emptyList()
        startedAtMs = 0
        selection = null
        autoWeightKg = null
    }
}
