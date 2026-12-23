package com.example.kbell.core.progress

/**
 * Progress over the journal for the history screen: which exercises were done, with which
 * kettlebell and counted how, and what each workout added up to. A pure reading of the saved
 * sets — the screen chooses what to show and draws what comes out of here.
 */

/** How a result is measured. */
enum class Measure { REPS, TIME }

/** One saved set as progress reads it: only what the journal entry says about it. */
data class ProgressSet(
    val exerciseId: Long,
    /** The name copied into the entry when the set was saved. */
    val exerciseName: String,
    /** The kettlebell the set was done with; 0 when the exercise goes without one. */
    val weightKg: Int,
    /** True when the set was counted by time rather than by repetitions. */
    val timed: Boolean,
    val reps: Int,
    val durationMs: Long,
)

/** A workout of the journal; [sets] in the order they were done. */
data class JournalWorkout(
    val id: Long,
    val startedAt: Long,
    val sets: List<ProgressSet>,
)

/** What a workout added up to over all of its exercises. */
data class WorkoutTotals(
    val exercises: Int,
    /** Repetitions of the sets counted by repetitions. */
    val reps: Int,
    /** Time of the sets counted by time. */
    val timedMs: Long,
)

/**
 * An exercise with one kettlebell, counted one way: one line of the chart. The same exercise
 * with the same kettlebell is another line once it comes to be counted by time instead of by
 * repetitions: repetitions stay repetitions, and both stay to be looked at.
 */
data class SeriesKey(
    val exerciseId: Long,
    val weightKg: Int,
    val measure: Measure,
)

/** An exercise as the journal holds it. */
data class JournalExercise(
    val id: Long,
    /** The name of its latest set: the journal keeps the name each set was saved under. */
    val name: String,
    /** The name as the screen says it: with the number of the exercise when another one goes by the same name. */
    val label: String,
    /** Every way it was done, the latest first. */
    val variants: List<SeriesKey>,
    /** When it was last done. */
    val lastDoneAt: Long,
) {
    /** The way it was last done. */
    val lastKey: SeriesKey get() = variants.first()

    /** Every kettlebell it was done with, the lightest first; 0 stands for without one. */
    val weights: List<Int> get() = variants.map { it.weightKg }.distinct().sorted()

    /** True when it took more than one kettlebell: the weight is then chosen on the screen. */
    val withChoiceOfWeight: Boolean get() = weights.size > 1

    /** The ways one kettlebell was counted in, repetitions first; more than one is a choice on the screen. */
    fun measures(weightKg: Int): List<Measure> =
        variants.filter { it.weightKg == weightKg }.map { it.measure }.sortedBy { it.ordinal }

    /**
     * The way to show a kettlebell: how the exercise was last done with it. A kettlebell it never
     * took opens on the way it was last done at all.
     */
    fun keyWith(weightKg: Int): SeriesKey = variants.firstOrNull { it.weightKg == weightKg } ?: lastKey
}

/** What one workout added up to for one way of doing one exercise. */
data class ProgressPoint(
    val workoutId: Long,
    val startedAt: Long,
    /** How many sets were added up. */
    val sets: Int,
    /** Repetitions, or whole seconds when the exercise is measured by time. */
    val value: Long,
)

/** One exercise with one kettlebell, counted one way, workout by workout. */
data class ProgressSeries(
    val key: SeriesKey,
    /** The name of its latest set. */
    val exerciseName: String,
    /** One per workout that had the exercise done this way, the oldest first. */
    val points: List<ProgressPoint>,
) {
    val exerciseId: Long get() = key.exerciseId
    val weightKg: Int get() = key.weightKg
    val measure: Measure get() = key.measure
}

object Progress {

    /** The exercises of the journal, the one done last first; of one workout, the one done last in it. */
    fun exercises(workouts: List<JournalWorkout>): List<JournalExercise> {
        val seen = LinkedHashMap<Long, DoneSoFar>()
        var order = 0L
        for (workout in chronological(workouts)) {
            for (set in workout.sets) {
                val done = seen.getOrPut(set.exerciseId) { DoneSoFar(set.exerciseId) }
                // Read in order, so the last set written is the latest: its name stands.
                done.name = set.exerciseName
                done.lastDoneAt = workout.startedAt
                done.lastOrder = order
                done.ways[keyOf(set)] = order
                order++
            }
        }
        // Two exercises may end up under one name: a rename, or one shown on camera and named like a built-in.
        // The number tells them apart on the screen, and stays the same whatever is renamed.
        val sharedNames = seen.values.groupingBy { it.name }.eachCount().filterValues { it > 1 }.keys
        return seen.values
            .sortedWith(compareByDescending<DoneSoFar> { it.lastDoneAt }.thenByDescending { it.lastOrder })
            .map { done ->
                JournalExercise(
                    id = done.id,
                    name = done.name,
                    label = if (done.name in sharedNames) "${done.name} (№${done.id})" else done.name,
                    variants = done.ways.entries.sortedByDescending { it.value }.map { it.key },
                    lastDoneAt = done.lastDoneAt,
                )
            }
    }

    /**
     * The results of one way of doing one exercise. Every workout that had the exercise done
     * this way is one point, its sets of this way added up. Sets of the same exercise counted
     * another way belong to another series, in one and the same workout too.
     */
    fun series(workouts: List<JournalWorkout>, key: SeriesKey): ProgressSeries? {
        val done = chronological(workouts).mapNotNull { workout ->
            val sets = workout.sets.filter { keyOf(it) == key }
            if (sets.isEmpty()) null else workout to sets
        }
        if (done.isEmpty()) return null
        return ProgressSeries(
            key = key,
            exerciseName = done.last().second.last().exerciseName,
            points = done.map { (workout, sets) ->
                ProgressPoint(workout.id, workout.startedAt, sets.size, amount(sets, key.measure))
            },
        )
    }

    /**
     * The series to show: [chosen] while the journal still has it. Once it is gone, the same
     * kettlebell counted another way stands in, then the way the exercise was done last; an
     * exercise that is gone gives way to the one done last. Null when there is nothing to show.
     */
    fun resolve(workouts: List<JournalWorkout>, chosen: SeriesKey?): SeriesKey? {
        val exercises = exercises(workouts)
        val exercise = chosen?.let { key -> exercises.firstOrNull { it.id == key.exerciseId } }
            ?: exercises.firstOrNull()
            ?: return null
        val wanted = chosen?.takeIf { it.exerciseId == exercise.id } ?: return exercise.lastKey
        return exercise.variants.firstOrNull { it == wanted }
            ?: exercise.variants.firstOrNull { it.weightKg == wanted.weightKg }
            ?: exercise.lastKey
    }

    /**
     * What the workout added up to: repetitions of the sets counted by repetitions and the time
     * of the rest. A set counted by time is not a number of repetitions, whatever it counted.
     */
    fun totals(workout: JournalWorkout): WorkoutTotals = WorkoutTotals(
        exercises = workout.sets.map { it.exerciseId }.distinct().size,
        reps = workout.sets.filter { !it.timed }.sumOf { it.reps },
        timedMs = workout.sets.filter { it.timed }.sumOf { it.durationMs },
    )

    /**
     * The top of the chart for the largest result: a round number at or above it, in round steps
     * of about a quarter. The line stays inside the chart, and there is room for a point on
     * the top line.
     */
    fun axisMax(value: Long): Long {
        if (value <= 0) return 1
        val step = roundStep((value + 3) / 4)
        return ((value + step - 1) / step) * step
    }

    /** The way a set was done: its exercise, its kettlebell and how it was counted. */
    private fun keyOf(set: ProgressSet) = SeriesKey(set.exerciseId, set.weightKg, if (set.timed) Measure.TIME else Measure.REPS)

    /** The workouts from the oldest to the newest; those started at one moment by their numbers. */
    private fun chronological(workouts: List<JournalWorkout>): List<JournalWorkout> =
        workouts.sortedWith(compareBy({ it.startedAt }, { it.id }))

    /** Repetitions of the sets, or the time they took in whole seconds. */
    private fun amount(sets: List<ProgressSet>, measure: Measure): Long = when (measure) {
        Measure.REPS -> sets.sumOf { it.reps }.toLong()
        Measure.TIME -> (sets.sumOf { it.durationMs } + 500) / 1000
    }

    /** The smallest of 1, 2, 5, 10, 20, 50… that is at least [atLeast]. */
    private fun roundStep(atLeast: Long): Long {
        var magnitude = 1L
        while (true) {
            for (base in longArrayOf(1, 2, 5)) {
                val step = base * magnitude
                if (step >= atLeast) return step
            }
            magnitude *= 10
        }
    }
}

/** What the journal says of one exercise so far, while it is read in order. */
private class DoneSoFar(val id: Long) {
    var name: String = ""

    /** The place of its latest set among all the sets read, from the oldest on. */
    var lastOrder: Long = 0
    var lastDoneAt: Long = 0

    /** Every way it was done, with the place of the latest set done that way. */
    val ways: LinkedHashMap<SeriesKey, Long> = LinkedHashMap()
}
