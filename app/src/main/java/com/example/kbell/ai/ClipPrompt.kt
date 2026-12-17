package com.example.kbell.ai

import com.example.kbell.core.model.Arms
import com.example.kbell.core.pose.Posture
import com.example.kbell.core.recognition.Channel
import com.example.kbell.core.recognition.MotionFeatures
import java.util.Locale
import kotlin.math.roundToInt

/** The texts sent to the model with the stills of a clip. */
object ClipPrompt {
    fun system(): String = """
        Ты тренер по гиревому спорту. Пользователь показал на камеру упражнение с гирей, которого нет
        в библиотеке приложения. Кадры сняты сбоку и идут по порядку, вместе с ними даны измерения скелета.
        Определи упражнение и ответь только объектом json без пояснений, по образцу:
        {
          "name": "короткое название упражнения",
          "description": "как выполнять, одно предложение",
          "pattern": "какие части тела и как двигаются за одно повторение",
          "primaryMuscles": ["SHOULDERS", "ARMS"],
          "secondaryMuscles": ["CORE"],
          "sides": "UNILATERAL",
          "mode": "REPS",
          "signal": "WRIST_HEIGHT",
          "expectedReps": 6,
          "targetReps": 10,
          "workSeconds": 40,
          "restSeconds": 20
        }
        Правила:
        - name, description и pattern — по-русски.
        - primaryMuscles и secondaryMuscles — только эти коды: QUADS (ноги), POSTERIOR (ягодицы и задняя
          поверхность бедра), BACK (спина), CHEST (грудь), SHOULDERS (плечи), ARMS (руки), CORE (кор).
        - sides: BILATERAL — двумя руками или обеими сторонами сразу; UNILATERAL — одной рукой или одной стороной за подход.
        - mode: REPS, если упражнение состоит из повторений; TIME, если повторений нет (удержание, переноска, статика).
        - signal — сигнал скелета, по которому считать повторения, только для mode REPS:
          WRIST_HEIGHT (высота запястья относительно таза), KNEE_ANGLE (угол в колене), ELBOW_ANGLE (угол в локте),
          HIP_HEIGHT (высота таза). Для mode TIME — null. Выбирай сигнал, у которого в измерениях больше всего полных циклов.
        - expectedReps — сколько повторений видно в записи; если не понять — 0.
    """.trimIndent()

    /** What the skeleton measured during the clip, in Russian. */
    fun describe(features: MotionFeatures?, frameCount: Int, durationMs: Long): String = buildString {
        appendLine("Запись скелета: $frameCount кадров за ${num(durationMs / 1000.0)} с.")
        if (features == null) {
            append("Скелет распознать не удалось: ориентируйтесь на кадры.")
            return@buildString
        }

        appendLine(
            "Работают: " + when (features.arms) {
                Arms.BOTH -> "обе руки"
                Arms.ONE -> "${features.workingSide?.label ?: "одна"} рука"
                Arms.NONE -> "руки почти не двигаются"
            } + ". " + postureText(features),
        )
        appendLine("Сигналы за запись (от…до; полных циклов):")
        for ((channel, stat) in features.channels) {
            if (stat.cycles == 0 && stat.range < channel.minRange) continue
            val unit = if (channel.isAngle) "°" else " (длины торса)"
            appendLine("- ${channel.label}: ${num(stat.low)}…${num(stat.high)}$unit; ${stat.cycles}")
        }
        features.mostPeriodic()?.let { appendLine("Самый периодичный сигнал: ${it.label}.") }
        appendLine("Локоть рабочей руки: от ${features.elbowMin.roundToInt()}° до ${features.elbowMax.roundToInt()}°.")
        append("Наибольшее расстояние между стопами: ${num(features.ankleSpread)} длины торса.")
    }

    private fun postureText(f: MotionFeatures): String {
        val low = (f.lowShare * 100).roundToInt()
        val kept = when (f.posture) {
            Posture.UPRIGHT -> "корпус прямой"
            Posture.BENT_OVER -> "корпус наклонён"
            Posture.LOW -> "низко к полу"
            Posture.UNKNOWN, null -> "поза неясная"
        }
        return "Поза: $kept; $low% времени низко к полу."
    }

    /** A number for a Russian text: two decimals at most, with a decimal comma. */
    private fun num(v: Double): String = String.format(Locale.ROOT, "%.2f", v).replace('.', ',')
}
