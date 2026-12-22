package com.example.kbell.workout

import com.example.kbell.core.model.BuiltInExercises
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WorkoutModelsTest {
    private val inventory = listOf(8, 16, 24)
    private val swing = BuiltInExercises.byId(BuiltInExercises.SWING_TWO_HANDS)!!
    private val carry = BuiltInExercises.byId(BuiltInExercises.CARRY)!!

    @Test
    fun `an exercise done before comes with its kettlebell and its target`() {
        val selection = swing.asSelection(LastUsed(16, 10), inventory)
        assertEquals(16, selection.weightKg)
        assertEquals(10, selection.targetReps)
        assertEquals(swing.workSeconds, selection.workSeconds)
        assertEquals(DEFAULT_ROUNDS, selection.rounds)
    }

    @Test
    fun `an exercise never done takes the weight offered, else the lightest kettlebell`() {
        assertEquals(16, swing.asSelection(null, inventory, fallbackWeight = 16).weightKg)
        assertEquals(8, swing.asSelection(null, inventory).weightKg)
        assertNull(swing.asSelection(null, inventory).targetReps)
        assertEquals(DEFAULT_KETTLEBELL_KG, swing.asSelection(null, emptyList()).weightKg)
    }

    @Test
    fun `a kettlebell that is gone gives way to the lightest one`() {
        assertEquals(8, swing.asSelection(LastUsed(12, 10), inventory).weightKg)
        assertEquals(10, swing.asSelection(LastUsed(12, 10), inventory).targetReps)
    }

    @Test
    fun `a timed exercise has no target to remember`() {
        assertNull(carry.asSelection(LastUsed(24, 10), inventory).targetReps)
        assertEquals(24, carry.asSelection(LastUsed(24, 10), inventory).weightKg)
    }

    @Test
    fun `an exercise without equipment gets no kettlebell from anywhere`() {
        val plank = BuiltInExercises.byId(BuiltInExercises.FOREARM_PLANK)!!
        // Not from the journal, not from the inventory, not from the default.
        for (last in listOf(null, LastUsed(24, 10))) {
            for (bells in listOf(inventory, emptyList())) {
                val selection = plank.asSelection(last, bells, fallbackWeight = 16)
                assertEquals(0, selection.weightKg)
                assertNull(selection.targetReps)
                assertEquals(plank.workSeconds, selection.workSeconds)
            }
        }
    }

    @Test
    fun `the exercises of a workout keep their order and another kettlebell makes another exercise`() {
        val sets = listOf(
            DoneSet(1, "Махи", 16, 10),
            DoneSet(6, "Жим", 8, null),
            DoneSet(1, "Махи", 16, 10),
            DoneSet(1, "Махи", 24, 12),
            DoneSet(1, "Махи", 16, 10),
        )
        val done = doneExercises(sets)
        assertEquals(listOf(1L, 6L, 1L), done.map { it.exerciseId })
        assertEquals(listOf(16, 8, 24), done.map { it.weightKg })
        assertEquals(listOf(10, null, 12), done.map { it.targetReps })
        assertTrue(doneExercises(emptyList()).isEmpty())
    }
}
