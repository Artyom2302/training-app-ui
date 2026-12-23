package com.example.kbell.workout

import com.example.kbell.core.model.BuiltInExercises
import com.example.kbell.core.model.SetKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WorkoutSessionManagerTest {
    private val swing = BuiltInExercises.byId(BuiltInExercises.SWING_TWO_HANDS)!!
    private val squat = BuiltInExercises.byId(BuiltInExercises.GOBLET_SQUAT)!!
    private val press = BuiltInExercises.byId(BuiltInExercises.PRESS)!!

    private fun selection(weightKg: Int, targetReps: Int? = null) = ExerciseSelection(swing, weightKg, targetReps = targetReps)

    @Test
    fun `a set leads through its exercises one by one`() {
        val session = WorkoutSessionManager(clock = { 1_000L })
        val first = ExerciseSelection(squat, 8)
        val second = ExerciseSelection(press, 12, targetReps = 5)
        val third = ExerciseSelection(swing, 16)

        session.chooseAll(first, listOf(second, third))
        assertEquals(first, session.selection)
        assertEquals(1, session.setPosition)
        assertEquals(3, session.setTotal)
        assertEquals(1_000L, session.startedAtMs)

        assertTrue(session.hasNext)
        assertEquals(second, session.next)
        assertTrue(session.advance())
        assertEquals(second, session.selection)
        assertEquals(2, session.setPosition)

        assertEquals(third, session.next)
        assertTrue(session.advance())
        assertEquals(third, session.selection)
        assertEquals(3, session.setPosition)
        assertFalse(session.hasNext)
        assertNull(session.next)
        assertFalse(session.advance())
        assertEquals(third, session.selection)
    }

    @Test
    fun `skipping drops only the next exercise`() {
        val session = WorkoutSessionManager()
        val second = ExerciseSelection(squat, 8)
        val third = ExerciseSelection(swing, 16)
        session.chooseAll(selection(12), listOf(second, third))

        session.skipNext()
        assertEquals(third, session.next)
        assertTrue(session.advance())
        assertEquals(third, session.selection)
        assertFalse(session.hasNext)
    }

    @Test
    fun `a single exercise or automatic recognition drops the waiting set`() {
        val session = WorkoutSessionManager()
        session.chooseAll(selection(12), listOf(selection(16)))
        session.choose(selection(8))
        assertFalse(session.hasNext)
        assertEquals(0, session.setTotal)
        assertEquals(0, session.setPosition)

        session.chooseAll(selection(12), listOf(selection(16)))
        session.chooseAuto(24)
        assertFalse(session.hasNext)
        assertEquals(0, session.setTotal)
        assertNull(session.selection)
        assertEquals(24, session.autoWeightKg)
    }

    @Test
    fun `an exercise left undone takes its place at the head of the set`() {
        val session = WorkoutSessionManager()
        val second = selection(16)
        val third = selection(24)
        session.chooseAll(selection(12), listOf(second, third))
        session.advance()
        assertEquals(third, session.next)

        session.putBack()
        assertEquals(listOf(second, third), session.queue.value)
        assertEquals(second, session.next)
        assertEquals(1, session.setPosition)
    }

    @Test
    fun `an exercise left undone is not queued without a set`() {
        val session = WorkoutSessionManager()
        session.choose(selection(12))
        session.putBack()
        assertFalse(session.hasNext)
        assertEquals(selection(12), session.selection)
    }

    @Test
    fun `reset forgets the set together with the workout`() {
        val session = WorkoutSessionManager()
        session.chooseAll(selection(12), listOf(selection(16)))
        session.reset()
        assertFalse(session.hasNext)
        assertEquals(0, session.setTotal)
        assertNull(session.selection)
    }

    @Test
    fun `an exercise that follows by itself is announced once`() {
        val session = WorkoutSessionManager()
        session.chooseAll(selection(12), listOf(selection(16)))
        assertFalse(session.takeSpokenNext())

        assertTrue(session.advance(spoken = true))
        // Read once: the screen that comes later does not announce it again.
        assertTrue(session.takeSpokenNext())
        assertFalse(session.takeSpokenNext())

        session.putBack()
        session.advance()
        assertFalse(session.takeSpokenNext())

        session.chooseAll(selection(12), listOf(selection(16)))
        session.advance(spoken = true)
        session.putBack()
        assertFalse(session.takeSpokenNext())
    }

    private fun set(reps: Int = 10) = RecordedSet(
        setNumber = 1,
        side = null,
        kind = SetKind.REPS,
        reps = reps,
        durationMs = 20_000,
        startedAtMs = 1_100,
        endedAtMs = 1_600,
        rating = null,
    )

    @Test
    fun `the workout gets an identity when it begins and keeps it`() {
        val session = WorkoutSessionManager(clock = { 1_000L }, newId = { "first" })
        assertEquals("", session.id)

        session.chooseAll(selection(16), listOf(selection(24)))
        assertEquals("first", session.id)
        session.advance()
        session.add(ExerciseGroup(swing, 16, listOf(set())))
        assertEquals("first", session.id)
    }

    @Test
    fun `a saved workout stays known to a repeated finish until another one begins`() {
        val ids = ArrayDeque(listOf("first", "second"))
        val session = WorkoutSessionManager(newId = { ids.removeFirst() })
        session.chooseAll(selection(16), listOf(selection(24)))

        session.markSaved(7)

        assertEquals(SavedWorkout("first", 7), session.saved)
        assertEquals("", session.id)
        assertFalse(session.hasNext)
        assertTrue(session.isEmpty)

        session.choose(selection(16))
        assertEquals("second", session.id)
        assertNull(session.saved)
    }

    @Test
    fun `a discarded workout leaves nothing behind to finish`() {
        val session = WorkoutSessionManager(newId = { "first" })
        session.choose(selection(16))

        session.reset()

        assertEquals("", session.id)
        assertNull(session.saved)
    }

    @Test
    fun `a restored workout goes on under its own identity`() {
        val session = WorkoutSessionManager(newId = { "other" })
        val second = ExerciseSelection(squat, 8)
        val third = ExerciseSelection(press, 12, targetReps = 5)
        val group = ExerciseGroup(swing, 16, listOf(set()))

        session.restore(RestoredWorkout("draft", 5_000L, listOf(group), null, listOf(second, third), 3))

        assertEquals("draft", session.id)
        assertEquals(5_000L, session.startedAtMs)
        assertEquals(listOf(group), session.groups.value)
        assertNull(session.selection)
        assertEquals(second, session.next)
        // The first of the queue is the exercise at position 2 of the set.
        assertEquals(2, session.setTotal - session.queue.value.size + 1)
        assertEquals(3, session.setTotal)

        assertTrue(session.advance())
        assertEquals("draft", session.id)
        assertEquals(5_000L, session.startedAtMs)
        assertEquals(2, session.setPosition)
        assertEquals(third, session.next)
    }
}
