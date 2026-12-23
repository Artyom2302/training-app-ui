package com.example.kbell.data

import android.database.sqlite.SQLiteConstraintException
import androidx.room.testing.MigrationTestHelper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.kbell.data.db.AppDatabase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** A database as a phone has it after an update: what was written before must read the same after. */
@RunWith(AndroidJUnit4::class)
class MigrationTest {
    /** Not the name of the app's database: the helper makes and removes files under it. */
    private val name = "migration-test.db"

    @get:Rule
    val helper = MigrationTestHelper(InstrumentationRegistry.getInstrumentation(), AppDatabase::class.java)

    /** A version 3 database with an exercise of the user, its motion template, and a journal with ratings and targets. */
    private fun databaseOfVersion3() {
        helper.createDatabase(name, 3).apply {
            execSQL(
                """
                INSERT INTO exercises (id, name, description, mode, sides, primaryMuscles, secondaryMuscles, ruleJson,
                    workSeconds, restSeconds, nextStepExerciseId, builtIn, templateJson)
                VALUES (11, 'Мой рывок', 'Показано на камеру', 'REPS', 'UNILATERAL', 'SHOULDERS', 'CORE',
                    '{"signal":"WRIST_HEIGHT","enter":0.2,"exit":1.1}', 40, 20, NULL, 0,
                    '{"signal":"WRIST_HEIGHT","low":-0.5,"high":2.15,"arms":"ONE","elbowMin":160.0,"elbowMax":176.0}')
                """.trimIndent(),
            )
            execSQL("INSERT INTO workouts (id, startedAt, endedAt) VALUES (1, 1000, 90000), (2, 200000, 280000)")
            execSQL(
                """
                INSERT INTO sets (workoutId, exerciseId, exerciseName, weightKg, targetReps, setNumber, side, kind, reps,
                    durationMs, rating, startedAt, endedAt)
                VALUES
                    (1, 11, 'Мой рывок', 12, 10, 1, 'LEFT', 'REPS', 10, 30000, 'HARD', 1100, 1600),
                    (2, 11, 'Мой рывок', 16, 8, 1, 'RIGHT', 'REPS', 8, 30000, 'EASY', 201000, 206000),
                    (2, 9, 'Турецкий подъём', 16, NULL, 1, 'LEFT', 'TIMED', 0, 60000, 'NORMAL', 210000, 270000)
                """.trimIndent(),
            )
            close()
        }
    }

    @Test
    fun fromVersion3TheJournalGoalsAndTemplateAreTheSameAfterTheUpdate() {
        databaseOfVersion3()

        val db = helper.runMigrationsAndValidate(name, 6, true, *AppDatabase.migrations)

        db.query("SELECT id, startedAt, endedAt, sessionId FROM workouts ORDER BY id").use { c ->
            val rows = ArrayList<String>()
            while (c.moveToNext()) rows += "${c.getLong(0)} ${c.getLong(1)} ${c.getLong(2)} ${c.getString(3)}"
            assertEquals(listOf("1 1000 90000 null", "2 200000 280000 null"), rows)
        }
        db.query(
            "SELECT workoutId, exerciseId, exerciseName, weightKg, targetReps, setNumber, side, kind, reps, durationMs, rating, startedAt, endedAt " +
                "FROM sets ORDER BY id",
        ).use { c ->
            val rows = ArrayList<String>()
            while (c.moveToNext()) {
                rows += (0 until 13).joinToString(" ") { i -> if (c.isNull(i)) "null" else c.getString(i) }
            }
            assertEquals(
                listOf(
                    "1 11 Мой рывок 12 10 1 LEFT REPS 10 30000 HARD 1100 1600",
                    "2 11 Мой рывок 16 8 1 RIGHT REPS 8 30000 EASY 201000 206000",
                    "2 9 Турецкий подъём 16 null 1 LEFT TIMED 0 60000 NORMAL 210000 270000",
                ),
                rows,
            )
        }
        db.query("SELECT id, name, builtIn, ruleJson, templateJson, noEquipment, sideRole FROM exercises").use { c ->
            assertTrue(c.moveToFirst())
            assertEquals(11L, c.getLong(0))
            assertEquals("Мой рывок", c.getString(1))
            assertEquals(0, c.getInt(2))
            assertEquals("""{"signal":"WRIST_HEIGHT","enter":0.2,"exit":1.1}""", c.getString(3))
            assertEquals("""{"signal":"WRIST_HEIGHT","low":-0.5,"high":2.15,"arms":"ONE","elbowMin":160.0,"elbowMax":176.0}""", c.getString(4))
            // Stored before the flags existed: done with a bell, naming the working side.
            assertEquals(0, c.getInt(5))
            assertEquals("WORKING", c.getString(6))
            assertTrue(!c.moveToNext())
        }
        db.close()
    }

    /** A version 4 database: the schema of version 5 minus the two flags of an exercise. */
    private fun databaseOfVersion4() {
        helper.createDatabase(name, 4).apply {
            execSQL(
                """
                INSERT INTO exercises (id, name, description, mode, sides, primaryMuscles, secondaryMuscles, ruleJson,
                    workSeconds, restSeconds, nextStepExerciseId, builtIn, templateJson)
                VALUES (-1, 'Удержание гири у груди', 'Стойте', 'TIME', 'BILATERAL', 'CORE', '', NULL, 40, 20, NULL, 0, NULL)
                """.trimIndent(),
            )
            close()
        }
    }

    @Test
    fun fromVersion4TheExercisesAreReadWithABellAndTheWorkingSideAndKeepTheirData() {
        databaseOfVersion4()

        val db = helper.runMigrationsAndValidate(name, 6, true, *AppDatabase.migrations)

        db.query("SELECT id, name, mode, noEquipment, sideRole FROM exercises").use { c ->
            assertTrue(c.moveToFirst())
            assertEquals(-1L, c.getLong(0))
            assertEquals("Удержание гири у груди", c.getString(1))
            assertEquals("TIME", c.getString(2))
            assertEquals(0, c.getInt(3))
            assertEquals("WORKING", c.getString(4))
        }
        // The flags can be set on the migrated database and are read back.
        db.execSQL("UPDATE exercises SET noEquipment = 1, sideRole = 'SUPPORT' WHERE id = -1")
        db.query("SELECT noEquipment, sideRole FROM exercises WHERE id = -1").use { c ->
            c.moveToFirst()
            assertEquals(1, c.getInt(0))
            assertEquals("SUPPORT", c.getString(1))
        }
        db.close()
    }

    @Test
    fun fromVersion5TheExercisesGetRoomForOtherNamesAndKeepTheirFlags() {
        helper.createDatabase(name, 5).apply {
            execSQL(
                """
                INSERT INTO exercises (id, name, description, mode, sides, primaryMuscles, secondaryMuscles, ruleJson,
                    workSeconds, restSeconds, nextStepExerciseId, builtIn, templateJson, noEquipment, sideRole)
                VALUES (-6, 'Боковая планка', 'На боку', 'TIME', 'UNILATERAL', 'CORE', '', NULL, 30, 20, NULL, 1, NULL, 1, 'SUPPORT')
                """.trimIndent(),
            )
            close()
        }

        val db = helper.runMigrationsAndValidate(name, 6, true, *AppDatabase.migrations)

        db.query("SELECT noEquipment, sideRole, synonyms FROM exercises WHERE id = -6").use { c ->
            assertTrue(c.moveToFirst())
            assertEquals(1, c.getInt(0))
            assertEquals("SUPPORT", c.getString(1))
            // Stored before there were synonyms: none yet.
            assertEquals("", c.getString(2))
        }
        db.execSQL("UPDATE exercises SET synonyms = 'side plank, боковая' WHERE id = -6")
        db.query("SELECT synonyms FROM exercises WHERE id = -6").use { c ->
            c.moveToFirst()
            assertEquals("side plank, боковая", c.getString(0))
        }
        db.close()
    }

    @Test
    fun afterTheUpdateANewWorkoutStandsNextToTheOldOnesUnderItsSession() {
        databaseOfVersion3()
        val db = helper.runMigrationsAndValidate(name, 6, true, *AppDatabase.migrations)

        // Workouts saved before have no session; any number of them may be empty there.
        db.execSQL("INSERT INTO workouts (startedAt, endedAt, sessionId) VALUES (300000, 360000, 'first-session')")
        db.execSQL("INSERT INTO workouts (startedAt, endedAt, sessionId) VALUES (400000, 460000, 'second-session')")
        try {
            db.execSQL("INSERT INTO workouts (startedAt, endedAt, sessionId) VALUES (500000, 560000, 'first-session')")
            fail("a workout is written once for its session")
        } catch (e: SQLiteConstraintException) {
            // The index refuses it: the journal keeps one workout per session.
        }
        db.query("SELECT COUNT(*), SUM(sessionId IS NULL) FROM workouts").use { c ->
            c.moveToFirst()
            assertEquals(4, c.getInt(0))
            assertEquals(2, c.getInt(1))
        }
        // The auto key goes on after the workouts that were there, so no entry takes the place of another.
        db.query("SELECT id FROM workouts WHERE sessionId IN ('first-session', 'second-session') ORDER BY id").use { c ->
            val ids = ArrayList<Long>()
            while (c.moveToNext()) ids += c.getLong(0)
            assertEquals(listOf(3L, 4L), ids)
        }
        db.close()
    }
}
