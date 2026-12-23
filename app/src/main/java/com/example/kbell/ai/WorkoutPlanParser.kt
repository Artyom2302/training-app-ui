package com.example.kbell.ai

import com.example.kbell.core.model.CountingMode
import com.example.kbell.core.model.Exercise
import com.example.kbell.core.recommendations.WorkoutLog
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlin.math.abs

/**
 * Turns the model's answer into a [WorkoutPlan]. Models wrap their JSON in prose, spell names
 * loosely and invent weights, so the answer is read leniently: an exercise is found in the catalog
 * by its id, else by its name when only one fits; a weight moves to the nearest kettlebell the
 * user has; and what cannot be used is dropped rather than rejected.
 */
object WorkoutPlanParser {
    const val MAX_EXERCISES = 8
    const val MAX_TITLE_LENGTH = 80
    const val MAX_TEXT_LENGTH = 500
    const val MAX_REPS = 200
    const val MAX_SETS = 10
    const val DEFAULT_SETS = 3
    const val MIN_WORK_SECONDS = 10
    const val MAX_SECONDS = 600
    const val MAX_ROUNDS = 50
    const val DEFAULT_ROUNDS = 5
    private const val DEFAULT_WEIGHT = 8

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    /** [history] is oldest first; it gives an exercise its last weight when the model names none. */
    fun parse(text: String, catalog: List<Exercise>, inventory: List<Int>, history: List<WorkoutLog>): WorkoutPlan {
        val start = text.indexOf('{')
        val end = text.lastIndexOf('}')
        if (start < 0 || end <= start) throw ProviderException("Ответ нейросети не похож на json.")
        val root = try {
            json.parseToJsonElement(text.substring(start, end + 1)) as? JsonObject
        } catch (e: SerializationException) {
            null
        } ?: throw ProviderException("Ответ нейросети — повреждённый json.")

        val items = (root["exercises"] as? JsonArray)?.mapNotNull { it as? JsonObject }.orEmpty()
        val bells = inventory.filter { it > 0 }.sorted()
        val planned = items.mapNotNull { planned(it, catalog, bells, history) }
            .distinctBy { it.exercise.id }
            .take(MAX_EXERCISES)
        if (planned.isEmpty()) {
            throw ProviderException("Нейросеть не назвала ни одного упражнения из библиотеки. Попробуйте ещё раз.")
        }

        return WorkoutPlan(
            title = root.text("title").orEmpty().trim().take(MAX_TITLE_LENGTH).ifEmpty { "Тренировка" },
            reason = root.text("reason").orEmpty().trim().take(MAX_TEXT_LENGTH),
            advice = root.text("advice")?.trim()?.take(MAX_TEXT_LENGTH)?.takeIf { it.isNotEmpty() },
            exercises = planned,
        )
    }

    private fun planned(
        item: JsonObject,
        catalog: List<Exercise>,
        bells: List<Int>,
        history: List<WorkoutLog>,
    ): PlannedExercise? {
        val exercise = find(item, catalog) ?: return null
        // An exercise without equipment goes with no bell, whatever the model says or was used before.
        val weight = if (exercise.noEquipment) 0 else planWeight(item, exercise, bells, history)
        val note = item.text("note")?.trim()?.take(MAX_TEXT_LENGTH)?.takeIf { it.isNotEmpty() }
        val sets = item.int("sets").takeIf { it > 0 }?.coerceAtMost(MAX_SETS) ?: DEFAULT_SETS

        return if (exercise.mode == CountingMode.REPS) {
            PlannedExercise(
                exercise = exercise,
                weightKg = weight,
                targetReps = item.int("target_reps").takeIf { it > 0 }?.coerceAtMost(MAX_REPS),
                setsHint = sets,
                workSeconds = exercise.workSeconds,
                restSeconds = exercise.restSeconds,
                rounds = 0,
                note = note,
            )
        } else {
            PlannedExercise(
                exercise = exercise,
                weightKg = weight,
                targetReps = null,
                setsHint = sets,
                workSeconds = item.int("work_seconds").takeIf { it > 0 }?.coerceIn(MIN_WORK_SECONDS, MAX_SECONDS)
                    ?: exercise.workSeconds,
                restSeconds = item.intOrNull("rest_seconds")?.coerceIn(0, MAX_SECONDS) ?: exercise.restSeconds,
                rounds = item.intOrNull("rounds")?.coerceIn(0, MAX_ROUNDS) ?: DEFAULT_ROUNDS,
                note = note,
            )
        }
    }

    /** The bell of an exercise with one: the nearest the user has to what the model named, else the last one, else the lightest. */
    private fun planWeight(item: JsonObject, exercise: Exercise, bells: List<Int>, history: List<WorkoutLog>): Int =
        item.int("weight_kg").takeIf { it > 0 }?.let { wanted -> bells.minByOrNull { abs(it - wanted) } }
            ?: lastWeightOf(exercise, history)
            ?: bells.firstOrNull()
            ?: DEFAULT_WEIGHT

    /**
     * The catalog exercise of an answer item. By its id when the model gave one that the sent
     * catalog has: the id does not depend on how the name is spelled. An id the catalog does not
     * have is ignored, and so is a name that two exercises could share.
     */
    private fun find(item: JsonObject, catalog: List<Exercise>): Exercise? {
        item["id"]?.let { (it as? JsonPrimitive)?.content }?.trim()?.toLongOrNull()?.let { id ->
            catalog.firstOrNull { it.id == id }?.let { return it }
        }
        return find(item.text("name") ?: return null, catalog)
    }

    /**
     * The one catalog exercise the model meant by [name], or null when none does or two could:
     * by name exactly first, then ignoring case and ё, then by containment. A name shared by two
     * exercises does not choose between them.
     */
    fun find(name: String, catalog: List<Exercise>): Exercise? {
        val wanted = plain(name)
        if (wanted.isEmpty()) return null
        catalog.filter { plain(it.name) == wanted }.singleOrNull()?.let { return it }
        return catalog
            .filter {
                val known = plain(it.name)
                known.isNotEmpty() && (wanted.contains(known) || known.contains(wanted))
            }
            .singleOrNull()
    }

    private fun plain(name: String) =
        name.trim().lowercase().replace('ё', 'е').trim('"', '«', '»', '.', '!').trim()

    /** The weight the exercise was last done with; null when it was never done. */
    private fun lastWeightOf(exercise: Exercise, history: List<WorkoutLog>): Int? =
        history.asReversed().firstNotNullOfOrNull { workout ->
            workout.sets.lastOrNull { it.exercise.id == exercise.id }?.weightKg?.takeIf { it > 0 }
        }
}
