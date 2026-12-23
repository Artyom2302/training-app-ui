package com.example.kbell.data

import com.example.kbell.core.model.BuiltInExercises
import com.example.kbell.workout.ExerciseSelection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ProgramCodecTest {
    private val swing = BuiltInExercises.byId(BuiltInExercises.SWING_TWO_HANDS)!!
    private val getUp = BuiltInExercises.byId(BuiltInExercises.GET_UP)!!
    private val plank = BuiltInExercises.byId(BuiltInExercises.FOREARM_PLANK)!!

    /** Swings with a bell and a target, a get-up with five rounds, and a plank of 25 seconds work and 15 rest for four rounds. */
    private fun morning() = Program(
        id = "morning",
        name = "Утро",
        exercises = listOf(
            ProgramExercise.of(ExerciseSelection(swing, 16, targetReps = 10)),
            ProgramExercise.of(ExerciseSelection(getUp, 24, workSeconds = 60, restSeconds = 30, rounds = 5)),
            ProgramExercise.of(ExerciseSelection(plank, 0, workSeconds = 25, restSeconds = 15, rounds = 4)),
        ),
        savedAtMs = 1_000,
    )

    private fun evening() = Program(
        id = "evening",
        name = "Вечер",
        exercises = listOf(ProgramExercise.of(ExerciseSelection(swing, 24, targetReps = 12, rounds = 0))),
        savedAtMs = 2_000,
    )

    private fun readBack(vararg programs: Program) = ProgramCodec.read(ProgramCodec.encode(programs.toList()))

    @Test
    fun `a program written and read again is the one it was made from`() {
        assertEquals(StoredPrograms.Read(listOf(morning())), readBack(morning()))
    }

    @Test
    fun `the plank of 25 and 15 seconds for four rounds is kept whole`() {
        val read = (readBack(morning()) as StoredPrograms.Read).programs.single().exercises.last()

        assertEquals(
            ProgramExercise(
                exerciseId = BuiltInExercises.FOREARM_PLANK,
                exerciseName = "Планка на предплечьях",
                mode = "TIME",
                weightKg = 0,
                targetReps = null,
                workSeconds = 25,
                restSeconds = 15,
                rounds = 4,
            ),
            read,
        )
    }

    @Test
    fun `zero rounds and a missing target are kept as they are`() {
        val read = (readBack(evening()) as StoredPrograms.Read).programs.single().exercises.single()

        assertEquals(0, read.rounds)
        assertEquals(12, read.targetReps)
        assertEquals(24, read.weightKg)
    }

    @Test
    fun `every program keeps its id and its place`() {
        val read = (readBack(evening(), morning()) as StoredPrograms.Read).programs

        assertEquals(listOf("evening", "morning"), read.map { it.id })
        assertEquals(listOf("Вечер", "Утро"), read.map { it.name })
        assertEquals(2_000, read.first().savedAtMs)
    }

    @Test
    fun `no program written reads as no program`() {
        assertEquals(StoredPrograms.Read(emptyList<Program>()), readBack())
    }

    @Test
    fun `an empty storage is no program saved yet, and not a damaged one`() {
        assertEquals(StoredPrograms.Read(emptyList<Program>()), ProgramCodec.read(null))
    }

    @Test
    fun `a damaged or foreign text is never taken for an empty storage`() {
        for (text in listOf("", "   ", "{not json", """{"sessionId":"s"}""", "[]", "null", "{}")) {
            assertEquals(text, StoredPrograms.Unreadable(ProgramCodec.Problem.DAMAGED), ProgramCodec.read(text))
        }
    }

    @Test
    fun `a text of a later format with more in it still reads`() {
        val later = ProgramCodec.encode(listOf(morning())).dropLast(1) + ""","note":"kept by a later format"}"""

        assertEquals(StoredPrograms.Read(listOf(morning())), ProgramCodec.read(later))
    }

    @Test
    fun `a text of another format is refused as unknown`() {
        val written = ProgramCodec.encode(listOf(morning()))

        for (version in listOf(2, 0, -1)) {
            val other = written.replace("\"version\":1", "\"version\":$version")
            assertEquals(StoredPrograms.Unreadable(ProgramCodec.Problem.UNKNOWN_FORMAT), ProgramCodec.read(other))
        }
    }

    @Test
    fun `a text that says nonsense is damaged`() {
        val swings = ProgramExercise.of(ExerciseSelection(swing, 16))
        val noExercise = Program("a", "Пустая", emptyList(), 1_000)
        val noName = Program("b", "  ", listOf(swings), 1_000)
        val noId = Program("", "Без номера", listOf(swings), 1_000)
        val twice = listOf(morning(), morning().copy(name = "Ещё раз"))

        for (programs in listOf(listOf(noExercise), listOf(noName), listOf(noId), twice)) {
            assertEquals(
                programs.toString(),
                StoredPrograms.Unreadable(ProgramCodec.Problem.DAMAGED),
                ProgramCodec.read(ProgramCodec.encode(programs)),
            )
        }
    }

    @Test
    fun `each problem says what happened and that nothing is written over it`() {
        for (problem in ProgramCodec.Problem.entries) {
            assertTrue(problem.message, problem.message.isNotBlank())
            assertTrue(problem.message, problem.message.contains("не сохраняются", ignoreCase = true))
        }
        assertFalse(ProgramCodec.Problem.DAMAGED.message == ProgramCodec.Problem.UNKNOWN_FORMAT.message)
    }

    @Test
    fun `names are told apart as people type them`() {
        assertTrue(Program.sameName("Утро", "  утро "))
        assertTrue(Program.sameName("Ноги и кор!", "ноги и кор"))
        assertTrue(Program.sameName("Тяжёлый день", "тяжелый день"))
        assertFalse(Program.sameName("Утро", "Вечер"))
        assertFalse(Program.sameName("Утро", ""))
    }
}
