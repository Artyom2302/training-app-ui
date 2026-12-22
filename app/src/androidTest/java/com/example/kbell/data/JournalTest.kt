package com.example.kbell.data

import android.content.Context
import android.database.sqlite.SQLiteException
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.kbell.core.model.BuiltInExercises
import com.example.kbell.core.model.Exercise
import com.example.kbell.core.model.SetKind
import com.example.kbell.core.model.SetRating
import com.example.kbell.data.db.AppDatabase
import com.example.kbell.workout.ExerciseGroup
import com.example.kbell.workout.ExerciseSelection
import com.example.kbell.workout.RecordedSet
import com.example.kbell.workout.WorkoutDraft
import com.example.kbell.workout.WorkoutSessionManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** The journal and the draft in a real database: whole or not at all, and once. */
@RunWith(AndroidJUnit4::class)
class JournalTest {
    private lateinit var db: AppDatabase
    private lateinit var repository: WorkoutRepository
    private lateinit var journal: WorkoutJournal
    private lateinit var session: WorkoutSessionManager

    private val swing = BuiltInExercises.byId(BuiltInExercises.SWING_TWO_HANDS)!!
    private val squat = BuiltInExercises.byId(BuiltInExercises.GOBLET_SQUAT)!!

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
        repository = WorkoutRepository(db)
        var ids = 0
        session = WorkoutSessionManager(clock = { 1_000L }, newId = { "session-${++ids}" })
        journal = WorkoutJournal(repository, session) { 99_000L }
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

    private val swings = ExerciseGroup(swing, 16, listOf(set(1, 10), set(2, 8)), targetReps = 10)
    private val squats = ExerciseGroup(squat, 8, listOf(set(1, 6)))

    @Test
    fun aWorkoutIsWrittenWithItsSetsAndOnlyOnce() = runBlocking {
        val groups = listOf(swings, squats)

        val first = repository.saveWorkout(groups, 1_000, 90_000, "session-1")
        val again = repository.saveWorkout(groups, 1_000, 90_000, "session-1")

        assertEquals(first, again)
        val workouts = db.workoutDao().all()
        assertEquals(1, workouts.size)
        assertEquals("session-1", workouts.single().sessionId)
        assertEquals(1_000L, workouts.single().startedAt)
        val sets = db.setDao().forWorkouts(listOf(first))
        assertEquals(listOf(16, 16, 8), sets.map { it.weightKg })
        assertEquals(listOf(10, 10, null), sets.map { it.targetReps })
        assertEquals(listOf(swing.name, swing.name, squat.name), sets.map { it.exerciseName })
        assertEquals(listOf(10, 8, 6), sets.map { it.reps })
    }

    @Test
    fun whenTheSetsCannotBeWrittenTheWorkoutIsNotWrittenEither() = runBlocking {
        val sql = db.openHelper.writableDatabase
        sql.execSQL("CREATE TRIGGER refuse_sets BEFORE INSERT ON sets BEGIN SELECT RAISE(ABORT, 'sets refused'); END")
        try {
            repository.saveWorkout(listOf(swings), 1_000, 90_000, "session-1")
            fail("the save should have failed")
        } catch (e: SQLiteException) {
            assertEquals(emptyList<Any>(), db.workoutDao().all())
        } finally {
            sql.execSQL("DROP TRIGGER refuse_sets")
        }

        // Nothing half-written stands in the way: the next save goes through, whole.
        val id = repository.saveWorkout(listOf(swings), 1_000, 90_000, "session-1")

        assertEquals(2, db.setDao().forWorkouts(listOf(id)).size)
    }

    @Test
    fun twoFinishesAtOnceLeaveOneWorkoutWithEverySet() = runBlocking {
        session.choose(ExerciseSelection(swing, 16))
        session.add(swings)
        session.add(squats)
        val captured = session.id

        val ids = coroutineScope { (1..8).map { async(Dispatchers.Default) { journal.finish(captured) } }.awaitAll() }

        assertTrue(ids.toString(), ids.all { it != null && it == ids.first() })
        val workouts = db.workoutDao().all()
        assertEquals(1, workouts.size)
        assertEquals(ids.first(), workouts.single().id)
        assertEquals(3, db.setDao().forWorkouts(listOf(workouts.single().id)).size)
        assertTrue(session.isEmpty)
        // And once more, late: still the same workout, and still the only one.
        assertEquals(ids.first(), journal.finish(captured))
        assertEquals(1, db.workoutDao().all().size)
    }

    @Test
    fun aFinishThatComesAfterTheWorkoutWasDiscardedSavesNothing() = runBlocking {
        session.choose(ExerciseSelection(swing, 16))
        session.add(swings)
        val captured = session.id

        journal.discard()

        assertNull(journal.finish(captured))
        assertEquals(emptyList<Any>(), db.workoutDao().all())
    }

    @Test
    fun aLateFinishDoesNotSaveTheNextWorkout() = runBlocking {
        session.choose(ExerciseSelection(swing, 16))
        session.add(swings)
        val firstWorkout = session.id
        journal.finish(firstWorkout)

        // The next workout is in progress with a set of its own when the old finish arrives late.
        session.choose(ExerciseSelection(squat, 8))
        session.add(squats)
        val secondWorkout = session.id

        assertNull(journal.finish(firstWorkout))
        // The next workout goes on untouched: its exercise is still in progress.
        assertEquals(listOf(squats), session.groups.value)
        val saved = journal.finish(secondWorkout)
        assertEquals(2, db.workoutDao().all().size)
        assertEquals(1, db.setDao().forWorkouts(listOf(saved!!)).size)
    }

    @Test
    fun theDraftFollowsTheClosedSetsAndGoesWithTheWorkout() = runBlocking {
        session.chooseAll(ExerciseSelection(swing, 16, targetReps = 10), listOf(ExerciseSelection(squat, 8)))

        // The first set of the first exercise is closed: the draft is written at once.
        journal.writeDraft(ExerciseGroup(swing, 16, listOf(set(1, 10)), targetReps = 10))
        val draft = repository.observeDraft().first()
        assertEquals(session.id, draft?.sessionId)
        assertEquals(2, draft?.setTotal)
        val library: (Long) -> Exercise? = { BuiltInExercises.byId(it) }
        assertEquals(listOf(ExerciseGroup(swing, 16, listOf(set(1, 10)), targetReps = 10)), draft?.restore(library)?.groups)
        // In a set, the exercise being done comes first of what waits.
        assertEquals(
            listOf(ExerciseSelection(swing, 16, targetReps = 10), ExerciseSelection(squat, 8)),
            draft?.restore(library)?.queue,
        )

        // The exercise is over and committed: its sets belong to the workout, the draft follows.
        session.add(swings)
        journal.writeDraft(null)
        assertEquals(listOf(swings), repository.observeDraft().first()?.restore(library)?.groups)

        // The draft goes with the workout, in the same transaction.
        val workoutId = journal.finish()

        assertNotNull(workoutId)
        assertNull(repository.observeDraft().first())
        assertEquals(2, db.setDao().forWorkouts(listOf(workoutId!!)).size)
    }

    @Test
    fun aDraftLeftByAStoppedAppIsTakenUpAgainUnderItsOwnIdentity() = runBlocking {
        val stopped = WorkoutSessionManager(clock = { 5_000L }, newId = { "stopped" })
        stopped.chooseAll(ExerciseSelection(swing, 16, targetReps = 10), listOf(ExerciseSelection(squat, 8)))
        // What the workout screen had written before the app was stopped: two sets of the first exercise.
        repository.writeDraft(
            WorkoutDraft.of("stopped", 5_000, emptyList(), swings, stopped.selection, stopped.queue.value, stopped.setTotal),
            6_000,
        )

        // Next launch: a fresh session, nothing in memory.
        var ids = 0
        val fresh = WorkoutSessionManager(newId = { "fresh-${++ids}" })
        val nextLaunch = WorkoutJournal(repository, fresh)
        nextLaunch.resume(repository.observeDraft().first()!!)

        assertNull(repository.observeDraft().first())
        assertEquals("stopped", fresh.id)
        assertEquals(5_000L, fresh.startedAtMs)
        assertEquals(listOf(swings), fresh.groups.value)
        // The exercise that was being done waits at the head of the set again; the person skips it.
        assertEquals(ExerciseSelection(swing, 16, targetReps = 10), fresh.next)
        assertEquals(2, fresh.setTotal)
        fresh.skipNext()
        assertTrue(fresh.advance())
        fresh.add(squats)

        val workoutId = journalOf(fresh).finish()

        val sets = db.setDao().forWorkouts(listOf(workoutId!!))
        assertEquals(listOf(10, 8, 6), sets.map { it.reps })
        assertEquals("stopped", db.workoutDao().all().single().sessionId)
        // Nothing is offered to restore at the launch after that.
        assertNull(repository.observeDraft().first())
    }

    private fun journalOf(s: WorkoutSessionManager) = WorkoutJournal(repository, s)

    @Test
    fun theDonePartOfADraftBecomesAWorkoutOnItsOwn() = runBlocking {
        repository.writeDraft(WorkoutDraft.of("stopped", 5_000, emptyList(), swings, null, emptyList(), 0), 6_000)

        val workoutId = repository.saveDraft("stopped", 9_000)

        assertNotNull(workoutId)
        assertEquals(2, db.setDao().forWorkouts(listOf(workoutId!!)).size)
        assertEquals(9_000L, db.workoutDao().all().single().endedAt)
        assertNull(repository.observeDraft().first())
    }

    @Test
    fun aDraftWithoutASetIsOnlyDroppedAndADiscardTakesTheDraftAlong() = runBlocking {
        repository.writeDraft(WorkoutDraft.of("empty", 5_000, emptyList(), null, null, emptyList(), 0), 6_000)
        assertNull(repository.saveDraft("empty", 9_000))
        assertNull(repository.observeDraft().first())

        session.choose(ExerciseSelection(swing, 16))
        journal.writeDraft(swings)
        assertNotNull(repository.observeDraft().first())

        journal.discard()

        assertNull(repository.observeDraft().first())
        assertEquals("", session.id)
    }

    @Test
    fun onlyTheNewestDraftIsKept() = runBlocking {
        repository.writeDraft(WorkoutDraft.of("first", 5_000, emptyList(), swings, null, emptyList(), 0), 6_000)
        repository.writeDraft(WorkoutDraft.of("second", 7_000, listOf(squats), null, null, emptyList(), 0), 8_000)

        assertEquals("second", repository.observeDraft().first()?.sessionId)
        assertEquals(0, count("SELECT COUNT(*) FROM drafts WHERE sessionId = 'first'"))
        assertEquals(1, count("SELECT COUNT(*) FROM drafts"))
    }

    private fun count(sql: String): Int = db.openHelper.readableDatabase.query(sql).use { cursor ->
        cursor.moveToFirst()
        cursor.getInt(0)
    }

    @Test
    fun aDraftIsWrittenForNothingWhenNoWorkoutIsInProgress() = runBlocking {
        journal.writeDraft(swings)

        assertNull(repository.observeDraft().first())
    }

    @Test
    fun aDraftAskedForJustAsTheWorkoutIsFinishedDoesNotOutliveIt() = runBlocking {
        // Seen on an emulator: the screen writes the draft after committing the last exercise and
        // finishes the workout at once. The draft must never land after the save deleted it.
        repeat(12) { round ->
            session.choose(ExerciseSelection(swing, 16))
            session.add(swings.copy(sets = squats.sets + set(2, round + 1)))

            coroutineScope {
                listOf(
                    async(Dispatchers.Default) { journal.writeDraft(null) },
                    async(Dispatchers.Default) { journal.finish() },
                    async(Dispatchers.Default) { journal.writeDraft(swings) },
                ).awaitAll()
            }

            assertEquals("round $round", 0, count("SELECT COUNT(*) FROM drafts"))
            assertEquals(round + 1, db.workoutDao().all().size)
        }
    }

    @Test
    fun aSetRatedOnTheResultsIsInTheNextDraft() = runBlocking {
        val rated = RecordedSet(setNumber = 1, side = null, kind = SetKind.REPS, reps = 10, durationMs = 20_000, startedAtMs = 1_000, endedAtMs = 2_000, rating = SetRating.HARD)
        repository.writeDraft(WorkoutDraft.of("stopped", 5_000, emptyList(), ExerciseGroup(swing, 16, listOf(rated)), null, emptyList(), 0), 6_000)

        val restored = repository.observeDraft().first()!!.restore { null }

        assertEquals(SetRating.HARD, restored.groups.single().sets.single().rating)
    }
}
