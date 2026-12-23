package com.example.kbell.ui.pick

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.kbell.AppGraph
import com.example.kbell.core.model.CatalogSearch
import com.example.kbell.core.model.CountingMode
import com.example.kbell.core.model.Equipment
import com.example.kbell.core.model.Exercise
import com.example.kbell.core.model.Muscle
import com.example.kbell.data.Deleting
import com.example.kbell.data.Program
import com.example.kbell.data.ProgramExercise
import com.example.kbell.data.ProgramStore
import com.example.kbell.data.Refused
import com.example.kbell.data.Saving
import com.example.kbell.data.load
import com.example.kbell.data.note
import com.example.kbell.workout.DEFAULT_KETTLEBELL_KG
import com.example.kbell.workout.DEFAULT_ROUNDS
import com.example.kbell.workout.ExerciseSelection
import com.example.kbell.workout.LastUsed
import com.example.kbell.workout.asSelection
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Choosing the next exercise of a workout: the exercise, the kettlebell and the set-up.
 *
 * The list works in one of two ways. One exercise is chosen, as before. Or a set is collected:
 * the exercises are tapped in the order they should follow, each with its own kettlebell, and
 * the workout then leads through them one by one. An exercise comes with the kettlebell and the
 * target it was last done with. A collected set can be kept as a program under a name and put
 * back into the set later, as it was chosen or as the library and the inventory allow now.
 */
class PickViewModel(
    private val graph: AppGraph,
    private val programs: ProgramStore,
) : ViewModel() {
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

    /** True while the list collects a set of exercises instead of one. */
    private val _setMode = MutableStateFlow(graph.session.hasNext)
    val setMode: StateFlow<Boolean> = _setMode.asStateFlow()

    /** The exercises of the set in the order they were tapped, each with its own options. */
    private val _set = MutableStateFlow(graph.session.queue.value.map { it.toPick() })
    val set: StateFlow<List<Selection>> = _set.asStateFlow()

    /** The exercise of the set whose options are open: the last one tapped. */
    private val _focusedId = MutableStateFlow(_set.value.lastOrNull()?.exercise?.id)
    val focusedId: StateFlow<Long?> = _focusedId.asStateFlow()

    val exercises: StateFlow<List<Exercise>> = graph.repository.observeExercises()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** What is typed into the search: words of the name or of a synonym. */
    private val _query = MutableStateFlow("")
    val query: StateFlow<String> = _query.asStateFlow()

    /** The muscle group the list is narrowed down to; null for every muscle. */
    private val _muscle = MutableStateFlow<Muscle?>(null)
    val muscle: StateFlow<Muscle?> = _muscle.asStateFlow()

    private val _equipment = MutableStateFlow(Equipment.ANY)
    val equipment: StateFlow<Equipment> = _equipment.asStateFlow()

    /** True while the search or a filter narrows the list down. */
    val narrowed: StateFlow<Boolean> = combine(_query, _muscle, _equipment) { q, m, e -> q.isNotBlank() || m != null || e != Equipment.ANY }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    /** The muscle groups the filter can offer: those some exercise of the library trains. */
    val muscles: StateFlow<List<Muscle>> = exercises
        .map { list -> Muscle.entries.filter { muscle -> list.any { muscle in it.primaryMuscles } } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** The library as the list shows it: what the search and the filters leave, in the order of the catalog. */
    val shown: StateFlow<List<Exercise>> = combine(exercises, _query, _muscle, _equipment) { all, query, muscle, equipment ->
        CatalogSearch.filter(all, query, muscle, equipment)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** The exercises done most recently, to get back to one of them without looking for it. */
    private val _recent = MutableStateFlow<List<Exercise>>(emptyList())
    val recent: StateFlow<List<Exercise>> = _recent.asStateFlow()

    /** The names that more than one exercise of the library goes by. */
    val sharedNames: StateFlow<Set<String>> = exercises
        .map { list -> list.groupBy { it.name }.filterValues { it.size > 1 }.keys }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptySet())

    /** Available kettlebell weights in kilograms, ascending. */
    val kettlebells: StateFlow<List<Int>> = graph.repository.observeKettlebells()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** The saved programs by their name; empty while there are none, and while the saved ones cannot be read, which [programStorageProblem] says. */
    val savedPrograms: StateFlow<List<Program>> = programs.programs
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /**
     * Why the saved programs cannot be read, in Russian; null when they can, and also when none
     * are saved yet. While there is a problem nothing is saved or deleted over the stored text.
     */
    val programStorageProblem: StateFlow<String?> = programs.problem
        .map { it?.message }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** What the last step with a program left to say: a change since it was saved, or a failure. Null when there is nothing. */
    private val _programNote = MutableStateFlow<String?>(null)
    val programNote: StateFlow<String?> = _programNote.asStateFlow()

    /** The kettlebell and the target each exercise was last done with; empty until the journal is read. */
    private var lastUsed: Map<Long, LastUsed> = emptyMap()

    init {
        viewModelScope.launch {
            lastUsed = graph.repository.lastUsed()
            _recent.value = graph.repository.recentExercises(RECENT)
        }
    }

    fun setSetMode(enabled: Boolean) {
        _setMode.value = enabled
    }

    fun setQuery(text: String) {
        _query.value = text
    }

    /** Null shows every muscle group. */
    fun setMuscle(muscle: Muscle?) {
        _muscle.value = muscle
    }

    fun setEquipment(equipment: Equipment) {
        _equipment.value = equipment
    }

    /** Forgets the search and the filters; the chosen set keeps its order whatever was shown. */
    fun clearNarrowing() {
        _query.value = ""
        _muscle.value = null
        _equipment.value = Equipment.ANY
    }

    /** A tap on a card: in a set it adds the exercise and opens its options, otherwise it chooses it. */
    fun tap(exercise: Exercise) {
        if (_setMode.value) {
            _focusedId.value = exercise.id
            if (_set.value.none { it.exercise?.id == exercise.id }) {
                _set.update { it + exercise.lastDone(_selection.value.weightKg) }
            }
            return
        }
        choose(exercise)
    }

    fun choose(exercise: Exercise) {
        _selection.update { current -> exercise.lastDone(current.weightKg) }
    }

    /** The exercise will be recognised from the movement; only the weight is chosen here. */
    fun chooseAuto() {
        _selection.update { current ->
            current.copy(auto = true, exercise = null, weightKg = current.weightKg.inInventory())
        }
    }

    fun removeFromSet(exerciseId: Long) {
        _set.update { list -> list.filterNot { it.exercise?.id == exerciseId } }
        if (_focusedId.value == exerciseId) _focusedId.value = _set.value.lastOrNull()?.exercise?.id
    }

    private fun Int.inInventory(): Int =
        if (this in kettlebells.value) this else kettlebells.value.firstOrNull { it > 0 } ?: DEFAULT_KETTLEBELL_KG

    /** How the exercise was last done; the first time it takes the weight chosen so far. */
    private fun Exercise.lastDone(fallbackWeight: Int): Selection =
        asSelection(lastUsed[id], kettlebells.value, fallbackWeight).toPick()

    private fun updateSelection(transform: (Selection) -> Selection) {
        if (_setMode.value) {
            val id = _focusedId.value ?: return
            _set.update { list -> list.map { if (it.exercise?.id == id) transform(it) else it } }
        } else {
            _selection.update(transform)
        }
    }

    fun setWeight(weightKg: Int) = updateSelection { it.copy(weightKg = weightKg) }

    /** Null means no target: the set ends only by the pause. */
    fun setTargetReps(reps: Int?) = updateSelection { it.copy(targetReps = reps) }

    fun setWorkSeconds(seconds: Int) = updateSelection { it.copy(workSeconds = seconds.coerceIn(10, 600)) }

    fun setRestSeconds(seconds: Int) = updateSelection { it.copy(restSeconds = seconds.coerceIn(0, 600)) }

    /** Zero means unlimited rounds. */
    fun setRounds(rounds: Int) = updateSelection { it.copy(rounds = rounds.coerceIn(0, 50)) }

    /** Stores the choice for the workout screen. Returns false if nothing is selected. */
    fun confirm(): Boolean {
        if (_setMode.value) {
            val chosen = _set.value.map { it.toWorkout() }
            if (chosen.isEmpty()) return false
            graph.session.chooseAll(chosen.first(), chosen.drop(1))
            return true
        }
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

    private fun Selection.toWorkout() = ExerciseSelection(
        exercise = checkNotNull(exercise),
        weightKg = weightKg,
        targetReps = targetReps,
        workSeconds = workSeconds,
        restSeconds = restSeconds,
        rounds = rounds,
    )

    // Programs -----------------------------------------------------------------------------------

    /** Why the set cannot be saved under [name], in Russian; null when it can. */
    fun programNameProblem(name: String): String? {
        val wanted = name.trim()
        if (wanted.isEmpty()) return "Введите название."
        if (savedPrograms.value.any { Program.sameName(it.name, wanted) }) return "Программа с таким названием уже есть."
        return null
    }

    /**
     * Saves the set as a program under [name]. Returns false, and says why in [programNote],
     * when there is nothing to save; the writing itself goes on in the background. When the
     * saved programs cannot be read, the store writes nothing and [programNote] says so.
     */
    fun saveProgram(name: String): Boolean {
        val chosen = _set.value.map { ProgramExercise.of(it.toWorkout()) }
        if (chosen.isEmpty()) {
            _programNote.value = "Набор пуст: добавьте упражнения, чтобы сохранить программу."
            return false
        }
        programNameProblem(name)?.let { problem ->
            _programNote.value = problem
            return false
        }
        viewModelScope.launch {
            _programNote.value = try {
                when (val result = programs.save(name, chosen)) {
                    is Saving.Saved -> null
                    // The stored text cannot be read and was left as it is.
                    is Refused -> result.problem.message
                    // Another program got this name first, between the check and the writing.
                    Saving.NameTaken -> "Программа с таким названием уже есть."
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                "Программа «${name.trim()}» не сохранена. Попробуйте ещё раз."
            }
        }
        return true
    }

    /**
     * Puts the program into the set as the library and the inventory have it now, for editing
     * or for starting as any other set. What was in the set gives way; nothing gives way in
     * silence: whatever changed since the program was saved is said in [programNote]. An
     * exercise the library no longer has is left out. When the program has no exercise left,
     * the set stays as it was and [programNote] says why.
     */
    fun loadProgram(id: String) {
        val program = savedPrograms.value.firstOrNull { it.id == id } ?: return
        viewModelScope.launch {
            val loaded = try {
                val library = graph.repository.exercises().associateBy { it.id }
                program.load(library::get, graph.repository.observeKettlebells().first())
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _programNote.value = "Программа «${program.name}» не загрузилась. Попробуйте ещё раз."
                return@launch
            }
            if (loaded.selections.isNotEmpty()) {
                _setMode.value = true
                _set.value = loaded.selections.map { it.toPick() }
                _focusedId.value = _set.value.lastOrNull()?.exercise?.id
            }
            _programNote.value = loaded.note()
        }
    }

    /** Deletes the program; the screen asks first. When the saved programs cannot be read, the store writes nothing and [programNote] says so. */
    fun deleteProgram(id: String) {
        val name = savedPrograms.value.firstOrNull { it.id == id }?.name ?: return
        viewModelScope.launch {
            try {
                when (val result = programs.delete(id)) {
                    Deleting.Deleted -> Unit
                    is Refused -> _programNote.value = result.problem.message
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _programNote.value = "Программа «$name» не удалена. Попробуйте ещё раз."
            }
        }
    }

    fun clearProgramNote() {
        _programNote.value = null
    }

    private fun ExerciseSelection.toPick() = Selection(
        exercise = exercise,
        weightKg = weightKg,
        targetReps = targetReps,
        workSeconds = workSeconds,
        restSeconds = restSeconds,
        rounds = rounds,
    )

    private companion object {
        /** Exercises in the row of the recent ones. */
        const val RECENT = 6
    }
}
