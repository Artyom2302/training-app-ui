package com.example.kbell.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        ExerciseEntity::class,
        WorkoutEntity::class,
        SetEntryEntity::class,
        KettlebellEntity::class,
        PlanItemEntity::class,
        DraftEntity::class,
    ],
    version = 6,
    exportSchema = true,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun exerciseDao(): ExerciseDao

    abstract fun workoutDao(): WorkoutDao

    abstract fun setDao(): SetDao

    abstract fun kettlebellDao(): KettlebellDao

    abstract fun planDao(): PlanDao

    abstract fun draftDao(): DraftDao

    companion object {
        fun build(context: Context): AppDatabase =
            Room.databaseBuilder(context.applicationContext, AppDatabase::class.java, "kbell.db")
                .addMigrations(*migrations)
                .build()

        /** Version 2 stores how an exercise looks in body signals, for recognising it by motion. */
        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE exercises ADD COLUMN templateJson TEXT")
            }
        }

        /** Version 3 stores the target an exercise was done with, so that it can be offered next time. */
        private val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE sets ADD COLUMN targetReps INTEGER")
            }
        }

        /**
         * Version 4 knows the workout in progress an entry was saved from, and keeps a draft of
         * it. Older entries have no workout in progress behind them, and more than one of them
         * may be empty there: the index lets any number of nulls through.
         */
        private val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE workouts ADD COLUMN sessionId TEXT")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS index_workouts_sessionId ON workouts (sessionId)")
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS drafts (sessionId TEXT NOT NULL, startedAt INTEGER NOT NULL, " +
                        "json TEXT NOT NULL, updatedAt INTEGER NOT NULL, PRIMARY KEY(sessionId))",
                )
            }
        }

        /**
         * Version 5 says whether an exercise goes without a kettlebell and what its side means.
         * The exercises stored before are done with a bell and name the working side.
         */
        private val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE exercises ADD COLUMN noEquipment INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE exercises ADD COLUMN sideRole TEXT NOT NULL DEFAULT 'WORKING'")
            }
        }

        /** Version 6 gives an exercise its other names, for the search of the pick screen. */
        private val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE exercises ADD COLUMN synonyms TEXT NOT NULL DEFAULT ''")
            }
        }

        /** From every version a phone may still have to the current one. */
        val migrations: Array<Migration> = arrayOf(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6)
    }
}
