package com.example.kbell.workout

import com.example.kbell.core.model.BodySide
import com.example.kbell.core.model.CountingMode
import com.example.kbell.core.model.Exercise
import com.example.kbell.core.model.SetKind
import com.example.kbell.core.model.SetRating
import com.example.kbell.core.model.Sides
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * The workout in progress as it is kept on disk after every closed set: Android stops the app
 * freely, so what was done must not live in memory alone.
 *
 * Exercises are kept by their number and name. The number finds them in the library when the
 * draft comes back; the name stands in for an exercise the library no longer has, so the sets
 * are not lost with it.
 */
@Serializable
data class WorkoutDraft(
    val sessionId: String,
    val startedAtMs: Long,
    /** Exercises finished and committed to the workout. */
    val done: List<DraftGroup>,
    /** The exercise being done with the sets it had closed; null once it was committed. */
    val pending: DraftGroup?,
    val current: DraftSelection?,
    val queue: List<DraftSelection>,
    /** How many exercises the chosen set had; 0 for a single exercise. */
    val setTotal: Int,
) {
    /**
     * The draft as the session had it. The sets of the exercise that was being done count as
     * done. In a set that exercise waits at the head of the queue again: its round or set that
     * was running is gone, and the person decides whether to do it over.
     *
     * @param library the exercises by number.
     */
    fun restore(library: (Long) -> Exercise?): RestoredWorkout {
        val pendingSets = pending?.takeIf { it.sets.isNotEmpty() }
        val inSet = setTotal > 0 && current != null
        return RestoredWorkout(
            id = sessionId,
            startedAtMs = startedAtMs,
            groups = (done + listOfNotNull(pendingSets)).map { it.toGroup(library) },
            // After a set has begun there is always a next exercise to choose from, so nothing is selected.
            selection = null,
            queue = if (inSet) listOf(current!!.toSelection(library)) + queue.map { it.toSelection(library) } else emptyList(),
            setTotal = if (inSet) setTotal else 0,
        )
    }

    companion object {
        private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

        fun of(
            sessionId: String,
            startedAtMs: Long,
            done: List<ExerciseGroup>,
            pending: ExerciseGroup?,
            current: ExerciseSelection?,
            queue: List<ExerciseSelection>,
            setTotal: Int,
        ) = WorkoutDraft(
            sessionId = sessionId,
            startedAtMs = startedAtMs,
            done = done.map { DraftGroup.of(it) },
            pending = pending?.let { DraftGroup.of(it) },
            current = current?.let { DraftSelection.of(it) },
            queue = queue.map { DraftSelection.of(it) },
            setTotal = setTotal,
        )

        fun encode(draft: WorkoutDraft): String = json.encodeToString(draft)

        /** Null for a text that is damaged or was written by a version that changed the draft. */
        fun decode(text: String): WorkoutDraft? = runCatching { json.decodeFromString<WorkoutDraft>(text) }.getOrNull()
    }
}

/** What a draft brings back into [WorkoutSessionManager]. */
data class RestoredWorkout(
    val id: String,
    val startedAtMs: Long,
    val groups: List<ExerciseGroup>,
    val selection: ExerciseSelection?,
    val queue: List<ExerciseSelection>,
    val setTotal: Int,
)

@Serializable
data class DraftSet(
    val setNumber: Int,
    val side: String?,
    val kind: String,
    val reps: Int,
    val durationMs: Long,
    val startedAtMs: Long,
    val endedAtMs: Long,
    val rating: String?,
) {
    fun toRecordedSet() = RecordedSet(
        setNumber = setNumber,
        side = side?.let { name -> BodySide.entries.firstOrNull { it.name == name } },
        kind = SetKind.valueOf(kind),
        reps = reps,
        durationMs = durationMs,
        startedAtMs = startedAtMs,
        endedAtMs = endedAtMs,
        rating = rating?.let { name -> SetRating.entries.firstOrNull { it.name == name } },
    )

    companion object {
        fun of(set: RecordedSet) = DraftSet(
            setNumber = set.setNumber,
            side = set.side?.name,
            kind = set.kind.name,
            reps = set.reps,
            durationMs = set.durationMs,
            startedAtMs = set.startedAtMs,
            endedAtMs = set.endedAtMs,
            rating = set.rating?.name,
        )
    }
}

@Serializable
data class DraftGroup(
    val exerciseId: Long,
    val exerciseName: String,
    val mode: String,
    val weightKg: Int,
    val targetReps: Int?,
    val sets: List<DraftSet>,
) {
    fun toGroup(library: (Long) -> Exercise?) =
        ExerciseGroup(storedExercise(library, exerciseId, exerciseName, mode), weightKg, sets.map { it.toRecordedSet() }, targetReps)

    companion object {
        fun of(group: ExerciseGroup) = DraftGroup(
            exerciseId = group.exercise.id,
            exerciseName = group.exercise.name,
            mode = group.exercise.mode.name,
            weightKg = group.weightKg,
            targetReps = group.targetReps,
            sets = group.sets.map { DraftSet.of(it) },
        )
    }
}

@Serializable
data class DraftSelection(
    val exerciseId: Long,
    val exerciseName: String,
    val mode: String,
    val weightKg: Int,
    val targetReps: Int?,
    val workSeconds: Int,
    val restSeconds: Int,
    val rounds: Int,
) {
    fun toSelection(library: (Long) -> Exercise?) = ExerciseSelection(
        exercise = storedExercise(library, exerciseId, exerciseName, mode),
        weightKg = weightKg,
        targetReps = targetReps,
        workSeconds = workSeconds,
        restSeconds = restSeconds,
        rounds = rounds,
    )

    companion object {
        fun of(selection: ExerciseSelection) = DraftSelection(
            exerciseId = selection.exercise.id,
            exerciseName = selection.exercise.name,
            mode = selection.exercise.mode.name,
            weightKg = selection.weightKg,
            targetReps = selection.targetReps,
            workSeconds = selection.workSeconds,
            restSeconds = selection.restSeconds,
            rounds = selection.rounds,
        )
    }
}

/** The exercise of the library, or a stand-in under its stored name that can still be counted by time or by hand. */
private fun storedExercise(library: (Long) -> Exercise?, id: Long, name: String, mode: String): Exercise {
    library(id)?.let { return it }
    return Exercise(
        id = id,
        name = name,
        description = "",
        mode = CountingMode.entries.firstOrNull { it.name == mode } ?: CountingMode.TIME,
        sides = Sides.BILATERAL,
        primaryMuscles = emptyList(),
        secondaryMuscles = emptyList(),
        rule = null,
        workSeconds = 0,
        restSeconds = 0,
        nextStepExerciseId = null,
        builtIn = false,
    )
}
