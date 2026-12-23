package com.example.kbell.data

import com.example.kbell.core.model.BuiltInExercises
import com.example.kbell.core.model.CountingMode
import com.example.kbell.core.model.Exercise
import com.example.kbell.core.model.Sides
import com.example.kbell.workout.ExerciseSelection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** A program as it comes back after the app was stopped: written out, read in, and read against the library and the inventory of now. */
class ProgramLoadTest {
    private val swing = BuiltInExercises.byId(BuiltInExercises.SWING_TWO_HANDS)!!
    private val getUp = BuiltInExercises.byId(BuiltInExercises.GET_UP)!!
    private val snatch = BuiltInExercises.byId(BuiltInExercises.SNATCH)!!
    private val plank = BuiltInExercises.byId(BuiltInExercises.FOREARM_PLANK)!!

    private val library: (Long) -> Exercise? = { id -> BuiltInExercises.byId(id) }
    private val inventory = listOf(8, 16, 24)

    private val swings = ExerciseSelection(swing, 16, targetReps = 10)
    private val getUps = ExerciseSelection(getUp, 24, workSeconds = 60, restSeconds = 30, rounds = 5)

    /** The plank of 25 seconds work and 15 rest, four rounds, without a bell. */
    private val plankHold = ExerciseSelection(plank, 0, workSeconds = 25, restSeconds = 15, rounds = 4)

    private fun own(id: Long, name: String) = Exercise(
        id = id, name = name, description = "", mode = CountingMode.REPS, sides = Sides.BILATERAL,
        primaryMuscles = emptyList(), secondaryMuscles = emptyList(), rule = null,
        workSeconds = 0, restSeconds = 0, nextStepExerciseId = null, builtIn = false,
    )

    private fun program(vararg selections: ExerciseSelection) = Program(
        id = "program",
        name = "Утро",
        exercises = selections.map { ProgramExercise.of(it) },
        savedAtMs = 1_000,
    )

    private fun restart(
        program: Program,
        library: (Long) -> Exercise? = this.library,
        inventory: List<Int> = this.inventory,
    ): LoadedProgram {
        val text = ProgramCodec.encode(listOf(program))
        val read = ProgramCodec.read(text) as StoredPrograms.Read
        return read.programs.single().load(library, inventory)
    }

    @Test
    fun `a program comes back as it was chosen, in its order`() {
        val loaded = restart(program(swings, getUps, plankHold))

        assertEquals("Утро", loaded.program.name)
        assertEquals("program", loaded.program.id)
        assertEquals(listOf(swings, getUps, plankHold), loaded.selections)
        assertEquals(emptyList<String>(), loaded.changes)
    }

    @Test
    fun `the plank of 25 and 15 seconds for four rounds stays without a bell`() {
        for (bells in listOf(listOf(8, 16, 24), listOf(24), emptyList())) {
            val loaded = restart(program(plankHold), inventory = bells)

            assertEquals(listOf(plankHold), loaded.selections)
            assertEquals(0, loaded.selections.single().weightKg)
            assertEquals(25, loaded.selections.single().workSeconds)
            assertEquals(15, loaded.selections.single().restSeconds)
            assertEquals(4, loaded.selections.single().rounds)
            assertEquals(emptyList<String>(), loaded.changes)
        }
    }

    @Test
    fun `unlimited rounds come back unlimited`() {
        val held = ExerciseSelection(plank, 0, workSeconds = 40, restSeconds = 20, rounds = 0)

        assertEquals(listOf(held), restart(program(held)).selections)
    }

    @Test
    fun `the same exercise may come twice with different bells`() {
        val light = ExerciseSelection(swing, 16, targetReps = 10)
        val heavy = ExerciseSelection(swing, 24, targetReps = 10)

        assertEquals(listOf(light, heavy), restart(program(light, heavy)).selections)
    }

    @Test
    fun `a bell the inventory no longer has gives way to the lightest one and says so`() {
        val loaded = restart(program(swings, getUps, plankHold), inventory = listOf(16))

        assertEquals(listOf(swings, getUps.copy(weightKg = 16), plankHold), loaded.selections)
        assertEquals(listOf("2. «Турецкий подъём»: гири 24 кг больше нет в инвентаре, поставлена гиря 16 кг."), loaded.changes)
    }

    @Test
    fun `without any kettlebell the bell falls to the default one`() {
        val loaded = restart(program(swings, getUps), inventory = emptyList())

        assertEquals(listOf(swings, getUps.copy(weightKg = 16)), loaded.selections)
        assertEquals(listOf("2. «Турецкий подъём»: гири 24 кг больше нет в инвентаре, поставлена гиря 16 кг."), loaded.changes)
    }

    @Test
    fun `a kettlebell of the weight the default one has is not reported as changed`() {
        val loaded = restart(program(swings), inventory = emptyList())

        assertEquals(listOf(swings), loaded.selections)
        assertEquals(emptyList<String>(), loaded.changes)
    }

    @Test
    fun `an exercise counted differently now is counted as it is now and says so`() {
        val countedByTime = { id: Long ->
            BuiltInExercises.byId(id)?.let { if (it.id == BuiltInExercises.SNATCH) it.copy(mode = CountingMode.TIME) else it }
        }
        val loaded = restart(program(ExerciseSelection(snatch, 16, targetReps = 12)), library = countedByTime)

        assertEquals(CountingMode.TIME, loaded.selections.single().exercise.mode)
        assertEquals(null, loaded.selections.single().targetReps)
        assertEquals(16, loaded.selections.single().weightKg)
        assertEquals(listOf("1. «Рывок» теперь по времени, а не по повторениям."), loaded.changes)
    }

    @Test
    fun `an exercise that got another name says so`() {
        val renamed = { id: Long -> BuiltInExercises.byId(id)?.let { if (it.id == BuiltInExercises.SNATCH) it.copy(name = "Рывок гири") else it } }
        val loaded = restart(program(ExerciseSelection(snatch, 16, targetReps = 12)), library = renamed)

        assertEquals("Рывок гири", loaded.selections.single().exercise.name)
        assertEquals(BuiltInExercises.SNATCH, loaded.selections.single().exercise.id)
        assertEquals(12, loaded.selections.single().targetReps)
        assertEquals(listOf("1. «Рывок» теперь называется «Рывок гири»."), loaded.changes)
    }

    @Test
    fun `an exercise that got a bell or lost it is brought along`() {
        val changed = { id: Long ->
            BuiltInExercises.byId(id)?.let {
                when (it.id) {
                    BuiltInExercises.FOREARM_PLANK -> it.copy(noEquipment = false)
                    BuiltInExercises.SWING_TWO_HANDS -> it.copy(noEquipment = true)
                    else -> it
                }
            }
        }
        val loaded = restart(program(swings, plankHold), library = changed)

        assertEquals(0, loaded.selections[0].weightKg)
        assertEquals(8, loaded.selections[1].weightKg)
        assertEquals(
            listOf(
                "1. «Махи двумя руками» теперь без гири.",
                "2. «Планка на предплечьях» теперь с гирей, поставлена гиря 8 кг.",
            ),
            loaded.changes,
        )
    }

    @Test
    fun `every change of one program is said, in the order of the exercises`() {
        val loaded = restart(program(swings, plankHold, getUps), inventory = listOf(8))

        assertEquals(listOf(swings.copy(weightKg = 8), plankHold, getUps.copy(weightKg = 8)), loaded.selections)
        assertEquals(
            listOf(
                "1. «Махи двумя руками»: гири 16 кг больше нет в инвентаре, поставлена гиря 8 кг.",
                "3. «Турецкий подъём»: гири 24 кг больше нет в инвентаре, поставлена гиря 8 кг.",
            ),
            loaded.changes,
        )
    }

    @Test
    fun `numbers outside the steppers are brought back into their range`() {
        val damaged = ProgramExercise(
            exerciseId = BuiltInExercises.FOREARM_PLANK,
            exerciseName = plank.name,
            mode = "TIME",
            weightKg = 0,
            targetReps = null,
            workSeconds = 0,
            restSeconds = -5,
            rounds = 99,
        )
        val loaded = Program("damaged", "Битая", listOf(damaged), 1_000).load(library, inventory)

        assertEquals(ExerciseSelection(plank, 0, workSeconds = 10, restSeconds = 0, rounds = 50), loaded.selections.single())
        assertEquals(emptyList<String>(), loaded.changes)
    }

    @Test
    fun `a program is read the same way however often it is loaded`() {
        val program = program(swings, getUps, plankHold)

        assertTrue(program.load(library, listOf(8, 16)).changes.isNotEmpty())
        assertEquals(program.load(library, listOf(8, 16)), program.load(library, listOf(8, 16)))
    }

    // Exercises the library no longer has ------------------------------------------------------------

    @Test
    fun `an exercise the library no longer has is left out and said, and nothing is made up for it`() {
        val gone = ExerciseSelection(own(77, "Мои махи"), 16, targetReps = 12)
        val loaded = restart(program(swings, gone))

        assertEquals(listOf(swings), loaded.selections)
        assertEquals(listOf(BuiltInExercises.SWING_TWO_HANDS), loaded.selections.map { it.exercise.id })
        assertEquals(listOf("Упражнение 2 «Мои махи» больше нет в каталоге и пропущено."), loaded.changes)
    }

    @Test
    fun `the exercises after the one left out keep their order and are numbered as the set will show them`() {
        val gone = ExerciseSelection(own(78, "Стойка"), 0, workSeconds = 45, restSeconds = 15, rounds = 3)
        val loaded = restart(program(swings, gone, getUps), inventory = listOf(16))

        assertEquals(listOf(swings, getUps.copy(weightKg = 16)), loaded.selections)
        assertEquals(
            listOf(
                "Упражнение 2 «Стойка» больше нет в каталоге и пропущено.",
                "2. «Турецкий подъём»: гири 24 кг больше нет в инвентаре, поставлена гиря 16 кг.",
            ),
            loaded.changes,
        )
    }

    @Test
    fun `a program with no exercise left has nothing to load and says why`() {
        val gone = program(ExerciseSelection(own(77, "Мои махи"), 16), ExerciseSelection(own(78, "Стойка"), 0, rounds = 0))
        val loaded = restart(gone, library = { null })

        assertEquals(emptyList<ExerciseSelection>(), loaded.selections)
        assertEquals(
            "Программа «Утро» не загрузилась, набор не изменён: её упражнений больше нет в каталоге.\n" +
                "Упражнение 1 «Мои махи» больше нет в каталоге и пропущено.\n" +
                "Упражнение 2 «Стойка» больше нет в каталоге и пропущено.",
            loaded.note(),
        )
    }

    @Test
    fun `a program that came back with changes lists them`() {
        val gone = program(swings, ExerciseSelection(own(77, "Мои махи"), 16))
        val loaded = restart(gone, inventory = emptyList())

        assertEquals(
            "Программа «Утро» загружена с изменениями:\n" +
                "Упражнение 2 «Мои махи» больше нет в каталоге и пропущено.",
            loaded.note(),
        )
    }

    @Test
    fun `a program as it was saved has nothing to say`() {
        assertNull(restart(program(swings, getUps, plankHold)).note())
    }
}
