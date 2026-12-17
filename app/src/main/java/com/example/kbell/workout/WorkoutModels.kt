package com.example.kbell.workout

import com.example.kbell.core.model.BodySide
import com.example.kbell.core.model.Exercise
import com.example.kbell.core.model.SetKind
import com.example.kbell.core.model.SetRating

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
) {
    val totalReps: Int get() = sets.sumOf { it.reps }
}
