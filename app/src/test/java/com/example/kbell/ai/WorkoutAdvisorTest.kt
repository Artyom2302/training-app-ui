package com.example.kbell.ai

import com.example.kbell.core.model.BodySide
import com.example.kbell.core.model.BuiltInExercises
import com.example.kbell.core.model.SetRating
import com.example.kbell.core.recommendations.LoggedSet
import com.example.kbell.core.recommendations.RuleAdvice
import com.example.kbell.core.recommendations.WorkoutLog
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.util.Locale

private val SWING = BuiltInExercises.byId(BuiltInExercises.SWING_TWO_HANDS)!!
private val SQUAT = BuiltInExercises.byId(BuiltInExercises.GOBLET_SQUAT)!!
private val PRESS = BuiltInExercises.byId(BuiltInExercises.PRESS)!!
private val CARRY = BuiltInExercises.byId(BuiltInExercises.CARRY)!!
private val CATALOG = BuiltInExercises.all
private val BELLS = listOf(8, 16, 24)

private val ANSWER = """
    {
      "title": "После приседаний — тяги и жим",
      "reason": "В прошлый раз были только приседания, спине и плечам не хватило нагрузки.",
      "advice": "Разомнитесь пять минут.",
      "exercises": [
        {"name": "Махи двумя руками", "weight_kg": 16, "target_reps": 10, "sets": 3, "note": "Мах тазом, не руками."},
        {"name": "Жим над головой", "weight_kg": 12, "target_reps": 8, "sets": 3, "note": "Не прогибайте спину."},
        {"name": "Переноска", "weight_kg": 24, "work_seconds": 40, "rest_seconds": 20, "rounds": 6, "note": "Плечи назад."}
      ]
    }
"""

private fun set(exercise: com.example.kbell.core.model.Exercise, weightKg: Int, reps: Int, rating: SetRating? = null, side: BodySide? = null) =
    LoggedSet(exercise, weightKg, reps, durationMs = 40_000, side = side, rating = rating)

private fun workout(id: Long, day: Long, vararg sets: LoggedSet) =
    WorkoutLog(id, startedAt = day, endedAt = day + 30 * 60_000L, sets = sets.toList())

class WorkoutPlanParserTest {
    private fun parse(text: String, history: List<WorkoutLog> = emptyList()) =
        WorkoutPlanParser.parse(text, CATALOG, BELLS, history)

    @Test
    fun `the sample answer becomes a set`() {
        val plan = parse(ANSWER)
        assertEquals("После приседаний — тяги и жим", plan.title)
        assertEquals("В прошлый раз были только приседания, спине и плечам не хватило нагрузки.", plan.reason)
        assertEquals("Разомнитесь пять минут.", plan.advice)
        assertEquals(3, plan.exercises.size)

        val swing = plan.exercises[0]
        assertEquals(SWING.id, swing.exercise.id)
        assertEquals(16, swing.weightKg)
        assertEquals(10, swing.targetReps)
        assertEquals(3, swing.setsHint)
        assertEquals("Мах тазом, не руками.", swing.note)

        // 12 kg is not in the inventory: the lighter of the two neighbours.
        assertEquals(8, plan.exercises[1].weightKg)

        val carry = plan.exercises[2]
        assertEquals(CARRY.id, carry.exercise.id)
        assertNull(carry.targetReps)
        assertEquals(40, carry.workSeconds)
        assertEquals(20, carry.restSeconds)
        assertEquals(6, carry.rounds)
    }

    @Test
    fun `json wrapped in prose and a code fence is found`() {
        val plan = parse("Вот тренировка:\n```json\n$ANSWER\n```\nУдачи!")
        assertEquals(3, plan.exercises.size)
    }

    @Test
    fun `names are matched to the catalog loosely and the unknown are dropped`() {
        val plan = parse(
            """
            {"exercises": [
              {"name": "жим над", "weight_kg": 16},
              {"name": "  ГОБЛЕТ-ПРИСЕД ", "weight_kg": 16},
              {"name": "«Рывок» гири", "weight_kg": 16},
              {"name": "Подтягивания", "weight_kg": 16},
              {}
            ]}
            """,
        )
        assertEquals(listOf(PRESS.id, SQUAT.id, BuiltInExercises.SNATCH), plan.exercises.map { it.exercise.id })
        assertEquals("Тренировка", plan.title)
        assertEquals("", plan.reason)
        assertNull(plan.advice)
    }

    @Test
    fun `ambiguous presses and pulls require a specific name or catalog id`() {
        assertNull(WorkoutPlanParser.find("жим", CATALOG))
        assertNull(WorkoutPlanParser.find("тяга", CATALOG))
        assertEquals(BuiltInExercises.FLOOR_PRESS, WorkoutPlanParser.find("жим гири лежа", CATALOG)?.id)
        val plan = parse(
            """{"exercises": [
                {"name": "жим"},
                {"name": "тяга"},
                {"id": -10, "name": "жим"},
                {"id": 6, "name": "жим"},
                {"id": -8, "name": "тяга"}
            ]}""",
        )
        assertEquals(
            listOf(BuiltInExercises.FLOOR_PRESS, BuiltInExercises.PRESS, BuiltInExercises.ROMANIAN_DEADLIFT),
            plan.exercises.map { it.exercise.id },
        )
    }

    @Test
    fun `a weight moves to the nearest kettlebell and the lighter one when equally far`() {
        val plan = parse(
            """{"exercises": [
                {"name": "Рывок", "weight_kg": 20},
                {"name": "Взятие на грудь", "weight_kg": 90},
                {"name": "Тяга в наклоне", "weight_kg": -5}
            ]}""",
        )
        assertEquals(listOf(16, 24, 8), plan.exercises.map { it.weightKg })
    }

    @Test
    fun `without a weight the exercise gets the one it was last done with`() {
        val history = listOf(
            workout(1, day = 0, set(SQUAT, 8, 10), set(PRESS, 8, 5)),
            workout(2, day = 86_400_000L, set(SQUAT, 16, 10, SetRating.NORMAL)),
        )
        val plan = parse("""{"exercises": [{"name": "Гоблет-присед"}, {"name": "Тяга в наклоне"}]}""", history)
        assertEquals(16, plan.exercises[0].weightKg)
        // Never done: the lightest kettlebell.
        assertEquals(8, plan.exercises[1].weightKg)
    }

    @Test
    fun `numbers stay within what the app accepts`() {
        val plan = parse(
            """{"exercises": [
                {"name": "Махи двумя руками", "weight_kg": 16, "target_reps": 0, "sets": 99},
                {"name": "Махи одной рукой", "weight_kg": 16, "target_reps": 500},
                {"name": "Турецкий подъём", "weight_kg": 16, "work_seconds": 5, "rest_seconds": 9999, "rounds": 99},
                {"name": "Переноска", "weight_kg": 16}
            ]}""",
        )
        val (twoHand, oneHand, getUp, carry) = plan.exercises
        assertNull(twoHand.targetReps)
        assertEquals(10, twoHand.setsHint)
        assertEquals(200, oneHand.targetReps)
        assertEquals(3, oneHand.setsHint)
        assertEquals(10, getUp.workSeconds)
        assertEquals(600, getUp.restSeconds)
        assertEquals(50, getUp.rounds)
        assertEquals(carry.exercise.workSeconds, carry.workSeconds)
        assertEquals(carry.exercise.restSeconds, carry.restSeconds)
        assertEquals(WorkoutPlanParser.DEFAULT_ROUNDS, carry.rounds)
    }

    @Test
    fun `an exercise named twice is taken once and no more than eight are taken`() {
        val names = CATALOG.map { """{"name": "${it.name}", "weight_kg": 16}""" } + """{"name": "Махи двумя руками", "weight_kg": 8}"""
        val plan = parse("""{"exercises": [${names.joinToString(",")}]}""")
        assertEquals(WorkoutPlanParser.MAX_EXERCISES, plan.exercises.size)
        assertEquals(plan.exercises.size, plan.exercises.map { it.exercise.id }.distinct().size)
        assertEquals(16, plan.exercises.first().weightKg)
    }

    @Test
    fun `an exercise without equipment gets no kettlebell, whatever the model or the journal says`() {
        val plank = BuiltInExercises.byId(BuiltInExercises.FOREARM_PLANK)!!
        val plan = parse(
            """{"exercises": [
                {"name": "Планка на предплечьях", "weight_kg": 24, "work_seconds": 30, "rest_seconds": 30, "rounds": 3},
                {"name": "Боковая планка"},
                {"name": "Махи двумя руками"}
            ]}""",
            history = listOf(workout(1, day = 0, set(SWING, 16, 10))),
        )

        // Neither the weight the model made up nor the lightest bell of the user.
        assertEquals(0, plan.exercises[0].weightKg)
        assertEquals(0, plan.exercises[1].weightKg)
        assertEquals(30, plan.exercises[0].workSeconds)
        assertEquals(3, plan.exercises[0].rounds)
        // An exercise with a bell still gets one.
        assertEquals(16, plan.exercises[2].weightKg)

        // Nor the weight a workout saved by an older version may have given it.
        val oddJournal = listOf(workout(1, day = 0, set(plank, 24, 0)))
        assertEquals(0, parse("""{"exercises": [{"name": "Планка на предплечьях"}]}""", oddJournal).exercises.single().weightKg)
    }

    @Test
    fun `a plan supports unweighted repetitions and timed kettlebell exercises together`() {
        val plan = parse(
            """{"exercises": [
                {"id": -11, "weight_kg": 24, "target_reps": 12},
                {"id": -10, "weight_kg": 16, "rounds": 4}
            ]}""",
        )
        val (squat, press) = plan.exercises
        assertEquals(BuiltInExercises.AIR_SQUAT, squat.exercise.id)
        assertEquals(0, squat.weightKg)
        assertEquals(12, squat.targetReps)
        assertEquals(BuiltInExercises.FLOOR_PRESS, press.exercise.id)
        assertEquals(16, press.weightKg)
        assertEquals(4, press.rounds)
        assertNull(press.targetReps)
    }

    @Test
    fun `an exercise is found by the id of the catalog, however its name is spelled`() {
        val plan = parse(
            """{"exercises": [
                {"id": -5, "name": "планка", "weight_kg": 0, "work_seconds": 30, "rounds": 3},
                {"id": "-2", "name": "Удержание одной рукой"},
                {"id": 3, "name": "Приседания", "weight_kg": 16},
                {"id": 999, "name": "Тяга в наклоне", "weight_kg": 16},
                {"id": 12, "name": "Выдумка"}
            ]}""",
        )
        assertEquals(
            listOf(BuiltInExercises.FOREARM_PLANK, BuiltInExercises.RACKED_HOLD_ONE_HAND, BuiltInExercises.GOBLET_SQUAT, BuiltInExercises.ROW),
            plan.exercises.map { it.exercise.id },
        )
    }

    @Test
    fun `a name that two exercises could share is not enough without an id`() {
        val plank = BuiltInExercises.byId(BuiltInExercises.FOREARM_PLANK)!!
        val own = plank.copy(id = 77, name = plank.name, builtIn = false, description = "Как я её делаю")
        val catalog = CATALOG + own

        // "Планка" alone fits both planks of the catalog; the exact name fits two exercises.
        assertNull(WorkoutPlanParser.find("планка", catalog))
        assertNull(WorkoutPlanParser.find(plank.name, catalog))
        assertNull(WorkoutPlanParser.find("Боковая планка", CATALOG + plank.copy(id = 78, name = "Боковая планка")))
        // With the id there is no doubt.
        assertEquals(own, WorkoutPlanParser.parse("""{"exercises": [{"id": 77}]}""", catalog, BELLS, emptyList()).exercises.single().exercise)
        // An id the catalog does not have falls back to the name alone, with the same rule.
        val fallenBack = WorkoutPlanParser.parse("""{"exercises": [{"id": 999, "name": "Рывок"}, {"id": 78}]}""", catalog, BELLS, emptyList())
        assertEquals(listOf(BuiltInExercises.SNATCH), fallenBack.exercises.map { it.exercise.id })
        try {
            WorkoutPlanParser.parse("""{"exercises": [{"id": 999, "name": "Планка на предплечьях"}]}""", catalog, BELLS, emptyList())
            fail("a name two exercises share was taken")
        } catch (e: ProviderException) {
            assertTrue(e.message.orEmpty().isNotEmpty())
        }
    }

    @Test
    fun `an answer without a usable exercise is refused`() {
        for (text in listOf("Не могу помочь.", "{broken", """{"exercises": [{"name": "Бег"}]}""")) {
            try {
                parse(text)
                fail("accepted: $text")
            } catch (e: ProviderException) {
                assertTrue(e.message.orEmpty().isNotEmpty())
            }
        }
    }
}

class WorkoutPromptTest {
    private val now = 1_700_000_000_000L

    @Test
    fun `the question carries the date, the kettlebells, the catalog, the tips and the workouts`() {
        val workouts = listOf(
            workout(1, day = now - 3 * 86_400_000L, set(SQUAT, 8, 10), set(SQUAT, 8, 10, SetRating.NORMAL)),
            workout(2, day = now - 86_400_000L, set(PRESS, 12, 5, SetRating.HARD, BodySide.LEFT), set(CARRY, 24, 0).copy(durationMs = 60_000)),
        )
        val text = WorkoutPrompt.user(
            AdvisorInput(now, BELLS, listOf(SWING, SQUAT, CARRY), listOf("Пора усложнить: Гоблет-присед: возьмите 16 кг."), workouts),
        )

        val expectedDate = java.text.SimpleDateFormat("d MMMM yyyy", Locale("ru")).format(java.util.Date(now))
        assertTrue(text, text.contains("Сегодня: $expectedDate."))
        assertTrue(text, text.contains("Гири пользователя: 8 кг, 16 кг, 24 кг."))
        assertTrue(text, text.contains("- 1: Махи двумя руками — по повторениям, обе стороны сразу; основные мышцы: "))
        assertTrue(text, text.contains("- 10: Переноска — по времени, одна сторона за подход; основные мышцы: Кор, Ноги"))
        assertTrue(text, text.contains("id — число перед названием"))
        assertTrue(text, text.contains("- Пора усложнить: Гоблет-присед: возьмите 16 кг."))
        assertTrue(text, text.contains("Прошлые тренировки: 2, старые сверху."))
        assertTrue(text, text.contains("Гоблет-присед 8 кг: 10, 10 норм"))
        assertTrue(text, text.contains("Жим над головой 12 кг: 5 л тяж"))
        assertTrue(text, text.contains("Переноска 24 кг: 60 с"))
    }

    @Test
    fun `the model is told which exercises go without a kettlebell`() {
        val plank = BuiltInExercises.byId(BuiltInExercises.FOREARM_PLANK)!!
        val text = WorkoutPrompt.user(AdvisorInput(now, BELLS, listOf(plank, CARRY), emptyList(), emptyList()))
        assertTrue(text, text.contains("- -5: Планка на предплечьях — по времени, обе стороны сразу, без инвентаря; основные мышцы: Кор"))
        assertTrue(text, text.contains("- 10: Переноска — по времени, одна сторона за подход; основные мышцы: Кор, Ноги"))

        // The journal names no bell for an exercise that has none.
        val withPlank = workout(1, day = now, set(plank, 0, 0).copy(durationMs = 30_000), set(CARRY, 24, 0).copy(durationMs = 40_000))
        val described = WorkoutPrompt.describe(withPlank)
        assertTrue(described, described.contains("Планка на предплечьях: 30 с"))
        assertTrue(described, described.contains("Переноска 24 кг: 40 с"))
        assertTrue(WorkoutPrompt.system().contains("weight_kg = 0"))
    }

    @Test
    fun `without workouts and tips the model is told so`() {
        val text = WorkoutPrompt.user(AdvisorInput(now, BELLS, listOf(SWING), emptyList(), emptyList()))
        assertTrue(text.contains("Прошлых тренировок ещё не было."))
        assertTrue(text.contains("Подсказки приложения: правила ничего не отмечают."))
    }

    @Test
    fun `the rules of the answer name the fields`() {
        val system = WorkoutPrompt.system()
        for (key in listOf("\"title\"", "\"reason\"", "\"advice\"", "\"exercises\"", "\"name\"", "\"weight_kg\"", "\"target_reps\"", "\"work_seconds\"")) {
            assertTrue(key, system.contains(key))
        }
    }
}

class WorkoutAdvisorTest {
    private class FakeModel(private val answer: String, private val failure: ProviderException? = null) : TextModel {
        var asked: Pair<String, String>? = null

        override suspend fun ask(system: String, user: String): String {
            asked = system to user
            failure?.let { throw it }
            return answer
        }
    }

    @Test
    fun `the model gets the question and its answer becomes the set`() = runBlocking {
        val model = FakeModel(ANSWER)
        val advisor = WorkoutAdvisor(model)
        val plan = advisor.recommend(AdvisorInput(1_000L, BELLS, CATALOG, emptyList(), emptyList()))

        assertEquals(3, plan.exercises.size)
        assertEquals(WorkoutPrompt.system(), model.asked?.first)
        assertEquals(model.asked?.second to ANSWER, advisor.lastExchange)
    }

    @Test
    fun `only the last twelve workouts are told`() = runBlocking {
        val model = FakeModel(ANSWER)
        val workouts = (1..20).map { workout(it.toLong(), day = it * 86_400_000L, set(SWING, 16, 10)) }
        WorkoutAdvisor(model).recommend(AdvisorInput(1_000L, BELLS, CATALOG, emptyList(), workouts))
        val user = model.asked!!.second
        assertTrue(user, user.contains("Прошлые тренировки: 12, старые сверху."))
        assertEquals(WorkoutAdvisor.MAX_WORKOUTS, Regex("""^\d+\) """, RegexOption.MULTILINE).findAll(user).count())
    }

    @Test
    fun `a failure of the model reaches the caller unchanged`() = runBlocking {
        val failure = ProviderException("Нет связи с сервером.")
        try {
            WorkoutAdvisor(FakeModel("", failure)).recommend(AdvisorInput(1_000L, BELLS, CATALOG, emptyList(), emptyList()))
            fail("no failure")
        } catch (e: ProviderException) {
            assertEquals(failure, e)
        }
    }
}

class RuleAdviceTest {
    @Test
    fun `muscles that got no load are named and the rest stays quiet`() {
        val now = 1_700_000_000_000L
        val logs = listOf(workout(1, day = now - 3_600_000L, set(SQUAT, 8, 10), set(SWING, 16, 10)))
        val tips = RuleAdvice.evaluate(logs, BELLS, CATALOG, now)

        assertNotNull(tips.firstOrNull { it.title == "Мало нагрузки: Грудь" })
        assertTrue(tips.all { it.title.startsWith("Мало нагрузки:") })
        assertTrue(RuleAdvice.evaluate(emptyList(), BELLS, CATALOG, now).isEmpty())
    }
}
