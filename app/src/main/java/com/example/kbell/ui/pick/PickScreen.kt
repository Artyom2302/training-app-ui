package com.example.kbell.ui.pick

import android.content.res.Configuration
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardColors
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.kbell.core.model.CountingMode
import com.example.kbell.core.model.Equipment
import com.example.kbell.core.model.Exercise
import com.example.kbell.core.model.Muscle
import com.example.kbell.core.model.Ru
import com.example.kbell.ui.NumberChosen
import com.example.kbell.ui.Stepper
import com.example.kbell.ui.appGraph
import com.example.kbell.ui.TARGET_REP_CHOICES

/** Choosing the next exercise, or a set of exercises to run one after another. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PickScreen(onBack: () -> Unit, onNext: () -> Unit) {
    val graph = appGraph()
    val vm: PickViewModel = viewModel(factory = graph.viewModelFactory)
    val exercises by vm.exercises.collectAsStateWithLifecycle()
    val shown by vm.shown.collectAsStateWithLifecycle()
    val query by vm.query.collectAsStateWithLifecycle()
    val muscle by vm.muscle.collectAsStateWithLifecycle()
    val equipment by vm.equipment.collectAsStateWithLifecycle()
    val narrowed by vm.narrowed.collectAsStateWithLifecycle()
    val muscles by vm.muscles.collectAsStateWithLifecycle()
    val recent by vm.recent.collectAsStateWithLifecycle()
    val sharedNames by vm.sharedNames.collectAsStateWithLifecycle()
    val kettlebells by vm.kettlebells.collectAsStateWithLifecycle()
    val selection by vm.selection.collectAsStateWithLifecycle()
    val setMode by vm.setMode.collectAsStateWithLifecycle()
    val set by vm.set.collectAsStateWithLifecycle()
    val focusedId by vm.focusedId.collectAsStateWithLifecycle()
    val savedPrograms by vm.savedPrograms.collectAsStateWithLifecycle()
    val programNote by vm.programNote.collectAsStateWithLifecycle()
    val storageProblem by vm.programStorageProblem.collectAsStateWithLifecycle()
    // What is asked about programs: the name of a new one, a deletion, and the replacing of the set.
    var saving by rememberSaveable { mutableStateOf(false) }
    var deletingId by rememberSaveable { mutableStateOf<String?>(null) }
    var replacingId by rememberSaveable { mutableStateOf<String?>(null) }
    // Wide, the screen is short: the set and the button share one row, so the list keeps its height.
    val wide = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE

    /** The name as the list shows it: an exercise shown by the user that goes by a built-in name says so. */
    fun nameOf(exercise: Exercise): String =
        if (!exercise.builtIn && exercise.name in sharedNames) "${exercise.name} (ваше)" else exercise.name

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (setMode) "Набор упражнений" else "Выбор упражнения") },
                navigationIcon = { TextButton(onClick = onBack) { Text("Назад") } },
            )
        },
        bottomBar = {
            Surface(shadowElevation = 8.dp) {
                val startButton: @Composable (Modifier) -> Unit = { modifier ->
                    Button(
                        onClick = { if (vm.confirm()) onNext() },
                        enabled = if (setMode) set.isNotEmpty() else selection.exercise != null || selection.auto,
                        modifier = modifier.height(52.dp),
                    ) {
                        Text(
                            when {
                                setMode -> "Начать набор: ${Ru.exercises(set.size)}"
                                selection.auto -> "Далее: показать движение"
                                else -> "Далее: постановка в кадр"
                            },
                        )
                    }
                }
                if (wide && setMode && set.isNotEmpty()) {
                    Row(
                        Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        SetChips(set, sharedNames, vm::removeFromSet, Modifier.weight(1f))
                        startButton(Modifier)
                    }
                } else {
                    Column(Modifier.padding(start = 16.dp, end = 16.dp)) {
                        if (setMode && set.isNotEmpty()) SetChips(set, sharedNames, vm::removeFromSet, Modifier.fillMaxWidth())
                        startButton(Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 16.dp))
                    }
                }
            }
        },
    ) { padding ->
        val builtIn = shown.filter { it.builtIn }
        val byReps = builtIn.filter { it.mode == CountingMode.REPS }
        val byTime = builtIn.filter { it.mode == CountingMode.TIME }
        val own = shown.filter { !it.builtIn }

        /** The options of an exercise when they are open: the chosen one, or the one being edited in the set. */
        fun optionsFor(exercise: Exercise): PickViewModel.Selection? =
            if (setMode) {
                set.firstOrNull { it.exercise?.id == exercise.id }?.takeIf { focusedId == exercise.id }
            } else {
                selection.takeIf { it.exercise?.id == exercise.id }
            }

        /** Place of an exercise in the set from 1; 0 when it is not in the set. */
        fun placeOf(exercise: Exercise): Int {
            val index = set.indexOfFirst { it.exercise?.id == exercise.id }
            return if (setMode && index >= 0) index + 1 else 0
        }

        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item { ModeChips(setMode, vm::setSetMode) }
            if (setMode) {
                item {
                    Text(
                        "Нажимайте упражнения по порядку — тренировка пройдёт их по очереди. " +
                            "У каждого своя гиря.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                item {
                    ProgramsSection(
                        programs = savedPrograms,
                        storageProblem = storageProblem,
                        note = programNote,
                        set = set,
                        vm = vm,
                        onSave = { saving = true },
                        onLoad = { program -> if (set.isEmpty()) vm.loadProgram(program.id) else replacingId = program.id },
                        onDelete = { program -> deletingId = program.id },
                    )
                }
            } else {
                item { AutoCard(selection, kettlebells, vm) }
            }
            item {
                SearchAndFilters(
                    query = query,
                    muscles = muscles,
                    muscle = muscle,
                    equipment = equipment,
                    vm = vm,
                )
            }
            // The recent ones are a shortcut to the cards below; with a search on, the list is already short.
            if (!narrowed && recent.isNotEmpty()) {
                item { SectionTitle("Недавние") }
                item { RecentChips(recent, ::nameOf) { vm.tap(it) } }
            }
            if (exercises.isEmpty()) {
                item { Text("Упражнения загружаются…") }
            } else if (shown.isEmpty()) {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("По этому запросу ничего нет.", style = MaterialTheme.typography.bodyMedium)
                        TextButton(onClick = vm::clearNarrowing) { Text("Сбросить поиск и фильтры") }
                    }
                }
            }
            if (byReps.isNotEmpty()) {
                item { SectionTitle("По повторениям") }
                items(byReps, key = { "reps-${it.id}" }) {
                    ExerciseCard(it, nameOf(it), setMode, placeOf(it), optionsFor(it), kettlebells, vm)
                }
            }
            if (byTime.isNotEmpty()) {
                item { SectionTitle("По времени") }
                items(byTime, key = { "time-${it.id}" }) {
                    ExerciseCard(it, nameOf(it), setMode, placeOf(it), optionsFor(it), kettlebells, vm)
                }
            }
            if (own.isNotEmpty()) {
                item { SectionTitle("Показанные вами") }
                items(own, key = { "own-${it.id}" }) {
                    ExerciseCard(it, nameOf(it), setMode, placeOf(it), optionsFor(it), kettlebells, vm)
                }
            }
            if (kettlebells.isEmpty()) {
                item {
                    Text(
                        "Список гирь пуст. Добавьте веса в настройках или продолжите с весом по умолчанию.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        }
    }

    if (saving && storageProblem == null) SaveProgramDialog(vm, onDismiss = { saving = false })
    savedPrograms.firstOrNull { it.id == deletingId }?.let { program ->
        ConfirmDialog(
            title = "Удалить программу?",
            text = "Программа «${program.name}» будет удалена без возможности восстановления.",
            confirm = "Удалить",
            onConfirm = {
                vm.deleteProgram(program.id)
                deletingId = null
            },
            onDismiss = { deletingId = null },
        )
    }
    savedPrograms.firstOrNull { it.id == replacingId }?.let { program ->
        ConfirmDialog(
            title = "Заменить набор?",
            text = "Собранный набор будет заменён программой «${program.name}».",
            confirm = "Заменить",
            onConfirm = {
                vm.loadProgram(program.id)
                replacingId = null
            },
            onDismiss = { replacingId = null },
        )
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.secondary,
        modifier = Modifier.padding(top = 8.dp),
    )
}

/** One exercise as before, or a set of them one after another. */
@Composable
private fun ModeChips(setMode: Boolean, onMode: (Boolean) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(selected = !setMode, onClick = { onMode(false) }, label = { Text("Одно упражнение") })
        FilterChip(selected = setMode, onClick = { onMode(true) }, label = { Text("Набор упражнений") })
    }
}

/** The search by name and synonym, and the filters by muscles and by equipment. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SearchAndFilters(
    query: String,
    muscles: List<Muscle>,
    muscle: Muscle?,
    equipment: Equipment,
    vm: PickViewModel,
) {
    OutlinedTextField(
        value = query,
        onValueChange = vm::setQuery,
        label = { Text("Поиск по названию") },
        singleLine = true,
        trailingIcon = {
            if (query.isNotEmpty()) {
                IconButton(onClick = { vm.setQuery("") }) { Text("✕", textAlign = TextAlign.Center) }
            }
        },
        modifier = Modifier.fillMaxWidth(),
    )
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(selected = muscle == null, onClick = { vm.setMuscle(null) }, label = { Text("Все мышцы") })
        muscles.forEach { group ->
            FilterChip(
                selected = muscle == group,
                onClick = { vm.setMuscle(if (muscle == group) null else group) },
                label = { Text(group.label) },
            )
        }
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Equipment.entries.forEach { kind ->
            FilterChip(selected = equipment == kind, onClick = { vm.setEquipment(kind) }, label = { Text(kind.label) })
        }
    }
}

/** The exercises done most recently, as a shortcut to their cards. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RecentChips(recent: List<Exercise>, nameOf: (Exercise) -> String, onPick: (Exercise) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        recent.forEach { exercise ->
            FilterChip(selected = false, onClick = { onPick(exercise) }, label = { Text(nameOf(exercise)) })
        }
    }
}

/** The exercises of the set so far, in their order; a cross takes one out. */
@Composable
private fun SetChips(
    set: List<PickViewModel.Selection>,
    sharedNames: Set<String>,
    onRemove: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier
            .padding(top = 8.dp)
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        set.forEachIndexed { index, item ->
            val exercise = item.exercise ?: return@forEachIndexed
            // Two exercises may share a name; the one shown by the user says so.
            val name = if (!exercise.builtIn && exercise.name in sharedNames) "${exercise.name} (ваше)" else exercise.name
            Surface(shape = MaterialTheme.shapes.small, color = MaterialTheme.colorScheme.secondaryContainer) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        listOf("${index + 1}. $name", item.weightKg.takeIf { it > 0 }?.let { "$it кг" } ?: "")
                            .filter { it.isNotEmpty() }.joinToString(" · "),
                        style = MaterialTheme.typography.labelLarge,
                        modifier = Modifier.padding(start = 12.dp),
                    )
                    IconButton(onClick = { onRemove(exercise.id) }, modifier = Modifier.size(36.dp)) {
                        Text("✕", textAlign = TextAlign.Center)
                    }
                }
            }
        }
    }
}

/** The first card of the list: let the app name the exercise from the movement itself. */
@Composable
private fun AutoCard(
    selection: PickViewModel.Selection,
    weights: List<Int>,
    vm: PickViewModel,
) {
    val selected = selection.auto
    Card(
        onClick = vm::chooseAuto,
        modifier = Modifier.fillMaxWidth(),
        colors = cardColors(selected),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Определить по движению", style = MaterialTheme.typography.titleMedium)
            Text(
                "Начните делать упражнение — приложение узнаёт его по первым повторениям " +
                    "и сразу посчитает повторения и подходы.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (selected) {
                Text("Гиря", style = MaterialTheme.typography.titleSmall)
                WeightChips(selection.weightKg, weights, vm::setWeight)
            }
        }
    }
}

@Composable
private fun cardColors(selected: Boolean): CardColors = CardDefaults.cardColors(
    containerColor = if (selected) {
        MaterialTheme.colorScheme.primaryContainer
    } else {
        MaterialTheme.colorScheme.surfaceVariant
    },
)

@Composable
private fun WeightChips(selected: Int, weights: List<Int>, onPick: (Int) -> Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        weights.forEach { weightKg ->
            FilterChip(
                selected = selected == weightKg,
                onClick = { onPick(weightKg) },
                label = { Text("$weightKg кг") },
            )
        }
    }
}

/**
 * One exercise of the list. [place] is its place in the set from 1, or 0 when it is not in the set.
 * [options] are shown while the exercise is the chosen one, or the one being edited in the set.
 */
@Composable
private fun ExerciseCard(
    exercise: Exercise,
    name: String,
    setMode: Boolean,
    place: Int,
    options: PickViewModel.Selection?,
    weights: List<Int>,
    vm: PickViewModel,
) {
    val selected = if (setMode) place > 0 else options != null
    Card(
        onClick = { vm.tap(exercise) },
        modifier = Modifier.fillMaxWidth(),
        colors = cardColors(selected),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                if (place > 0) "$place. $name" else name,
                style = MaterialTheme.typography.titleMedium,
            )
            Text(
                exercise.description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                exercise.primaryMuscles.joinToString(" · ") { it.label },
                style = MaterialTheme.typography.labelMedium,
            )
            // How the exercise is counted and what else is special about it, one label each, said before it starts.
            Traits(exercise)
            options?.let {
                Options(
                    selection = it,
                    weights = weights,
                    exercise = exercise,
                    vm = vm,
                    onRemove = if (setMode) ({ vm.removeFromSet(exercise.id) }) else null,
                )
            }
        }
    }
}

/** What is special about the exercise, one small label per thing. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Traits(exercise: Exercise) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        exercise.traits.forEach { label -> Trait(label) }
    }
}

@Composable
private fun Trait(label: String) {
    Surface(shape = MaterialTheme.shapes.small, color = MaterialTheme.colorScheme.secondaryContainer) {
        Text(
            label,
            style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
        )
    }
}

/** [onRemove] is shown for an exercise of the set; null hides it. */
@Composable
private fun Options(
    selection: PickViewModel.Selection,
    weights: List<Int>,
    exercise: Exercise,
    vm: PickViewModel,
    onRemove: (() -> Unit)?,
) {
    if (exercise.noEquipment) {
        // Done with the body alone: there is no kettlebell to choose, and none is put in its place.
        Text("Без инвентаря", style = MaterialTheme.typography.titleSmall)
    } else {
        Text("Гиря", style = MaterialTheme.typography.titleSmall)
        WeightChips(selection.weightKg, weights, vm::setWeight)
    }

    if (exercise.mode == CountingMode.REPS) {
        Text("Цель по повторениям в подходе", style = MaterialTheme.typography.titleSmall)
        NumberChosen(TARGET_REP_CHOICES, selection.targetReps, onPick = vm::setTargetReps)
    } else {
        Stepper("Работа, секунд", selection.workSeconds, step = 5, range = 10..600, onChange = vm::setWorkSeconds)
        Stepper("Отдых, секунд", selection.restSeconds, step = 5, range = 0..600, onChange = vm::setRestSeconds)
        Stepper(
            "Круги",
            selection.rounds,
            step = 1,
            range = 0..50,
            onChange = vm::setRounds,
            zeroLabel = "Без ограничения",
        )
    }
    onRemove?.let { TextButton(onClick = it) { Text("Убрать из набора") } }
}
