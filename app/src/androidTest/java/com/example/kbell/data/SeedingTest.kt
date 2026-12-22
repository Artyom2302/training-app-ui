package com.example.kbell.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.kbell.ai.ClipDraft
import com.example.kbell.ai.ExerciseDraft
import com.example.kbell.core.model.BuiltInExercises
import com.example.kbell.core.model.CountingMode
import com.example.kbell.core.model.MotionTemplate
import com.example.kbell.core.model.Muscle
import com.example.kbell.core.model.RepRule
import com.example.kbell.core.model.SignalId
import com.example.kbell.core.model.Sides
import com.example.kbell.data.db.AppDatabase
import com.example.kbell.data.db.ExerciseEntity
import com.example.kbell.data.db.PlanItemEntity
import com.example.kbell.data.db.SetEntryEntity
import com.example.kbell.data.db.WorkoutEntity
import com.example.kbell.data.db.toEntity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** The library of a real database, as an install sees it across updates. */
@RunWith(AndroidJUnit4::class)
class SeedingTest {
    private lateinit var db: AppDatabase
    private lateinit var repository: WorkoutRepository

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
        repository = WorkoutRepository(db)
    }

    @After
    fun tearDown() {
        db.close()
    }

    /** The catalog as the first release stored it: the exercises with positive numbers. */
    private val firstRelease = BuiltInExercises.all.filter { it.id in 1L..BuiltInExercises.LAST_POSITIVE_ID }

    private suspend fun storeFirstRelease() {
        firstRelease.forEach { db.exerciseDao().insert(it.toEntity()) }
    }

    /** A record of the user as the first release made it: with the next free number. */
    private fun userExercise(id: Long, name: String) = ExerciseEntity(
        id = id,
        name = name,
        description = "Показано на камеру",
        mode = "REPS",
        sides = "UNILATERAL",
        primaryMuscles = "ARMS",
        secondaryMuscles = "",
        ruleJson = """{"signal":"ELBOW_ANGLE","enter":110.0,"exit":145.0}""",
        workSeconds = 40,
        restSeconds = 20,
        nextStepExerciseId = null,
        builtIn = false,
        templateJson = """{"signal":"ELBOW_ANGLE","low":50.0,"high":168.0}""",
    )

    /** A workout with a rated set and a plan item for every exercise, as the journal keeps them. */
    private suspend fun storeWorkoutAndPlanOn(vararg exerciseIds: Long): WorkoutEntity {
        val workout = WorkoutEntity(startedAt = 1_000, endedAt = 2_000)
        val workoutId = db.workoutDao().insert(workout)
        db.setDao().insertAll(
            exerciseIds.mapIndexed { index, id ->
                SetEntryEntity(
                    workoutId = workoutId,
                    exerciseId = id,
                    exerciseName = "показанное $id",
                    weightKg = 12,
                    targetReps = 8,
                    setNumber = index + 1,
                    side = "LEFT",
                    kind = "REPS",
                    reps = 10,
                    durationMs = 30_000,
                    rating = "NORMAL",
                    startedAt = 1_100,
                    endedAt = 1_600,
                )
            },
        )
        exerciseIds.forEach { db.planDao().insert(PlanItemEntity(exerciseId = it, title = "План", detail = "Детали", createdAt = 3_000)) }
        return workout.copy(id = workoutId)
    }

    private fun draft(name: String) = ExerciseDraft(
        name = name,
        description = "",
        mode = CountingMode.REPS,
        sides = Sides.BILATERAL,
        primaryMuscles = listOf(Muscle.CHEST),
        secondaryMuscles = emptyList(),
        rule = RepRule(SignalId.WRIST_HEIGHT, enter = 0.3, exit = 1.2),
        targetReps = 10,
        workSeconds = 40,
        restSeconds = 20,
        template = MotionTemplate(signal = SignalId.WRIST_HEIGHT, low = 0.3, high = 1.4),
    )

    private suspend fun builtInCount() = db.exerciseDao().observeAll().first().count { it.builtIn }

    @Test
    fun seedingTwiceKeepsTheExercisesOfTheUserAndEverythingThatRefersToThem() = runBlocking {
        storeFirstRelease()
        db.exerciseDao().insert(userExercise(11, "Мой рывок"))
        db.exerciseDao().insert(userExercise(12, "Тяга сумо"))
        val workout = storeWorkoutAndPlanOn(11, 12)
        val workoutsBefore = db.workoutDao().all()
        val setsBefore = db.setDao().forWorkouts(listOf(workout.id))
        val planBefore = db.planDao().observeAll().first()

        assertTrue(repository.ensureSeeded().isEmpty())
        assertTrue(repository.ensureSeeded().isEmpty())

        assertEquals(BuiltInExercises.all.size, builtInCount())
        assertEquals(userExercise(11, "Мой рывок"), db.exerciseDao().byId(11))
        assertEquals(userExercise(12, "Тяга сумо"), db.exerciseDao().byId(12))
        assertEquals(workoutsBefore, db.workoutDao().all())
        assertEquals(setsBefore, db.setDao().forWorkouts(listOf(workout.id)))
        assertEquals(planBefore, db.planDao().observeAll().first())
    }

    @Test
    fun anExerciseShownAfterTheUpdateGetsANumberOfItsOwn() = runBlocking {
        storeFirstRelease()
        db.exerciseDao().insert(userExercise(11, "Мой рывок"))
        db.exerciseDao().insert(userExercise(12, "Тяга сумо"))
        repository.ensureSeeded()

        val id = repository.saveExercise(ClipDraft.toExercise(draft("Жим лёжа")))

        val ids = db.exerciseDao().observeAll().first().map { it.id }
        assertEquals(ids.size, ids.toSet().size)
        assertTrue(id > 0)
        assertEquals("Жим лёжа", repository.exercise(id)?.name)
        assertEquals(false, db.exerciseDao().byId(id)?.builtIn)
    }

    @Test
    fun aRecordOfTheUserOnANumberOfTheCatalogIsKeptAndReported() = runBlocking {
        val press = BuiltInExercises.byId(BuiltInExercises.PRESS)!!
        db.exerciseDao().insert(userExercise(press.id, "Мой жим"))

        val conflicts = repository.ensureSeeded()

        assertEquals(listOf(SeedConflict(press.id, "Мой жим", press.name)), conflicts)
        assertEquals(userExercise(press.id, "Мой жим"), db.exerciseDao().byId(press.id))
        assertEquals(BuiltInExercises.all.size - 1, builtInCount())
    }

    @Test
    fun aBuiltInExerciseIsRefreshedFromTheCatalog() = runBlocking {
        repository.ensureSeeded()
        val swing = BuiltInExercises.byId(BuiltInExercises.SWING_TWO_HANDS)!!
        db.exerciseDao().update(swing.copy(description = "Описание прошлой версии").toEntity())

        repository.ensureSeeded()

        assertEquals(swing.toEntity(), db.exerciseDao().byId(swing.id))
    }

    @Test
    fun theLibraryListsTheCatalogInItsOrderAndTheRestAfterIt() = runBlocking {
        repository.ensureSeeded()
        db.exerciseDao().insert(userExercise(50, "Позднее"))
        db.exerciseDao().insert(userExercise(11, "Раннее"))

        assertEquals(BuiltInExercises.all.map { it.id } + listOf(11L, 50L), repository.exercises().map { it.id })
        assertEquals(repository.exercises(), repository.observeExercises().first())
    }
}
