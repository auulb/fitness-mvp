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

/**
 * v0.04：升级为规范化逐组日志模型（保留旧表无损升级）：
 * - exercises 扩展 uuid / measurement_type / is_custom / is_pinned / default_unit / barbell_weight_kg / pinned_note / updated_at
 * - training_plans 扩展 uuid / is_custom / updated_at
 * - 新增 workout_sessions / workout_exercises / workout_sets 三张级联表
 */
val MIGRATION_3_4 = object : Migration(3, 4) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE exercises ADD COLUMN uuid TEXT NOT NULL DEFAULT ''")
        db.execSQL("ALTER TABLE exercises ADD COLUMN measurement_type TEXT NOT NULL DEFAULT 'STRENGTH'")
        db.execSQL("ALTER TABLE exercises ADD COLUMN is_custom INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE exercises ADD COLUMN is_pinned INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE exercises ADD COLUMN default_unit TEXT NOT NULL DEFAULT 'KG'")
        db.execSQL("ALTER TABLE exercises ADD COLUMN barbell_weight_kg REAL NOT NULL DEFAULT 20.0")
        db.execSQL("ALTER TABLE exercises ADD COLUMN pinned_note TEXT NOT NULL DEFAULT ''")
        db.execSQL("ALTER TABLE exercises ADD COLUMN updated_at INTEGER NOT NULL DEFAULT 0")
        db.execSQL("UPDATE exercises SET uuid = 'builtin-ex-' || id WHERE uuid = ''")
        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_exercises_uuid` ON `exercises` (`uuid`)")

        db.execSQL("ALTER TABLE training_plans ADD COLUMN uuid TEXT NOT NULL DEFAULT ''")
        db.execSQL("ALTER TABLE training_plans ADD COLUMN is_custom INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE training_plans ADD COLUMN updated_at INTEGER NOT NULL DEFAULT 0")
        db.execSQL("UPDATE training_plans SET uuid = 'builtin-plan-' || id WHERE uuid = ''")
        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_training_plans_uuid` ON `training_plans` (`uuid`)")

        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `workout_sessions` (
                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                `uuid` TEXT NOT NULL,
                `title` TEXT NOT NULL,
                `plan_id` INTEGER,
                `day_index` INTEGER,
                `started_at` INTEGER NOT NULL,
                `finished_at` INTEGER,
                `duration_sec` INTEGER NOT NULL,
                `note` TEXT NOT NULL,
                `is_draft` INTEGER NOT NULL,
                `updated_at` INTEGER NOT NULL
            )
            """.trimIndent(),
        )
        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_workout_sessions_uuid` ON `workout_sessions` (`uuid`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_workout_sessions_is_draft_updated_at` ON `workout_sessions` (`is_draft`, `updated_at`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_workout_sessions_finished_at` ON `workout_sessions` (`finished_at`)")

        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `workout_exercises` (
                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                `uuid` TEXT NOT NULL,
                `session_id` INTEGER NOT NULL,
                `exercise_id` INTEGER NOT NULL,
                `order_index` INTEGER NOT NULL,
                `unit` TEXT NOT NULL,
                `measurement_type` TEXT NOT NULL,
                `rest_sec` INTEGER NOT NULL,
                `superset_group` INTEGER,
                `note` TEXT NOT NULL,
                `updated_at` INTEGER NOT NULL,
                FOREIGN KEY(`session_id`) REFERENCES `workout_sessions`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
            )
            """.trimIndent(),
        )
        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_workout_exercises_uuid` ON `workout_exercises` (`uuid`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_workout_exercises_session_id_order_index` ON `workout_exercises` (`session_id`, `order_index`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_workout_exercises_exercise_id` ON `workout_exercises` (`exercise_id`)")

        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `workout_sets` (
                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                `uuid` TEXT NOT NULL,
                `workout_exercise_id` INTEGER NOT NULL,
                `set_index` INTEGER NOT NULL,
                `set_type` TEXT NOT NULL,
                `weight_kg` REAL,
                `reps` INTEGER,
                `duration_sec` INTEGER,
                `distance_m` REAL,
                `side` TEXT NOT NULL,
                `feel` TEXT,
                `rpe` REAL,
                `is_done` INTEGER NOT NULL,
                `note` TEXT NOT NULL,
                `updated_at` INTEGER NOT NULL,
                FOREIGN KEY(`workout_exercise_id`) REFERENCES `workout_exercises`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
            )
            """.trimIndent(),
        )
        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_workout_sets_uuid` ON `workout_sets` (`uuid`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_workout_sets_workout_exercise_id_set_index` ON `workout_sets` (`workout_exercise_id`, `set_index`)")
    }
}
