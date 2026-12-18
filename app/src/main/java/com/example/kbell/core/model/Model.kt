package com.example.kbell.core.model

import kotlinx.serialization.Serializable

/** How a set is measured for an exercise. */
enum class CountingMode { REPS, TIME }

/** Whether the exercise is performed with both arms at once or one side at a time. */
enum class Sides { BILATERAL, UNILATERAL }

enum class BodySide(val label: String) { LEFT("левая"), RIGHT("правая") }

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
)
