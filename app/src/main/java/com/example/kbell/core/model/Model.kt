package com.example.kbell.core.model

import kotlinx.serialization.Serializable

/** How a set is measured for an exercise. */
enum class CountingMode { REPS, TIME }

/** Whether the exercise is performed with both arms at once or one side at a time. */
enum class Sides { BILATERAL, UNILATERAL }

enum class BodySide(
    val label: String,
    /** The same side as the object of an action: «опора на левую сторону». */
    val accusative: String,
) { LEFT("левая", "левую"), RIGHT("правая", "правую") }

/** What the side of a one-sided exercise means: the side that works, or the one the body rests on. */
enum class SideRole {
    WORKING,
    SUPPORT;

    /** The side as the exercise means it, in the nominative: «левая сторона» or «опора на левую сторону». */
    fun labelOf(side: BodySide): String = if (this == SUPPORT) "опора на ${side.accusative} сторону" else "${side.label} сторона"

    /** The same, short enough for a line of a list: «левая» or «опора на левую». */
    fun shortOf(side: BodySide): String = if (this == SUPPORT) "опора на ${side.accusative}" else side.label
}

enum class Muscle(val label: String) {
    QUADS("Ноги"),
    POSTERIOR("Ягодицы и задняя поверхность бедра"),
    BACK("Спина"),
    CHEST("Грудь"),
    SHOULDERS("Плечи"),
    ARMS("Руки"),
    CORE("Кор"),
}

enum class SetRating(val label: String) { EASY("Легко"), NORMAL("Нормально"), HARD("Тяжело") }

/** Skeleton-derived signals a rep counter can follow. */
enum class SignalId(val label: String) {
    WRIST_HEIGHT("Высота запястья"),
    KNEE_ANGLE("Угол в колене"),
    ELBOW_ANGLE("Угол в локте"),
    HIP_HEIGHT("Высота таза"),
}

/**
 * Hysteresis thresholds for one signal.
 *
 * A rep is counted when the signal crosses [enter] on the way to the working extreme and then
 * crosses [exit] on the way back. `enter < exit` means the extreme is a low point (squat),
 * `enter > exit` means the extreme is a high point (press).
 *
 * [bellAtChest]: the exercise keeps the bell at the chest, and the signal does not say where the
 * bell is. A cycle then counts only if both wrists are at the chest when it completes, so a bend
 * for the bell or a step with empty hands is refused.
 */
@Serializable
data class RepRule(
    val signal: SignalId,
    val enter: Double,
    val exit: Double,
    val bellAtChest: Boolean = false,
)

enum class SetKind { REPS, TIMED }

data class Exercise(
    val id: Long,
    val name: String,
    val description: String,
    val mode: CountingMode,
    val sides: Sides,
    val primaryMuscles: List<Muscle>,
    val secondaryMuscles: List<Muscle>,
    val rule: RepRule?,
    val workSeconds: Int,
    val restSeconds: Int,
    val nextStepExerciseId: Long?,
    val builtIn: Boolean,
    /** How the exercise looks in body signals; null when it cannot be recognised by motion. */
    val template: MotionTemplate? = null,
    /** Done with the body alone: no kettlebell is chosen for it, and none is counted in the load. */
    val noEquipment: Boolean = false,
    /** What a side means when the exercise is done one side at a time. */
    val sideRole: SideRole = SideRole.WORKING,
    /** Other names the exercise goes by, so that the pick screen finds it by any of them. */
    val synonyms: List<String> = emptyList(),
) {
    /** How the exercise is counted, for the screens. */
    val counting: Counting
        get() = if (mode == CountingMode.TIME) Counting.BY_TIME else Counting.BY_CAMERA

    /** True when the exercise can be recognised from its movement before it is chosen. */
    val recognisable: Boolean get() = template != null

    /** True when a kettlebell is part of the exercise: one is chosen, carried and counted. */
    val withBell: Boolean get() = !noEquipment

    /** What is special about the exercise, as the labels on its card say one by one. */
    val traits: List<String>
        get() = buildList {
            add(counting.label)
            if (recognisable) add("автоопределение")
            if (noEquipment) add("без гири")
            if (sides == Sides.UNILATERAL) add(if (sideRole == SideRole.SUPPORT) "опора по очереди" else "стороны по очереди")
        }
}

/** How a set of the exercise is measured. */
enum class Counting(val label: String) {
    BY_TIME("по таймеру"),
    BY_CAMERA("счёт камерой"),
}

/** What the pick screen offers to look for: a name, and how the exercise is done. */
enum class Equipment(val label: String) {
    ANY("Любой инвентарь"),
    WITH_BELL("С гирей"),
    WITHOUT_BELL("Без гири"),
}

/** Finding exercises in the library. */
object CatalogSearch {
    private val spaces = Regex("\\s+")

    /** Lower case, ё as е, and no punctuation: the way people type a name. */
    fun plain(text: String): String =
        text.trim().lowercase().replace('ё', 'е').trim('"', '«', '»', '.', '!', ',', '?').replace(spaces, " ")

    /**
     * True when every word of the [query] is part of the name or of one of the synonyms of the
     * exercise. An empty query fits everything.
     */
    fun matches(exercise: Exercise, query: String): Boolean {
        val words = plain(query).split(' ').filter { it.isNotEmpty() }
        if (words.isEmpty()) return true
        val known = (listOf(exercise.name) + exercise.synonyms).map(::plain)
        return words.all { word -> known.any { it.contains(word) } }
    }

    /**
     * The exercises the pick screen lists under a search and its filters, in the order they came:
     * by a word of the name or of a synonym, by a muscle group they train, by their equipment.
     */
    fun filter(
        exercises: List<Exercise>,
        query: String,
        muscle: Muscle?,
        equipment: Equipment,
    ): List<Exercise> = exercises.filter { exercise ->
        matches(exercise, query) &&
            (muscle == null || muscle in exercise.primaryMuscles || muscle in exercise.secondaryMuscles) &&
            when (equipment) {
                Equipment.ANY -> true
                Equipment.WITH_BELL -> exercise.withBell
                Equipment.WITHOUT_BELL -> exercise.noEquipment
            }
    }
}
