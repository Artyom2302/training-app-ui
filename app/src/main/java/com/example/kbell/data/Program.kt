package com.example.kbell.data

import com.example.kbell.core.model.CatalogSearch
import com.example.kbell.core.model.CountingMode
import com.example.kbell.core.model.Exercise
import com.example.kbell.workout.DEFAULT_KETTLEBELL_KG
import com.example.kbell.workout.ExerciseSelection
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * One exercise of a saved program: what the pick screen chose for it. It is kept by its number
 * and its name, as a draft keeps it: the number finds the exercise in the library when the
 * program is loaded, the name says which one is gone when the library no longer has it.
 */
@Serializable
data class ProgramExercise(
    val exerciseId: Long,
    val exerciseName: String,
    val mode: String,
    /** The kettlebell in kilograms; 0 when the exercise is done without one. */
    val weightKg: Int,
    val targetReps: Int?,
    val workSeconds: Int,
    val restSeconds: Int,
    /** Rounds of an exercise counted by time; 0 means unlimited. */
    val rounds: Int,
) {
    companion object {
        fun of(selection: ExerciseSelection) = ProgramExercise(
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

/** A set of exercises saved under a name, to be loaded again as it was chosen. */
@Serializable
data class Program(
    /** Fixed for the life of the program, whatever happens to its name. */
    val id: String,
    val name: String,
    /** In the order they follow one another. */
    val exercises: List<ProgramExercise>,
    val savedAtMs: Long,
) {
    companion object {
        /** Names longer than this are cut by the screen that asks for them. */
        const val MAX_NAME = 60

        /** True when both spell the same name as people type it: «Утро» and «утро » are one program. */
        fun sameName(first: String, second: String): Boolean = CatalogSearch.plain(first) == CatalogSearch.plain(second)
    }
}

/** A program read against the library and the kettlebells as they are now. */
data class LoadedProgram(
    val program: Program,
    /** The exercises the library still has, in their order, ready for the set of the pick screen. Empty when it has none of them. */
    val selections: List<ExerciseSelection>,
    /** What is not as it was saved, one Russian line per exercise; empty when the program is as saved. */
    val changes: List<String>,
)

/**
 * Reads the program against the library and the inventory of now.
 *
 * An exercise the library no longer has is left out — nothing stands in for it — and said by
 * its place in the program. A kettlebell the inventory no longer has gives way to the lightest
 * one. Nothing is dropped or replaced in silence: every such case is a line of
 * [LoadedProgram.changes] for the screen to show.
 *
 * An exercise saved without a kettlebell comes back without one, whatever the inventory has.
 * Numbers a damaged file puts outside the steppers of the pick screen are brought back into
 * their range; nothing that the screen itself could choose is touched.
 *
 * @param library the exercises by their number; null for one the library no longer has.
 * @param inventory the kettlebell weights available now, in kilograms.
 */
fun Program.load(library: (Long) -> Exercise?, inventory: List<Int>): LoadedProgram {
    val changes = mutableListOf<String>()
    val kept = exercises.mapIndexedNotNull { index, item ->
        val exercise = library(item.exerciseId)
        if (exercise == null) changes += "Упражнение ${index + 1} «${item.exerciseName}» больше нет в каталоге и пропущено."
        exercise?.let { item to it }
    }
    val selections = kept.mapIndexed { index, (item, exercise) ->
        // Numbered as the set will show it, so that the line is found on the screen.
        val label = "${index + 1}. «${item.exerciseName}»"
        if (exercise.name != item.exerciseName) changes += "$label теперь называется «${exercise.name}»."
        val savedMode = CountingMode.entries.firstOrNull { it.name == item.mode }
        if (exercise.mode != savedMode) {
            changes += "$label теперь ${exercise.mode.section()}${savedMode?.let { ", а не ${it.section()}" } ?: ""}."
        }
        val weightKg = when {
            // Saved without a kettlebell: it stays without one, unless the exercise now needs one.
            item.weightKg <= 0 -> if (exercise.noEquipment) 0 else {
                lightestBell(inventory).also { changes += "$label теперь с гирей, поставлена гиря $it кг." }
            }
            exercise.noEquipment -> {
                changes += "$label теперь без гири."
                0
            }
            // The saved kettlebell is not in the inventory any more: the lightest one takes its
            // place, unless that is the very same weight — then nothing has changed for the person.
            item.weightKg !in inventory -> lightestBell(inventory).let { bell ->
                if (bell != item.weightKg) changes += "$label: гири ${item.weightKg} кг больше нет в инвентаре, поставлена гиря $bell кг."
                bell
            }
            else -> item.weightKg
        }
        ExerciseSelection(
            exercise = exercise,
            weightKg = weightKg,
            targetReps = if (exercise.mode == CountingMode.REPS) item.targetReps else null,
            workSeconds = item.workSeconds.coerceIn(MIN_WORK_SECONDS, MAX_SECONDS),
            restSeconds = item.restSeconds.coerceIn(0, MAX_SECONDS),
            rounds = item.rounds.coerceIn(0, MAX_ROUNDS),
        )
    }
    return LoadedProgram(this, selections, changes)
}

/** What the pick screen says about a program it just read: null when it is exactly as it was saved. */
fun LoadedProgram.note(): String? = when {
    // Nothing came out of it: the set stays as it was, and the lines say what was left out.
    selections.isEmpty() ->
        "Программа «${program.name}» не загрузилась, набор не изменён: её упражнений больше нет в каталоге." +
            changes.takeIf { it.isNotEmpty() }?.joinToString("\n", prefix = "\n").orEmpty()
    changes.isEmpty() -> null
    else -> "Программа «${program.name}» загружена с изменениями:\n" + changes.joinToString("\n")
}

/** The lightest kettlebell of the inventory, as an exercise that was never done takes it; the default one when there is none. */
private fun lightestBell(inventory: List<Int>): Int = inventory.firstOrNull { it > 0 } ?: DEFAULT_KETTLEBELL_KG

/** How the pick screen heads the exercises counted this way. */
private fun CountingMode.section(): String = when (this) {
    CountingMode.TIME -> "по времени"
    CountingMode.REPS -> "по повторениям"
}

/** The range of the steppers of the pick screen. */
private const val MIN_WORK_SECONDS = 10
private const val MAX_SECONDS = 600
private const val MAX_ROUNDS = 50

/** What the stored text of the programs holds. */
sealed interface StoredPrograms {
    /** The programs that are saved; none yet when the storage is empty. */
    data class Read(val programs: List<Program>) : StoredPrograms

    /**
     * The text is there but cannot be read. It is left exactly as it is: nothing is saved or
     * deleted over it, for it may still be read by a version that knows it.
     */
    data class Unreadable(val problem: ProgramCodec.Problem) : StoredPrograms
}

/** The saved programs as one document. [version] is raised when a field changes what it means. */
@Serializable
private data class ProgramFile(
    val programs: List<Program>,
    val version: Int = ProgramCodec.FORMAT,
)

/** Programs as they lie in storage: one text, always written whole. */
object ProgramCodec {
    /** The format written now. A text of another format is refused rather than read wrong. */
    const val FORMAT = 1

    /** Why a stored text cannot be read. [message] says it to the person, in Russian. */
    enum class Problem(val message: String) {
        READ_ERROR("Не удалось прочитать программы. Новые программы не сохраняются. Откройте экран выбора упражнений ещё раз."),
        DAMAGED(
            "Файл сохранённых программ повреждён и не читается. Чтобы не затереть его, " +
                "новые программы не сохраняются и старые не удаляются.",
        ),
        UNKNOWN_FORMAT(
            "Эта версия приложения не поддерживает формат программ. Новые программы не сохраняются. Обновите приложение.",
        ),
    }

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    fun encode(programs: List<Program>): String = json.encodeToString(ProgramFile(programs = programs))

    /**
     * What [text] holds. No text is an empty storage: nothing is saved yet, and it reads as no
     * program. A text that is damaged, says nonsense, or is of another format is
     * [StoredPrograms.Unreadable] — never an empty storage, so that it is never written over as one.
     */
    fun read(text: String?): StoredPrograms {
        if (text == null) return StoredPrograms.Read(emptyList())
        val file = runCatching { json.decodeFromString<ProgramFile>(text) }.getOrNull()
            ?: return StoredPrograms.Unreadable(Problem.DAMAGED)
        if (file.version != FORMAT) return StoredPrograms.Unreadable(Problem.UNKNOWN_FORMAT)
        if (!file.programs.sane()) return StoredPrograms.Unreadable(Problem.DAMAGED)
        return StoredPrograms.Read(file.programs)
    }

    /** True when these are programs as this version saves them: each with an id of its own, a name and at least one exercise. */
    private fun List<Program>.sane(): Boolean =
        all { it.id.isNotBlank() && it.name.isNotBlank() && it.exercises.isNotEmpty() } &&
            map { it.id }.toSet().size == size
}
