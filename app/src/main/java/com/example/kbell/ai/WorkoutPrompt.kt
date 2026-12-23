package com.example.kbell.ai

import com.example.kbell.core.model.BodySide
import com.example.kbell.core.model.CountingMode
import com.example.kbell.core.model.Exercise
import com.example.kbell.core.model.SetRating
import com.example.kbell.core.model.Sides
import com.example.kbell.core.recommendations.LoggedSet
import com.example.kbell.core.recommendations.WorkoutLog
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** The texts sent to the model for a recommendation: the rules of the answer and what is known about the user. */
object WorkoutPrompt {
    fun system(): String = """
        Ты тренер по гиревому спорту. Приложение считает повторения с камеры и ведёт журнал тренировок.
        Составь одну тренировку на сегодня: набор из 4–6 упражнений с гирей, которые пользователь
        выполнит по порядку.

        В задании даны библиотека упражнений приложения, гири пользователя, подсказки правил
        приложения и журнал прошлых тренировок. Правила:
        - Выбирай упражнения только из библиотеки. Пиши id упражнения из библиотеки и рядом его название
          точно так же: приложение находит упражнение по id, даже если название написано иначе.
        - Опирайся на журнал: какие упражнения и с каким весом делались и какие были оценки
          «легко», «норм», «тяж». Учитывай подсказки приложения: каким мышцам мало нагрузки,
          что пора усложнить, где отстаёт сторона. Не повторяй без необходимости прошлую тренировку.
        - Вес бери только из гирь пользователя. Для нового упражнения или упражнения, которое давно
          не делали, бери умеренный вес: не тяжелее, чем в похожих прошлых упражнениях.
          Для упражнения без инвентаря гиря не нужна: weight_kg = 0.
        - Упражнение по повторениям: задай target_reps (цель в подходе) и sets (сколько подходов).
          Упражнение по времени: задай work_seconds, rest_seconds и rounds (0 — без ограничения).
        - Первым ставь махи или другое мощное упражнение, последним — переноску или упражнение на кор.
        - Если тренировок ещё не было, составь простую тренировку для начинающего с лёгкими гирями.
        - Пиши по-русски и коротко: reason — одно-два предложения, почему такой набор;
          advice — одно-два предложения перед тренировкой; note — одна фраза, на что обратить внимание.

        Ответь только объектом json без пояснений, по образцу:
        {
          "title": "короткое название тренировки",
          "reason": "почему такой набор",
          "advice": "что учесть перед тренировкой",
          "exercises": [
            {"id": 1, "name": "Махи двумя руками", "weight_kg": 16, "target_reps": 10, "sets": 3, "note": "на что обратить внимание"},
            {"id": 10, "name": "Переноска", "weight_kg": 24, "work_seconds": 40, "rest_seconds": 20, "rounds": 3, "note": "на что обратить внимание"},
            {"id": -5, "name": "Планка на предплечьях", "weight_kg": 0, "work_seconds": 30, "rest_seconds": 30, "rounds": 3, "note": "на что обратить внимание"}
          ]
        }
    """.trimIndent()

    /** The date, the kettlebells, the catalog, the tips of the rules and the past workouts. */
    fun user(input: AdvisorInput): String = buildString {
        appendLine("Сегодня: ${SimpleDateFormat("d MMMM yyyy", Locale("ru")).format(Date(input.nowMs))}.")
        appendLine("Гири пользователя: ${input.inventory.filter { it > 0 }.sorted().joinToString(", ") { "$it кг" }}.")
        appendLine()
        appendLine("Библиотека упражнений (выбирать только отсюда; id — число перед названием, пиши его в ответе):")
        input.catalog.forEach { appendLine("- ${it.id}: ${describe(it)}") }
        appendLine()
        if (input.tips.isEmpty()) {
            appendLine("Подсказки приложения: правила ничего не отмечают.")
        } else {
            appendLine("Подсказки приложения:")
            input.tips.forEach { appendLine("- $it") }
        }
        appendLine()
        if (input.workouts.isEmpty()) {
            append("Прошлых тренировок ещё не было.")
        } else {
            appendLine("Прошлые тренировки: ${input.workouts.size}, старые сверху.")
            input.workouts.forEachIndexed { index, workout -> appendLine("${index + 1}) ${describe(workout)}") }
        }
    }

    /** An exercise in one line: how it is counted, what it trains, and whether it needs a bell. */
    fun describe(exercise: Exercise): String {
        val mode = if (exercise.mode == CountingMode.REPS) "по повторениям" else "по времени"
        val sides = if (exercise.sides == Sides.UNILATERAL) "одна сторона за подход" else "обе стороны сразу"
        val secondary = exercise.secondaryMuscles.joinToString(", ") { it.label }
        val equipment = if (exercise.noEquipment) ", без инвентаря" else ""
        return "${exercise.name} — $mode, $sides$equipment; основные мышцы: ${exercise.primaryMuscles.joinToString(", ") { it.label }}" +
            (if (secondary.isEmpty()) "" else "; второстепенные: $secondary")
    }

    /** A workout in one line: when, how long, and what was done with which weight and how it felt. */
    fun describe(workout: WorkoutLog): String {
        val day = SimpleDateFormat("d MMMM", Locale("ru")).format(Date(workout.startedAt))
        val minutes = (workout.endedAt - workout.startedAt) / 60_000L
        val groups = workout.sets.groupBy { it.exercise.id to it.weightKg }.values.map(::group)
        return "$day, ${minutes} мин: ${groups.joinToString("; ")}"
    }

    private fun group(sets: List<LoggedSet>): String {
        val first = sets.first()
        // An exercise without equipment was not done with any bell, and none is named.
        val bell = if (first.exercise.noEquipment) "" else " ${first.weightKg} кг"
        return "${first.exercise.name}$bell: " + sets.joinToString(", ") { set ->
            val base = if (set.exercise.mode == CountingMode.TIME) "${set.durationMs / 1000} с" else "${set.reps}"
            val side = if (set.exercise.sides == Sides.UNILATERAL && set.side != null) {
                if (set.side == BodySide.LEFT) " л" else " п"
            } else {
                ""
            }
            val rating = when (set.rating) {
                SetRating.EASY -> " легко"
                SetRating.NORMAL -> " норм"
                SetRating.HARD -> " тяж"
                null -> ""
            }
            base + side + rating
        }
    }
}
