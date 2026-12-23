package com.example.kbell.core.progress

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

class ProgressTest {
    private val swing = 1L
    private val press = 6L
    private val plank = -5L

    private fun set(
        exerciseId: Long,
        name: String,
        weightKg: Int = 16,
        reps: Int = 10,
        timed: Boolean = false,
        durationMs: Long = 0,
    ) = ProgressSet(exerciseId, name, weightKg, timed, reps, durationMs)

    private fun swing(reps: Int, weightKg: Int = 16) = set(swing, "Махи двумя руками", weightKg, reps)

    private fun press(reps: Int, weightKg: Int = 16) = set(press, "Жим над головой", weightKg, reps)

    /** The press as the journal holds it once it is counted by time: a set of so many seconds. */
    private fun pressByTime(seconds: Int, weightKg: Int = 16) =
        set(press, "Жим над головой", weightKg, reps = 0, timed = true, durationMs = seconds * 1000L)

    private fun plank(seconds: Int, reps: Int = 0) =
        set(plank, "Планка на предплечьях", 0, reps, timed = true, durationMs = seconds * 1000L)

    private fun reps(exerciseId: Long, weightKg: Int = 16) = SeriesKey(exerciseId, weightKg, Measure.REPS)

    private fun time(exerciseId: Long, weightKg: Int = 16) = SeriesKey(exerciseId, weightKg, Measure.TIME)

    private fun workout(id: Long, day: Long, vararg sets: ProgressSet) = JournalWorkout(id, at(day), sets.toList())

    private val base = ZonedDateTime.of(2026, 12, 1, 12, 0, 0, 0, ZoneId.systemDefault()).toInstant().toEpochMilli()

    /** Noon of a day of December 2026, in the local time of whoever runs the test. */
    private fun at(day: Long): Long = base + day * DAY

    @Test
    fun `exercises come with every kettlebell they were done with, the one done last first`() {
        val journal = listOf(
            workout(1, 0, press(10), press(8), swing(15, weightKg = 24)),
            workout(2, 1, press(10, weightKg = 8), plank(30), swing(15, weightKg = 24)),
            workout(3, 2, swing(12, weightKg = 16)),
        )

        val exercises = Progress.exercises(journal)

        // Of the second workout the plank was done after the press, so it comes first among them.
        assertEquals(listOf(swing, plank, press), exercises.map { it.id })
        assertEquals(listOf("Махи двумя руками", "Планка на предплечьях", "Жим над головой"), exercises.map { it.name })
        assertEquals(listOf(16, 24), exercises[0].weights)
        assertEquals(listOf(0), exercises[1].weights)
        assertEquals(listOf(8, 16), exercises[2].weights)
        // 16 kg came first, on the first day; 8 kg is what the exercise was last done with.
        assertEquals(reps(press, 8), exercises[2].lastKey)
        assertEquals(reps(press, 16), exercises[2].keyWith(16))
        assertEquals(reps(press, 8), exercises[2].keyWith(12))
        assertEquals(at(2), exercises[0].lastDoneAt)
        assertEquals(at(1), exercises[1].lastDoneAt)
        assertEquals(at(1), exercises[2].lastDoneAt)
    }

    @Test
    fun `of one workout the exercise done last in it comes first`() {
        val journal = listOf(workout(1, 0, press(10), swing(15), plank(30)))

        assertEquals(listOf(plank, swing, press), Progress.exercises(journal).map { it.id })
    }

    @Test
    fun `the journal reads the same whatever order it comes in`() {
        val journal = listOf(
            workout(1, 0, press(10), press(8)),
            workout(2, 1, swing(15, weightKg = 24), plank(30)),
            workout(3, 2, press(12), swing(15)),
        )
        val key = reps(press)

        assertEquals(Progress.exercises(journal), Progress.exercises(journal.reversed()))
        assertEquals(Progress.series(journal, key), Progress.series(journal.reversed(), key))
        assertEquals(Progress.resolve(journal, null), Progress.resolve(journal.reversed(), null))
    }

    @Test
    fun `a workout with several sets is one point with the sets added up`() {
        val journal = listOf(
            workout(1, 0, press(10), press(8), press(9)),
            workout(2, 1, press(12), press(6), press(6)),
        )

        val series = Progress.series(journal, reps(press))!!

        assertEquals(Measure.REPS, series.measure)
        assertEquals(listOf(27L, 24L), series.points.map { it.value })
        assertEquals(listOf(3, 3), series.points.map { it.sets })
        assertEquals(listOf(1L, 2L), series.points.map { it.workoutId })
    }

    @Test
    fun `points run from the oldest workout to the newest`() {
        // The order the storage gives: the newest workout first.
        val journal = listOf(workout(3, 2, press(12)), workout(1, 0, press(10)), workout(2, 1, press(8)))

        val points = Progress.series(journal, reps(press))!!.points

        assertEquals(listOf(1L, 2L, 3L), points.map { it.workoutId })
        assertEquals(listOf(at(0), at(1), at(2)), points.map { it.startedAt })
        assertEquals(listOf(10L, 8L, 12L), points.map { it.value })
    }

    @Test
    fun `two workouts of one day stay two points in the order of their numbers`() {
        val sameMorning = at(5)
        val journal = listOf(
            JournalWorkout(9, sameMorning, listOf(press(12))),
            JournalWorkout(4, sameMorning, listOf(press(10))),
        )

        assertEquals(listOf(4L, 9L), Progress.series(journal, reps(press))!!.points.map { it.workoutId })
    }

    @Test
    fun `each kettlebell is a series of its own`() {
        val journal = listOf(workout(1, 0, press(10, weightKg = 16)), workout(2, 1, press(6, weightKg = 24)), workout(3, 2, press(12)))

        val light = Progress.series(journal, reps(press, 16))!!
        val heavy = Progress.series(journal, reps(press, 24))!!

        assertEquals(listOf(1L, 3L), light.points.map { it.workoutId })
        assertEquals(listOf(10L, 12L), light.points.map { it.value })
        assertEquals(listOf(2L), heavy.points.map { it.workoutId })
        assertEquals(listOf(6L), heavy.points.map { it.value })
        // An exercise the journal has, with a kettlebell it never took.
        assertNull(Progress.series(journal, reps(press, 8)))
    }

    @Test
    fun `an exercise by time shows the time it took and not its repetitions`() {
        val journal = listOf(
            workout(1, 0, plank(30), plank(30, reps = 4), plank(0).copy(durationMs = 29_600)),
            workout(2, 1, plank(45)),
        )

        val series = Progress.series(journal, time(plank, 0))!!

        assertEquals(Measure.TIME, series.measure)
        // 30 + 30 + 29.6 seconds: 90 once the sets are added up, not 30 + 30 + 29.
        assertEquals(listOf(90L, 45L), series.points.map { it.value })
        assertEquals(listOf(3, 1), series.points.map { it.sets })
    }

    @Test
    fun `repetitions stay repetitions when the exercise comes to be counted by time`() {
        // The same exercise, the same kettlebell: the first workout by repetitions, the second by time.
        val journal = listOf(
            workout(1, 0, press(10), press(8)),
            workout(2, 1, pressByTime(60), pressByTime(30)),
        )

        val byReps = Progress.series(journal, reps(press))!!
        val byTime = Progress.series(journal, time(press))!!

        assertEquals(Measure.REPS, byReps.measure)
        assertEquals(listOf(1L), byReps.points.map { it.workoutId })
        assertEquals(listOf(18L), byReps.points.map { it.value })

        assertEquals(Measure.TIME, byTime.measure)
        assertEquals(listOf(2L), byTime.points.map { it.workoutId })
        assertEquals(listOf(90L), byTime.points.map { it.value })
    }

    @Test
    fun `in one workout the sets by time and those by repetitions are two points`() {
        val journal = listOf(workout(1, 0, press(10), pressByTime(30), press(6)))

        val byReps = Progress.series(journal, reps(press))!!
        val byTime = Progress.series(journal, time(press))!!

        assertEquals(listOf(1L), byReps.points.map { it.workoutId })
        assertEquals(listOf(16L), byReps.points.map { it.value })
        assertEquals(listOf(2), byReps.points.map { it.sets })
        assertEquals(listOf(1L), byTime.points.map { it.workoutId })
        assertEquals(listOf(30L), byTime.points.map { it.value })
        assertEquals(listOf(1), byTime.points.map { it.sets })
    }

    @Test
    fun `an exercise counted both ways with one kettlebell offers both to choose from`() {
        val journal = listOf(
            workout(1, 0, press(10), press(10, weightKg = 24)),
            workout(2, 1, pressByTime(60)),
        )

        val exercise = Progress.exercises(journal).single { it.id == press }

        // The latest way first; repetitions come first where they are listed to be chosen.
        assertEquals(listOf(time(press), reps(press, 24), reps(press)), exercise.variants)
        assertEquals(time(press), exercise.lastKey)
        assertEquals(listOf(16, 24), exercise.weights)
        // 16 kg was counted both ways, so the way is chosen on the screen; 24 kg one way only.
        assertEquals(listOf(Measure.REPS, Measure.TIME), exercise.measures(16))
        assertEquals(listOf(Measure.REPS), exercise.measures(24))
        // A kettlebell opens on the way it was last done with it.
        assertEquals(time(press), exercise.keyWith(16))
        assertEquals(reps(press, 24), exercise.keyWith(24))
    }

    @Test
    fun `an exercise counted one way offers no choice of the way`() {
        val byRepsOnly = Progress.exercises(listOf(workout(1, 0, press(10)), workout(2, 1, plank(30))))
            .single { it.id == press }
        assertEquals(listOf(Measure.REPS), byRepsOnly.measures(16))
    }

    @Test
    fun `a plank goes without a kettlebell`() {
        val journal = listOf(workout(1, 0, plank(30)), workout(2, 1, press(10)))

        val exercise = Progress.exercises(journal).single { it.id == plank }
        val series = Progress.series(journal, time(plank, 0))!!

        assertEquals(listOf(0), exercise.weights)
        assertEquals(listOf(time(plank, 0)), exercise.variants)
        assertFalse(exercise.withChoiceOfWeight)
        assertEquals(0, series.weightKg)
        assertEquals("без гири", ProgressText.weight(series.weightKg))
    }

    @Test
    fun `the weight is chosen only for an exercise done with more than one kettlebell`() {
        val one = Progress.exercises(listOf(workout(1, 0, press(10)))).single()
        val several = Progress.exercises(listOf(workout(1, 0, press(10)), workout(2, 1, press(8, weightKg = 8)))).single()

        assertFalse(one.withChoiceOfWeight)
        assertTrue(several.withChoiceOfWeight)
    }

    @Test
    fun `an exercise takes the name of its latest set`() {
        val journal = listOf(
            workout(1, 0, set(press, "Жим", reps = 10)),
            workout(2, 1, set(press, "Жим над головой", reps = 10)),
        )

        assertEquals("Жим над головой", Progress.exercises(journal).single().name)
        assertEquals("Жим над головой", Progress.series(journal, reps(press))!!.exerciseName)
    }

    @Test
    fun `two exercises under one name are told apart by their numbers`() {
        val shownOnCamera = 37L
        val journal = listOf(
            workout(1, 0, set(press, "Жим", reps = 10)),
            workout(2, 1, set(shownOnCamera, "Жим", reps = 8)),
            workout(3, 2, swing(12)),
        )

        val exercises = Progress.exercises(journal)

        // The swing was done last; then the one shown on camera, and the built-in press before it.
        assertEquals(listOf(swing, shownOnCamera, press), exercises.map { it.id })
        assertEquals(listOf("Махи двумя руками", "Жим", "Жим"), exercises.map { it.name })
        // The number is the one the exercise is stored under: it does not change with a rename.
        assertEquals(listOf("Махи двумя руками", "Жим (№37)", "Жим (№6)"), exercises.map { it.label })
    }

    @Test
    fun `an exercise that alone goes by its name is not numbered`() {
        val journal = listOf(workout(1, 0, set(press, "Жим", reps = 10)), workout(2, 1, swing(12)))

        val labels = Progress.exercises(journal).map { it.label }

        assertEquals(listOf("Махи двумя руками", "Жим"), labels)
    }

    @Test
    fun `nothing to show without a workout`() {
        assertTrue(Progress.exercises(emptyList()).isEmpty())
        assertNull(Progress.series(emptyList(), reps(press)))
        assertNull(Progress.resolve(emptyList(), null))
        assertNull(Progress.resolve(emptyList(), reps(press)))
    }

    @Test
    fun `a single workout gives a single point`() {
        val journal = listOf(workout(1, 0, press(10)))

        val key = Progress.resolve(journal, null)

        assertEquals(reps(press), key)
        val series = Progress.series(journal, key!!)!!
        assertEquals(1, series.points.size)
        assertEquals(10L, series.points.single().value)
    }

    @Test
    fun `without a choice the exercise done last is shown with its latest kettlebell`() {
        val journal = listOf(
            workout(1, 0, press(10, weightKg = 16), swing(15, weightKg = 24)),
            workout(2, 1, swing(15, weightKg = 16), plank(30)),
        )

        // The plank is the last set of the newest workout; without that workout, the swing is, with its kettlebell.
        assertEquals(time(plank, 0), Progress.resolve(journal, null))
        assertEquals(reps(swing, 24), Progress.resolve(journal.dropLast(1), null))
    }

    @Test
    fun `a choice that is still in the journal is kept`() {
        val journal = listOf(
            workout(1, 0, press(10, weightKg = 16)),
            workout(2, 1, press(8, weightKg = 8)),
            workout(3, 2, pressByTime(60)),
        )

        assertEquals(reps(press, 16), Progress.resolve(journal, reps(press, 16)))
        assertEquals(reps(press, 8), Progress.resolve(journal, reps(press, 8)))
        assertEquals(time(press), Progress.resolve(journal, time(press)))
    }

    @Test
    fun `a kettlebell that is gone gives way to the latest one of the same exercise`() {
        val journal = listOf(workout(1, 0, press(10, weightKg = 16)), workout(2, 1, press(8, weightKg = 8)), workout(3, 2, swing(15)))

        // The workout with 16 kg is deleted: the exercise stays, with the kettlebell it was last done with.
        val afterDeleting = journal.filter { it.id != 1L }
        assertEquals(reps(press, 8), Progress.resolve(afterDeleting, reps(press, 16)))
        assertNull(Progress.series(afterDeleting, reps(press, 16)))
    }

    @Test
    fun `a way of counting that is gone gives way to the other way with the same kettlebell`() {
        val journal = listOf(workout(1, 0, press(10)), workout(2, 1, pressByTime(60)))

        // The workout by repetitions is deleted; the exercise still goes by time with the same kettlebell.
        val afterDeleting = journal.filter { it.id != 1L }
        assertEquals(time(press), Progress.resolve(afterDeleting, reps(press)))
        assertNull(Progress.series(afterDeleting, reps(press)))

        // The other way round.
        val afterDeletingTheTime = journal.filter { it.id != 2L }
        assertEquals(reps(press), Progress.resolve(afterDeletingTheTime, time(press)))
    }

    @Test
    fun `an exercise that is gone gives way to the one done last`() {
        val rest = listOf(workout(2, 1, swing(15, weightKg = 24)), workout(3, 2, swing(15, weightKg = 16)))

        assertEquals(reps(swing, 16), Progress.resolve(rest, time(plank, 0)))
    }

    @Test
    fun `deleting the workouts one by one leaves something to show until the journal is empty`() {
        val all = listOf(
            workout(1, 0, plank(30)),
            workout(2, 1, press(10), pressByTime(45)),
            workout(3, 2, press(8, weightKg = 8)),
        )
        var shown = Progress.resolve(all, null)
        assertEquals(reps(press, 8), shown)

        for (deleted in all.reversed()) {
            val left = all.filter { it.id < deleted.id }
            shown = Progress.resolve(left, shown)
            if (left.isEmpty()) {
                assertNull(shown)
            } else {
                val series = shown?.let { Progress.series(left, it) }
                assertNotNull("something to show after deleting workout ${deleted.id}", series)
                assertTrue(series!!.points.isNotEmpty())
            }
        }
    }

    @Test
    fun `the top of the chart is a round number at or above the best result`() {
        assertEquals(1L, Progress.axisMax(0))
        assertEquals(1L, Progress.axisMax(1))
        assertEquals(8L, Progress.axisMax(7))
        assertEquals(30L, Progress.axisMax(30))
        assertEquals(40L, Progress.axisMax(36))
        assertEquals(60L, Progress.axisMax(45))
        assertEquals(100L, Progress.axisMax(89))
        assertEquals(150L, Progress.axisMax(150))
        for (value in 1L..2000L) assertTrue("$value", Progress.axisMax(value) >= value)
    }

    @Test
    fun `the totals of a workout keep repetitions and time apart`() {
        val workout = workout(1, 0, press(10), press(8), plank(30), set(press, "Жим над головой", reps = 5, timed = true, durationMs = 20_000))

        val totals = Progress.totals(workout)

        assertEquals(2, totals.exercises)
        // The set by time is not a number of repetitions, though it counted five.
        assertEquals(18, totals.reps)
        assertEquals(50_000L, totals.timedMs)
    }

    @Test
    fun `the totals of a workout read the same whatever order its sets come in`() {
        val sets = listOf(press(10), plank(30), press(8))

        assertEquals(Progress.totals(JournalWorkout(1, at(0), sets)), Progress.totals(JournalWorkout(1, at(0), sets.reversed())))
    }

    companion object {
        private const val DAY = 24L * 60 * 60 * 1000
    }
}
