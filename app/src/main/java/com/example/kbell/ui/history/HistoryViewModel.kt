package com.example.kbell.ui.history

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.kbell.AppGraph
import com.example.kbell.core.model.SetKind
import com.example.kbell.core.progress.JournalExercise
import com.example.kbell.core.progress.JournalWorkout
import com.example.kbell.core.progress.Progress
import com.example.kbell.core.progress.ProgressSeries
import com.example.kbell.core.progress.ProgressSet
import com.example.kbell.core.progress.ProgressText
import com.example.kbell.core.progress.SeriesKey
import com.example.kbell.data.db.SetEntryEntity
import com.example.kbell.data.db.WorkoutWithSets
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** The latest workouts the chart draws; the rest of the series stays in the list below. */
private const val SHOWN_WORKOUTS = 10

/** The history with the progress of one exercise over it. */
class HistoryViewModel(private val graph: AppGraph) : ViewModel() {

    /** A workout of the list. */
    data class Row(
        val id: Long,
        val startedAt: Long,
        val summary: String,
    )

    /** One workout on the chart, with what is written of it. */
    data class PointUi(
        val date: String,
        val amount: Long,
        val text: String,
    )

    data class SeriesUi(
        val heading: String,
        /** The latest workouts of the series, the oldest first. */
        val points: List<PointUi>,
        val axisMax: Long,
        val axisLabel: String,
        /** The same results as a sentence, for whoever does not see the chart. */
        val description: String,
        /** Workouts of the series in the whole journal: the chart shows the latest of them. */
        val workouts: Int,
    )

    data class Ui(
        /** False until the journal is read: an empty list is not an empty journal yet. */
        val loaded: Boolean = false,
        val workouts: List<Row> = emptyList(),
        val exercises: List<JournalExercise> = emptyList(),
        /** The exercise, the kettlebell and the way of counting shown; null while there is nothing to show. */
        val selection: SeriesKey? = null,
        val series: SeriesUi? = null,
    )

    /** The exercise, the kettlebell and the way of counting the user picked; null until they pick one. */
    private val chosen = MutableStateFlow<SeriesKey?>(null)

    val ui: StateFlow<Ui> = combine(graph.repository.observeHistory(), chosen) { entries, key -> of(entries, key) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), Ui())

    fun select(key: SeriesKey) {
        chosen.value = key
    }

    fun delete(workoutId: Long) {
        viewModelScope.launch {
            graph.repository.deleteWorkout(workoutId)
            // The workout may have been the last one of the series shown. The block goes on with what
            // is left and stays there, whatever is done with the exercise afterwards.
            chosen.value = Progress.resolve(read(graph.repository.observeHistory().first()), chosen.value)
        }
    }

    private fun of(entries: List<WorkoutWithSets>, chosen: SeriesKey?): Ui {
        val journal = read(entries)
        val thisYear = ProgressText.thisYear()
        val exercises = Progress.exercises(journal)
        val selection = Progress.resolve(journal, chosen)
        val series = selection?.let { key -> Progress.series(journal, key) }
        // The exercise is said as its chip says it, with its number where two go by one name.
        val label = exercises.firstOrNull { it.id == selection?.exerciseId }?.label ?: series?.exerciseName
        return Ui(
            loaded = true,
            workouts = journal.map { Row(it.id, it.startedAt, ProgressText.workout(Progress.totals(it))) },
            exercises = exercises,
            selection = selection,
            series = series?.let { shown(it, label ?: it.exerciseName, thisYear) },
        )
    }

    private fun shown(series: ProgressSeries, label: String, thisYear: Int): SeriesUi {
        val points = series.points.takeLast(SHOWN_WORKOUTS)
        val axisMax = Progress.axisMax(points.maxOfOrNull { it.value } ?: 0)
        return SeriesUi(
            heading = ProgressText.heading(series, label),
            points = points.map { point ->
                PointUi(
                    date = ProgressText.date(point.startedAt, thisYear),
                    amount = point.value,
                    text = ProgressText.value(point.value, series.measure),
                )
            },
            axisMax = axisMax,
            axisLabel = ProgressText.axis(axisMax, series.measure),
            description = ProgressText.description(series.copy(points = points), label, thisYear),
            workouts = series.points.size,
        )
    }

    /** The journal as progress reads it, the sets of a workout in the order they were done. */
    private fun read(entries: List<WorkoutWithSets>): List<JournalWorkout> = entries.map { entry ->
        JournalWorkout(entry.workout.id, entry.workout.startedAt, entry.sets.sortedBy { it.id }.map(::set))
    }

    private fun set(entity: SetEntryEntity) = ProgressSet(
        exerciseId = entity.exerciseId,
        exerciseName = entity.exerciseName,
        weightKg = entity.weightKg,
        timed = entity.kind == SetKind.TIMED.name,
        reps = entity.reps,
        durationMs = entity.durationMs,
    )
}
