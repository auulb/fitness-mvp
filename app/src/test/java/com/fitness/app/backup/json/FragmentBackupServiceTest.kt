package com.fitness.app.backup.json

import android.content.Context
import androidx.room.Room
import androidx.room.withTransaction
import androidx.test.core.app.ApplicationProvider
import com.fitness.app.backup.ImportMode
import com.fitness.core.database.DatabaseHolder
import com.fitness.core.database.FitnessDatabase
import com.fitness.core.database.MIGRATION_1_2
import com.fitness.core.database.MIGRATION_2_3
import com.fitness.core.database.MIGRATION_3_4
import com.fitness.core.database.MIGRATION_4_5
import com.fitness.core.database.entity.ExerciseEntity
import com.fitness.core.database.entity.ExercisePresetPackEntity
import com.fitness.core.database.entity.MeasurementType
import com.fitness.core.database.entity.PeriodizationScheduleEntity
import com.fitness.core.database.entity.TemplateFolderEntity
import com.fitness.core.database.entity.TrainingPlanEntity
import com.fitness.core.database.entity.WorkoutExerciseEntity
import com.fitness.core.database.entity.WorkoutSessionEntity
import com.fitness.core.database.entity.WorkoutSetEntity
import com.fitness.core.database.seed.ExerciseSeedCallback
import com.fitness.core.database.seed.PlanSeedCallback
import java.time.LocalDate
import java.time.ZoneOffset
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class FragmentBackupServiceTest {

    private lateinit var context: Context
    private lateinit var holder: DatabaseHolder
    private lateinit var service: FragmentBackupService

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        holder = DatabaseHolder(
            context = context,
            databaseName = "test_fragments_${System.nanoTime()}.db",
            builderFactory = {
                Room.inMemoryDatabaseBuilder(context, FitnessDatabase::class.java)
                    .addCallback(ExerciseSeedCallback(context))
                    .addCallback(PlanSeedCallback(context))
                    .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5)
                    .allowMainThreadQueries()
                    .build()
            },
        )
        service = FragmentBackupService(holder)
    }

    @After
    fun tearDown() {
        holder.close()
    }

    @Test
    fun `singleExerciseCsv_exportsOnlySelectedExerciseAndSkipsDrafts`() = runTest {
        val db = holder.get()
        val exercises = db.exerciseDao().getAll()
        val target = exercises[0]
        val other = exercises[1]
        val dayMs = LocalDate.of(2026, 6, 10).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()

        db.withTransaction {
            val sid = db.workoutSessionDao().insertSession(
                WorkoutSessionEntity(uuid = "s-ok", title = "胸, 背日", startedAtEpochMs = dayMs, finishedAtEpochMs = dayMs, durationSec = 2400, isDraft = false, updatedAtEpochMs = dayMs),
            )
            val weTarget = db.workoutSessionDao().insertWorkoutExercise(
                WorkoutExerciseEntity(uuid = "we-t", sessionId = sid, exerciseId = target.id, orderIndex = 0, updatedAtEpochMs = dayMs),
            )
            db.workoutSessionDao().insertSets(
                listOf(
                    WorkoutSetEntity(uuid = "ws-t1", workoutExerciseId = weTarget, setIndex = 1, weightKg = 100.0, reps = 5, isDone = true, note = "顶峰\"停顿\""),
                    WorkoutSetEntity(uuid = "ws-t-undone", workoutExerciseId = weTarget, setIndex = 2, weightKg = 999.0, reps = 99, isDone = false, note = "未勾选组"),
                ),
            )
            val weOther = db.workoutSessionDao().insertWorkoutExercise(
                WorkoutExerciseEntity(uuid = "we-o", sessionId = sid, exerciseId = other.id, orderIndex = 1, updatedAtEpochMs = dayMs),
            )
            db.workoutSessionDao().insertSets(listOf(WorkoutSetEntity(uuid = "ws-o1", workoutExerciseId = weOther, setIndex = 1, weightKg = 40.0, reps = 12, isDone = true)))

            val draftId = db.workoutSessionDao().insertSession(
                WorkoutSessionEntity(uuid = "s-draft", title = "草稿", startedAtEpochMs = dayMs, isDraft = true, updatedAtEpochMs = dayMs),
            )
            val weDraft = db.workoutSessionDao().insertWorkoutExercise(
                WorkoutExerciseEntity(uuid = "we-d", sessionId = draftId, exerciseId = target.id, orderIndex = 0, updatedAtEpochMs = dayMs),
            )
            db.workoutSessionDao().insertSets(listOf(WorkoutSetEntity(uuid = "ws-d1", workoutExerciseId = weDraft, setIndex = 1, weightKg = 200.0, reps = 1, isDone = true)))
        }

        val csv = service.exportExerciseHistoryCsv(target.uuid, ZoneOffset.UTC)
        assertTrue(csv.startsWith('\uFEFF'))
        assertTrue(csv.contains("s-ok"))
        assertTrue(csv.contains("\"胸, 背日\""))
        assertTrue(csv.contains("\"顶峰\"\"停顿\"\"\""))
        assertFalse(csv.contains(other.nameZh))
        assertFalse(csv.contains("s-draft"))
        assertFalse(csv.contains("未勾选组"))
        assertFalse(csv.contains("999.0"))
    }

    @Test
    fun `exercisesFragment_roundTripPreservesCustomExercisesAndPinnedNotes`() = runTest {
        val db = holder.get()
        val builtin = db.exerciseDao().getAll().first()
        val now = 1_735_000_000_000L

        db.exerciseDao().upsert(builtin.copy(isPinned = true, pinnedNote = "双脚踩实", updatedAtEpochMs = now))
        db.exerciseDao().upsert(
            ExerciseEntity(
                id = 1001,
                slug = "custom_frag_ex",
                nameZh = "保加利亚分腿蹲",
                bodyPart = "腿臀",
                equipment = "哑铃",
                difficulty = 2,
                isFree = true,
                defaultSets = 3,
                defaultReps = 10,
                restSeconds = 90,
                stepsJson = "[]",
                mistakesJson = "[]",
                breathingTip = "",
                lottieAsset = "",
                thumbnailAsset = "",
                substitutionIdsJson = "[]",
                uuid = "custom-frag-1",
                measurementType = MeasurementType.STRENGTH.name,
                isCustom = true,
                pinnedNote = "后脚尖轻点",
                updatedAtEpochMs = now,
            ),
        )

        val exported = service.exportExercisesFragment(now)
        val parsed = service.parseExercisesFragment(exported).getOrThrow()

        // 清除后导入
        db.exerciseDao().deleteAllCustom()
        db.exerciseDao().resetBuiltinOverrides()
        val res = service.importExercisesFragment(parsed, ImportMode.MERGE)
        assertEquals(1, res.customExercisesUpserted)
        assertEquals(1, res.overridesApplied)
        assertEquals("后脚尖轻点", db.exerciseDao().findByUuid("custom-frag-1")!!.pinnedNote)
        assertEquals("双脚踩实", db.exerciseDao().findByUuid(builtin.uuid)!!.pinnedNote)
    }

    @Test
    fun `templatesFragment_roundTripPreservesFoldersPlansAndPeriodization`() = runTest {
        val db = holder.get()
        val now = 1_735_000_000_000L
        val folderId = db.periodizationDao().upsertFolder(
            TemplateFolderEntity(uuid = "f-frag-1", name = "增肌模板", colorHex = "#2196F3", sortOrder = 0, updatedAtEpochMs = now),
        )
        db.planDao().upsert(
            TrainingPlanEntity(
                id = 1001,
                slug = "tpl_frag_1",
                name = "上下肢分化",
                goal = "增肌",
                location = "健身房",
                difficulty = "中级",
                durationWeeks = 6,
                sessionsPerWeek = 4,
                estimatedMinutes = 55,
                targetAudience = "",
                requiredTier = "FREE",
                daysJson = "[]",
                uuid = "p-frag-1",
                isCustom = true,
                updatedAtEpochMs = now,
                folderId = folderId,
                colorHex = "#9C27B0",
                source = "TEMPLATE",
            ),
        )
        db.periodizationDao().upsertSchedule(
            PeriodizationScheduleEntity(
                uuid = "sc-frag-1",
                name = "两练一休",
                scheduleType = "ROLLING",
                cycleLengthDays = 3,
                slotsJson = "[]",
                anchorDateEpochDay = 20000L,
                postponeOffsetDays = 1,
                isActive = true,
                updatedAtEpochMs = now,
            ),
        )
        db.periodizationDao().upsertPresetPack(
            ExercisePresetPackEntity(uuid = "pk-frag-1", name = "核心包", bodyPartFocus = "核心", exerciseUuidsJson = "[]", isWarmupPool = false, isBuiltin = false, updatedAtEpochMs = now),
        )

        val exported = service.exportTemplatesFragment(now)
        val parsed = service.parseTemplatesFragment(exported).getOrThrow()

        db.planDao().deleteAllCustom()
        db.periodizationDao().deleteAllFolders()
        db.periodizationDao().deleteAllSchedules()
        db.periodizationDao().deleteAllPresetPacks()

        val res = service.importTemplatesFragment(parsed, ImportMode.MERGE)
        assertEquals(1, res.foldersUpserted)
        assertEquals(1, res.plansUpserted)
        assertEquals(1, res.periodizationsUpserted)
        assertEquals(1, res.presetPacksUpserted)

        val restoredFolder = db.periodizationDao().findFolderByUuid("f-frag-1")!!
        val restoredPlan = db.planDao().findByUuid("p-frag-1")!!
        assertEquals(restoredFolder.id, restoredPlan.folderId)
        assertNotNull(db.periodizationDao().findScheduleByUuid("sc-frag-1"))
    }

    @Test
    fun `dateRangeCsvAndMarkdown_filtersInclusiveAndSkipsDrafts`() = runTest {
        val db = holder.get()
        val ex = db.exerciseDao().getAll().first()
        val d1 = LocalDate.of(2026, 5, 1).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        val d2 = LocalDate.of(2026, 5, 15).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        val d3 = LocalDate.of(2026, 6, 1).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()

        db.withTransaction {
            listOf("s-may1" to d1, "s-may15" to d2, "s-jun1" to d3).forEach { (uuid, ms) ->
                val sid = db.workoutSessionDao().insertSession(
                    WorkoutSessionEntity(uuid = uuid, title = "训练-$uuid", startedAtEpochMs = ms, finishedAtEpochMs = ms, durationSec = 1800, isDraft = false, updatedAtEpochMs = ms),
                )
                val weid = db.workoutSessionDao().insertWorkoutExercise(
                    WorkoutExerciseEntity(uuid = "we-$uuid", sessionId = sid, exerciseId = ex.id, orderIndex = 0, updatedAtEpochMs = ms),
                )
                db.workoutSessionDao().insertSets(listOf(WorkoutSetEntity(uuid = "ws-$uuid", workoutExerciseId = weid, setIndex = 1, weightKg = 60.0, reps = 10, isDone = true)))
            }
        }

        val start = LocalDate.of(2026, 5, 1)
        val end = LocalDate.of(2026, 5, 31)
        val csv = service.exportDateRangeCsv(start, end, ZoneOffset.UTC)
        assertTrue(csv.startsWith('\uFEFF'))
        assertTrue(csv.contains("s-may1"))
        assertTrue(csv.contains("s-may15"))
        assertFalse(csv.contains("s-jun1"))

        val md = service.exportDateRangeMarkdown(start, end, ZoneOffset.UTC)
        assertTrue(md.contains("# 训练区间摘要（2026-05-01 ~ 2026-05-31）"))
        assertTrue(md.contains("**2** 场"))
        assertTrue(md.contains("60kg×10"))
        assertFalse(md.contains("s-jun1"))
    }
}
