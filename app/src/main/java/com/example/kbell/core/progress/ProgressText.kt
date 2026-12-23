package com.example.kbell.core.progress

import com.example.kbell.core.model.Ru
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime

/** Russian words of the progress block of the history. */
object ProgressText {
    private val months = listOf("янв", "фев", "мар", "апр", "мая", "июн", "июл", "авг", "сен", "окт", "ноя", "дек")

    /** The year today, for [date]: the year is left out of the days of the current one. */
    fun thisYear(): Int = ZonedDateTime.now().year

    /** The kettlebell of a line. An exercise done without one is said so: no weight stands in for it. */
    fun weight(weightKg: Int): String = if (weightKg > 0) "$weightKg кг" else "без гири"

    /** The way an exercise was counted, as its chip says it. */
    fun way(measure: Measure): String = when (measure) {
        Measure.REPS -> "По повторениям"
        Measure.TIME -> "По времени"
    }

    /** The exercise with its kettlebell, as the lines of the block name it; [label] is the name as the list shows it. */
    fun name(series: ProgressSeries, label: String): String = "$label · ${weight(series.weightKg)}"

    /** What the chart counts. */
    fun measured(measure: Measure): String = when (measure) {
        Measure.REPS -> "сумма повторений за тренировку"
        Measure.TIME -> "общее время за тренировку"
    }

    /** The line over the chart: the exercise, the kettlebell and what is counted. */
    fun heading(series: ProgressSeries, label: String): String = "${name(series, label)} — ${measured(series.measure)}"

    /** A result in full: "30 повторений", "1 мин 30 с". */
    fun value(amount: Long, measure: Measure): String = when (measure) {
        Measure.REPS -> Ru.reps(amount.toInt())
        Measure.TIME -> Ru.minutesSeconds(amount.toInt())
    }

    /** The top of the chart, short: "40", "40 с", "2 мин 30 с". */
    fun axis(amount: Long, measure: Measure): String = when (measure) {
        Measure.REPS -> "$amount"
        Measure.TIME -> if (amount < 60) "$amount с" else Ru.minutesSeconds(amount.toInt())
    }

    /** The day of the workout in local time: "23 дек", with the year when it is not [thisYear]. */
    fun date(milliseconds: Long, thisYear: Int): String {
        val date = Instant.ofEpochMilli(milliseconds).atZone(ZoneId.systemDefault())
        val month = months[date.monthValue - 1]
        return if (date.year == thisYear) "${date.dayOfMonth} $month" else "${date.dayOfMonth} $month ${date.year}"
    }

    /** One result of the list under the chart: "23 дек · 30 повторений". */
    fun entry(point: ProgressPoint, measure: Measure, thisYear: Int): String =
        "${date(point.startedAt, thisYear)} · ${value(point.value, measure)}"

    /** The same results as one sentence, for whoever does not see the chart. */
    fun description(series: ProgressSeries, label: String, thisYear: Int): String =
        "${name(series, label)}: " + series.points.joinToString("; ") { point ->
            "${date(point.startedAt, thisYear)} — ${value(point.value, series.measure)}"
        }

    /** The line of a workout in the list: "3 упражнения · 45 повторений · 2 мин". */
    fun workout(totals: WorkoutTotals): String = buildList {
        add(Ru.exercises(totals.exercises))
        if (totals.reps > 0) add(Ru.reps(totals.reps))
        if (totals.timedMs > 0) add(Ru.minutesSeconds(((totals.timedMs + 500) / 1000).toInt()))
    }.joinToString(" · ")

    /** Said under the chart when it shows the latest workouts only; null when it shows them all. */
    fun window(shown: Int, total: Int): String? =
        if (shown >= total) null else "Показаны последние ${Ru.plural(shown, "тренировка", "тренировки", "тренировок")} из $total"
}
