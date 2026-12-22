package com.example.kbell.workout

import com.example.kbell.core.model.BodySide
import com.example.kbell.core.model.CountingMode
import com.example.kbell.core.model.Exercise
import com.example.kbell.core.model.SetKind
import com.example.kbell.core.model.SetRating

/** Rounds of a timed exercise when nothing else is known. */
const val DEFAULT_ROUNDS = 5

/** The kettlebell for an exercise that was never done, when the inventory says nothing either. */
const val DEFAULT_KETTLEBELL_KG = 16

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

/** The kettlebell and the target an exercise was last done with, from the journal. */
data class LastUsed(
    val weightKg: Int,
    val targetReps: Int?,
)

/**
 * How to do the exercise: as it was done last time when that is known, else with the
 * [fallbackWeight]. A weight the inventory no longer has gives way to its lightest kettlebell.
 * An exercise without equipment gets no kettlebell at all.
 */
fun Exercise.asSelection(last: LastUsed?, inventory: List<Int>, fallbackWeight: Int = 0): ExerciseSelection =
    ExerciseSelection(
        exercise = this,
        weightKg = if (noEquipment) 0 else weightInInventory(last?.weightKg ?: fallbackWeight, inventory),
        targetReps = if (mode == CountingMode.REPS) last?.targetReps else null,
        workSeconds = workSeconds,
        restSeconds = restSeconds,
        rounds = DEFAULT_ROUNDS,
    )

private fun weightInInventory(weightKg: Int, inventory: List<Int>): Int =
    if (weightKg in inventory) weightKg else inventory.firstOrNull { it > 0 } ?: DEFAULT_KETTLEBELL_KG

/** One saved set. Times are wall-clock, unlike the monotonic times of the counting engine. */
data class RecordedSet(
    val setNumber: Int,
    val side: BodySide?,
    val kind: SetKind,
    val reps: Int,
    val durationMs: Long,
    val startedAtMs: Long,
    val endedAtMs: Long,
    val rating: SetRating?,
)

/** Everything done with one exercise in a workout. */
data class ExerciseGroup(
    val exercise: Exercise,
    val weightKg: Int,
    val sets: List<RecordedSet>,
    /** The target that was set for the exercise; null when there was none. */
    val targetReps: Int? = null,
) {
    val totalReps: Int get() = sets.sumOf { it.reps }
}

/** What one saved set says about the exercise it belonged to. */
data class DoneSet(
    val exerciseId: Long,
    val name: String,
    val weightKg: Int,
    val targetReps: Int?,
)

/** An exercise of a workout that is over. */
data class DoneExercise(
    val exerciseId: Long,
    val name: String,
    val weightKg: Int,
    val targetReps: Int?,
)

/**
 * The exercises of one workout in the order they were done, from its sets oldest first. An
 * exercise done again later in the workout, or with another kettlebell, stands on its own.
 */
fun doneExercises(sets: List<DoneSet>): List<DoneExercise> {
    val seen = LinkedHashSet<Pair<Long, Int>>()
    return sets.mapNotNull { set ->
        if (seen.add(set.exerciseId to set.weightKg)) {
            DoneExercise(set.exerciseId, set.name, set.weightKg, set.targetReps)
        } else {
            null
        }
    }
}
