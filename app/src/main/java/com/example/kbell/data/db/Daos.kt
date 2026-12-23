package com.example.kbell.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface ExerciseDao {
    /** In no particular order: the repository lists them in the order of the library. */
    @Query("SELECT * FROM exercises")
    fun observeAll(): Flow<List<ExerciseEntity>>

    @Query("SELECT * FROM exercises WHERE id = :id")
    suspend fun byId(id: Long): ExerciseEntity?

    /** Fails on an id that is taken: the id of a stored exercise is never replaced blindly. */
    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(item: ExerciseEntity): Long

    @Update
    suspend fun update(item: ExerciseEntity)
}

@Dao
interface WorkoutDao {
    @Transaction
    @Query("SELECT * FROM workouts ORDER BY startedAt DESC")
    fun observeWithSets(): Flow<List<WorkoutWithSets>>

    @Query("SELECT * FROM workouts ORDER BY startedAt DESC")
    suspend fun all(): List<WorkoutEntity>

    /** The journal entry written from a workout in progress; null unless it was finished. */
    @Query("SELECT * FROM workouts WHERE sessionId = :sessionId")
    suspend fun bySession(sessionId: String): WorkoutEntity?

    @Insert
    suspend fun insert(workout: WorkoutEntity): Long

    @Query("DELETE FROM workouts WHERE id = :id")
    suspend fun delete(id: Long)
}

@Dao
interface SetDao {
    @Query("SELECT * FROM sets WHERE workoutId IN (:workoutIds) ORDER BY id ASC")
    suspend fun forWorkouts(workoutIds: List<Long>): List<SetEntryEntity>

    /** The newest set of every exercise: set ids grow with time. */
    @Query("SELECT * FROM sets WHERE id IN (SELECT MAX(id) FROM sets GROUP BY exerciseId)")
    suspend fun latestPerExercise(): List<SetEntryEntity>

    @Query("UPDATE sets SET rating = :rating WHERE workoutId = :workoutId AND exerciseId = :exerciseId")
    suspend fun rateExercise(workoutId: Long, exerciseId: Long, rating: String)

    @Insert
    suspend fun insertAll(items: List<SetEntryEntity>)
}

@Dao
interface KettlebellDao {
    @Query("SELECT * FROM kettlebells ORDER BY weightKg ASC")
    fun observeAll(): Flow<List<KettlebellEntity>>

    @Query("SELECT * FROM kettlebells ORDER BY weightKg ASC")
    suspend fun all(): List<KettlebellEntity>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(item: KettlebellEntity)

    @Query("DELETE FROM kettlebells WHERE weightKg = :weightKg")
    suspend fun delete(weightKg: Int)
}

@Dao
interface PlanDao {
    @Query("SELECT * FROM plan_items ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<PlanItemEntity>>

    @Insert
    suspend fun insert(item: PlanItemEntity): Long

    @Query("DELETE FROM plan_items WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("DELETE FROM plan_items")
    suspend fun clear()
}

/** Only one workout is in progress at a time, so only the newest draft matters. */
@Dao
interface DraftDao {
    @Query("SELECT * FROM drafts ORDER BY updatedAt DESC LIMIT 1")
    fun observeLatest(): Flow<DraftEntity?>

    @Query("SELECT * FROM drafts ORDER BY updatedAt DESC LIMIT 1")
    suspend fun latest(): DraftEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(draft: DraftEntity)

    @Query("DELETE FROM drafts WHERE sessionId = :sessionId")
    suspend fun delete(sessionId: String)

    @Query("DELETE FROM drafts WHERE sessionId != :sessionId")
    suspend fun deleteOthers(sessionId: String)

    @Query("DELETE FROM drafts")
    suspend fun clear()
}
