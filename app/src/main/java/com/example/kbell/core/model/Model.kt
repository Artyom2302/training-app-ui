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
) {
    /** How the exercise is counted, for the screens. */
    val counting: Counting
        get() = if (mode == CountingMode.TIME) Counting.BY_TIME else Counting.BY_CAMERA

    /** True when the exercise can be recognised from its movement before it is chosen. */
    val recognisable: Boolean get() = template != null

    /** True when a kettlebell is part of the exercise: one is chosen, carried and counted. */
    val withBell: Boolean get() = !noEquipment
}

/** How a set of the exercise is measured. */
enum class Counting(val label: String) {
    BY_TIME("по таймеру"),
    BY_CAMERA("счёт камерой"),
}

/** How the exercise is counted, as a card says it before the exercise starts. */
fun Exercise.countingLabel(): String = buildString {
    append(counting.label)
    if (mode == CountingMode.TIME) {
        append(" · круг $workSeconds с, отдых $restSeconds с")
        if (sides == Sides.UNILATERAL) append(if (sideRole == SideRole.SUPPORT) " · опора по очереди" else " · стороны по очереди")
    } else if (recognisable) {
        append(" · узнаётся по движению")
    }
    if (noEquipment) append(" · без гири")
}
