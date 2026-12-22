package com.example.kbell.core.recommendations

import com.example.kbell.core.model.BodySide
import com.example.kbell.core.model.CountingMode
import com.example.kbell.core.model.Exercise
import com.example.kbell.core.model.Muscle
import com.example.kbell.core.model.SetRating
import com.example.kbell.core.model.Sides

/** One saved set with everything the advice rules need. */
data class LoggedSet(
    val exercise: Exercise,
    val weightKg: Int,
    val reps: Int,
    val durationMs: Long,
    val side: BodySide?,
    val rating: SetRating?,
)

data class WorkoutLog(
    val id: Long,
    val startedAt: Long,
    val endedAt: Long,
    val sets: List<LoggedSet>,
)

// ---------------------------------------------------------------------------------------------
// Load per muscle
// ---------------------------------------------------------------------------------------------

object LoadModel {
    /** Share of a set's load credited to each secondary muscle group. */
    const val SECONDARY_SHARE = 0.5

    /** Milliseconds of a time-based set that count as one repetition. */
    const val MS_PER_REP = 2000.0

    /** Load of one set in kilogram-reps. */
    fun setLoad(set: LoggedSet): Double {
        val reps = if (set.exercise.mode == CountingMode.TIME) set.durationMs / MS_PER_REP else set.reps.toDouble()
        return set.weightKg * reps
    }

    /**
     * Load of every muscle group. The whole load goes to each primary muscle of the exercise
     * and [SECONDARY_SHARE] of it to each secondary one.
     */
    fun byMuscle(sets: List<LoggedSet>): Map<Muscle, Double> {
        val result = Muscle.entries.associateWith { 0.0 }.toMutableMap()
        for (set in sets) {
            val load = setLoad(set)
            val primary = set.exercise.primaryMuscles
            val secondary = set.exercise.secondaryMuscles
            if (primary.isNotEmpty()) primary.forEach { result[it] = result.getValue(it) + load / primary.size }
            if (secondary.isNotEmpty()) secondary.forEach { result[it] = result.getValue(it) + load * SECONDARY_SHARE / secondary.size }
        }
        return result
    }

    /**
     * Time spent on exercises without equipment. They carry no weight, so the load says nothing
     * of them; the time is shown apart from it.
     */
    fun timeWithoutBell(sets: List<LoggedSet>): Long = sets.filter { it.exercise.noEquipment }.sumOf { it.durationMs }
}

// ---------------------------------------------------------------------------------------------
// Balance between muscle groups
// ---------------------------------------------------------------------------------------------

data class BalanceAdvice(
    val muscle: Muscle,
    /** Share of the total load, 0..1. */
    val share: Double,
    val lagging: Boolean,
    /** Catalog exercises that mainly train the muscle and were not performed in the period. */
    val suggestions: List<Exercise>,
)

object BalanceRule {
    /** A muscle lags when it gets less than this share of an even split. */
    const val LAGGING_FACTOR = 0.5

    fun evaluate(sets: List<LoggedSet>, catalog: List<Exercise>): List<BalanceAdvice> {
        val load = LoadModel.byMuscle(sets)
        val total = load.values.sum()
        if (total <= 0.0) return emptyList()
        val performed = sets.map { it.exercise.id }.toSet()
        // An exercise without equipment adds nothing to the load, but its muscles were trained
        // all the same: they are not reported as neglected.
        val trainedWithoutBell = sets.filter { it.exercise.noEquipment }
            .flatMap { it.exercise.primaryMuscles + it.exercise.secondaryMuscles }
            .toSet()
        val evenShare = 1.0 / Muscle.entries.size
        return Muscle.entries.map { muscle ->
            val share = load.getValue(muscle) / total
            val lagging = share < evenShare * LAGGING_FACTOR && muscle !in trainedWithoutBell
            BalanceAdvice(
                muscle = muscle,
                share = share,
                lagging = lagging,
                suggestions = if (lagging) {
                    catalog.filter { muscle in it.primaryMuscles && it.id !in performed }
                } else emptyList(),
            )
        }
    }
}

data class SideAdvice(
    val exercise: Exercise,
    val weakSide: BodySide,
    val weakAmount: Int,
    val strongAmount: Int,
)

object SideBalanceRule {
    /** The weaker side lags when it did less than this share of the stronger side. */
    const val LAGGING_FACTOR = 0.7

    /** For one-arm exercises, compares the volume of the left and the right side. */
    fun evaluate(sets: List<LoggedSet>): List<SideAdvice> {
        val exercises = sets.associate { it.exercise.id to it.exercise }
        return sets
            .filter { it.exercise.sides == Sides.UNILATERAL && it.side != null }
            .groupBy { it.exercise.id }
            .mapNotNull { (id, group) ->
                val exercise = exercises.getValue(id)
                val timed = exercise.mode == CountingMode.TIME
                val left = group.filter { it.side == BodySide.LEFT }.sumOf { if (timed) (it.durationMs / 1000).toInt() else it.reps }
                val right = group.filter { it.side == BodySide.RIGHT }.sumOf { if (timed) (it.durationMs / 1000).toInt() else it.reps }
                val (weakSide, weak, strong) = if (left <= right) {
                    Triple(BodySide.LEFT, left, right)
                } else {
                    Triple(BodySide.RIGHT, right, left)
                }
                if (strong <= 0 || weak >= strong * LAGGING_FACTOR) return@mapNotNull null
                SideAdvice(exercise, weakSide, weak, strong)
            }
    }
}

// ---------------------------------------------------------------------------------------------
// Progression
// ---------------------------------------------------------------------------------------------

enum class ProgressionKind { HEAVIER_BELL, HARDER_VARIATION, MORE_VOLUME }

data class ProgressionAdvice(
    val exercise: Exercise,
    val weightKg: Int,
    val kind: ProgressionKind,
    val targetWeightKg: Int?,
    val nextExercise: Exercise?,
)

object ProgressionRule {
    /** Consecutive workouts in which everything must feel easy before progressing. */
    const val WORKOUTS = 2

    /**
     * An exercise is ready to progress when in each of its last [WORKOUTS] workouts every
     * rated set was "easy" and at least one set was rated. The next step is the lightest
     * kettlebell heavier than the one used; without one, a harder variation of the exercise
     * from the catalog; without one, 20% more volume.
     */
    fun evaluate(
        workoutsOldToNew: List<WorkoutLog>,
        inventory: List<Int>,
        catalog: List<Exercise>,
    ): List<ProgressionAdvice> {
        val appearances = LinkedHashMap<Long, MutableList<List<LoggedSet>>>()
        val exercises = HashMap<Long, Exercise>()
        for (workout in workoutsOldToNew) {
            for ((id, sets) in workout.sets.groupBy { it.exercise.id }) {
                appearances.getOrPut(id) { mutableListOf() }.add(sets)
                exercises[id] = sets.first().exercise
            }
        }
        val byId = catalog.associateBy { it.id }
        return appearances.mapNotNull { (id, history) ->
            val recent = history.takeLast(WORKOUTS)
            if (recent.size < WORKOUTS) return@mapNotNull null
            val allEasy = recent.all { sets ->
                val rated = sets.mapNotNull { it.rating }
                rated.isNotEmpty() && rated.all { it == SetRating.EASY }
            }
            if (!allEasy) return@mapNotNull null

            val exercise = exercises.getValue(id)
            val weight = recent.last().maxOf { it.weightKg }
            // An exercise without equipment has no bell to make heavier.
            val heavier = inventory.filter { it > weight }.minOrNull()?.takeUnless { exercise.noEquipment }
            val next = exercise.nextStepExerciseId?.let(byId::get)
            when {
                heavier != null -> ProgressionAdvice(exercise, weight, ProgressionKind.HEAVIER_BELL, heavier, null)
                next != null -> ProgressionAdvice(exercise, weight, ProgressionKind.HARDER_VARIATION, null, next)
                else -> ProgressionAdvice(exercise, weight, ProgressionKind.MORE_VOLUME, null, null)
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Which workouts to look at, and how the advice is worded
// ---------------------------------------------------------------------------------------------

object AdviceWindow {
    private const val DAY_MS = 24L * 60 * 60 * 1000

    /** Workouts of the last [days] days; if there are fewer than [minWorkouts], the last [minWorkouts] workouts. */
    fun select(
        workoutsOldToNew: List<WorkoutLog>,
        now: Long,
        days: Int = 7,
        minWorkouts: Int = 3,
    ): List<WorkoutLog> {
        val since = now - days * DAY_MS
        val recent = workoutsOldToNew.filter { it.endedAt >= since }
        return if (recent.size >= minWorkouts) recent else workoutsOldToNew.takeLast(minWorkouts)
    }
}

/** A line of advice ready to show or to save into the plan for the next workout. */
data class Advice(val title: String, val detail: String, val exerciseId: Long? = null)

object AdviceText {
    private const val PERIOD = "за последние 7 дней"

    fun balance(advice: BalanceAdvice): Advice {
        val percent = Math.round(advice.share * 100).toInt()
        val title = "Мало нагрузки: ${advice.muscle.label}"
        val detail = if (advice.suggestions.isEmpty()) {
            "На группу «${advice.muscle.label}» приходится $percent% объёма $PERIOD. " +
                "Подходящего упражнения в библиотеке нет — покажите образец на камеру."
        } else {
            val names = advice.suggestions.joinToString(", ") { "«${it.name}»" }
            "На группу «${advice.muscle.label}» приходится $percent% объёма $PERIOD. Добавьте: $names."
        }
        return Advice(title, detail, advice.suggestions.firstOrNull()?.id)
    }

    fun side(advice: SideAdvice): Advice {
        val timed = advice.exercise.mode == CountingMode.TIME
        val unit = if (timed) "секунд" else "повторений"
        // The side as the exercise means it: "левая сторона", or "опора на левую сторону" for a side plank.
        val weak = advice.exercise.sideRole.labelOf(advice.weakSide).replaceFirstChar { it.uppercase() }
        return Advice(
            title = "Стороны не в балансе: ${advice.exercise.name}",
            detail = "$weak отстаёт: ${advice.weakAmount} против ${advice.strongAmount} $unit. Добавьте подход на слабую сторону.",
            exerciseId = advice.exercise.id,
        )
    }

    fun progression(advice: ProgressionAdvice): Advice {
        val title = "Пора усложнить: ${advice.exercise.name}"
        // An exercise without equipment was not done with any bell, and none is named.
        val felt = if (advice.exercise.noEquipment) "Два тренировки подряд было легко." else "Два тренировки подряд было легко с ${advice.weightKg} кг."
        val detail = when (advice.kind) {
            ProgressionKind.HEAVIER_BELL -> "$felt Возьмите ${advice.targetWeightKg} кг."
            ProgressionKind.HARDER_VARIATION -> "$felt, а гирей тяжелее нет. Попробуйте усложнённый вариант: «${advice.nextExercise?.name}»."
            ProgressionKind.MORE_VOLUME -> "$felt Добавьте около 20% повторений или времени за подход."
        }
        return Advice(title, detail, advice.exercise.id)
    }
}
