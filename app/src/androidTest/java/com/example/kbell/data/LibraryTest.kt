package com.example.kbell.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.kbell.ai.ClipDraft
import com.example.kbell.ai.ExerciseDraft
import com.example.kbell.core.model.BuiltInExercises
import com.example.kbell.core.model.CatalogSearch
import com.example.kbell.core.model.CountingMode
import com.example.kbell.core.model.MotionTemplate
import com.example.kbell.core.model.Muscle
import com.example.kbell.core.model.RepRule
import com.example.kbell.core.model.SetKind
import com.example.kbell.core.model.SideRole
import com.example.kbell.core.model.Sides
import com.example.kbell.core.model.SignalId
import com.example.kbell.data.db.AppDatabase
import com.example.kbell.workout.ExerciseGroup
import com.example.kbell.workout.RecordedSet
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** What the pick screen asks of the library: the recent exercises and the names to search by. */
@RunWith(AndroidJUnit4::class)
class LibraryTest {
    private lateinit var db: AppDatabase
    private lateinit var repository: WorkoutRepository

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
        repository = WorkoutRepository(db)
        runBlocking { repository.ensureSeeded() }
    }

    @After
    fun tearDown() {
        db.close()
    }

    private fun set(number: Int, reps: Int) = RecordedSet(
        setNumber = number,
        side = null,
        kind = SetKind.REPS,
        reps = reps,
        durationMs = 20_000,
        startedAtMs = 1_000L * number,
        endedAtMs = 2_000L * number,
        rating = null,
    )

    private fun exercise(id: Long) = BuiltInExercises.byId(id)!!

    @Test
    fun theRecentExercisesAreTheOnesDoneLastNewestFirst() = runBlocking {
        assertTrue(repository.recentExercises(6).isEmpty())

        // Three workouts, one after another: the last exercise of each is the most recent one.
        suspend fun workout(vararg ids: Long) {
            val groups = ids.map { ExerciseGroup(exercise(it), 16, listOf(set(1, 10))) }
            repository.saveWorkout(groups, 1_000, 2_000, "session-${ids.joinToString()}")
        }
        workout(BuiltInExercises.SWING_TWO_HANDS, BuiltInExercises.PRESS)
        workout(BuiltInExercises.SIDE_PLANK)
        workout(BuiltInExercises.PRESS, BuiltInExercises.ROW, BuiltInExercises.FOREARM_PLANK)

        assertEquals(
            listOf(BuiltInExercises.FOREARM_PLANK, BuiltInExercises.ROW, BuiltInExercises.PRESS, BuiltInExercises.SIDE_PLANK, BuiltInExercises.SWING_TWO_HANDS),
            repository.recentExercises(6).map { it.id },
        )
        // An exercise done again is only once, at its newest place.
        assertEquals(3, repository.recentExercises(3).size)
        assertEquals(BuiltInExercises.FOREARM_PLANK, repository.recentExercises(3).first().id)
    }

    @Test
    fun anExerciseShownByTheUserKeepsItsNamesFlagsAndSideMeaning() = runBlocking {
        val draft = ExerciseDraft(
            name = "Мой жим",
            description = "",
            mode = CountingMode.TIME,
            sides = Sides.UNILATERAL,
            primaryMuscles = listOf(Muscle.CORE),
            secondaryMuscles = emptyList(),
            rule = RepRule(SignalId.WRIST_HEIGHT, enter = 0.3, exit = 1.2),
            targetReps = 10,
            workSeconds = 40,
            restSeconds = 20,
            template = MotionTemplate(signal = SignalId.WRIST_HEIGHT, low = 0.3, high = 1.4),
            noEquipment = true,
        )
        val saved = ClipDraft.toExercise(draft).let { repository.saveExercise(it) }
        val own = repository.exercise(saved)!!

        assertTrue(own.noEquipment)
        assertEquals(SideRole.WORKING, own.sideRole)
        assertTrue(own.synonyms.isEmpty())

        // The other names are kept with the exercise and found by the search.
        repository.saveExercise(own.copy(synonyms = listOf("мой жим", "жим стоя"), sideRole = SideRole.SUPPORT))
        val read = repository.exercise(saved)!!
        assertEquals(listOf("мой жим", "жим стоя"), read.synonyms)
        assertEquals(SideRole.SUPPORT, read.sideRole)
        assertTrue(CatalogSearch.matches(read, "жим стоя"))
        assertEquals(read, repository.observeExercises().first().single { !it.builtIn })
    }

    @Test
    fun theBuiltInExercisesCarryTheirSynonymsIntoTheDatabase() = runBlocking {
        val plank = repository.exercises().single { it.id == BuiltInExercises.FOREARM_PLANK }
        assertEquals(BuiltInExercises.byId(BuiltInExercises.FOREARM_PLANK)!!.synonyms, plank.synonyms)
        assertEquals(BuiltInExercises.all, repository.exercises().filter { it.builtIn })
    }
}
