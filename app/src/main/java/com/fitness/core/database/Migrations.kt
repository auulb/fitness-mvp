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

/**
 * v0.04a：统一升级至 DB v5（全量无损迁移）：
 * - exercises 增补 is_archived / injury_tags / alternative_exercise_uuids
 * - training_plans 增补 folder_id / color_hex / source
 * - workout_sessions 增补 session_type / cardio_mode / cardio_activity / distance_m / calories_kcal / is_calorie_estimate / avg_heart_rate
 * - 新增 13 张表：superset_groups, superset_group_items, template_folders, periodization_schedules,
 *   exercise_preset_packs, exercise_pr_snapshots, hiit_templates, training_memos, body_metrics,
 *   diet_entries, custom_foods, water_logs, carb_cycle_templates
 */
val MIGRATION_4_5 = object : Migration(4, 5) {
    override fun migrate(db: SupportSQLiteDatabase) {
        // 1. 扩展既有表
        db.execSQL("ALTER TABLE `exercises` ADD COLUMN `is_archived` INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE `exercises` ADD COLUMN `injury_tags` TEXT NOT NULL DEFAULT ''")
        db.execSQL("ALTER TABLE `exercises` ADD COLUMN `alternative_exercise_uuids` TEXT NOT NULL DEFAULT ''")

        db.execSQL("ALTER TABLE `training_plans` ADD COLUMN `folder_id` INTEGER")
        db.execSQL("ALTER TABLE `training_plans` ADD COLUMN `color_hex` TEXT NOT NULL DEFAULT ''")
        db.execSQL("ALTER TABLE `training_plans` ADD COLUMN `source` TEXT NOT NULL DEFAULT 'BUILTIN'")

        db.execSQL("ALTER TABLE `workout_sessions` ADD COLUMN `session_type` TEXT NOT NULL DEFAULT 'STRENGTH'")
        db.execSQL("ALTER TABLE `workout_sessions` ADD COLUMN `cardio_mode` TEXT")
        db.execSQL("ALTER TABLE `workout_sessions` ADD COLUMN `cardio_activity` TEXT")
        db.execSQL("ALTER TABLE `workout_sessions` ADD COLUMN `distance_m` REAL")
        db.execSQL("ALTER TABLE `workout_sessions` ADD COLUMN `calories_kcal` INTEGER")
        db.execSQL("ALTER TABLE `workout_sessions` ADD COLUMN `is_calorie_estimate` INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE `workout_sessions` ADD COLUMN `avg_heart_rate` INTEGER")

        // 2. 固定超级组
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `superset_groups` (
                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                `uuid` TEXT NOT NULL,
                `name` TEXT NOT NULL,
                `note` TEXT NOT NULL,
                `rest_sec` INTEGER NOT NULL,
                `created_at` INTEGER NOT NULL,
                `updated_at` INTEGER NOT NULL
            )
            """.trimIndent(),
        )
        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_superset_groups_uuid` ON `superset_groups` (`uuid`)")

        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `superset_group_items` (
                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                `group_id` INTEGER NOT NULL,
                `exercise_uuid` TEXT NOT NULL,
                `order_index` INTEGER NOT NULL,
                `default_sets` INTEGER NOT NULL,
                `default_reps` INTEGER NOT NULL,
                `rest_sec` INTEGER NOT NULL,
                FOREIGN KEY(`group_id`) REFERENCES `superset_groups`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
            )
            """.trimIndent(),
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_superset_group_items_group_id_order_index` ON `superset_group_items` (`group_id`, `order_index`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_superset_group_items_exercise_uuid` ON `superset_group_items` (`exercise_uuid`)")

        // 3. 模板文件夹 / 周期编排 / 动作预设包
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `template_folders` (
                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                `uuid` TEXT NOT NULL,
                `name` TEXT NOT NULL,
                `color_hex` TEXT NOT NULL,
                `sort_order` INTEGER NOT NULL,
                `updated_at` INTEGER NOT NULL
            )
            """.trimIndent(),
        )
        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_template_folders_uuid` ON `template_folders` (`uuid`)")

        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `periodization_schedules` (
                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                `uuid` TEXT NOT NULL,
                `name` TEXT NOT NULL,
                `schedule_type` TEXT NOT NULL,
                `cycle_length_days` INTEGER NOT NULL,
                `slots_json` TEXT NOT NULL,
                `anchor_date_epoch_day` INTEGER NOT NULL,
                `postpone_offset_days` INTEGER NOT NULL,
                `is_active` INTEGER NOT NULL,
                `updated_at` INTEGER NOT NULL
            )
            """.trimIndent(),
        )
        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_periodization_schedules_uuid` ON `periodization_schedules` (`uuid`)")

        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `exercise_preset_packs` (
                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                `uuid` TEXT NOT NULL,
                `name` TEXT NOT NULL,
                `body_part_focus` TEXT NOT NULL,
                `exercise_uuids_json` TEXT NOT NULL,
                `is_warmup_pool` INTEGER NOT NULL,
                `is_builtin` INTEGER NOT NULL,
                `updated_at` INTEGER NOT NULL
            )
            """.trimIndent(),
        )
        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_exercise_preset_packs_uuid` ON `exercise_preset_packs` (`uuid`)")

        // 4. 预计算 PR 快照
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `exercise_pr_snapshots` (
                `exercise_uuid` TEXT NOT NULL,
                `exercise_id` INTEGER NOT NULL,
                `max_weight_kg` REAL NOT NULL,
                `max_weight_session_uuid` TEXT NOT NULL,
                `max_weight_date_epoch_ms` INTEGER NOT NULL,
                `max_volume_kg` REAL NOT NULL,
                `max_volume_session_uuid` TEXT NOT NULL,
                `max_volume_date_epoch_ms` INTEGER NOT NULL,
                `best_e1rm_kg` REAL NOT NULL,
                `best_e1rm_session_uuid` TEXT NOT NULL,
                `best_e1rm_date_epoch_ms` INTEGER NOT NULL,
                `updated_at` INTEGER NOT NULL,
                PRIMARY KEY(`exercise_uuid`)
            )
            """.trimIndent(),
        )

        // 5. HIIT 模板 & 训练备忘录
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `hiit_templates` (
                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                `uuid` TEXT NOT NULL,
                `name` TEXT NOT NULL,
                `warmup_sec` INTEGER NOT NULL,
                `work_sec` INTEGER NOT NULL,
                `rest_sec` INTEGER NOT NULL,
                `rounds` INTEGER NOT NULL,
                `cycles` INTEGER NOT NULL,
                `round_rest_sec` INTEGER NOT NULL,
                `cooldown_sec` INTEGER NOT NULL,
                `updated_at` INTEGER NOT NULL
            )
            """.trimIndent(),
        )
        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_hiit_templates_uuid` ON `hiit_templates` (`uuid`)")

        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `training_memos` (
                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                `uuid` TEXT NOT NULL,
                `title` TEXT NOT NULL,
                `content` TEXT NOT NULL,
                `tags` TEXT NOT NULL,
                `is_pinned` INTEGER NOT NULL,
                `created_at` INTEGER NOT NULL,
                `updated_at` INTEGER NOT NULL
            )
            """.trimIndent(),
        )
        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_training_memos_uuid` ON `training_memos` (`uuid`)")

        // 6. 身体数据
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `body_metrics` (
                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                `uuid` TEXT NOT NULL,
                `recorded_at` INTEGER NOT NULL,
                `weight_kg` REAL,
                `target_weight_kg` REAL,
                `body_fat_pct` REAL,
                `chest_cm` REAL,
                `waist_cm` REAL,
                `hip_cm` REAL,
                `arm_cm` REAL,
                `thigh_cm` REAL,
                `note` TEXT NOT NULL,
                `updated_at` INTEGER NOT NULL
            )
            """.trimIndent(),
        )
        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_body_metrics_uuid` ON `body_metrics` (`uuid`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_body_metrics_recorded_at` ON `body_metrics` (`recorded_at`)")

        // 7. 极简饮食 & 碳循环
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `diet_entries` (
                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                `uuid` TEXT NOT NULL,
                `date_epoch_day` INTEGER NOT NULL,
                `meal_type` TEXT NOT NULL,
                `name` TEXT NOT NULL,
                `protein_g` REAL NOT NULL,
                `carbs_g` REAL NOT NULL,
                `fat_g` REAL NOT NULL,
                `calories_kcal` INTEGER NOT NULL,
                `note` TEXT NOT NULL,
                `updated_at` INTEGER NOT NULL
            )
            """.trimIndent(),
        )
        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_diet_entries_uuid` ON `diet_entries` (`uuid`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_diet_entries_date_epoch_day` ON `diet_entries` (`date_epoch_day`)")

        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `custom_foods` (
                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                `uuid` TEXT NOT NULL,
                `name` TEXT NOT NULL,
                `serving_desc` TEXT NOT NULL,
                `protein_g` REAL NOT NULL,
                `carbs_g` REAL NOT NULL,
                `fat_g` REAL NOT NULL,
                `calories_kcal` INTEGER NOT NULL,
                `is_favorite` INTEGER NOT NULL,
                `updated_at` INTEGER NOT NULL
            )
            """.trimIndent(),
        )
        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_custom_foods_uuid` ON `custom_foods` (`uuid`)")

        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `water_logs` (
                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                `uuid` TEXT NOT NULL,
                `date_epoch_day` INTEGER NOT NULL,
                `amount_ml` INTEGER NOT NULL,
                `logged_at` INTEGER NOT NULL,
                `updated_at` INTEGER NOT NULL
            )
            """.trimIndent(),
        )
        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_water_logs_uuid` ON `water_logs` (`uuid`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_water_logs_date_epoch_day` ON `water_logs` (`date_epoch_day`)")

        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `carb_cycle_templates` (
                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                `uuid` TEXT NOT NULL,
                `name` TEXT NOT NULL,
                `tier` TEXT NOT NULL,
                `protein_g` REAL NOT NULL,
                `carbs_g` REAL NOT NULL,
                `fat_g` REAL NOT NULL,
                `calories_kcal` INTEGER NOT NULL,
                `is_active` INTEGER NOT NULL,
                `updated_at` INTEGER NOT NULL
            )
            """.trimIndent(),
        )
        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_carb_cycle_templates_uuid` ON `carb_cycle_templates` (`uuid`)")
    }
}
