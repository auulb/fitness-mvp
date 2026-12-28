package com.fitness.core.database

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.fitness.core.database.entity.TrainingPlanEntity
import com.fitness.core.database.entity.TrialUsageEntity
import com.fitness.core.database.plan.PlanFilter
import com.fitness.core.database.seed.ExerciseSeedCallback
import com.fitness.core.database.seed.PlanSeedCallback
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PlanSeedAndMigrationTest {

    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val openDbs = mutableListOf<FitnessDatabase>()
    private val files = mutableListOf<File>()

    @After
    fun tearDown() {
        openDbs.forEach { it.close() }
        files.forEach { it.delete() }
    }

    private fun inMemoryDb(): FitnessDatabase =
        Room.inMemoryDatabaseBuilder(context, FitnessDatabase::class.java)
            .addCallback(ExerciseSeedCallback(context))
            .addCallback(PlanSeedCallback(context))
            .allowMainThreadQueries()
            .build()
            .also { openDbs.add(it) }

    @Test
    fun `16套内置计划种子导入正确 Free与PRO数量名称目标分布符合规格7点1`() = runTest {
        val db = inMemoryDb()
        val plans = db.planDao().getAll()

        assertEquals(16, plans.size)
        val freePlans = plans.filter { it.requiredTier == "FREE" }
        assertEquals(4, freePlans.size)
        assertEquals(
            setOf("新手全身燃脂", "新手徒手增肌入门", "办公室肩颈拉伸", "居家核心唤醒"),
            freePlans.map { it.name }.toSet(),
        )
        assertTrue(freePlans.all { it.isFree && it.days.isNotEmpty() })
        assertEquals(setOf(4), freePlans.map { it.durationWeeks }.filter { it == 4 }.toSet())
        assertEquals(listOf(2, 2), freePlans.filter { it.durationWeeks == 2 }.map { it.durationWeeks })

        val proPlans = plans.filter { !it.isFree }
        assertEquals(12, proPlans.size)
        assertTrue(proPlans.all { it.requiredTier == "PRO" })

        assertTrue(plans.map { it.goal }.containsAll(listOf("增肌", "减脂", "塑形", "拉伸")))

        val exerciseMap = db.exerciseDao().getAll().associateBy { it.id }
        for (plan in plans) {
            assertTrue(plan.days.all { it.exercises.isNotEmpty() })
            for (day in plan.days) {
                for (item in day.exercises) {
                    assertTrue("动作ID须在1..80: ${item.exerciseId}", item.exerciseId in 1..80)
                    val ex = exerciseMap[item.exerciseId]
                    assertNotNull(ex)
                    if (plan.isFree) {
                        assertTrue("Free计划不得引用未解锁动作 ${item.exerciseId}", ex!!.isFree)
                    }
                    assertTrue(item.sets > 0 && item.reps > 0 && item.restSeconds > 0)
                }
            }
        }
    }

    @Test
    fun `计划筛选支持目标场地难度组合且空结果可通过清除筛选恢复16套`() = runTest {
        val db = inMemoryDb()
        val plans = db.planDao().getAll()

        val gymMuscleBeginner = PlanFilter.filter(plans, goal = "增肌", location = "健身房", difficulty = "新手")
        assertTrue(gymMuscleBeginner.isNotEmpty())
        assertTrue(gymMuscleBeginner.all { it.goal == "增肌" && it.location == "健身房" && it.difficulty == "新手" })

        val empty = PlanFilter.filter(plans, goal = "拉伸", location = "健身房", difficulty = "进阶")
        assertTrue(empty.isEmpty())

        val cleared = PlanFilter.filter(plans, goal = null, location = null, difficulty = null)
        assertEquals(16, cleared.size)

        assertEquals(16, db.planDao().observeFiltered(null, null, null).first().size)
        assertEquals(1, db.planDao().observeFiltered("拉伸", null, null).first().size)
    }

    @Test
    fun `体验记录与草稿DAO按planId和dayIndex去重保存且支持清理`() = runTest {
        val db = inMemoryDb()
        val trialDao = db.trialUsageDao()
        assertFalse(trialDao.hasUsed(5, 1))
        trialDao.insert(TrialUsageEntity(planId = 5, dayIndex = 1, usedAtEpochMs = 1000L))
        trialDao.insert(TrialUsageEntity(planId = 5, dayIndex = 1, usedAtEpochMs = 2000L))
        assertTrue(trialDao.hasUsed(5, 1))
        assertFalse(trialDao.hasUsed(5, 2))
        assertEquals(1, trialDao.observeForPlan(5).first().size)

        val draftDao = db.sessionDraftDao()
        assertEquals(null, draftDao.getActiveDraft())
        val draft = com.fitness.core.database.entity.SessionDraftEntity(
            planId = 5,
            dayIndex = 1,
            currentExerciseIndex = 2,
            checkedSetsJson = com.fitness.core.database.entity.SessionDraftCodec.encodeCheckedSets(listOf(listOf(0, 1), listOf(0), emptyList())),
            weightsKgJson = com.fitness.core.database.entity.SessionDraftCodec.encodeWeightsKg(listOf(5.0, 0.0, 10.0)),
            durationSecondsSoFar = 420,
            updatedAtEpochMs = 10_000L,
        )
        draftDao.save(draft)
        val restored = draftDao.getActiveDraft()!!
        assertEquals(2, restored.currentExerciseIndex)
        assertEquals(listOf(listOf(0, 1), listOf(0), emptyList()), restored.checkedSets)
        assertEquals(listOf(5.0, 0.0, 10.0), restored.weightsKg)
        draftDao.clearActiveDraft()
        assertEquals(null, draftDao.getActiveDraft())
    }

    @Test
    fun `从版本1升级到版本3保留原打卡记录并补齐新表与种子`() = runTest {
        val file = createLegacyDb(version = 1)
        val db = openMigrated(file)
        val records = db.workoutRecordDao().getAll()
        assertEquals(1, records.size)
        assertEquals("legacy-uuid", records.first().clientUuid)
        assertFalse(records.first().isSynced)
        assertEquals(80, db.exerciseDao().count())
        assertEquals(16, db.planDao().count())
        assertNotNull(db.exerciseDao().findByUuid("builtin-ex-1"))
        assertEquals(0, db.workoutSessionDao().getAllSessions().size)
    }

    @Test
    fun `从版本2升级到版本3保留原打卡记录并支持新字段`() = runTest {
        val file = createLegacyDb(version = 2)
        val db = openMigrated(file)
        val record = db.workoutRecordDao().getAll().first()
        assertEquals("legacy-uuid", record.clientUuid)
        assertEquals(1234, record.durationSeconds)
        assertFalse(record.isSynced)
        assertEquals("", record.bodyParts)

        val updated = record.copy(bodyParts = "胸,手臂", isSynced = true, planId = 1, dayIndex = 1)
        db.workoutRecordDao().insert(updated)
        assertEquals("胸,手臂", db.workoutRecordDao().findByClientUuid("legacy-uuid")?.bodyParts)
        assertEquals(16, db.planDao().count())
        assertEquals(80, db.exerciseDao().count())
    }

    private fun createLegacyDb(version: Int): File {
        val file = File.createTempFile("legacy_db_$version", ".db", context.cacheDir)
        file.delete()
        files.add(file)
        val sqlite = SQLiteDatabase.openOrCreateDatabase(file, null)
        sqlite.execSQL(
            "CREATE TABLE IF NOT EXISTS `workout_records` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `clientUuid` TEXT NOT NULL, `planSlug` TEXT NOT NULL, `durationSeconds` INTEGER NOT NULL, `completedSets` INTEGER NOT NULL, `volumeKg` REAL NOT NULL, `finishedAtEpochMs` INTEGER NOT NULL, `uploadedToCloud` INTEGER NOT NULL)",
        )
        sqlite.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_workout_records_clientUuid` ON `workout_records` (`clientUuid`)")
        if (version >= 2) {
            sqlite.execSQL(
                "CREATE TABLE IF NOT EXISTS `exercises` (`id` INTEGER NOT NULL, `slug` TEXT NOT NULL, `name_zh` TEXT NOT NULL, `body_part` TEXT NOT NULL, `equipment` TEXT NOT NULL, `difficulty` INTEGER NOT NULL, `is_free` INTEGER NOT NULL, `default_sets` INTEGER NOT NULL, `default_reps` INTEGER NOT NULL, `rest_seconds` INTEGER NOT NULL, `steps_json` TEXT NOT NULL, `mistakes_json` TEXT NOT NULL, `breathing_tip` TEXT NOT NULL, `lottie_asset` TEXT NOT NULL, `thumbnail_asset` TEXT NOT NULL, `substitution_ids_json` TEXT NOT NULL, `secondary_muscles_json` TEXT NOT NULL, PRIMARY KEY(`id`))",
            )
            sqlite.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_exercises_slug` ON `exercises` (`slug`)")
        }
        sqlite.execSQL(
            "INSERT INTO workout_records (clientUuid, planSlug, durationSeconds, completedSets, volumeKg, finishedAtEpochMs, uploadedToCloud) VALUES ('legacy-uuid', 'beginner-fat-loss', 1234, 12, 0.0, 1700000000000, 0)",
        )
        sqlite.version = version
        sqlite.close()
        return file
    }

    private fun openMigrated(file: File): FitnessDatabase {
        return Room.databaseBuilder(context, FitnessDatabase::class.java, file.absolutePath)
            .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5)
            .addCallback(ExerciseSeedCallback(context))
            .addCallback(PlanSeedCallback(context))
            .allowMainThreadQueries()
            .build()
            .also { openDbs.add(it) }
    }
}

