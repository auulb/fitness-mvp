package com.fitness.app.backup

import android.content.Context
import androidx.room.Room
import androidx.room.withTransaction
import androidx.test.core.app.ApplicationProvider
import com.fitness.core.database.DatabaseHolder
import com.fitness.core.database.FitnessDatabase
import com.fitness.core.database.MIGRATION_3_4
import com.fitness.core.database.entity.MeasurementType
import com.fitness.core.database.entity.SetFeel
import com.fitness.core.database.entity.SetSide
import com.fitness.core.database.entity.SetType
import com.fitness.core.database.entity.WorkoutExerciseEntity
import com.fitness.core.database.entity.WorkoutSessionEntity
import com.fitness.core.database.entity.WorkoutSetEntity
import com.fitness.core.database.entity.computeSetVolumeKg
import com.fitness.core.database.seed.ExerciseSeedCallback
import com.fitness.core.database.seed.PlanSeedCallback
import java.time.ZoneOffset
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class BackupAndWorkoutModelTest {

    private lateinit var context: Context
    private lateinit var db: FitnessDatabase
    private lateinit var prefs: LocalPreferencesStore
    private lateinit var backupManager: BackupManager
    private lateinit var customRepo: CustomWorkoutRepository

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences("fitness_local_prefs", Context.MODE_PRIVATE).edit().clear().commit()
        db = Room.inMemoryDatabaseBuilder(context, FitnessDatabase::class.java)
            .addCallback(ExerciseSeedCallback(context))
            .addCallback(PlanSeedCallback(context))
            .addMigrations(MIGRATION_3_4)
            .allowMainThreadQueries()
            .build()
        val holder = DatabaseHolder(context) { db }
        prefs = LocalPreferencesStore(context)
        backupManager = BackupManager(holder, prefs)
        customRepo = CustomWorkoutRepository(holder)
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun `8种计量类型与容量公式_排除热身且正确处理自重加重与自重辅助`() {
        assertEquals(8, MeasurementType.entries.size)
        val warmup = WorkoutSetEntity(uuid = "w", workoutExerciseId = 1, setIndex = 1, setType = SetType.WARMUP.name, weightKg = 60.0, reps = 10, isDone = true)
        val working = WorkoutSetEntity(uuid = "k", workoutExerciseId = 1, setIndex = 2, setType = SetType.WORKING.name, weightKg = 80.0, reps = 8, isDone = true)
        val undone = working.copy(uuid = "u", isDone = false)
        assertEquals(0.0, computeSetVolumeKg(MeasurementType.STRENGTH, warmup), 0.001)
        assertEquals(640.0, computeSetVolumeKg(MeasurementType.STRENGTH, working), 0.001)
        assertEquals(0.0, computeSetVolumeKg(MeasurementType.STRENGTH, undone), 0.001)

        val weighted = working.copy(weightKg = 20.0, reps = 10)
        assertEquals(900.0, computeSetVolumeKg(MeasurementType.WEIGHTED_BODYWEIGHT, weighted, userBodyweightKg = 70.0), 0.001)

        val assisted = working.copy(weightKg = 25.0, reps = 10)
        assertEquals(450.0, computeSetVolumeKg(MeasurementType.ASSISTED_BODYWEIGHT, assisted, userBodyweightKg = 70.0), 0.001)
        assertEquals(0.0, computeSetVolumeKg(MeasurementType.ASSISTED_BODYWEIGHT, assisted, userBodyweightKg = null), 0.001)
        assertEquals(0.0, computeSetVolumeKg(MeasurementType.CARDIO, working), 0.001)
    }

    @Test
    fun `单草稿约束与历史最近已完成组查询`() = runTest {
        val d1 = customRepo.createFreeWorkoutDraft("草稿1", nowEpochMs = 1000L)
        val d2 = customRepo.createFreeWorkoutDraft("草稿2", nowEpochMs = 2000L)
        val active = db.workoutSessionDao().getActiveDraft()
        assertNotNull(active)
        assertEquals("草稿2", active!!.title)
        assertEquals(d2.uuid, active.uuid)
        assertNull(db.workoutSessionDao().findSessionByUuid(d1.uuid))

        // 写入一条已完成训练并验证 getLastCompletedSetsForExercise
        val ex = db.exerciseDao().getAll().first()
        db.withTransaction {
            val sid = db.workoutSessionDao().insertSession(
                WorkoutSessionEntity(
                    uuid = "s-done-1",
                    title = "推日",
                    startedAtEpochMs = 3000L,
                    finishedAtEpochMs = 6000L,
                    durationSec = 3000,
                    isDraft = false,
                    updatedAtEpochMs = 6000L,
                ),
            )
            val weid = db.workoutSessionDao().insertWorkoutExercise(
                WorkoutExerciseEntity(
                    uuid = "we-1",
                    sessionId = sid,
                    exerciseId = ex.id,
                    orderIndex = 0,
                    unit = "KG",
                    measurementType = MeasurementType.STRENGTH.name,
                    restSec = 120,
                    updatedAtEpochMs = 6000L,
                ),
            )
            db.workoutSessionDao().insertSets(
                listOf(
                    WorkoutSetEntity(uuid = "set-1", workoutExerciseId = weid, setIndex = 1, weightKg = 60.0, reps = 10, feel = SetFeel.EASY.name, isDone = true),
                    WorkoutSetEntity(uuid = "set-2", workoutExerciseId = weid, setIndex = 2, weightKg = 80.0, reps = 8, side = SetSide.LEFT.name, rpe = 8.5, isDone = true, note = "右肩微紧, 慢下"),
                ),
            )
        }
        val lastSets = db.workoutSessionDao().getLastCompletedSetsForExercise(ex.id)
        assertEquals(2, lastSets.size)
        assertEquals(80.0, lastSets[1].weightKg!!, 0.001)
    }

    @Test
    fun `JSON全量导出导入_往返一致_合并保留较新_覆盖清空旧数据_异常回滚`() = runTest {
        val customEx = customRepo.createCustomExercise(
            nameZh = "哑铃阿诺德推举",
            bodyPart = "肩",
            equipment = "哑铃",
            measurementType = MeasurementType.STRENGTH,
            restSeconds = 75,
            pinnedNote = "掌心旋转",
            nowEpochMs = 5000L,
        )
        prefs.write(BackupPreferences(hideAnimations = true, buttonSize = "LARGE"))

        val now = 1_735_000_000_000L
        db.withTransaction {
            val sid = db.workoutSessionDao().insertSession(
                WorkoutSessionEntity(
                    uuid = "sess-a",
                    title = "肩部训练",
                    startedAtEpochMs = now - 3600_000L,
                    finishedAtEpochMs = now,
                    durationSec = 3600,
                    isDraft = false,
                    updatedAtEpochMs = now,
                ),
            )
            val weid = db.workoutSessionDao().insertWorkoutExercise(
                WorkoutExerciseEntity(
                    uuid = "we-a",
                    sessionId = sid,
                    exerciseId = customEx.id,
                    orderIndex = 0,
                    measurementType = MeasurementType.STRENGTH.name,
                    restSec = 75,
                    updatedAtEpochMs = now,
                ),
            )
            db.workoutSessionDao().insertSets(
                listOf(
                    WorkoutSetEntity(uuid = "ws-a1", workoutExerciseId = weid, setIndex = 1, weightKg = 14.0, reps = 12, feel = SetFeel.NORMAL.name, isDone = true, note = "稳\"稳\""),
                ),
            )
        }

        val exported = backupManager.exportJson(appVersion = "0.04", exportedAtEpochMs = now)
        val (parsed, preview) = backupManager.parseAndPreview(exported).getOrThrow()
        assertEquals(1, preview.sessionCount)
        assertEquals(1, preview.setCount)
        assertEquals(1, preview.customExerciseCount)

        // 1. 测试 REPLACE 覆盖恢复
        db.workoutSessionDao().deleteAllSessions()
        db.exerciseDao().deleteAllCustom()
        val replaceRes = backupManager.importBackup(parsed, ImportMode.REPLACE)
        assertEquals(1, replaceRes.sessionsAdded)
        assertEquals(1, replaceRes.customExercisesUpserted)
        assertEquals(1, replaceRes.setsImported)
        assertTrue(prefs.read().hideAnimations)

        // 2. 测试 MERGE 跳过较旧、更新较新
        val staleBackup = parsed.copy(
            sessions = listOf(parsed.sessions.first().copy(title = "旧标题", updatedAtEpochMs = now - 1000L)),
        )
        val skipRes = backupManager.importBackup(staleBackup, ImportMode.MERGE)
        assertEquals(1, skipRes.sessionsSkipped)
        assertEquals("肩部训练", db.workoutSessionDao().findSessionByUuid("sess-a")!!.title)

        val newerBackup = parsed.copy(
            sessions = listOf(parsed.sessions.first().copy(title = "新标题", updatedAtEpochMs = now + 1000L)),
        )
        val updRes = backupManager.importBackup(newerBackup, ImportMode.MERGE)
        assertEquals(1, updRes.sessionsUpdated)
        assertEquals("新标题", db.workoutSessionDao().findSessionByUuid("sess-a")!!.title)

        // 3. 测试非法 schemaVersion 与空 JSON 校验失败
        val badVer = exported.replace("\"schemaVersion\": 1", "\"schemaVersion\": 99")
        assertTrue(backupManager.parseAndPreview(badVer).isFailure)
        assertTrue(backupManager.parseAndPreview(" ").isFailure)

        // 4. 测试事务回滚：引用不存在的 exerciseUuid 时整笔失败且旧数据未受影响
        val broken = parsed.copy(
            sessions = listOf(
                parsed.sessions.first().copy(
                    uuid = "sess-bad",
                    exercises = listOf(parsed.sessions.first().exercises.first().copy(uuid = "we-bad", exerciseUuid = "missing-ex")),
                ),
            ),
        )
        val failed = runCatching { backupManager.importBackup(broken, ImportMode.REPLACE) }
        assertTrue(failed.isFailure)
        assertNotNull(db.workoutSessionDao().findSessionByUuid("sess-a"))
        assertNull(db.workoutSessionDao().findSessionByUuid("sess-bad"))
    }

    @Test
    fun `CSV导出_UTF8_BOM_跳过草稿_转义特殊字符_按时间过滤`() = runTest {
        val ex = db.exerciseDao().getAll().first()
        val now = 1_735_000_000_000L
        val oldTime = now - 45L * 24L * 3600_000L

        db.withTransaction {
            // 草稿（必须跳过）
            db.workoutSessionDao().insertSession(
                WorkoutSessionEntity(uuid = "draft-1", title = "草稿", startedAtEpochMs = now, isDraft = true, updatedAtEpochMs = now),
            )
            // 45 天前已完成
            val sOld = db.workoutSessionDao().insertSession(
                WorkoutSessionEntity(uuid = "old-1", title = "旧训练", startedAtEpochMs = oldTime, finishedAtEpochMs = oldTime, durationSec = 1000, isDraft = false, updatedAtEpochMs = oldTime),
            )
            val weOld = db.workoutSessionDao().insertWorkoutExercise(
                WorkoutExerciseEntity(uuid = "we-old", sessionId = sOld, exerciseId = ex.id, orderIndex = 0, updatedAtEpochMs = oldTime),
            )
            db.workoutSessionDao().insertSets(listOf(WorkoutSetEntity(uuid = "ws-old", workoutExerciseId = weOld, setIndex = 1, weightKg = 50.0, reps = 10, isDone = true)))

            // 今天已完成（带逗号和引号备注）
            val sNew = db.workoutSessionDao().insertSession(
                WorkoutSessionEntity(uuid = "new-1", title = "胸, 背日", startedAtEpochMs = now, finishedAtEpochMs = now, durationSec = 2000, isDraft = false, updatedAtEpochMs = now),
            )
            val weNew = db.workoutSessionDao().insertWorkoutExercise(
                WorkoutExerciseEntity(uuid = "we-new", sessionId = sNew, exerciseId = ex.id, orderIndex = 0, updatedAtEpochMs = now),
            )
            db.workoutSessionDao().insertSets(listOf(WorkoutSetEntity(uuid = "ws-new", workoutExerciseId = weNew, setIndex = 1, weightKg = 80.0, reps = 8, isDone = true, note = "顶峰\"停顿\", 稳")))
        }

        val csvAll = backupManager.exportCsv(CsvRange.ALL, nowEpochMs = now, zoneId = ZoneOffset.UTC)
        assertTrue(csvAll.startsWith('\uFEFF'))
        assertFalse(csvAll.contains("draft-1"))
        assertTrue(csvAll.contains("old-1"))
        assertTrue(csvAll.contains("\"胸, 背日\""))
        assertTrue(csvAll.contains("\"顶峰\"\"停顿\"\", 稳\""))

        val csv30 = backupManager.exportCsv(CsvRange.LAST_30_DAYS, nowEpochMs = now, zoneId = ZoneOffset.UTC)
        assertFalse(csv30.contains("old-1"))
        assertTrue(csv30.contains("new-1"))
    }
}
