package com.fitness.core.database

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.fitness.core.database.entity.ExerciseEntity
import com.fitness.core.database.entity.MeasurementType
import com.fitness.core.database.entity.SupersetGroupEntity
import com.fitness.core.database.entity.SupersetGroupItemEntity
import com.fitness.core.database.entity.WeightUnit
import com.fitness.core.database.entity.WorkoutExerciseEntity
import com.fitness.core.database.entity.WorkoutSessionEntity
import com.fitness.core.database.entity.WorkoutSetEntity
import com.fitness.core.database.seed.ExerciseSeedCallback
import kotlinx.coroutines.flow.first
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
class ExerciseLibraryAndSupersetDaoTest {

    private lateinit var context: Context
    private lateinit var db: FitnessDatabase

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, FitnessDatabase::class.java)
            .addCallback(ExerciseSeedCallback(context))
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun `归档自定义动作后从常规检索隐藏但历史训练记录与详情查询完整保留`() = runTest {
        val exerciseDao = db.exerciseDao()
        val sessionDao = db.workoutSessionDao()

        val custom = ExerciseEntity(
            id = exerciseDao.maxId() + 1,
            slug = "custom_dip_test",
            nameZh = "自定义负重臂屈伸",
            bodyPart = "胸",
            equipment = "徒手",
            difficulty = 2,
            isFree = true,
            defaultSets = 3,
            defaultReps = 10,
            restSeconds = 90,
            stepsJson = "[\"保持核心收紧\"]",
            mistakesJson = "[]",
            breathingTip = "下放吸气，推起呼气",
            lottieAsset = "",
            thumbnailAsset = "",
            substitutionIdsJson = "[]",
            uuid = "custom-ex-dip-1",
            measurementType = MeasurementType.WEIGHTED_BODYWEIGHT.name,
            isCustom = true,
            updatedAtEpochMs = 1_000L,
        )
        exerciseDao.upsert(custom)

        val sessionId = sessionDao.insertSession(
            WorkoutSessionEntity(
                uuid = "sess-hist-1",
                title = "胸肌日",
                startedAtEpochMs = 2_000L,
                finishedAtEpochMs = 5_000L,
                durationSec = 3000,
                isDraft = false,
            ),
        )
        val weId = sessionDao.insertWorkoutExercise(
            WorkoutExerciseEntity(
                uuid = "we-hist-1",
                sessionId = sessionId,
                exerciseId = custom.id,
                orderIndex = 0,
                measurementType = MeasurementType.WEIGHTED_BODYWEIGHT.name,
            ),
        )
        sessionDao.insertSets(
            listOf(
                WorkoutSetEntity(
                    uuid = "set-hist-1",
                    workoutExerciseId = weId,
                    setIndex = 0,
                    weightKg = 15.0,
                    reps = 10,
                    isDone = true,
                ),
            ),
        )

        // 归档前可搜到
        assertTrue(exerciseDao.search("自定义负重臂屈伸", null, null).any { it.id == custom.id })

        // 软归档
        exerciseDao.setArchivedById(id = custom.id, isArchived = true, updatedAt = 9_999L)

        // 常规检索与未归档列表不再返回
        assertFalse(exerciseDao.search("自定义负重臂屈伸", null, null).any { it.id == custom.id })
        assertFalse(exerciseDao.getActiveExercises().any { it.id == custom.id })
        assertTrue(exerciseDao.getArchivedExercises().any { it.id == custom.id })

        // 按 ID / UUID 仍可读到（详情与历史渲染需要）
        val byId = exerciseDao.findById(custom.id)
        assertNotNull(byId)
        assertTrue(byId!!.isArchived)
        assertEquals(9_999L, byId.updatedAtEpochMs)
        assertEquals(custom.id, exerciseDao.findByUuid(custom.uuid)?.id)

        // 历史会话与组记录完整无损
        val historyExercises = sessionDao.getExercisesForSession(sessionId)
        assertEquals(1, historyExercises.size)
        assertEquals(custom.id, historyExercises.first().exerciseId)
        val lastSets = sessionDao.getLastCompletedSetsForExercise(custom.id)
        assertEquals(1, lastSets.size)
        assertEquals(15.0, lastSets.first().weightKg!!, 0.001)
        assertEquals(10, lastSets.first().reps)

        // 恢复后重新出现在常规检索
        exerciseDao.setArchivedById(id = custom.id, isArchived = false, updatedAt = 12_000L)
        assertTrue(exerciseDao.search("自定义负重臂屈伸", null, null).any { it.id == custom.id })
        assertFalse(exerciseDao.getArchivedExercises().any { it.id == custom.id })
    }

    @Test
    fun `动作使用频次统计忽略草稿会话并准确返回完成次数与最近时间`() = runTest {
        val exerciseDao = db.exerciseDao()
        val sessionDao = db.workoutSessionDao()
        val all = exerciseDao.getAll()
        val exA = all[0]
        val exB = all[1]

        // 已完成会话 1：包含 A、B
        val s1 = sessionDao.insertSession(
            WorkoutSessionEntity(
                uuid = "s1",
                title = "S1",
                startedAtEpochMs = 1_000L,
                finishedAtEpochMs = 2_000L,
                isDraft = false,
            ),
        )
        sessionDao.insertWorkoutExercise(WorkoutExerciseEntity(uuid = "we1", sessionId = s1, exerciseId = exA.id, orderIndex = 0))
        sessionDao.insertWorkoutExercise(WorkoutExerciseEntity(uuid = "we2", sessionId = s1, exerciseId = exB.id, orderIndex = 1))

        // 已完成会话 2：包含 A（同一会话重复出现也只计 1 次完成）
        val s2 = sessionDao.insertSession(
            WorkoutSessionEntity(
                uuid = "s2",
                title = "S2",
                startedAtEpochMs = 3_000L,
                finishedAtEpochMs = 4_000L,
                isDraft = false,
            ),
        )
        sessionDao.insertWorkoutExercise(WorkoutExerciseEntity(uuid = "we3", sessionId = s2, exerciseId = exA.id, orderIndex = 0))
        sessionDao.insertWorkoutExercise(WorkoutExerciseEntity(uuid = "we4", sessionId = s2, exerciseId = exA.id, orderIndex = 1))

        // 草稿会话 3：包含 B，不应计入历史完成次数
        val s3 = sessionDao.insertSession(
            WorkoutSessionEntity(
                uuid = "s3",
                title = "Draft",
                startedAtEpochMs = 9_000L,
                isDraft = true,
            ),
        )
        sessionDao.insertWorkoutExercise(WorkoutExerciseEntity(uuid = "we5", sessionId = s3, exerciseId = exB.id, orderIndex = 0))

        val stats = exerciseDao.observeUsageStats().first().associateBy { it.exerciseId }
        assertEquals(2, stats[exA.id]?.completionCount)
        assertEquals(4_000L, stats[exA.id]?.lastUsedAtEpochMs)
        assertEquals(1, stats[exB.id]?.completionCount)
        assertEquals(2_000L, stats[exB.id]?.lastUsedAtEpochMs)
    }

    @Test
    fun `一站式配置更新持久化单位杆重置顶备注休息与置顶状态并刷新时间戳`() = runTest {
        val exerciseDao = db.exerciseDao()
        val target = exerciseDao.getAll().first()

        exerciseDao.updateConfig(
            id = target.id,
            isPinned = true,
            defaultUnit = WeightUnit.LBS.name,
            barbellWeightKg = 15.0,
            restSeconds = 120,
            pinnedNote = "椅背 30 度，握距宽于肩 1 拳",
            updatedAt = 88_888L,
        )

        val updated = exerciseDao.findById(target.id)!!
        assertTrue(updated.isPinned)
        assertEquals(WeightUnit.LBS.name, updated.defaultUnit)
        assertEquals(15.0, updated.barbellWeightKg, 0.001)
        assertEquals(120, updated.restSeconds)
        assertEquals("椅背 30 度，握距宽于肩 1 拳", updated.pinnedNote)
        assertEquals(88_888L, updated.updatedAtEpochMs)
    }

    @Test
    fun `固定超级组原子保存编辑重排与级联删除无残留子项`() = runTest {
        val supersetDao = db.supersetDao()
        val exercises = db.exerciseDao().getAll().take(3)

        val group = SupersetGroupEntity(
            uuid = "ss-1",
            name = "手臂超级组",
            note = "无间歇切换",
            restSec = 90,
            createdAtEpochMs = 1_000L,
            updatedAtEpochMs = 1_000L,
        )
        val items = listOf(
            SupersetGroupItemEntity(groupId = 0, exerciseUuid = exercises[0].uuid, orderIndex = 0, defaultSets = 4, defaultReps = 12, restSec = 0),
            SupersetGroupItemEntity(groupId = 0, exerciseUuid = exercises[1].uuid, orderIndex = 1, defaultSets = 4, defaultReps = 12, restSec = 90),
        )
        val savedId = supersetDao.saveGroupWithItems(group, items)
        assertTrue(savedId > 0)

        val loadedItems = supersetDao.getItemsForGroup(savedId)
        assertEquals(listOf(exercises[0].uuid, exercises[1].uuid), loadedItems.map { it.exerciseUuid })
        assertEquals(listOf(0, 1), loadedItems.map { it.orderIndex })

        // 更新并重排为 3 个动作
        val updatedGroup = group.copy(id = savedId, name = "胸背超级组", updatedAtEpochMs = 2_000L)
        val updatedItems = listOf(
            SupersetGroupItemEntity(groupId = savedId, exerciseUuid = exercises[2].uuid, orderIndex = 0, defaultSets = 3, defaultReps = 10, restSec = 0),
            SupersetGroupItemEntity(groupId = savedId, exerciseUuid = exercises[0].uuid, orderIndex = 1, defaultSets = 3, defaultReps = 10, restSec = 0),
            SupersetGroupItemEntity(groupId = savedId, exerciseUuid = exercises[1].uuid, orderIndex = 2, defaultSets = 3, defaultReps = 10, restSec = 120),
        )
        supersetDao.saveGroupWithItems(updatedGroup, updatedItems)

        assertEquals("胸背超级组", supersetDao.findGroupByUuid("ss-1")?.name)
        assertEquals(
            listOf(exercises[2].uuid, exercises[0].uuid, exercises[1].uuid),
            supersetDao.getItemsForGroup(savedId).map { it.exerciseUuid },
        )

        // 删除主表触发级联删除子表
        supersetDao.deleteGroupById(savedId)
        assertNull(supersetDao.findGroupByUuid("ss-1"))
        assertTrue(supersetDao.getItemsForGroup(savedId).isEmpty())
    }
}
