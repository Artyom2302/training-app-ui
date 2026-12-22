package com.example.kbell.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
