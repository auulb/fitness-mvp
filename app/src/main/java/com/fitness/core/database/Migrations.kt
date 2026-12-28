package com.fitness.core.database

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/** T02：新增动作库 exercises 表（供从 DB v1 升级使用）。 */
val MIGRATION_1_2 = object : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `exercises` (`id` INTEGER NOT NULL, `slug` TEXT NOT NULL, `name_zh` TEXT NOT NULL, `body_part` TEXT NOT NULL, `equipment` TEXT NOT NULL, `difficulty` INTEGER NOT NULL, `is_free` INTEGER NOT NULL, `default_sets` INTEGER NOT NULL, `default_reps` INTEGER NOT NULL, `rest_seconds` INTEGER NOT NULL, `steps_json` TEXT NOT NULL, `mistakes_json` TEXT NOT NULL, `breathing_tip` TEXT NOT NULL, `lottie_asset` TEXT NOT NULL, `thumbnail_asset` TEXT NOT NULL, `substitution_ids_json` TEXT NOT NULL, `secondary_muscles_json` TEXT NOT NULL, PRIMARY KEY(`id`))",
        )
        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_exercises_slug` ON `exercises` (`slug`)")
    }
}

/** T03：workout_records 加列（保留原列）+ 新增 training_plans / trial_usages / session_drafts 表。 */
val MIGRATION_2_3 = object : Migration(2, 3) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE workout_records ADD COLUMN bodyParts TEXT NOT NULL DEFAULT ''")
        db.execSQL("ALTER TABLE workout_records ADD COLUMN isSynced INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE workout_records ADD COLUMN planId INTEGER")
        db.execSQL("ALTER TABLE workout_records ADD COLUMN dayIndex INTEGER")
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `training_plans` (
                `id` INTEGER NOT NULL,
                `slug` TEXT NOT NULL,
                `name` TEXT NOT NULL,
                `goal` TEXT NOT NULL,
                `location` TEXT NOT NULL,
                `difficulty` TEXT NOT NULL,
                `duration_weeks` INTEGER NOT NULL,
                `sessions_per_week` INTEGER NOT NULL,
                `estimated_minutes` INTEGER NOT NULL,
                `target_audience` TEXT NOT NULL,
                `required_tier` TEXT NOT NULL,
                `days_json` TEXT NOT NULL,
                PRIMARY KEY(`id`)
            )
            """.trimIndent(),
        )
        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_training_plans_slug` ON `training_plans` (`slug`)")
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `trial_usages` (`planId` INTEGER NOT NULL, `dayIndex` INTEGER NOT NULL, `usedAtEpochMs` INTEGER NOT NULL, PRIMARY KEY(`planId`, `dayIndex`))",
        )
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `session_drafts` (`draftKey` TEXT NOT NULL, `planId` INTEGER NOT NULL, `dayIndex` INTEGER NOT NULL, `currentExerciseIndex` INTEGER NOT NULL, `checkedSetsJson` TEXT NOT NULL, `weightsKgJson` TEXT NOT NULL, `durationSecondsSoFar` INTEGER NOT NULL, `updatedAtEpochMs` INTEGER NOT NULL, PRIMARY KEY(`draftKey`))",
        )
    }
}
