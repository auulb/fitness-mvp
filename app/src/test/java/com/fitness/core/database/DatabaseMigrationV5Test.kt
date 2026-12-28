package com.fitness.core.database

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.fitness.core.database.entity.BodyMetricEntity
import com.fitness.core.database.entity.CarbCycleTemplateEntity
import com.fitness.core.database.entity.CustomFoodEntity
import com.fitness.core.database.entity.DietEntryEntity
import com.fitness.core.database.entity.ExercisePrSnapshotEntity
import com.fitness.core.database.entity.ExercisePresetPackEntity
import com.fitness.core.database.entity.HiitTemplateEntity
import com.fitness.core.database.entity.PeriodizationScheduleEntity
import com.fitness.core.database.entity.SetType
import com.fitness.core.database.entity.SupersetGroupEntity
import com.fitness.core.database.entity.SupersetGroupItemEntity
import com.fitness.core.database.entity.TemplateFolderEntity
import com.fitness.core.database.entity.TrainingMemoEntity
import com.fitness.core.database.entity.WaterLogEntity
import com.fitness.core.database.entity.WorkoutSetEntity
import com.fitness.core.database.seed.ExerciseSeedCallback
import com.fitness.core.database.seed.PlanSeedCallback
import java.io.File
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DatabaseMigrationV5Test {

    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val openDbs = mutableListOf<FitnessDatabase>()
    private val files = mutableListOf<File>()

    @After
    fun tearDown() {
        openDbs.forEach { if (it.isOpen) it.close() }
        files.forEach {
            it.delete()
            File("${it.absolutePath}-wal").delete()
            File("${it.absolutePath}-shm").delete()
        }
    }

    @Test
    fun `SetType包含FAILURE失败组且shortCode为F`() {
        assertEquals(listOf("W", "N", "D", "F"), SetType.entries.map { it.shortCode })
        assertEquals(SetType.FAILURE, SetType.fromNameOrDefault("FAILURE"))
        assertEquals("失败", SetType.FAILURE.displayName)
    }

    @Test
    fun `从v3迁移到v5无损保留旧数据并补齐新列默认值与全部13张新表`() = runTest {
        val file = createDbAtV3()
        val db = openMigrated(file)

        // 原有数据完整保留
        val record = db.workoutRecordDao().findByClientUuid("v3-record")
        assertNotNull(record)
        assertEquals(1800, record!!.durationSeconds)

        val ex = db.exerciseDao().findById(1)
        assertNotNull(ex)
        assertEquals("builtin-ex-1", ex!!.uuid)
        assertFalse(ex.isArchived)
        assertEquals("", ex.injuryTags)
        assertEquals("", ex.alternativeExerciseUuids)

        val plan = db.planDao().findById(1)
        assertNotNull(plan)
        assertEquals("builtin-plan-1", plan!!.uuid)
        assertNull(plan.folderId)
        assertEquals("", plan.colorHex)
        assertEquals("BUILTIN", plan.source)

        verifyAllNewV5TablesWritable(db)
    }

    @Test
    fun `从v4迁移到v5无损保留5表逐组明细并验证新默认列与外键级联`() = runTest {
        val file = createDbAtV4()
        val db = openMigrated(file)

        // 验证 v4 数据完整保留 + v5 默认值正确
        val ex = db.exerciseDao().findByUuid("custom-ex-uuid")
        assertNotNull(ex)
        assertEquals("测试动作", ex!!.nameZh)
        assertFalse(ex.isArchived)
        assertEquals("", ex.injuryTags)
        assertEquals("", ex.alternativeExerciseUuids)

        val plan = db.planDao().findByUuid("custom-plan-uuid")
        assertNotNull(plan)
        assertNull(plan!!.folderId)
        assertEquals("", plan.colorHex)
        assertEquals("BUILTIN", plan.source)

        val session = db.workoutSessionDao().findSessionByUuid("v4-sess-1")
        assertNotNull(session)
        assertEquals("STRENGTH", session!!.sessionType)
        assertNull(session.cardioMode)
        assertNull(session.cardioActivity)
        assertNull(session.distanceM)
        assertNull(session.caloriesKcal)
        assertFalse(session.isCalorieEstimate)
        assertNull(session.avgHeartRate)

        val weList = db.workoutSessionDao().getExercisesForSession(session.id)
        assertEquals(1, weList.size)
        val sets = db.workoutSessionDao().getSetsForExercise(weList.first().id)
        assertEquals(1, sets.size)
        assertEquals(80.0, sets.first().weightKg!!, 0.001)

        // 支持写入 SetType.FAILURE
        db.workoutSessionDao().insertSets(
            listOf(
                WorkoutSetEntity(
                    uuid = "v5-fail-set",
                    workoutExerciseId = weList.first().id,
                    setIndex = 2,
                    setType = SetType.FAILURE.name,
                    weightKg = 70.0,
                    reps = 6,
                    isDone = true,
                ),
            ),
        )
        assertEquals(2, db.workoutSessionDao().getSetsForExercise(weList.first().id).size)

        verifyAllNewV5TablesWritable(db)
    }

    @Test
    fun `DatabaseHolder支持checkpoint与reopen且数据不丢失`() = runTest {
        val dbName = "holder_test_${System.nanoTime()}.db"
        val dbFile = context.getDatabasePath(dbName)
        files.add(dbFile)

        val holder = DatabaseHolder(context, dbName) {
            Room.databaseBuilder(context, FitnessDatabase::class.java, dbName)
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5)
                .allowMainThreadQueries()
                .build()
        }

        val first = holder.get()
        first.toolDao().upsertMemo(
            TrainingMemoEntity(
                uuid = "memo-reopen-1",
                title = "重开测试",
                content = "保持完整",
                isPinned = true,
                createdAtEpochMs = 1000L,
                updatedAtEpochMs = 2000L,
            ),
        )
        holder.checkpoint()
        assertTrue(holder.dbFile.exists())

        val reopened = holder.reopen()
        openDbs.add(reopened)
        val loaded = reopened.toolDao().findMemoByUuid("memo-reopen-1")
        assertNotNull(loaded)
        assertEquals("重开测试", loaded!!.title)
    }

    private suspend fun verifyAllNewV5TablesWritable(db: FitnessDatabase) {
        // 1 & 2. superset_groups + superset_group_items (验证级联删除)
        val gid = db.supersetDao().insertGroup(
            SupersetGroupEntity(uuid = "ss-1", name = "胸背超级组", restSec = 90, createdAtEpochMs = 1L, updatedAtEpochMs = 1L),
        )
        db.supersetDao().insertItems(
            listOf(
                SupersetGroupItemEntity(groupId = gid, exerciseUuid = "builtin-ex-1", orderIndex = 0),
                SupersetGroupItemEntity(groupId = gid, exerciseUuid = "builtin-ex-2", orderIndex = 1),
            ),
        )
        assertEquals(2, db.supersetDao().getItemsForGroup(gid).size)
        db.supersetDao().deleteGroupById(gid)
        assertEquals(0, db.supersetDao().getItemsForGroup(gid).size)

        // 3–5. template_folders / periodization_schedules / exercise_preset_packs
        db.periodizationDao().upsertFolder(TemplateFolderEntity(uuid = "tf-1", name = "PPL", colorHex = "#FF9F43"))
        db.periodizationDao().upsertSchedule(PeriodizationScheduleEntity(uuid = "ps-1", name = "4天滚动", scheduleType = "ROLLING", cycleLengthDays = 4, isActive = true))
        db.periodizationDao().upsertPresetPack(ExercisePresetPackEntity(uuid = "ep-1", name = "热身池", isWarmupPool = true))
        assertEquals(1, db.periodizationDao().getAllFolders().size)
        assertEquals(1, db.periodizationDao().getAllSchedules().size)
        assertEquals(1, db.periodizationDao().getAllPresetPacks().size)

        // 6. exercise_pr_snapshots
        db.exercisePrDao().upsert(ExercisePrSnapshotEntity(exerciseUuid = "builtin-ex-1", exerciseId = 1, maxWeightKg = 100.0))
        assertEquals(100.0, db.exercisePrDao().findByExerciseUuid("builtin-ex-1")!!.maxWeightKg, 0.001)

        // 7 & 8. hiit_templates / training_memos
        db.toolDao().upsertHiitTemplate(HiitTemplateEntity(uuid = "hiit-1", name = "Tabata"))
        db.toolDao().upsertMemo(TrainingMemoEntity(uuid = "memo-1", title = "心得", content = "慢放离心"))
        assertEquals(1, db.toolDao().getAllHiitTemplates().size)
        assertEquals(1, db.toolDao().getAllMemos().size)

        // 9. body_metrics
        db.bodyMetricDao().upsert(BodyMetricEntity(uuid = "bm-1", recordedAtEpochMs = 1000L, weightKg = 72.5))
        assertEquals(72.5, db.bodyMetricDao().getLatestWeightAtOrBefore(2000L)!!.weightKg!!, 0.001)

        // 10–13. diet_entries / custom_foods / water_logs / carb_cycle_templates
        db.dietDao().upsertEntry(DietEntryEntity(uuid = "de-1", dateEpochDay = 20000L, name = "鸡胸肉", proteinG = 30.0, caloriesKcal = 165))
        db.dietDao().upsertCustomFood(CustomFoodEntity(uuid = "cf-1", name = "燕麦", carbsG = 40.0, caloriesKcal = 200))
        db.dietDao().upsertWaterLog(WaterLogEntity(uuid = "wl-1", dateEpochDay = 20000L, amountMl = 500, loggedAtEpochMs = 1000L))
        db.dietDao().upsertCarbCycleTemplate(CarbCycleTemplateEntity(uuid = "cc-1", name = "高碳日", tier = "HIGH", carbsG = 280.0, caloriesKcal = 2400))
        assertEquals(1, db.dietDao().getAllEntries().size)
        assertEquals(1, db.dietDao().getAllCustomFoods().size)
        assertEquals(1, db.dietDao().getAllWaterLogs().size)
        assertEquals(1, db.dietDao().getAllCarbCycleTemplates().size)
    }

    private fun createTempDbFile(tag: String): File {
        val file = File.createTempFile(tag, ".db", context.cacheDir)
        file.delete()
        files.add(file)
        return file
    }

    private fun createDbAtV3(): File {
        val file = createTempDbFile("v3_mig_")
        val db = SQLiteDatabase.openOrCreateDatabase(file, null)
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `workout_records` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `clientUuid` TEXT NOT NULL, `planSlug` TEXT NOT NULL, `durationSeconds` INTEGER NOT NULL, `completedSets` INTEGER NOT NULL, `volumeKg` REAL NOT NULL, `finishedAtEpochMs` INTEGER NOT NULL, `uploadedToCloud` INTEGER NOT NULL, `bodyParts` TEXT NOT NULL DEFAULT '', `isSynced` INTEGER NOT NULL DEFAULT 0, `planId` INTEGER, `dayIndex` INTEGER)",
        )
        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_workout_records_clientUuid` ON `workout_records` (`clientUuid`)")
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `exercises` (`id` INTEGER NOT NULL, `slug` TEXT NOT NULL, `name_zh` TEXT NOT NULL, `body_part` TEXT NOT NULL, `equipment` TEXT NOT NULL, `difficulty` INTEGER NOT NULL, `is_free` INTEGER NOT NULL, `default_sets` INTEGER NOT NULL, `default_reps` INTEGER NOT NULL, `rest_seconds` INTEGER NOT NULL, `steps_json` TEXT NOT NULL, `mistakes_json` TEXT NOT NULL, `breathing_tip` TEXT NOT NULL, `lottie_asset` TEXT NOT NULL, `thumbnail_asset` TEXT NOT NULL, `substitution_ids_json` TEXT NOT NULL, `secondary_muscles_json` TEXT NOT NULL, PRIMARY KEY(`id`))",
        )
        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_exercises_slug` ON `exercises` (`slug`)")
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `training_plans` (`id` INTEGER NOT NULL, `slug` TEXT NOT NULL, `name` TEXT NOT NULL, `goal` TEXT NOT NULL, `location` TEXT NOT NULL, `difficulty` TEXT NOT NULL, `duration_weeks` INTEGER NOT NULL, `sessions_per_week` INTEGER NOT NULL, `estimated_minutes` INTEGER NOT NULL, `target_audience` TEXT NOT NULL, `required_tier` TEXT NOT NULL, `days_json` TEXT NOT NULL, PRIMARY KEY(`id`))",
        )
        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_training_plans_slug` ON `training_plans` (`slug`)")
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `trial_usages` (`planId` INTEGER NOT NULL, `dayIndex` INTEGER NOT NULL, `usedAtEpochMs` INTEGER NOT NULL, PRIMARY KEY(`planId`, `dayIndex`))",
        )
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `session_drafts` (`draftKey` TEXT NOT NULL, `planId` INTEGER NOT NULL, `dayIndex` INTEGER NOT NULL, `currentExerciseIndex` INTEGER NOT NULL, `checkedSetsJson` TEXT NOT NULL, `weightsKgJson` TEXT NOT NULL, `durationSecondsSoFar` INTEGER NOT NULL, `updatedAtEpochMs` INTEGER NOT NULL, PRIMARY KEY(`draftKey`))",
        )
        db.execSQL("INSERT INTO workout_records (clientUuid, planSlug, durationSeconds, completedSets, volumeKg, finishedAtEpochMs, uploadedToCloud) VALUES ('v3-record', 'p1', 1800, 12, 5000.0, 1700000000000, 0)")
        db.execSQL("INSERT INTO exercises VALUES (1, 'ex-1', '杠铃卧推', '胸', '杠铃', 2, 1, 4, 8, 90, '[]', '[]', '', '', '', '[]', '[]')")
        db.execSQL("INSERT INTO training_plans VALUES (1, 'plan-1', '新手增肌', '增肌', '健身房', '新手', 4, 3, 45, '新手', 'FREE', '[]')")
        db.version = 3
        db.close()
        return file
    }

    private fun createDbAtV4(): File {
        val file = createDbAtV3()
        val sqlite = SQLiteDatabase.openDatabase(file.absolutePath, null, SQLiteDatabase.OPEN_READWRITE)
        // 按 v4 DDL 直接建表，保证测试独立可靠
        sqlite.execSQL("ALTER TABLE exercises ADD COLUMN uuid TEXT NOT NULL DEFAULT ''")
        sqlite.execSQL("ALTER TABLE exercises ADD COLUMN measurement_type TEXT NOT NULL DEFAULT 'STRENGTH'")
        sqlite.execSQL("ALTER TABLE exercises ADD COLUMN is_custom INTEGER NOT NULL DEFAULT 0")
        sqlite.execSQL("ALTER TABLE exercises ADD COLUMN is_pinned INTEGER NOT NULL DEFAULT 0")
        sqlite.execSQL("ALTER TABLE exercises ADD COLUMN default_unit TEXT NOT NULL DEFAULT 'KG'")
        sqlite.execSQL("ALTER TABLE exercises ADD COLUMN barbell_weight_kg REAL NOT NULL DEFAULT 20.0")
        sqlite.execSQL("ALTER TABLE exercises ADD COLUMN pinned_note TEXT NOT NULL DEFAULT ''")
        sqlite.execSQL("ALTER TABLE exercises ADD COLUMN updated_at INTEGER NOT NULL DEFAULT 0")
        sqlite.execSQL("UPDATE exercises SET uuid = 'custom-ex-uuid', name_zh = '测试动作', is_custom = 1")
        sqlite.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_exercises_uuid` ON `exercises` (`uuid`)")

        sqlite.execSQL("ALTER TABLE training_plans ADD COLUMN uuid TEXT NOT NULL DEFAULT ''")
        sqlite.execSQL("ALTER TABLE training_plans ADD COLUMN is_custom INTEGER NOT NULL DEFAULT 0")
        sqlite.execSQL("ALTER TABLE training_plans ADD COLUMN updated_at INTEGER NOT NULL DEFAULT 0")
        sqlite.execSQL("UPDATE training_plans SET uuid = 'custom-plan-uuid', is_custom = 1")
        sqlite.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_training_plans_uuid` ON `training_plans` (`uuid`)")

        sqlite.execSQL(
            "CREATE TABLE IF NOT EXISTS `workout_sessions` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `uuid` TEXT NOT NULL, `title` TEXT NOT NULL, `plan_id` INTEGER, `day_index` INTEGER, `started_at` INTEGER NOT NULL, `finished_at` INTEGER, `duration_sec` INTEGER NOT NULL, `note` TEXT NOT NULL, `is_draft` INTEGER NOT NULL, `updated_at` INTEGER NOT NULL)",
        )
        sqlite.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_workout_sessions_uuid` ON `workout_sessions` (`uuid`)")
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_workout_sessions_is_draft_updated_at` ON `workout_sessions` (`is_draft`, `updated_at`)")
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_workout_sessions_finished_at` ON `workout_sessions` (`finished_at`)")

        sqlite.execSQL(
            "CREATE TABLE IF NOT EXISTS `workout_exercises` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `uuid` TEXT NOT NULL, `session_id` INTEGER NOT NULL, `exercise_id` INTEGER NOT NULL, `order_index` INTEGER NOT NULL, `unit` TEXT NOT NULL, `measurement_type` TEXT NOT NULL, `rest_sec` INTEGER NOT NULL, `superset_group` INTEGER, `note` TEXT NOT NULL, `updated_at` INTEGER NOT NULL, FOREIGN KEY(`session_id`) REFERENCES `workout_sessions`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE)",
        )
        sqlite.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_workout_exercises_uuid` ON `workout_exercises` (`uuid`)")
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_workout_exercises_session_id_order_index` ON `workout_exercises` (`session_id`, `order_index`)")
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_workout_exercises_exercise_id` ON `workout_exercises` (`exercise_id`)")

        sqlite.execSQL(
            "CREATE TABLE IF NOT EXISTS `workout_sets` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `uuid` TEXT NOT NULL, `workout_exercise_id` INTEGER NOT NULL, `set_index` INTEGER NOT NULL, `set_type` TEXT NOT NULL, `weight_kg` REAL, `reps` INTEGER, `duration_sec` INTEGER, `distance_m` REAL, `side` TEXT NOT NULL, `feel` TEXT, `rpe` REAL, `is_done` INTEGER NOT NULL, `note` TEXT NOT NULL, `updated_at` INTEGER NOT NULL, FOREIGN KEY(`workout_exercise_id`) REFERENCES `workout_exercises`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE)",
        )
        sqlite.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_workout_sets_uuid` ON `workout_sets` (`uuid`)")
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_workout_sets_workout_exercise_id_set_index` ON `workout_sets` (`workout_exercise_id`, `set_index`)")

        sqlite.execSQL("INSERT INTO workout_sessions (id, uuid, title, started_at, finished_at, duration_sec, note, is_draft, updated_at) VALUES (1, 'v4-sess-1', '推日', 1000, 4000, 3000, '', 0, 4000)")
        sqlite.execSQL("INSERT INTO workout_exercises (id, uuid, session_id, exercise_id, order_index, unit, measurement_type, rest_sec, superset_group, note, updated_at) VALUES (1, 'v4-we-1', 1, 1, 0, 'KG', 'STRENGTH', 90, NULL, '', 4000)")
        sqlite.execSQL("INSERT INTO workout_sets (id, uuid, workout_exercise_id, set_index, set_type, weight_kg, reps, duration_sec, distance_m, side, feel, rpe, is_done, note, updated_at) VALUES (1, 'v4-ws-1', 1, 1, 'WORKING', 80.0, 8, NULL, NULL, 'BOTH', 'NORMAL', 8.0, 1, '', 4000)")
        sqlite.version = 4
        sqlite.close()
        return file
    }

    private fun openMigrated(file: File): FitnessDatabase =
        Room.databaseBuilder(context, FitnessDatabase::class.java, file.absolutePath)
            .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5)
            .addCallback(ExerciseSeedCallback(context))
            .addCallback(PlanSeedCallback(context))
            .allowMainThreadQueries()
            .build()
            .also { openDbs.add(it) }
}
