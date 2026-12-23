package com.example.kbell.workout

import com.example.kbell.core.model.BodySide
import com.example.kbell.core.model.BuiltInExercises
import com.example.kbell.core.model.CountingMode
import com.example.kbell.core.model.Exercise
import com.example.kbell.core.model.SetKind
import com.example.kbell.core.model.SetRating
import com.example.kbell.core.model.Sides
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WorkoutDraftTest {
    private val swing = BuiltInExercises.byId(BuiltInExercises.SWING_TWO_HANDS)!!
    private val squat = BuiltInExercises.byId(BuiltInExercises.GOBLET_SQUAT)!!
    private val getUp = BuiltInExercises.byId(BuiltInExercises.GET_UP)!!
    private val library: (Long) -> Exercise? = { id -> BuiltInExercises.byId(id) }

    private fun set(
        number: Int,
        reps: Int,
        kind: SetKind = SetKind.REPS,
        side: BodySide? = null,
        rating: SetRating? = null,
    ) = RecordedSet(
        setNumber = number,
        side = side,
        kind = kind,
        reps = reps,
        durationMs = 30_000,
        startedAtMs = 1_000L * number,
        endedAtMs = 2_000L * number,
        rating = rating,
    )

    /** A single exercise with two closed sets when the app was stopped. */
    private fun singleExercise() = WorkoutDraft.of(
        sessionId = "session",
        startedAtMs = 500,
        done = emptyList(),
        pending = ExerciseGroup(swing, 16, listOf(set(1, 10, rating = SetRating.NORMAL), set(2, 8))),
        current = ExerciseSelection(swing, 16, targetReps = 10),
        queue = emptyList(),
        setTotal = 0,
    )

    /** The second of three exercises, its first two rounds closed when the app was stopped. */
    private fun inASet() = WorkoutDraft.of(
        sessionId = "session",
        startedAtMs = 500,
        done = listOf(ExerciseGroup(squat, 8, listOf(set(1, 10)), targetReps = 10)),
        pending = ExerciseGroup(getUp, 16, listOf(set(1, 0, SetKind.TIMED, BodySide.LEFT), set(2, 0, SetKind.TIMED, BodySide.RIGHT))),
        current = ExerciseSelection(getUp, 16, workSeconds = 60, restSeconds = 30, rounds = 5),
        queue = listOf(ExerciseSelection(swing, 24, targetReps = 12)),
        setTotal = 3,
    )

    @Test
    fun `a draft written and read again is the workout it was made from`() {
        for (draft in listOf(singleExercise(), inASet())) {
            val read = WorkoutDraft.decode(WorkoutDraft.encode(draft))
            assertEquals(draft, read)
        }
    }

    @Test
    fun `a damaged or foreign text is no draft`() {
        assertNull(WorkoutDraft.decode(""))
        assertNull(WorkoutDraft.decode("{not json"))
        assertNull(WorkoutDraft.decode("""{"sessionId":"s"}"""))
    }

    @Test
    fun `a text of a later version with more in it still reads`() {
        val later = WorkoutDraft.encode(singleExercise()).dropLast(1) + ""","note":"kept by a later version","mood":"ok"}"""

        assertEquals(singleExercise(), WorkoutDraft.decode(later))
    }

    @Test
    fun `the sets of the exercise being done are kept`() {
        val restored = WorkoutDraft.decode(WorkoutDraft.encode(singleExercise()))!!.restore(library)

        assertEquals("session", restored.id)
        assertEquals(500, restored.startedAtMs)
        assertEquals(
            listOf(ExerciseGroup(swing, 16, listOf(set(1, 10, rating = SetRating.NORMAL), set(2, 8)), targetReps = null)),
            restored.groups,
        )
        assertNull(restored.selection)
        assertEquals(emptyList<ExerciseSelection>(), restored.queue)
        assertEquals(0, restored.setTotal)
    }

    @Test
    fun `in a set the exercise being done waits at the head of the queue again`() {
        val restored = WorkoutDraft.decode(WorkoutDraft.encode(inASet()))!!.restore(library)

        assertEquals(
            listOf(
                ExerciseGroup(squat, 8, listOf(set(1, 10)), targetReps = 10),
                ExerciseGroup(getUp, 16, listOf(set(1, 0, SetKind.TIMED, BodySide.LEFT), set(2, 0, SetKind.TIMED, BodySide.RIGHT))),
            ),
            restored.groups,
        )
        assertNull(restored.selection)
        assertEquals(
            listOf(ExerciseSelection(getUp, 16, workSeconds = 60, restSeconds = 30, rounds = 5), ExerciseSelection(swing, 24, targetReps = 12)),
            restored.queue,
        )
        assertEquals(3, restored.setTotal)
    }

    @Test
    fun `an exercise the library no longer has keeps its name`() {
        val gone = Exercise(id = 77, name = "Упражнение ушло", description = "", mode = CountingMode.TIME, sides = Sides.BILATERAL, primaryMuscles = emptyList(), secondaryMuscles = emptyList(), rule = null, workSeconds = 0, restSeconds = 0, nextStepExerciseId = null, builtIn = false)
        val draft = WorkoutDraft.of(
            "session", 500,
            done = listOf(ExerciseGroup(gone, 12, listOf(set(1, 0, SetKind.TIMED)))),
            pending = null,
            current = ExerciseSelection(gone, 12, workSeconds = 40),
            queue = emptyList(),
            setTotal = 0,
        )

        val restored = WorkoutDraft.decode(WorkoutDraft.encode(draft))!!.restore { null }

        val kept = restored.groups.single().exercise
        assertEquals(77L, kept.id)
        assertEquals("Упражнение ушло", kept.name)
        assertEquals(CountingMode.TIME, kept.mode)
    }
}
