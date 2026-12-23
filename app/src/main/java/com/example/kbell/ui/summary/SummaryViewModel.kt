package com.example.kbell.ui.summary

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.kbell.AppGraph
import com.example.kbell.core.model.BodySide
import com.example.kbell.core.model.CountingMode
import com.example.kbell.core.model.Muscle
import com.example.kbell.core.model.SetKind
import com.example.kbell.core.model.SetRating
import com.example.kbell.core.model.SideRole
import com.example.kbell.core.recommendations.Advice
import com.example.kbell.core.recommendations.AdviceText
import com.example.kbell.core.recommendations.AdviceWindow
import com.example.kbell.core.recommendations.BalanceAdvice
import com.example.kbell.core.recommendations.BalanceRule
import com.example.kbell.core.recommendations.LoadModel
import com.example.kbell.core.recommendations.ProgressionAdvice
import com.example.kbell.core.recommendations.ProgressionRule
import com.example.kbell.core.recommendations.SideAdvice
import com.example.kbell.core.recommendations.SideBalanceRule
import com.example.kbell.data.db.SetEntryEntity
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class SetRow(
    val text: String,
    val rating: SetRating?,
)

data class ExerciseRow(
    val exerciseId: Long,
    val name: String,
    /** False for an exercise done with the body alone: no weight is named for it. */
    val withBell: Boolean,
    val weightKg: Int,
    /** What a side means in the sets of the exercise: the one that works, or the one the body rests on. */
    val sideRole: SideRole,
    val sets: List<SetRow>,
)

/** Work without a kettlebell, measured in the exercise's own units. */
data class BodyweightRow(val name: String, val durationMs: Long, val reps: Int?)

/** One muscle group's share of the load in the period, for the bar chart. */
data class MuscleRow(
    val muscle: Muscle,
    /** Share of the total load, 0..1. */
    val share: Double,
    val lagging: Boolean,
)

/** Shows one saved workout and the advice that follows from the log around it. */
class SummaryViewModel(private val graph: AppGraph) : ViewModel() {
    data class UiState(
        val loading: Boolean = true,
        val missing: Boolean = false,
        val startedAt: Long = 0,
        val durationMs: Long = 0,
        val exercises: List<ExerciseRow> = emptyList(),
        val totalReps: Int = 0,
        val muscles: List<MuscleRow> = emptyList(),
        val withoutBell: List<BodyweightRow> = emptyList(),
        val balance: List<Advice> = emptyList(),
        val sides: List<Advice> = emptyList(),
        val progression: List<Advice> = emptyList(),
        /** Workouts the advice looks at. */
        val periodWorkouts: Int = 0,
        val planMessage: String? = null,
    )

    private val _ui = MutableStateFlow(UiState())
    val ui: StateFlow<UiState> = _ui.asStateFlow()

    private var loadedId: Long? = null

    fun load(workoutId: Long) {
        if (loadedId == workoutId) return
        loadedId = workoutId
        viewModelScope.launch {
            val workout = graph.repository.workout(workoutId)
            if (workout == null) {
                _ui.update { UiState(loading = false, missing = true) }
                return@launch
            }
            val catalog = graph.repository.exercises()
            val logs = graph.repository.historyLogs().filter { it.endedAt <= workout.workout.endedAt }
            val window = AdviceWindow.select(logs, now = workout.workout.endedAt)
            val windowSets = window.flatMap { it.sets }
            val inventory = graph.repository.observeKettlebells().first()

            val balance = BalanceRule.evaluate(windowSets, catalog)
            val load = LoadModel.byMuscle(windowSets)
            val totalLoad = load.values.sum()

            val byId = catalog.associateBy { it.id }
            val groups = workout.sets
                .groupBy { it.exerciseId to it.weightKg }
                .map { (_, sets) ->
                    val exercise = byId[sets.first().exerciseId]
                    ExerciseRow(
                        exerciseId = sets.first().exerciseId,
                        name = sets.first().exerciseName,
                        withBell = exercise?.withBell ?: true,
                        weightKg = sets.first().weightKg,
                        sideRole = exercise?.sideRole ?: SideRole.WORKING,
                        sets = sets.sortedBy { it.id }.map { SetRow(setText(it, exercise?.sideRole ?: SideRole.WORKING), ratingOf(it)) },
                    )
                }

            val withoutBell = windowSets
                .filter { it.exercise.noEquipment }
                .groupBy { it.exercise.id }
                .map { (_, sets) ->
                    val exercise = sets.first().exercise
                    BodyweightRow(
                        name = exercise.name,
                        durationMs = sets.sumOf { it.durationMs },
                        reps = if (exercise.mode == CountingMode.REPS) sets.sumOf { it.reps } else null,
                    )
                }

            _ui.update {
                it.copy(
                    loading = false,
                    startedAt = workout.workout.startedAt,
                    durationMs = workout.workout.endedAt - workout.workout.startedAt,
                    exercises = groups,
                    totalReps = workout.sets.sumOf { s -> s.reps },
                    muscles = balance.map { advice ->
                        MuscleRow(advice.muscle, if (totalLoad > 0) advice.share else 0.0, advice.lagging)
                    },
                    withoutBell = withoutBell,
                    balance = balance.filter { it.lagging }.map(AdviceText::balance),
                    sides = SideBalanceRule.evaluate(windowSets).map(AdviceText::side),
                    progression = ProgressionRule.evaluate(logs, inventory, catalog).map(AdviceText::progression),
                    periodWorkouts = window.size,
                )
            }
        }
    }

    /** Rates every set of one exercise of the workout; the advice is worked out anew. */
    fun rate(row: ExerciseRow, rating: SetRating) {
        val workoutId = loadedId ?: return
        viewModelScope.launch {
            graph.repository.rateExercise(workoutId, row.exerciseId, rating)
            loadedId = null
            load(workoutId)
        }
    }

    fun addAdvice(advice: Advice) {
        viewModelScope.launch {
            graph.repository.addToPlan(advice, System.currentTimeMillis())
            _ui.update { it.copy(planMessage = "Добавлено в план следующей тренировки") }
            delay(2_500)
            _ui.update { it.copy(planMessage = null) }
        }
    }

    private fun setText(set: SetEntryEntity, sideRole: SideRole): String {
        val base = if (set.kind == SetKind.TIMED.name) "${set.durationMs / 1000} с" else "${set.reps}"
        val side = when (set.side) {
            BodySide.LEFT.name -> "л"
            BodySide.RIGHT.name -> "п"
            else -> null
        }
        if (side == null) return base
        // A side plank rests on its side: the letter alone would not say which side is meant.
        val on = if (sideRole == SideRole.SUPPORT) "опора " else ""
        return "$base ($on$side)"
    }

    private fun ratingOf(set: SetEntryEntity): SetRating? =
        set.rating?.let { name -> SetRating.entries.firstOrNull { it.name == name } }
}
