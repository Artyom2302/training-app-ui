package com.example.kbell.core.progress

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

class ProgressTextTest {
    private fun point(day: Long, value: Long) = ProgressPoint(workoutId = day, startedAt = at(day), sets = 1, value = value)

    private fun series(measure: Measure, vararg points: ProgressPoint) =
        ProgressSeries(SeriesKey(6, 16, measure), "Жим над головой", points.toList())

    private fun noon(year: Int, month: Int, day: Int): Long =
        ZonedDateTime.of(year, month, day, 12, 0, 0, 0, ZoneId.systemDefault()).toInstant().toEpochMilli()

    /** Noon of a day of December 2026, in the local time of whoever runs the test. */
    private fun at(day: Long): Long = noon(2026, 12, 1) + day * DAY

    @Test
    fun `results are said in Russian with the right form of the word`() {
        assertEquals("21 повторение", ProgressText.value(21, Measure.REPS))
        assertEquals("22 повторения", ProgressText.value(22, Measure.REPS))
        assertEquals("25 повторений", ProgressText.value(25, Measure.REPS))
        assertEquals("11 повторений", ProgressText.value(11, Measure.REPS))

        assertEquals("22 секунды", ProgressText.value(22, Measure.TIME))
        assertEquals("45 секунд", ProgressText.value(45, Measure.TIME))
        assertEquals("1 мин", ProgressText.value(60, Measure.TIME))
        assertEquals("1 мин 30 с", ProgressText.value(90, Measure.TIME))
        assertEquals("2 мин 30 с", ProgressText.value(150, Measure.TIME))
    }

    @Test
    fun `the top of the chart is said short`() {
        assertEquals("40", ProgressText.axis(40, Measure.REPS))
        assertEquals("40 с", ProgressText.axis(40, Measure.TIME))
        assertEquals("1 мин", ProgressText.axis(60, Measure.TIME))
        assertEquals("2 мин 30 с", ProgressText.axis(150, Measure.TIME))
    }

    @Test
    fun `a plank is said to go without a kettlebell`() {
        assertEquals("16 кг", ProgressText.weight(16))
        assertEquals("без гири", ProgressText.weight(0))
    }

    @Test
    fun `the two ways of counting are named as chips`() {
        assertEquals("По повторениям", ProgressText.way(Measure.REPS))
        assertEquals("По времени", ProgressText.way(Measure.TIME))
    }

    @Test
    fun `the heading names the exercise, its kettlebell and what is counted`() {
        assertEquals("Жим над головой · 16 кг — сумма повторений за тренировку", ProgressText.heading(series(Measure.REPS, point(0, 30)), "Жим над головой"))
        assertEquals("Жим над головой · 16 кг — общее время за тренировку", ProgressText.heading(series(Measure.TIME, point(0, 90)), "Жим над головой"))

        // No kettlebell stands in for the plank: the exercise is said to go without one.
        val plank = ProgressSeries(SeriesKey(-5, 0, Measure.TIME), "Планка на предплечьях", listOf(point(0, 60)))
        assertEquals("Планка на предплечьях · без гири — общее время за тренировку", ProgressText.heading(plank, "Планка на предплечьях"))
    }

    @Test
    fun `the heading and the description say the exercise as the list does`() {
        val press = series(Measure.REPS, point(11, 36), point(22, 30))

        // Two exercises go by one name on the screen: the number tells them apart here too.
        assertEquals("Жим (№6) · 16 кг — сумма повторений за тренировку", ProgressText.heading(press, "Жим (№6)"))
        assertEquals("Жим (№6) · 16 кг: 12 дек — 36 повторений; 23 дек — 30 повторений", ProgressText.description(press, "Жим (№6)", thisYear = 2026))
    }

    @Test
    fun `a day of another year says its year`() {
        assertEquals("23 дек", ProgressText.date(at(22), thisYear = 2026))
        assertEquals("23 дек 2026", ProgressText.date(at(22), thisYear = 2027))
        assertEquals("1 мая", ProgressText.date(noon(2026, 5, 1), thisYear = 2026))
        assertEquals("8 мар", ProgressText.date(noon(2026, 3, 8), thisYear = 2026))
        assertEquals("5 янв 2027", ProgressText.date(noon(2027, 1, 5), thisYear = 2026))
    }

    @Test
    fun `an entry of the list names the day and the result`() {
        assertEquals("23 дек · 30 повторений", ProgressText.entry(point(22, 30), Measure.REPS, thisYear = 2026))
        assertEquals("23 дек · 1 мин 30 с", ProgressText.entry(point(22, 90), Measure.TIME, thisYear = 2026))
    }

    @Test
    fun `the description reads out every result in order`() {
        val series = series(Measure.REPS, point(11, 36), point(22, 30))

        assertEquals(
            "Жим над головой · 16 кг: 12 дек — 36 повторений; 23 дек — 30 повторений",
            ProgressText.description(series, "Жим над головой", thisYear = 2026),
        )
    }

    @Test
    fun `a workout is summed up in one line`() {
        assertEquals("3 упражнения · 45 повторений", ProgressText.workout(WorkoutTotals(3, 45, 0)))
        assertEquals("2 упражнения · 1 мин 30 с", ProgressText.workout(WorkoutTotals(2, 0, 90_000)))
        assertEquals("3 упражнения · 45 повторений · 1 мин 30 с", ProgressText.workout(WorkoutTotals(3, 45, 90_000)))
        assertEquals("1 упражнение", ProgressText.workout(WorkoutTotals(1, 0, 0)))
        // The seconds are counted from the whole time of the sets, not cut off.
        assertEquals("1 упражнение · 1 мин 30 с", ProgressText.workout(WorkoutTotals(1, 0, 89_600)))
    }

    @Test
    fun `the window is named only when the chart is cut`() {
        assertNull(ProgressText.window(shown = 3, total = 3))
        assertEquals("Показаны последние 2 тренировки из 3", ProgressText.window(shown = 2, total = 3))
        assertEquals("Показаны последние 10 тренировок из 34", ProgressText.window(shown = 10, total = 34))
    }

    companion object {
        private const val DAY = 24L * 60 * 60 * 1000
    }
}
