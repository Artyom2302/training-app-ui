package com.example.kbell.data

import android.database.sqlite.SQLiteConstraintException
import androidx.room.withTransaction
import com.example.kbell.core.model.BuiltInExercises
import com.example.kbell.core.model.CountingMode
import com.example.kbell.core.model.Exercise
import com.example.kbell.core.model.SetKind
import com.example.kbell.core.model.SetRating
import com.example.kbell.core.model.Sides
import com.example.kbell.core.recommendations.Advice
import com.example.kbell.core.recommendations.LoggedSet
import com.example.kbell.core.recommendations.WorkoutLog
import com.example.kbell.data.db.AppDatabase
import com.example.kbell.data.db.DraftEntity
import com.example.kbell.data.db.KettlebellEntity
import com.example.kbell.data.db.PlanItemEntity
import com.example.kbell.data.db.SetEntryEntity
import com.example.kbell.data.db.WorkoutEntity
import com.example.kbell.data.db.WorkoutWithSets
import com.example.kbell.data.db.toEntity
import com.example.kbell.data.db.toModel
import com.example.kbell.data.db.toRecordedSet
import com.example.kbell.workout.DoneExercise
import com.example.kbell.workout.DoneSet
import com.example.kbell.workout.ExerciseGroup
import com.example.kbell.workout.LastUsed
import com.example.kbell.workout.WorkoutDraft
import com.example.kbell.workout.doneExercises
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

/** A record of the user that stands on the number of a built-in exercise. */
data class SeedConflict(
    val id: Long,
    /** Name of the user's record, which is kept. */
    val keptName: String,
    /** Name of the built-in exercise that stays unavailable under this number. */
    val builtInName: String,
)

/** Everything the screens need from storage. All calls are safe from any thread. */
class WorkoutRepository(private val db: AppDatabase) {
    private val exerciseDao = db.exerciseDao()
    private val workoutDao = db.workoutDao()
    private val setDao = db.setDao()
    private val kettlebellDao = db.kettlebellDao()
    private val planDao = db.planDao()
    private val draftDao = db.draftDao()

    /**
     * Keeps the built-in catalog and the kettlebell inventory available. Built-in exercises are
     * written on every start, so threshold tuning reaches existing installs. A stored record is
     * only replaced when it is the built-in exercise of the same number; the exercises the user
     * showed on camera are never touched. All of it is one transaction: a failure leaves the
     * library as it was.
     *
     * @return the built-in numbers that a record of the user occupies; those records are kept.
     */
    suspend fun ensureSeeded(): List<SeedConflict> = db.withTransaction {
        val conflicts = mutableListOf<SeedConflict>()
        for (exercise in BuiltInExercises.all) {
            val entity = exercise.toEntity()
            val stored = exerciseDao.byId(entity.id)
            when {
                stored == null -> exerciseDao.insert(entity)
                stored.builtIn -> exerciseDao.update(entity)
                else -> conflicts += SeedConflict(entity.id, stored.name, exercise.name)
            }
        }
        if (kettlebellDao.all().isEmpty()) {
            DEFAULT_KETTLBELLS.forEach { kettlebellDao.insert(KettlebellEntity(it)) }
        }
        conflicts
    }

    // Exercises ----------------------------------------------------------------------------------

    /** The library: the built-in exercises in the order of the catalog, then the user's own. */
    fun observeExercises(): Flow<List<Exercise>> =
        exerciseDao.observeAll().map { list -> list.map { it.toModel() }.sortedWith(BuiltInExercises.catalogOrder) }

    suspend fun exercises(): List<Exercise> =
        exerciseDao.observeAll().first().map { it.toModel() }.sortedWith(BuiltInExercises.catalogOrder)

    suspend fun exercise(id: Long): Exercise? = exerciseDao.byId(id)?.toModel()

    /** Saves an exercise and returns its id. */
    suspend fun saveExercise(exercise: Exercise): Long {
        val entity = exercise.toEntity()
        return if (exercise.id == 0L) exerciseDao.insert(entity) else {
            exerciseDao.update(entity)
            exercise.id
        }
    }

    // Workouts -----------------------------------------------------------------------------------

    /**
     * Writes the workout with its sets and drops its draft, all in one transaction: either the
     * journal has the whole workout or nothing has changed.
     *
     * A workout is known by the [sessionId] of the workout in progress it came from. Asked again
     * for the same one, this returns the entry already written, so finishing twice leaves one
     * workout in the journal.
     */
    suspend fun saveWorkout(
        groups: List<ExerciseGroup>,
        startedAt: Long,
        endedAt: Long,
        sessionId: String,
    ): Long {
        require(sessionId.isNotBlank()) { "a workout is saved with the id of its session" }
        return try {
            saveInOneTransaction(groups, startedAt, endedAt, sessionId)
        } catch (e: SQLiteConstraintException) {
            // Two saves raced past the index; the one that got there first is the workout.
            workoutDao.bySession(sessionId)?.id ?: throw e
        }
    }

    private suspend fun saveInOneTransaction(
        groups: List<ExerciseGroup>,
        startedAt: Long,
        endedAt: Long,
        sessionId: String,
    ): Long = db.withTransaction {
        workoutDao.bySession(sessionId)?.let { return@withTransaction it.id }
        val workoutId = workoutDao.insert(WorkoutEntity(startedAt = startedAt, endedAt = endedAt, sessionId = sessionId))
        val entries = groups.flatMap { group ->
            group.sets.map { set ->
                SetEntryEntity(
                    workoutId = workoutId,
                    exerciseId = group.exercise.id,
                    exerciseName = group.exercise.name,
                    weightKg = group.weightKg,
                    targetReps = group.targetReps,
                    setNumber = set.setNumber,
                    side = set.side?.name,
                    kind = set.kind.name,
                    reps = set.reps,
                    durationMs = set.durationMs,
                    rating = set.rating?.name,
                    startedAt = set.startedAtMs,
                    endedAt = set.endedAtMs,
                )
            }
        }
        if (entries.isNotEmpty()) setDao.insertAll(entries)
        draftDao.delete(sessionId)
        workoutId
    }

    fun observeHistory(): Flow<List<WorkoutWithSets>> = workoutDao.observeWithSets()

    suspend fun workout(id: Long): WorkoutWithSets? {
        val workouts = workoutDao.all().filter { it.id == id }
        if (workouts.isEmpty()) return null
        return WorkoutWithSets(workouts.first(), setDao.forWorkouts(listOf(id)))
    }

    /** The newest draft of a workout in progress; null when there is none. */
    fun observeDraft(): Flow<WorkoutDraft?> = draftDao.observeLatest().map { it?.let(::draftOf) }

    /** Keeps the draft of one workout in progress, alone: a draft of another workout is dropped in the same transaction. */
    suspend fun writeDraft(draft: WorkoutDraft, now: Long) = db.withTransaction {
        draftDao.deleteOthers(draft.sessionId)
        draftDao.upsert(DraftEntity(draft.sessionId, draft.startedAtMs, WorkoutDraft.encode(draft), now))
    }

    suspend fun deleteDraft(sessionId: String) = draftDao.delete(sessionId)

    /**
     * Writes the done part of a draft into the journal, as if the workout had been finished
     * there, and drops the draft in the same transaction. Returns the id of the workout, or null
     * when the draft had no set to keep; such a draft is only dropped.
     */
    suspend fun saveDraft(sessionId: String, now: Long): Long? {
        val draft = draftDao.latest()?.let(::draftOf)?.takeIf { it.sessionId == sessionId } ?: return null
        val wanted = (
            draft.done.map { it.exerciseId } +
                listOfNotNull(draft.pending?.exerciseId, draft.current?.exerciseId) +
                draft.queue.map { it.exerciseId }
            ).toSet()
        val library = wanted.associateWith { exerciseDao.byId(it)?.toModel() }
        val groups = draft.restore(library::get).groups
        if (groups.isEmpty()) {
            draftDao.delete(sessionId)
            return null
        }
        return saveWorkout(groups, draft.startedAtMs, now, sessionId)
    }

    private fun draftOf(entity: DraftEntity): WorkoutDraft? = WorkoutDraft.decode(entity.json)

    suspend fun deleteWorkout(id: Long) = workoutDao.delete(id)

    /** Every workout, oldest first, with exercises resolved for the advice rules. */
    suspend fun historyLogs(): List<WorkoutLog> {
        val workouts = workoutDao.all()
        if (workouts.isEmpty()) return emptyList()
        val sets = setDao.forWorkouts(workouts.map { it.id })
        return toLogs(workouts.map { w -> WorkoutWithSets(w, sets.filter { it.workoutId == w.id }) })
    }

    suspend fun workoutLog(id: Long): WorkoutLog? {
        val w = workout(id) ?: return null
        return toLogs(listOf(w)).first()
    }

    /** The kettlebell and the target each exercise was last done with. */
    suspend fun lastUsed(): Map<Long, LastUsed> =
        setDao.latestPerExercise().associate { it.exerciseId to LastUsed(it.weightKg, it.targetReps) }

    /** The exercises done most recently, the newest first; at most [limit] of them. */
    suspend fun recentExercises(limit: Int): List<Exercise> {
        val byId = exercises().associateBy { it.id }
        return setDao.latestPerExercise()
            .sortedByDescending { it.id }
            .map { it.exerciseId }
            .distinct()
            .take(limit)
            .mapNotNull(byId::get)
    }

    /** The exercises of the newest workout in the order they were done; null when there is none. */
    fun observeLastWorkout(): Flow<List<DoneExercise>?> = workoutDao.observeWithSets().map { workouts ->
        workouts.firstOrNull()?.let { workout ->
            doneExercises(workout.sets.map { DoneSet(it.exerciseId, it.exerciseName, it.weightKg, it.targetReps) })
        }
    }

    /** Rates every set of one exercise in a saved workout. */
    suspend fun rateExercise(workoutId: Long, exerciseId: Long, rating: SetRating) =
        setDao.rateExercise(workoutId, exerciseId, rating.name)

    private suspend fun toLogs(withSets: List<WorkoutWithSets>): List<WorkoutLog> {
        val exercises: Map<Long, Exercise> = exercises().associateBy { it.id }
        return withSets.sortedBy { it.workout.startedAt }.map { w ->
            WorkoutLog(
                id = w.workout.id,
                startedAt = w.workout.startedAt,
                endedAt = w.workout.endedAt,
                sets = w.sets.map { entity ->
                    val recorded = entity.toRecordedSet()
                    LoggedSet(
                        exercise = exercises[entity.exerciseId] ?: entity.deletedExercise(),
                        weightKg = entity.weightKg,
                        reps = entity.reps,
                        durationMs = entity.durationMs,
                        side = recorded.side,
                        rating = recorded.rating,
                    )
                },
            )
        }
    }

    // Kettlebells --------------------------------------------------------------------------------

    fun observeKettlebells(): Flow<List<Int>> = kettlebellDao.observeAll().map { list -> list.map { it.weightKg } }

    suspend fun addKettlebell(weightKg: Int) = kettlebellDao.insert(KettlebellEntity(weightKg))

    suspend fun removeKettlebell(weightKg: Int) = kettlebellDao.delete(weightKg)

    // Plan for the next workout ------------------------------------------------------------------

    fun observePlan(): Flow<List<PlanItemEntity>> = planDao.observeAll()

    suspend fun addToPlan(advice: Advice, now: Long) =
        planDao.insert(PlanItemEntity(exerciseId = advice.exerciseId, title = advice.title, detail = advice.detail, createdAt = now))

    suspend fun removeFromPlan(id: Long) = planDao.delete(id)

    companion object {
        val DEFAULT_KETTLBELLS = listOf(8, 16, 24)
    }
}

/** Stand-in for an exercise that was deleted after the workout was saved. */
private fun SetEntryEntity.deletedExercise() = Exercise(
    id = exerciseId,
    name = exerciseName,
    description = "",
    mode = if (kind == SetKind.TIMED.name) CountingMode.TIME else CountingMode.REPS,
    sides = Sides.BILATERAL,
    primaryMuscles = emptyList(),
    secondaryMuscles = emptyList(),
    rule = null,
    workSeconds = 0,
    restSeconds = 0,
    nextStepExerciseId = null,
    builtIn = false,
)
