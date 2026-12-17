package com.example.kbell.ai

import com.example.kbell.core.model.CountingMode
import com.example.kbell.core.model.Muscle
import com.example.kbell.core.model.Sides
import com.example.kbell.core.model.SignalId
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.intOrNull

/**
 * Turns the model's answer into a [ClipAnalysis]. Models wrap their JSON in prose or markdown,
 * spell enum names loosely and exaggerate numbers, so everything is read leniently and unknown
 * values are dropped rather than rejected.
 */
object ClipAnalysisParser {
    const val MAX_NAME_LENGTH = 80
    const val MAX_TEXT_LENGTH = 600
    const val MAX_REPS = 200
    const val MIN_WORK_SECONDS = 10
    const val MAX_SECONDS = 600
    const val DEFAULT_WORK_SECONDS = 40
    const val DEFAULT_REST_SECONDS = 20

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    fun parse(text: String): ClipAnalysis {
        val start = text.indexOf('{')
        val end = text.lastIndexOf('}')
        if (start < 0 || end <= start) throw ProviderException("Ответ нейросети не похож на json.")
        val root = try {
            json.parseToJsonElement(text.substring(start, end + 1)) as? JsonObject
        } catch (e: SerializationException) {
            null
        } ?: throw ProviderException("Ответ нейросети — повреждённый json.")

        val name = root.text("name").orEmpty().take(MAX_NAME_LENGTH).trim()
        if (name.isEmpty()) throw ProviderException("Нейросеть не назвала упражнение. Запишите фрагмент ещё раз.")

        val mode = if (root.text("mode").equals("TIME", ignoreCase = true)) CountingMode.TIME else CountingMode.REPS
        return ClipAnalysis(
            name = name,
            description = root.text("description").orEmpty().take(MAX_TEXT_LENGTH),
            pattern = root.text("pattern").orEmpty().take(MAX_TEXT_LENGTH),
            primaryMuscles = root.muscles("primaryMuscles"),
            secondaryMuscles = root.muscles("secondaryMuscles"),
            sides = if (root.text("sides").equals("UNILATERAL", ignoreCase = true)) Sides.UNILATERAL else Sides.BILATERAL,
            mode = mode,
            // A time-counted exercise has no signal to count by.
            signal = if (mode == CountingMode.TIME) {
                null
            } else {
                root.strings("signal").firstNotNullOfOrNull(::signalOf)
            },
            expectedReps = root.int("expectedReps").coerceIn(0, MAX_REPS),
            targetReps = root.int("targetReps").takeIf { it > 0 }?.coerceAtMost(MAX_REPS),
            workSeconds = root.int("workSeconds").takeIf { it > 0 }?.coerceIn(MIN_WORK_SECONDS, MAX_SECONDS)
                ?: DEFAULT_WORK_SECONDS,
            restSeconds = root.int("restSeconds").takeIf { it >= 0 }?.coerceAtMost(MAX_SECONDS) ?: DEFAULT_REST_SECONDS,
        )
    }

    private fun signalOf(value: String): SignalId? =
        SignalId.entries.firstOrNull { it.name.equals(value.trim(), ignoreCase = true) }

    /** Text of a field, or null when it is missing, null, or a boolean. */
    private fun JsonObject.text(key: String): String? = when (val value = this[key]) {
        is JsonPrimitive -> if (value is JsonNull || value.booleanOrNull != null) null else value.content
        else -> null
    }

    /** Integer of a field; 0 when it is missing or not a number. Decimals and numeric strings pass. */
    private fun JsonObject.int(key: String): Int = when (val value = this[key]) {
        is JsonPrimitive -> value.intOrNull ?: value.content.trim().toDoubleOrNull()?.toInt() ?: 0
        else -> 0
    }

    /** Items of a list field. A plain string counts as a comma-separated list. */
    private fun JsonObject.strings(key: String): List<String> = when (val value = this[key]) {
        is JsonArray -> value.mapNotNull { (it as? JsonPrimitive)?.takeUnless { it is JsonNull }?.content }
        is JsonPrimitive -> if (value is JsonNull) emptyList() else value.content.split(',')
        else -> emptyList()
    }

    /** Muscles given by enum name or by their Russian label, ignoring case. */
    private fun JsonObject.muscles(key: String): List<Muscle> =
        strings(key).mapNotNull { item ->
            val wanted = item.trim()
            Muscle.entries.firstOrNull {
                it.name.equals(wanted, ignoreCase = true) || it.label.equals(wanted, ignoreCase = true)
            }
        }.distinct()
}
