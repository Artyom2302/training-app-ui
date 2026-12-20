package com.example.kbell.core.model

/** Russian plural forms and small phrase builders for the voice coach and the UI. */
object Ru {
    fun plural(n: Int, one: String, few: String, many: String): String {
        val mod10 = n % 10
        val mod100 = n % 100
        val word = when {
            mod10 == 1 && mod100 != 11 -> one
            mod10 in 2..4 && mod100 !in 12..14 -> few
            else -> many
        }
        return "$n $word"
    }

    fun reps(n: Int) = plural(n, "повторение", "повторения", "повторений")

    fun seconds(n: Int) = plural(n, "секунда", "секунды", "секунд")

    fun kilograms(n: Int) = plural(n, "килограмм", "килограмма", "килограммов")

    fun sets(n: Int) = plural(n, "подход", "подхода", "подходов")

    fun exercises(n: Int) = plural(n, "упражнение", "упражнения", "упражнений")

    fun minutesSeconds(totalSeconds: Int): String {
        if (totalSeconds < 60) return seconds(totalSeconds)
        val m = totalSeconds / 60
        val s = totalSeconds % 60
        return if (s == 0) "$m мин" else "$m мин $s с"
    }
}
