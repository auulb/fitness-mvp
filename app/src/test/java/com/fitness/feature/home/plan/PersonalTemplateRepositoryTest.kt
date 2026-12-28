package com.fitness.feature.home.plan

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.fitness.app.backup.WeekStartDay
import com.fitness.core.database.DatabaseHolder
import com.fitness.core.database.FitnessDatabase
import com.fitness.core.database.entity.ExerciseEntity
import com.fitness.core.database.entity.MeasurementType
import com.fitness.core.database.entity.WorkoutExerciseEntity
import com.fitness.core.database.entity.WorkoutSessionEntity
import com.fitness.core.database.entity.WorkoutSetEntity
import com.fitness.core.database.plan.PlanFilter
import com.fitness.feature.history.HistoryCalendarCalculator
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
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
class PersonalTemplateRepositoryTest {

    private lateinit var db: FitnessDatabase
    private lateinit var repo: PersonalTemplateRepository
    private val zone = ZoneId.of("Asia/Shanghai")

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, FitnessDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repo = PersonalTemplateRepository(DatabaseHolder(context) { db })
        runBlocking {
            db.exerciseDao().upsert(
                ExerciseEntity(
                    id = 1,
                    slug = "bench",
                    nameZh = "杠铃卧推",
                    bodyPart = "胸",
                    equipment = "器械",
                    difficulty = 2,
                    isFree = true,
                    defaultSets = 4,
                    defaultReps = 8,
                    restSeconds = 120,
                    stepsJson = "[]",
                    mistakesJson = "[]",
                    breathingTip = "",
                    lottieAsset = "",
                    thumbnailAsset = "",
                    substitutionIdsJson = "[]",
                    uuid = "ex-bench",
                ),
            )
            db.exerciseDao().upsert(
                ExerciseEntity(
                    id = 2,
                    slug = "row",
                    nameZh = "坐姿器械划船",
                    bodyPart = "背",
                    equipment = "器械",
                    difficulty = 1,
                    isFree = true,
                    defaultSets = 3,
                    defaultReps = 12,
                    restSeconds = 90,
                    stepsJson = "[]",
                    mistakesJson = "[]",
                    breathingTip = "",
                    lottieAsset = "",
                    thumbnailAsset = "",
                    substitutionIdsJson = "[]",
                    uuid = "ex-row",
                ),
            )
        }
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun `文件夹CRUD与删除文件夹后模板保留并移至未分组`() = runBlocking {
        val folder = repo.createFolder("推拉腿 PPL", "#5E9CFF")
        assertNotNull(folder)
        assertEquals(1, db.periodizationDao().getAllFolders().size)

        assertTrue(repo.renameFolder(folder!!.id, "上肢分化", "#FF9F43"))
        val renamed = db.periodizationDao().getAllFolders().first()
        assertEquals("上肢分化", renamed.name)
        assertEquals("#FF9F43", renamed.colorHex)

        // 插入一场训练并存为模板到该文件夹
        val sessionId = insertSampleSession()
        assertTrue(sessionId > 0)
        val template = repo.saveSessionAsTemplate(
            sessionUuid = "sess-1",
            templateName = "我的胸背模板",
            folderId = renamed.id,
            colorHex = "#4ECDC4",
        )
        assertNotNull(template)
        assertEquals(PlanFilter.SOURCE_TEMPLATE, template!!.source)
        assertEquals(renamed.id, template.folderId)
        assertEquals("#4ECDC4", template.colorHex)

        // 删除文件夹 -> 模板仍存在，但 folderId 清空
        repo.deleteFolder(renamed.id)
        assertTrue(db.periodizationDao().getAllFolders().isEmpty())
        val surviving = db.planDao().findById(template.id)
        assertNotNull(surviving)
        assertNull(surviving!!.folderId)
        assertEquals("#4ECDC4", surviving.colorHex)
    }

    @Test
    fun `存为模板完整保留动作顺序 组数 次数 休息秒数 并联动月历颜色圆点`() = runBlocking {
        insertSampleSession()
        val saved = repo.saveSessionAsTemplate(
            sessionUuid = "sess-1",
            templateName = "力量日模板",
            folderId = null,
            colorHex = "#FF6B6B",
        )!!
        assertTrue(saved.isCustom)
        val day = saved.days.first()
        assertEquals(2, day.exercises.size)

        // 第一个动作：卧推 3 组 × (8, 8, 10 平均=9) 休息 120s
        assertEquals(1, day.exercises[0].exerciseId)
        assertEquals(3, day.exercises[0].sets)
        assertEquals(9, day.exercises[0].reps)
        assertEquals(120, day.exercises[0].restSeconds)

        // 第二个动作：划船 2 组 × 12 休息 75s
        assertEquals(2, day.exercises[1].exerciseId)
        assertEquals(2, day.exercises[1].sets)
        assertEquals(12, day.exercises[1].reps)
        assertEquals(75, day.exercises[1].restSeconds)

        // 验证颜色标签可直接传入历史月历网格渲染
        val date = LocalDate.of(2026, 12, 15)
        val ms = date.atTime(18, 0).atZone(zone).toInstant().toEpochMilli()
        val sessionWithPlan = WorkoutSessionEntity(
            id = 99L,
            uuid = "sess-colored",
            title = "模板跟练",
            planId = saved.id,
            startedAtEpochMs = ms,
            finishedAtEpochMs = ms + 3600_000L,
            durationSec = 3600,
            isDraft = false,
        )
        val grid = HistoryCalendarCalculator.buildMonthGrid(
            yearMonth = YearMonth.of(2026, 12),
            weekStartDay = WeekStartDay.MONDAY,
            sessions = listOf(sessionWithPlan),
            exercisesBySessionId = emptyMap(),
            exerciseMap = emptyMap(),
            planColorMap = mapOf(saved.id to saved.colorHex),
            today = date,
            zoneId = zone,
        )
        val cell = grid.cells.first { it.date == date }
        assertEquals(listOf("#FF6B6B"), cell.templateColorHexes)
    }

    private suspend fun insertSampleSession(): Long {
        val date = LocalDate.of(2026, 12, 10)
        val ms = date.atTime(19, 0).atZone(zone).toInstant().toEpochMilli()
        val sId = db.workoutSessionDao().insertSession(
            WorkoutSessionEntity(
                uuid = "sess-1",
                title = "胸背训练",
                startedAtEpochMs = ms,
                finishedAtEpochMs = ms + 3000_000L,
                durationSec = 3000,
                isDraft = false,
            ),
        )
        val we1 = db.workoutSessionDao().insertWorkoutExercise(
            WorkoutExerciseEntity(
                uuid = "we-1",
                sessionId = sId,
                exerciseId = 1,
                orderIndex = 0,
                restSec = 120,
                measurementType = MeasurementType.STRENGTH.name,
            ),
        )
        val we2 = db.workoutSessionDao().insertWorkoutExercise(
            WorkoutExerciseEntity(
                uuid = "we-2",
                sessionId = sId,
                exerciseId = 2,
                orderIndex = 1,
                restSec = 75,
                measurementType = MeasurementType.STRENGTH.name,
            ),
        )
        db.workoutSessionDao().insertSets(
            listOf(
                WorkoutSetEntity(uuid = "set-1", workoutExerciseId = we1, setIndex = 0, weightKg = 60.0, reps = 8, isDone = true),
                WorkoutSetEntity(uuid = "set-2", workoutExerciseId = we1, setIndex = 1, weightKg = 70.0, reps = 8, isDone = true),
                WorkoutSetEntity(uuid = "set-3", workoutExerciseId = we1, setIndex = 2, weightKg = 60.0, reps = 10, isDone = true),
                WorkoutSetEntity(uuid = "set-4", workoutExerciseId = we2, setIndex = 0, weightKg = 40.0, reps = 12, isDone = true),
                WorkoutSetEntity(uuid = "set-5", workoutExerciseId = we2, setIndex = 1, weightKg = 45.0, reps = 12, isDone = true),
            ),
        )
        return sId
    }
}
