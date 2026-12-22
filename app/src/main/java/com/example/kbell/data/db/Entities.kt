package com.example.kbell.data.db

import androidx.room.ColumnInfo
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Relation
import com.example.kbell.core.model.BodySide
import com.example.kbell.core.model.CountingMode
import com.example.kbell.core.model.Exercise
import com.example.kbell.core.model.MotionTemplate
import com.example.kbell.core.model.Muscle
import com.example.kbell.core.model.RepRule
import com.example.kbell.core.model.SetKind
import com.example.kbell.core.model.SetRating
import com.example.kbell.core.model.SideRole
import com.example.kbell.core.model.Sides
import com.example.kbell.workout.RecordedSet
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

internal val json = Json { ignoreUnknownKeys = true }

@Entity(tableName = "exercises")
data class ExerciseEntity(
    /** Built-in exercises have fixed ids; user-taught ones pass 0 and get a generated id. */
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val description: String,
    val mode: String,
    val sides: String,
    val primaryMuscles: String,
    val secondaryMuscles: String,
    val ruleJson: String?,
    val workSeconds: Int,
    val restSeconds: Int,
    val nextStepExerciseId: Long?,
    val builtIn: Boolean,
    /** [Exercise.template] as JSON; null for exercises that are not recognised by motion. */
    val templateJson: String?,
    /** Added in version 5; false for the exercises stored before. */
    @ColumnInfo(defaultValue = "0") val noEquipment: Boolean = false,
    /** [Exercise.sideRole] by name; the exercises stored before version 5 name the working side. */
    @ColumnInfo(defaultValue = "'WORKING'") val sideRole: String = "WORKING",
    /** [Exercise.synonyms] separated by commas; empty for the exercises stored before version 6. */
    @ColumnInfo(defaultValue = "''") val synonyms: String = "",
)

fun ExerciseEntity.toModel(): Exercise = Exercise(
    id = id,
    name = name,
    description = description,
    mode = CountingMode.valueOf(mode),
    sides = Sides.valueOf(sides),
    primaryMuscles = primaryMuscles.toMuscles(),
    secondaryMuscles = secondaryMuscles.toMuscles(),
    rule = ruleJson?.let { runCatching { json.decodeFromString<RepRule>(it) }.getOrNull() },
    workSeconds = workSeconds,
    restSeconds = restSeconds,
    nextStepExerciseId = nextStepExerciseId,
    builtIn = builtIn,
    template = templateJson?.let { runCatching { json.decodeFromString<MotionTemplate>(it) }.getOrNull() },
    noEquipment = noEquipment,
    sideRole = SideRole.entries.firstOrNull { it.name == sideRole } ?: SideRole.WORKING,
    synonyms = synonyms.split(',').map { it.trim() }.filter { it.isNotEmpty() },
)

fun Exercise.toEntity(): ExerciseEntity = ExerciseEntity(
    id = id,
    name = name,
    description = description,
    mode = mode.name,
    sides = sides.name,
    primaryMuscles = primaryMuscles.fromMuscles(),
    secondaryMuscles = secondaryMuscles.fromMuscles(),
    ruleJson = rule?.let { json.encodeToString(it) },
    workSeconds = workSeconds,
    restSeconds = restSeconds,
    nextStepExerciseId = nextStepExerciseId,
    builtIn = builtIn,
    templateJson = template?.let { json.encodeToString(it) },
    noEquipment = noEquipment,
    sideRole = sideRole.name,
    synonyms = synonyms.joinToString(","),
)

private fun String.toMuscles(): List<Muscle> =
    split(',').filter { it.isNotBlank() }.mapNotNull { name -> Muscle.entries.firstOrNull { it.name == name } }

private fun List<Muscle>.fromMuscles(): String = joinToString(",") { it.name }

@Entity(
    tableName = "workouts",
    indices = [Index(value = ["sessionId"], unique = true)],
)
data class WorkoutEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    /** Wall-clock time in milliseconds. */
    val startedAt: Long,
    val endedAt: Long,
    /**
     * The workout in progress this entry was saved from; null for workouts saved before it
     * existed. Unique, so the journal holds a workout once however often it is finished.
     */
    val sessionId: String? = null,
)

/**
 * The workout in progress as it stood after the last closed set. Android may stop the app at any
 * time; the draft lets the next launch offer to go on.
 */
@Entity(tableName = "drafts")
data class DraftEntity(
    /** The session of the workout, the same its journal entry carries. */
    @PrimaryKey val sessionId: String,
    val startedAt: Long,
    /** [com.example.kbell.workout.WorkoutDraft] as JSON. */
    val json: String,
    /** Wall-clock time in milliseconds. */
    val updatedAt: Long,
)

@Entity(
    tableName = "sets",
    foreignKeys = [
        ForeignKey(
            entity = WorkoutEntity::class,
            parentColumns = ["id"],
            childColumns = ["workoutId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("workoutId")],
)
data class SetEntryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val workoutId: Long,
    val exerciseId: Long,
    /** Name copied from the exercise, so history survives renames. */
    val exerciseName: String,
    val weightKg: Int,
    /** The target that was set for the exercise; null when there was none. */
    val targetReps: Int?,
    val setNumber: Int,
    val side: String?,
    val kind: String,
    val reps: Int,
    val durationMs: Long,
    val rating: String?,
    val startedAt: Long,
    val endedAt: Long,
)

@Entity(tableName = "kettlebells")
data class KettlebellEntity(
    @PrimaryKey val weightKg: Int,
)

/** An advice the user chose to keep for the next workout. */
@Entity(tableName = "plan_items")
data class PlanItemEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    /** Null when the advice is not tied to a known exercise. */
    val exerciseId: Long?,
    val title: String,
    val detail: String,
    val createdAt: Long,
)

/** A workout together with all its sets, loaded by Room in one go. */
data class WorkoutWithSets(
    @Embedded val workout: WorkoutEntity,
    @Relation(parentColumn = "id", entityColumn = "workoutId")
    val sets: List<SetEntryEntity>,
)

internal fun SetEntryEntity.toRecordedSet(): RecordedSet = RecordedSet(
    setNumber = setNumber,
    side = side?.let { name -> BodySide.entries.firstOrNull { it.name == name } },
    kind = SetKind.valueOf(kind),
    reps = reps,
    durationMs = durationMs,
    startedAtMs = startedAt,
    endedAtMs = endedAt,
    rating = rating?.let { name -> SetRating.entries.firstOrNull { it.name == name } },
)
