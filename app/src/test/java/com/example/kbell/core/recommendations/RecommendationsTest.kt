package com.example.kbell.core.recommendations

import com.example.kbell.core.model.BodySide
import com.example.kbell.core.model.BuiltInExercises
import com.example.kbell.core.model.Muscle
import com.example.kbell.core.model.SetRating
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RecommendationsTest {
    private fun exercise(id: Long) = BuiltInExercises.byId(id)!!

    private fun set(
        exerciseId: Long,
        weightKg: Int = 16,
        reps: Int = 10,
        durationMs: Long = 0,
        side: BodySide? = null,
        rating: SetRating? = null,
    ) = LoggedSet(exercise(exerciseId), weightKg, reps, durationMs, side, rating)

    private fun workout(id: Long, endedAt: Long, vararg sets: LoggedSet) = WorkoutLog(id, startedAt = endedAt - 3_600_000, endedAt = endedAt, sets = sets.toList())

    private val catalog = BuiltInExercises.all

    @Test
    fun `load goes to primary and half to secondary muscles`() {
        // 16 kg x 10 reps = 160; the swing has two primary and two secondary muscles.
        val load = LoadModel.byMuscle(listOf(set(BuiltInExercises.SWING_TWO_HANDS, weightKg = 16, reps = 10)))
        assertEquals(80.0, load.getValue(Muscle.POSTERIOR), 0.001)
        assertEquals(80.0, load.getValue(Muscle.CORE), 0.001)
        assertEquals(40.0, load.getValue(Muscle.BACK), 0.001)
        assertEquals(0.0, load.getValue(Muscle.CHEST), 0.001)
    }

    @Test
    fun `a timed set counts one rep per two seconds`() {
        val load = LoadModel.byMuscle(listOf(set(BuiltInExercises.GET_UP, weightKg = 16, durationMs = 60_000)))
        // 60 seconds = 30 reps, 16 kg each; get-up has two primary muscles.
        assertEquals(16 * 30 / 2.0, load.getValue(Muscle.CORE), 0.001)
    }

    @Test
    fun `muscles that got less than half of an even share are lagging`() {
        val swings = set(BuiltInExercises.SWING_TWO_HANDS)
        val advice = BalanceRule.evaluate(listOf(swings), catalog)
        val lagging = advice.filter { it.lagging }.map { it.muscle }
        assertEquals(listOf(Muscle.QUADS, Muscle.CHEST, Muscle.ARMS), lagging)
        assertTrue(Muscle.BACK !in lagging)
    }

    @Test
    fun `lagging muscle gets exercises that train it and were not done`() {
        val onlySquats = listOf(set(BuiltInExercises.GOBLET_SQUAT), set(BuiltInExercises.GOBLET_SQUAT))
        val advice = BalanceRule.evaluate(onlySquats, catalog).single { it.muscle == Muscle.BACK }
        assertTrue(advice.lagging)
        // In catalog order.
        assertEquals(listOf("Взятие на грудь", "Тяга в наклоне"), advice.suggestions.map { it.name })

        val adviceWithRowDone = BalanceRule.evaluate(onlySquats + set(BuiltInExercises.ROW), catalog)
            .single { it.muscle == Muscle.CHEST }
        assertEquals(listOf(BuiltInExercises.FLOOR_PRESS), adviceWithRowDone.suggestions.map { it.id })
    }

    @Test
    fun `shares add up to one`() {
        val sets = listOf(set(BuiltInExercises.SWING_ONE_HAND), set(BuiltInExercises.PRESS, side = BodySide.RIGHT), set(BuiltInExercises.ROW))
        val shares = BalanceRule.evaluate(sets, catalog).map { it.share }
        assertEquals(1.0, shares.sum(), 0.0001)
    }

    @Test
    fun `nothing is advised without load`() {
        assertTrue(BalanceRule.evaluate(emptyList(), catalog).isEmpty())
    }

    @Test
    fun `window covers the last seven days or the last three workouts`() {
        val now = 10 * DAY
        val eightDaysAgo = workout(1, endedAt = 2 * DAY, set(BuiltInExercises.ROW))
        val sixDaysAgo = workout(4, endedAt = 4 * DAY, set(BuiltInExercises.ROW))
        val fourDaysAgo = workout(3, endedAt = 6 * DAY, set(BuiltInExercises.ROW))
        val twoDaysAgo = workout(2, endedAt = 8 * DAY, set(BuiltInExercises.ROW))
        val today = workout(5, endedAt = now, set(BuiltInExercises.ROW))

        // Four workouts fall inside the last seven days: the one older than that is left out.
        val all = listOf(eightDaysAgo, sixDaysAgo, fourDaysAgo, twoDaysAgo, today)
        assertEquals(listOf(4L, 3L, 2L, 5L), AdviceWindow.select(all, now).map { it.id })

        // Only one workout in the last seven days: fall back to the last three overall.
        val few = listOf(eightDaysAgo, today)
        assertEquals(listOf(1L, 5L), AdviceWindow.select(few, now).map { it.id })
    }

    @Test
    fun `two easy workouts in a row suggest the next heavier kettlebell`() {
        val easy = set(BuiltInExercises.PRESS, weightKg = 16, rating = SetRating.EASY)
        val logs = listOf(
            workout(1, endedAt = DAY, easy, easy),
            workout(2, endedAt = 2 * DAY, easy, easy.copy(rating = null)),
        )
        val advice = ProgressionRule.evaluate(logs, inventory = listOf(8, 16, 24), catalog).single()
        assertEquals(ProgressionKind.HEAVIER_BELL, advice.kind)
        assertEquals(16, advice.weightKg)
        assertEquals(24, advice.targetWeightKg)
        assertEquals(
            "Два тренировки подряд было легко с 16 кг. Возьмите 24 кг.",
            AdviceText.progression(advice).detail,
        )
    }

    @Test
    fun `without a heavier kettlebell a harder variation is suggested`() {
        val easy = set(BuiltInExercises.SWING_TWO_HANDS, weightKg = 24, rating = SetRating.EASY)
        val logs = listOf(workout(1, DAY, easy), workout(2, 2 * DAY, easy))
        val advice = ProgressionRule.evaluate(logs, inventory = listOf(8, 16, 24), catalog).single()
        assertEquals(ProgressionKind.HARDER_VARIATION, advice.kind)
        assertEquals("Махи одной рукой", advice.nextExercise?.name)
    }

    @Test
    fun `without both, more volume is suggested`() {
        val easy = set(BuiltInExercises.ROW, weightKg = 24, rating = SetRating.EASY)
        val logs = listOf(workout(1, DAY, easy), workout(2, 2 * DAY, easy))
        val advice = ProgressionRule.evaluate(logs, inventory = listOf(8, 16, 24), catalog).single()
        assertEquals(ProgressionKind.MORE_VOLUME, advice.kind)
    }

    @Test
    fun `no progression after one workout or with a hard set`() {
        val easy = set(BuiltInExercises.ROW, rating = SetRating.EASY)
        val hard = set(BuiltInExercises.ROW, rating = SetRating.HARD)
        val unrated = set(BuiltInExercises.ROW)
        val inventory = listOf(8, 16, 24)
        assertTrue(ProgressionRule.evaluate(listOf(workout(1, DAY, easy)), inventory, catalog).isEmpty())
        assertTrue(ProgressionRule.evaluate(listOf(workout(1, DAY, easy), workout(2, 2 * DAY, hard)), inventory, catalog).isEmpty())
        assertTrue(ProgressionRule.evaluate(listOf(workout(1, DAY, unrated), workout(2, 2 * DAY, unrated)), inventory, catalog).isEmpty())
    }

    @Test
    fun `the weaker side is reported for one-arm exercises`() {
        val left = set(BuiltInExercises.ROW, reps = 12, side = BodySide.LEFT)
        val right = set(BuiltInExercises.ROW, reps = 4, side = BodySide.RIGHT)
        val advice = SideBalanceRule.evaluate(listOf(left, right)).single()
        assertEquals(BodySide.RIGHT, advice.weakSide)
        assertEquals(4, advice.weakAmount)
        assertEquals(12, advice.strongAmount)
        assertTrue(
            SideBalanceRule.evaluate(
                listOf(set(BuiltInExercises.ROW, reps = 10, side = BodySide.LEFT), set(BuiltInExercises.ROW, reps = 9, side = BodySide.RIGHT)),
            ).isEmpty(),
        )
    }

    @Test
    fun `an exercise without equipment adds no load and its muscles are not called neglected`() {
        val swings = set(BuiltInExercises.SWING_TWO_HANDS)
        val plank = set(BuiltInExercises.FOREARM_PLANK, weightKg = 0, reps = 0, durationMs = 60_000)

        // The plank carries no weight: it changes nothing in the load; its time is kept apart.
        assertEquals(LoadModel.byMuscle(listOf(swings)), LoadModel.byMuscle(listOf(swings, plank)))
        assertEquals(60_000, LoadModel.timeWithoutBell(listOf(swings, plank)))
        assertEquals(0L, LoadModel.timeWithoutBell(listOf(swings)))

        // The core was trained, on the floor: it is not reported as lagging, though its share of the load is small.
        val withoutPlank = BalanceRule.evaluate(listOf(swings), catalog).single { it.muscle == Muscle.CORE }
        val withPlank = BalanceRule.evaluate(listOf(swings, plank), catalog).single { it.muscle == Muscle.CORE }
        assertEquals(withoutPlank.share, withPlank.share, 1e-9)
        assertEquals(withoutPlank.lagging, withPlank.lagging)
        assertTrue(withPlank.suggestions.none { it.noEquipment })

        // A muscle the plank does not train is reported as before.
        assertTrue(BalanceRule.evaluate(listOf(swings, plank), catalog).single { it.muscle == Muscle.CHEST }.lagging)
    }

    @Test
    fun `a workout of exercises without equipment alone gives no balance advice`() {
        val plank = set(BuiltInExercises.FOREARM_PLANK, weightKg = 0, durationMs = 60_000)
        assertTrue(BalanceRule.evaluate(listOf(plank), catalog).isEmpty())
    }

    @Test
    fun `an exercise without equipment is never told to take a heavier kettlebell`() {
        val easy = set(BuiltInExercises.FOREARM_PLANK, weightKg = 0, reps = 0, durationMs = 30_000, rating = SetRating.EASY)
        val logs = listOf(workout(1, DAY, easy), workout(2, 2 * DAY, easy))
        val advice = ProgressionRule.evaluate(logs, inventory = listOf(8, 16, 24), catalog).single()
        assertEquals(ProgressionKind.MORE_VOLUME, advice.kind)
        assertEquals(
            "Два тренировки подряд было легко. Добавьте около 20% повторений или времени за подход.",
            AdviceText.progression(advice).detail,
        )
    }

    @Test
    fun `the side of a side plank is the one the body rests on`() {
        val left = set(BuiltInExercises.SIDE_PLANK, weightKg = 0, reps = 0, durationMs = 20_000, side = BodySide.LEFT)
        val right = left.copy(side = BodySide.RIGHT, durationMs = 40_000)
        val advice = SideBalanceRule.evaluate(listOf(left, right)).single()
        assertEquals(BodySide.LEFT, advice.weakSide)
        assertEquals(
            "Опора на левую сторону отстаёт: 20 против 40 секунд. Добавьте подход на слабую сторону.",
            AdviceText.side(advice).detail,
        )
    }

    companion object {
        private const val DAY = 24L * 60 * 60 * 1000
    }
}
