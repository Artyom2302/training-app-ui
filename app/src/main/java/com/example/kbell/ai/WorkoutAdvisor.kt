package com.example.kbell.ai

import com.example.kbell.core.model.Exercise
import com.example.kbell.core.recommendations.WorkoutLog

/** What the model needs to know to propose a workout. */
data class AdvisorInput(
    val nowMs: Long,
    /** Kettlebell weights the user has, in kilograms. */
    val inventory: List<Int>,
    /** Every exercise the app can count. The model may only choose from here. */
    val catalog: List<Exercise>,
    /** What the app's own rules noticed, as lines ready to show. */
    val tips: List<String>,
    /** Past workouts, oldest first. */
    val workouts: List<WorkoutLog>,
)

/** One exercise of the proposed set, ready for the workout and for the pick screen. */
data class PlannedExercise(
    val exercise: Exercise,
    val weightKg: Int,
    /** Repetitions to aim at in a set; null when the model gave none or the exercise is counted by time. */
    val targetReps: Int?,
    /** How many sets the model suggests: a hint for the person, not a limit. */
    val setsHint: Int,
    val workSeconds: Int,
    val restSeconds: Int,
    /** Rounds for an exercise counted by time; 0 means unlimited. */
    val rounds: Int,
    /** What to watch for in the exercise, in a phrase. */
    val note: String?,
)

/** A set of exercises proposed by the model for today's workout. */
data class WorkoutPlan(
    val title: String,
    /** Why this set, in a sentence or two. */
    val reason: String,
    /** What to keep in mind before starting. */
    val advice: String?,
    val exercises: List<PlannedExercise>,
)

/** Asks the model for a set of exercises in the light of the workouts done so far. */
class WorkoutAdvisor(private val model: TextModel) {
    /** The texts of the last request and answer, for the debug record. */
    var lastExchange: Pair<String, String>? = null
        private set

    suspend fun recommend(input: AdvisorInput): WorkoutPlan {
        val workouts = input.workouts.takeLast(MAX_WORKOUTS)
        val user = WorkoutPrompt.user(input.copy(workouts = workouts))
        val answer = model.ask(WorkoutPrompt.system(), user)
        lastExchange = user to answer
        return WorkoutPlanParser.parse(answer, input.catalog, input.inventory, workouts)
    }

    companion object {
        /** Workouts the model hears about; the older ones would only cost tokens. */
        const val MAX_WORKOUTS = 12
    }
}
