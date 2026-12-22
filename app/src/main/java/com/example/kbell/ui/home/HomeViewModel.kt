package com.example.kbell.ui.home

import android.os.SystemClock
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.kbell.AppGraph
import com.example.kbell.ai.AdvisorInput
import com.example.kbell.ai.OpenAiCompatibleProvider
import com.example.kbell.ai.PlannedExercise
import com.example.kbell.ai.ProviderException
import com.example.kbell.ai.TextModel
import com.example.kbell.ai.WorkoutAdvisor
import com.example.kbell.ai.WorkoutPlan
import com.example.kbell.core.model.CountingMode
import com.example.kbell.core.model.Exercise
import com.example.kbell.core.recommendations.RuleAdvice
import com.example.kbell.data.AppSettings
import com.example.kbell.data.WorkoutRepository
import com.example.kbell.data.db.PlanItemEntity
import com.example.kbell.debug.SessionReport
import com.example.kbell.workout.DEFAULT_ROUNDS
import com.example.kbell.workout.DoneExercise
import com.example.kbell.workout.ExerciseGroup
import com.example.kbell.workout.ExerciseSelection
import com.example.kbell.workout.LastUsed
import com.example.kbell.workout.WorkoutDraft
import com.example.kbell.workout.asSelection
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** A workout that is over, with every exercise resolved from the catalog, ready to be done again. */
data class Repeatable(val selections: List<ExerciseSelection>) {
    /** The exercises with their kettlebells, as the card shows them. */
    val summary: String
        get() = selections.joinToString(" · ") { selection ->
            selection.weightKg.takeIf { it > 0 }?.let { "${selection.exercise.name} $it кг" } ?: selection.exercise.name
        }
}

/** A workout the app was stopped in, as the home screen offers to take it up again. */
data class Interrupted(
    val draft: WorkoutDraft,
    /** What was done, the sets of the exercise that was being done included. */
    val groups: List<ExerciseGroup>,
)

class HomeViewModel(
    private val graph: AppGraph,
    /** The model behind the provider settings; a stand-in takes its place in tests. */
    private val modelOf: (AppSettings) -> TextModel = { s ->
        OpenAiCompatibleProvider(s.providerBaseUrl, s.providerModel, s.providerKey, s.providerSupportsImages)
    },
) : ViewModel() {
    /** Exercises finished in the workout that is still in progress. */
    val groups: StateFlow<List<ExerciseGroup>> = graph.session.groups

    val plan: StateFlow<List<PlanItemEntity>> = graph.repository.observePlan()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /**
     * The workout a stopped process left behind, with what was done in it. Null while a workout
     * is in progress, as its draft is then only a copy of the session.
     */
    val draft: StateFlow<Interrupted?> = combine(
        graph.repository.observeDraft(),
        graph.session.idFlow,
        graph.repository.observeExercises(),
    ) { draft, live, catalog ->
        // What "continue" brings back, shown as it will be: the sets of the exercise being done included.
        draft?.takeIf { live.isEmpty() }
            ?.let { Interrupted(it, it.restore(catalog.associateBy { e -> e.id }::get).groups) }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** True while the workout is being written to the journal. */
    private val _finishing = MutableStateFlow(false)
    val finishing: StateFlow<Boolean> = _finishing.asStateFlow()

    /** Why the workout could not be saved; it stays in progress until it can be. */
    private val _finishError = MutableStateFlow<String?>(null)
    val finishError: StateFlow<String?> = _finishError.asStateFlow()

    /** The newest workout as it was done; null until there is one. */
    val lastWorkout: StateFlow<Repeatable?> = combine(
        graph.repository.observeLastWorkout(),
        graph.repository.observeExercises(),
    ) { last, catalog ->
        last?.repeatable(catalog.associateBy { it.id })
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** For turning the plan into exercises of a set; read once when the screen opens. */
    private var catalog: Map<Long, Exercise> = emptyMap()
    private var lastUsed: Map<Long, LastUsed> = emptyMap()
    private var kettlebells: List<Int> = emptyList()

    init {
        // Runs at once, before the properties below exist: only the graph may be used here.
        viewModelScope.launch {
            catalog = graph.repository.exercises().associateBy { it.id }
            lastUsed = graph.repository.lastUsed()
            kettlebells = graph.repository.observeKettlebells().first().ifEmpty { WorkoutRepository.DEFAULT_KETTLBELLS }
        }
    }

    /** The recommendation of the model for today's workout. */
    sealed interface Advisor {
        /** Nothing was asked yet, or the answer was closed. */
        data object Idle : Advisor

        data object Loading : Advisor

        /** The settings have no key: there is nobody to ask. */
        data object NeedsSettings : Advisor

        data class Ready(val workout: WorkoutPlan) : Advisor

        data class Failed(val message: String) : Advisor
    }

    private val _advisor = MutableStateFlow<Advisor>(Advisor.Idle)
    val advisor: StateFlow<Advisor> = _advisor.asStateFlow()

    private val repository = graph.repository
    private val session = graph.session

    fun removeFromPlan(id: Long) {
        viewModelScope.launch { repository.removeFromPlan(id) }
    }

    /** Discards the workout in progress without saving it; its draft goes with it. */
    fun discardWorkout() {
        viewModelScope.launch { graph.journal.discard() }
    }

    /**
     * Writes the workout in progress to the journal. [onSaved] gets its id; it is not called
     * when there was nothing to save, as when the workout screen finished the workout already.
     */
    fun finishWorkout(onSaved: (Long) -> Unit) {
        if (_finishing.value) return
        _finishing.value = true
        viewModelScope.launch {
            try {
                graph.journal.finish()?.let(onSaved)
                _finishError.value = null
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _finishError.value = "Тренировка не сохранилась (${e.message ?: e.javaClass.simpleName}). " +
                    "Она осталась в процессе — попробуйте ещё раз."
            } finally {
                _finishing.value = false
            }
        }
    }

    /** The interrupted workout goes on where it stopped. */
    fun continueDraft() {
        viewModelScope.launch { draft.value?.let { graph.journal.resume(it.draft) } }
    }

    /** The done part of the interrupted workout becomes a workout of the journal. */
    fun saveDraft() {
        val interrupted = draft.value ?: return
        viewModelScope.launch { graph.journal.saveDraft(interrupted.draft.sessionId) }
    }

    fun deleteDraft() {
        val interrupted = draft.value ?: return
        viewModelScope.launch { graph.journal.deleteDraft(interrupted.draft.sessionId) }
    }

    /** Asks the model for a set of exercises in the light of the workouts done so far. */
    fun askAdvisor() {
        if (_advisor.value is Advisor.Loading) return
        _advisor.value = Advisor.Loading
        viewModelScope.launch {
            val settings = graph.settings.settings.first()
            if (!settings.providerConfigured) {
                _advisor.value = Advisor.NeedsSettings
                return@launch
            }
            try {
                val now = System.currentTimeMillis()
                val logs = repository.historyLogs()
                val catalog = repository.exercises()
                val inventory = repository.observeKettlebells().first().ifEmpty { WorkoutRepository.DEFAULT_KETTLBELLS }
                val tips = RuleAdvice.evaluate(logs, inventory, catalog, now).map { "${it.title}: ${it.detail}" }
                val advisor = WorkoutAdvisor(modelOf(settings))
                val workout = advisor.recommend(AdvisorInput(now, inventory, catalog, tips, logs))
                if (settings.debugRecording) recordExchange(settings, advisor, now)
                _advisor.value = Advisor.Ready(workout)
            } catch (e: CancellationException) {
                throw e
            } catch (e: ProviderException) {
                _advisor.value = Advisor.Failed(e.message ?: "Нейросеть не ответила.")
            } catch (e: Exception) {
                _advisor.value = Advisor.Failed("Не получилось спросить нейросеть: ${e.message ?: e.javaClass.simpleName}")
            }
        }
    }

    fun dismissAdvisor() {
        _advisor.value = Advisor.Idle
    }

    /** The proposed set becomes the set of the workout. Returns false when there is nothing to start. */
    fun startWorkout(): Boolean = startWith { (_advisor.value as? Advisor.Ready)?.workout?.exercises?.map(::selection) }

    /** The newest workout is done again as it was. Returns false when there is none. */
    fun repeatLast(): Boolean = startWith { lastWorkout.value?.selections }

    /** The exercises the plan names become the set of the workout. Returns false when it names none. */
    fun startPlan(): Boolean = startWith {
        plan.value.mapNotNull { it.exerciseId }.distinct().mapNotNull { id ->
            catalog[id]?.let { it.asSelection(lastUsed[id], kettlebells) }
        }.takeIf { it.isNotEmpty() }
    }

    private fun startWith(selections: () -> List<ExerciseSelection>?): Boolean {
        val chosen = selections() ?: return false
        session.chooseAll(chosen.first(), chosen.drop(1))
        return true
    }

    /** After [startWorkout]: the whole set waits in the list, to be edited before it starts. */
    fun workoutBackToList() = session.putBack()

    private fun List<DoneExercise>.repeatable(catalog: Map<Long, Exercise>): Repeatable? {
        val selections = mapNotNull { done ->
            catalog[done.exerciseId]?.let { exercise ->
                ExerciseSelection(
                    exercise = exercise,
                    // An exercise without equipment is not given the bell of a workout saved before it had none.
                    weightKg = if (exercise.noEquipment) 0 else done.weightKg,
                    targetReps = if (exercise.mode == CountingMode.REPS) done.targetReps else null,
                    workSeconds = exercise.workSeconds,
                    restSeconds = exercise.restSeconds,
                    rounds = DEFAULT_ROUNDS,
                )
            }
        }
        return selections.takeIf { it.isNotEmpty() }?.let(::Repeatable)
    }

    /** Keeps what was sent to the model and what came back, so a strange set can be looked into. */
    private fun recordExchange(settings: AppSettings, advisor: WorkoutAdvisor, nowMs: Long) {
        val (sent, answer) = advisor.lastExchange ?: return
        val record = graph.debug.begin("advice", nowMs, SystemClock.elapsedRealtime())
        record.report(
            listOf(
                SessionReport.header("source", "llm"),
                SessionReport.header("model", settings.providerModel),
                SessionReport.event(0, "request", sent),
                SessionReport.event(1, "response", answer),
            ),
        )
        record.close()
    }

    private fun selection(planned: PlannedExercise) = ExerciseSelection(
        exercise = planned.exercise,
        weightKg = planned.weightKg,
        targetReps = planned.targetReps,
        workSeconds = planned.workSeconds,
        restSeconds = planned.restSeconds,
        rounds = planned.rounds,
    )
}
