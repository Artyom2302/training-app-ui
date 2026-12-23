package com.example.kbell.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BuiltInExercisesTest {
    @Test
    fun `numbers are unique, never zero and never a number the database gives out`() {
        val ids = BuiltInExercises.all.map { it.id }
        assertEquals(ids.size, ids.toSet().size)
        assertFalse(ids.contains(0L))
        // 11 was the first number the database gave a record of the user; it stays free.
        assertTrue(ids.toString(), ids.none { it > BuiltInExercises.LAST_POSITIVE_ID })
    }

    @Test
    fun `the exercises of the first release keep their numbers`() {
        assertEquals(
            (1L..BuiltInExercises.LAST_POSITIVE_ID).toList(),
            BuiltInExercises.all.filter { it.id > 0 }.map { it.id },
        )
    }

    @Test
    fun `a next step always names an exercise of the catalog`() {
        for (exercise in BuiltInExercises.all) {
            exercise.nextStepExerciseId?.let { next ->
                assertTrue("${exercise.name} → $next", BuiltInExercises.all.any { it.id == next })
            }
        }
    }

    @Test
    fun `new releases preserve the order and counting mode of the library`() {
        assertEquals(22, BuiltInExercises.all.size)
        val added = BuiltInExercises.all.filter { it.id < 0 }
        assertEquals(
            listOf(
                BuiltInExercises.RACKED_HOLD_TWO_HANDS, BuiltInExercises.RACKED_HOLD_ONE_HAND, BuiltInExercises.SUITCASE_HOLD,
                BuiltInExercises.MARCH_IN_PLACE, BuiltInExercises.FOREARM_PLANK, BuiltInExercises.SIDE_PLANK,
                BuiltInExercises.DEADLIFT, BuiltInExercises.ROMANIAN_DEADLIFT, BuiltInExercises.BICEPS_CURL,
                BuiltInExercises.FLOOR_PRESS, BuiltInExercises.AIR_SQUAT, BuiltInExercises.WALL_SIT,
            ),
            added.map { it.id },
        )
        for (exercise in added) {
            if (exercise.id == BuiltInExercises.BICEPS_CURL || exercise.id == BuiltInExercises.AIR_SQUAT) {
                assertEquals(CountingMode.REPS, exercise.mode)
                assertTrue(exercise.rule != null)
                assertEquals(Counting.BY_CAMERA, exercise.counting)
            } else {
                assertEquals(exercise.name, CountingMode.TIME, exercise.mode)
                assertNull(exercise.rule)
                assertEquals(Counting.BY_TIME, exercise.counting)
            }
            assertNull(exercise.template)
            assertNull(exercise.nextStepExerciseId)
            assertFalse(exercise.recognisable)
            assertTrue(exercise.name, exercise.description.isNotBlank())
            assertTrue(exercise.name, exercise.primaryMuscles.isNotEmpty())
            assertTrue(exercise.name, exercise.workSeconds > 0)
            assertTrue(exercise.name, exercise.restSeconds >= 0)
        }
        assertEquals(
            listOf(BuiltInExercises.FOREARM_PLANK, BuiltInExercises.SIDE_PLANK, BuiltInExercises.AIR_SQUAT, BuiltInExercises.WALL_SIT),
            BuiltInExercises.all.filter { it.noEquipment }.map { it.id },
        )
        assertEquals(listOf(BuiltInExercises.SIDE_PLANK), BuiltInExercises.all.filter { it.sideRole == SideRole.SUPPORT }.map { it.id })
    }

    @Test
    fun `the side is named as the exercise means it`() {
        val sidePlank = BuiltInExercises.byId(BuiltInExercises.SIDE_PLANK)!!
        assertEquals("опора на левую сторону", sidePlank.sideRole.labelOf(BodySide.LEFT))
        assertEquals("опора на правую", sidePlank.sideRole.shortOf(BodySide.RIGHT))
        assertEquals("левая сторона", SideRole.WORKING.labelOf(BodySide.LEFT))
        assertEquals("левая", SideRole.WORKING.shortOf(BodySide.LEFT))
        assertEquals(listOf("по таймеру", "без гири", "опора по очереди"), sidePlank.traits)
        assertEquals(listOf("счёт камерой", "автоопределение"), BuiltInExercises.byId(BuiltInExercises.SWING_TWO_HANDS)!!.traits)
        assertEquals(listOf("по таймеру", "стороны по очереди"), BuiltInExercises.byId(BuiltInExercises.SUITCASE_HOLD)!!.traits)
    }

    @Test
    fun `the library lists the catalog in its order and the exercises of the user after them`() {
        val first = BuiltInExercises.byId(BuiltInExercises.SWING_TWO_HANDS)!!
        val last = BuiltInExercises.byId(BuiltInExercises.GET_UP)!!
        val own = listOf(
            first.copy(id = 12, name = "Позднее", builtIn = false),
            last.copy(id = -40, name = "Раннее", builtIn = false),
        )
        val shuffled = own + listOf(last, first)

        val sorted = shuffled.sortedWith(BuiltInExercises.catalogOrder)

        assertEquals(listOf(first.id, last.id, -40L, 12L), sorted.map { it.id })
    }
}
