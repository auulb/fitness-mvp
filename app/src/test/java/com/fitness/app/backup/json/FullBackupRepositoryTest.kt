package com.fitness.app.backup.json

import android.content.Context
import androidx.room.Room
import androidx.room.withTransaction
import androidx.test.core.app.ApplicationProvider
import com.fitness.app.backup.BackupManager
import com.fitness.app.backup.BackupPreferences
import com.fitness.app.backup.ButtonSize
import com.fitness.app.backup.ImportMode
import com.fitness.app.backup.InjuryTag
import com.fitness.app.backup.InputColumnOrder
import com.fitness.app.backup.LocalPreferencesStore
import com.fitness.app.backup.PrefillMode
import com.fitness.app.backup.RestTimerMode
import com.fitness.app.backup.RestVolumeLevel
import com.fitness.app.backup.WeekStartDay
import com.fitness.core.database.DatabaseHolder
import com.fitness.core.database.FitnessDatabase
import com.fitness.core.database.MIGRATION_1_2
import com.fitness.core.database.MIGRATION_2_3
import com.fitness.core.database.MIGRATION_3_4
import com.fitness.core.database.MIGRATION_4_5
import com.fitness.core.database.entity.BodyMetricEntity
import com.fitness.core.database.entity.CarbCycleTemplateEntity
import com.fitness.core.database.entity.CustomFoodEntity
import com.fitness.core.database.entity.DietEntryEntity
import com.fitness.core.database.entity.ExerciseEntity
import com.fitness.core.database.entity.ExercisePrSnapshotEntity
import com.fitness.core.database.entity.ExercisePresetPackEntity
import com.fitness.core.database.entity.HiitTemplateEntity
import com.fitness.core.database.entity.MeasurementType
import com.fitness.core.database.entity.PeriodizationScheduleEntity
import com.fitness.core.database.entity.SetFeel
import com.fitness.core.database.entity.SetSide
import com.fitness.core.database.entity.SetType
import com.fitness.core.database.entity.SupersetGroupEntity
import com.fitness.core.database.entity.SupersetGroupItemEntity
import com.fitness.core.database.entity.TemplateFolderEntity
import com.fitness.core.database.entity.TrainingMemoEntity
import com.fitness.core.database.entity.TrainingPlanEntity
import com.fitness.core.database.entity.WaterLogEntity
import com.fitness.core.database.entity.WorkoutExerciseEntity
import com.fitness.core.database.entity.WorkoutSessionEntity
import com.fitness.core.database.entity.WorkoutSetEntity
import com.fitness.core.database.seed.ExerciseSeedCallback
import com.fitness.core.database.seed.PlanSeedCallback
import com.fitness.core.ui.theme.ThemeMode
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
class FullBackupRepositoryTest {

    private lateinit var context: Context
    private lateinit var holder: DatabaseHolder
    private lateinit var prefs: LocalPreferencesStore
    private lateinit var repository: FullBackupRepository

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences("fitness_local_prefs", Context.MODE_PRIVATE).edit().clear().commit()
        holder = DatabaseHolder(
            context = context,
            databaseName = "test_full_backup_${System.nanoTime()}.db",
            builderFactory = {
                Room.inMemoryDatabaseBuilder(context, FitnessDatabase::class.java)
                    .addCallback(ExerciseSeedCallback(context))
                    .addCallback(PlanSeedCallback(context))
                    .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5)
                    .allowMainThreadQueries()
                    .build()
            },
        )
        prefs = LocalPreferencesStore(context)
        repository = FullBackupRepository(holder, prefs)
    }

    @After
    fun tearDown() {
        holder.close()
    }

    @Test
    fun `v2FullRoundTrip_preservesAllTablesAndPreferences`() = runTest {
        val db = holder.get()
        val now = 1_735_000_000_000L

        // 内置动作个性化覆盖（含 v5 新增字段）
        val builtinEx = db.exerciseDao().getAll().first()
        db.exerciseDao().upsert(
            builtinEx.copy(
                isPinned = true,
                pinnedNote = "椅背调到 3 档",
                defaultUnit = "LBS",
                barbellWeightKg = 15.0,
                isArchived = false,
                injuryTags = "SHOULDER",
                alternativeExerciseUuids = "custom-ex-v2-1",
                updatedAtEpochMs = now,
            ),
        )

        // 自定义动作（含 v5 字段）
        val customEx = ExerciseEntity(
            id = 1001,
            slug = "custom_v2_press",
            nameZh = "器械上斜推胸",
            bodyPart = "胸",
            equipment = "器械",
            difficulty = 2,
            isFree = true,
            defaultSets = 4,
            defaultReps = 8,
            restSeconds = 120,
            stepsJson = "[\"收肩胛\"]",
            mistakesJson = "[]",
            breathingTip = "推起呼气",
            lottieAsset = "",
            thumbnailAsset = "",
            substitutionIdsJson = "[]",
            uuid = "custom-ex-v2-1",
            measurementType = MeasurementType.STRENGTH.name,
            isCustom = true,
            isPinned = true,
            defaultUnit = "KG",
            barbellWeightKg = 20.0,
            pinnedNote = "把手最低格",
            updatedAtEpochMs = now,
            isArchived = true,
            injuryTags = "SHOULDER,LOWER_BACK",
            alternativeExerciseUuids = builtinEx.uuid,
        )
        db.exerciseDao().upsert(customEx)

        // 模板文件夹 + 自定义计划（带 folderId/colorHex/source）
        val folderId = db.periodizationDao().upsertFolder(
            TemplateFolderEntity(uuid = "folder-1", name = "三分化", colorHex = "#FF5722", sortOrder = 1, updatedAtEpochMs = now),
        )
        val customPlanId = 1001
        db.planDao().upsert(
            TrainingPlanEntity(
                id = customPlanId,
                slug = "my_ppl",
                name = "我的推拉腿",
                goal = "增肌",
                location = "健身房",
                difficulty = "中级",
                durationWeeks = 8,
                sessionsPerWeek = 6,
                estimatedMinutes = 60,
                targetAudience = "进阶",
                requiredTier = "FREE",
                daysJson = "[]",
                uuid = "plan-v2-1",
                isCustom = true,
                updatedAtEpochMs = now,
                folderId = folderId,
                colorHex = "#4CAF50",
                source = "TEMPLATE",
            ),
        )

        // 周期编排 + 动作预设包
        db.periodizationDao().upsertSchedule(
            PeriodizationScheduleEntity(
                uuid = "sched-1",
                name = "4天滚动",
                scheduleType = "ROLLING",
                cycleLengthDays = 4,
                slotsJson = "[{\"slot\":0,\"label\":\"推\"}]",
                anchorDateEpochDay = 20000L,
                postponeOffsetDays = 2,
                isActive = true,
                updatedAtEpochMs = now,
            ),
        )
        db.periodizationDao().upsertPresetPack(
            ExercisePresetPackEntity(
                uuid = "pack-1",
                name = "肩袖热身池",
                bodyPartFocus = "肩",
                exerciseUuidsJson = "[\"${builtinEx.uuid}\"]",
                isWarmupPool = true,
                isBuiltin = false,
                updatedAtEpochMs = now,
            ),
        )

        // 固定超级组 + 成员
        db.supersetDao().saveGroupWithItems(
            SupersetGroupEntity(uuid = "ss-1", name = "二头三头超级组", note = "少歇", restSec = 60, createdAtEpochMs = now, updatedAtEpochMs = now),
            listOf(
                SupersetGroupItemEntity(groupId = 0, exerciseUuid = builtinEx.uuid, orderIndex = 0, defaultSets = 3, defaultReps = 12, restSec = 0),
                SupersetGroupItemEntity(groupId = 0, exerciseUuid = customEx.uuid, orderIndex = 1, defaultSets = 3, defaultReps = 10, restSec = 60),
            ),
        )

        // 训练会话（含 Cardio 扩展字段 + FAILURE 组）
        db.withTransaction {
            val sid = db.workoutSessionDao().insertSession(
                WorkoutSessionEntity(
                    uuid = "sess-v2-1",
                    title = "综合训练",
                    planId = customPlanId,
                    dayIndex = 1,
                    startedAtEpochMs = now - 3600_000L,
                    finishedAtEpochMs = now,
                    durationSec = 3600,
                    note = "状态极佳",
                    isDraft = false,
                    updatedAtEpochMs = now,
                    sessionType = "CARDIO",
                    cardioMode = "INTERVAL",
                    cardioActivity = "跑步机",
                    distanceM = 5200.0,
                    caloriesKcal = 410,
                    isCalorieEstimate = true,
                    avgHeartRate = 152,
                ),
            )
            val weid = db.workoutSessionDao().insertWorkoutExercise(
                WorkoutExerciseEntity(
                    uuid = "we-v2-1",
                    sessionId = sid,
                    exerciseId = customEx.id,
                    orderIndex = 0,
                    unit = "KG",
                    measurementType = MeasurementType.STRENGTH.name,
                    restSec = 90,
                    supersetGroup = 1,
                    note = "组间拉伸",
                    updatedAtEpochMs = now,
                ),
            )
            db.workoutSessionDao().insertSets(
                listOf(
                    WorkoutSetEntity(
                        uuid = "ws-v2-1",
                        workoutExerciseId = weid,
                        setIndex = 1,
                        setType = SetType.FAILURE.name,
                        weightKg = 60.0,
                        reps = 15,
                        side = SetSide.LEFT.name,
                        feel = SetFeel.HARD.name,
                        rpe = 9.5,
                        isDone = true,
                        note = "力竭",
                        updatedAtEpochMs = now,
                    ),
                ),
            )
        }

        // PR 快照 + HIIT + 备忘录 + 身体数据 + 饮食全套
        db.exercisePrDao().upsert(
            ExercisePrSnapshotEntity(
                exerciseUuid = customEx.uuid,
                exerciseId = customEx.id,
                maxWeightKg = 60.0,
                maxWeightSessionUuid = "sess-v2-1",
                maxWeightDateEpochMs = now,
                maxVolumeKg = 900.0,
                maxVolumeSessionUuid = "sess-v2-1",
                maxVolumeDateEpochMs = now,
                bestE1rmKg = 90.0,
                bestE1rmSessionUuid = "sess-v2-1",
                bestE1rmDateEpochMs = now,
                updatedAtEpochMs = now,
            ),
        )
        db.toolDao().upsertHiitTemplate(
            HiitTemplateEntity(uuid = "hiit-1", name = "Tabata", warmupSec = 20, workSec = 20, restSec = 10, rounds = 8, cycles = 2, roundRestSec = 60, cooldownSec = 30, updatedAtEpochMs = now),
        )
        db.toolDao().upsertMemo(
            TrainingMemoEntity(uuid = "memo-1", title = "中周期复盘", content = "深蹲膝盖稳", tags = "复盘,深蹲", isPinned = true, createdAtEpochMs = now, updatedAtEpochMs = now),
        )
        db.bodyMetricDao().upsert(
            BodyMetricEntity(uuid = "bm-1", recordedAtEpochMs = now, weightKg = 72.5, targetWeightKg = 70.0, bodyFatPct = 14.2, waistCm = 80.0, note = "晨重", updatedAtEpochMs = now),
        )
        db.dietDao().upsertEntry(
            DietEntryEntity(uuid = "diet-1", dateEpochDay = 20000L, mealType = "DINNER", name = "鸡胸糙米", proteinG = 45.0, carbsG = 60.0, fatG = 8.0, caloriesKcal = 492, note = "少油", updatedAtEpochMs = now),
        )
        db.dietDao().upsertCustomFood(
            CustomFoodEntity(uuid = "food-1", name = "希腊酸奶", servingDesc = "150g", proteinG = 15.0, carbsG = 6.0, fatG = 0.5, caloriesKcal = 89, isFavorite = true, updatedAtEpochMs = now),
        )
        db.dietDao().upsertWaterLog(
            WaterLogEntity(uuid = "water-1", dateEpochDay = 20000L, amountMl = 500, loggedAtEpochMs = now, updatedAtEpochMs = now),
        )
        db.dietDao().upsertCarbCycleTemplate(
            CarbCycleTemplateEntity(uuid = "carb-1", name = "高碳日", tier = "HIGH", proteinG = 160.0, carbsG = 320.0, fatG = 50.0, caloriesKcal = 2370, isActive = true, updatedAtEpochMs = now),
        )

        // 全量偏好
        prefs.update {
            it.copy(
                themeMode = ThemeMode.OLED_BLACK,
                buttonSize = ButtonSize.XLARGE,
                bigTextMode = true,
                hideImages = true,
                inputColumnOrder = InputColumnOrder.REPS_KG,
                prefillMode = PrefillMode.DIRECT_VALUE,
                copySetNotes = true,
                weekStartDay = WeekStartDay.SUNDAY,
                restTimerMode = RestTimerMode.STOPWATCH,
                restVolumeLevel = RestVolumeLevel.LOUD,
                bodyMetricsEnabled = true,
                dietEnabled = true,
                injuryTags = setOf(InjuryTag.SHOULDER, InjuryTag.KNEE),
                backupReminderDays = 30,
                backupReminderWorkouts = 10,
                lastBackupEpochMs = now,
                workoutsSinceBackup = 2,
            )
        }

        // 导出 JSON v2 并解析预览
        val exported = repository.exportJson(appVersion = "0.04a", exportedAtEpochMs = now)
        val (parsed, preview) = repository.parseAndPreview(exported).getOrThrow()
        assertEquals(2, preview.sourceSchemaVersion)
        assertEquals(1, preview.customExerciseCount)
        assertEquals(1, preview.overrideCount)
        assertEquals(1, preview.templateFolderCount)
        assertEquals(1, preview.customPlanCount)
        assertEquals(1, preview.periodizationCount)
        assertEquals(1, preview.presetPackCount)
        assertEquals(1, preview.supersetCount)
        assertEquals(1, preview.sessionCount)
        assertEquals(1, preview.setCount)
        assertEquals(1, preview.prSnapshotCount)
        assertEquals(1, preview.hiitTemplateCount)
        assertEquals(1, preview.memoCount)
        assertEquals(1, preview.bodyMetricCount)
        assertEquals(1, preview.dietEntryCount)
        assertEquals(1, preview.customFoodCount)
        assertEquals(1, preview.waterLogCount)
        assertEquals(1, preview.carbCycleCount)

        // 清空本地偏好后执行 REPLACE 恢复
        prefs.writeAppPreferences(prefs.readAppPreferences().copy(themeMode = ThemeMode.LIGHT, dietEnabled = false))
        val replaceRes = repository.importBackup(parsed, ImportMode.REPLACE)
        assertEquals(1, replaceRes.sessionsAdded)
        assertEquals(1, replaceRes.supersetGroupsUpserted)
        assertEquals(1, replaceRes.bodyMetricsUpserted)
        assertEquals(1, replaceRes.dietEntriesUpserted)
        assertEquals(1, replaceRes.carbCycleTemplatesUpserted)

        // 验证全部表和字段恢复无损
        val restoredBuiltin = db.exerciseDao().findByUuid(builtinEx.uuid)!!
        assertEquals("SHOULDER", restoredBuiltin.injuryTags)
        assertEquals("椅背调到 3 档", restoredBuiltin.pinnedNote)
        val restoredCustom = db.exerciseDao().findByUuid("custom-ex-v2-1")!!
        assertTrue(restoredCustom.isArchived)
        assertEquals("SHOULDER,LOWER_BACK", restoredCustom.injuryTags)

        val restoredFolder = db.periodizationDao().findFolderByUuid("folder-1")!!
        val restoredPlan = db.planDao().findByUuid("plan-v2-1")!!
        assertEquals(restoredFolder.id, restoredPlan.folderId)
        assertEquals("#4CAF50", restoredPlan.colorHex)
        assertEquals("TEMPLATE", restoredPlan.source)

        assertEquals(2, db.periodizationDao().findScheduleByUuid("sched-1")!!.postponeOffsetDays)
        assertTrue(db.periodizationDao().findPresetPackByUuid("pack-1")!!.isWarmupPool)
        val restoredSs = db.supersetDao().findGroupByUuid("ss-1")!!
        assertEquals(2, db.supersetDao().getItemsForGroup(restoredSs.id).size)

        val restoredSession = db.workoutSessionDao().findSessionByUuid("sess-v2-1")!!
        assertEquals("CARDIO", restoredSession.sessionType)
        assertEquals("INTERVAL", restoredSession.cardioMode)
        assertEquals(152, restoredSession.avgHeartRate)
        assertTrue(restoredSession.isCalorieEstimate)
        val restoredWe = db.workoutSessionDao().getExercisesForSession(restoredSession.id).first()
        val restoredSet = db.workoutSessionDao().getSetsForExercise(restoredWe.id).first()
        assertEquals(SetType.FAILURE.name, restoredSet.setType)
        assertEquals(SetSide.LEFT.name, restoredSet.side)
        assertEquals(SetFeel.HARD.name, restoredSet.feel)
        assertEquals(9.5, restoredSet.rpe!!, 0.001)

        assertNotNull(db.exercisePrDao().findByExerciseUuid("custom-ex-v2-1"))
        assertEquals(2, db.toolDao().findHiitTemplateByUuid("hiit-1")!!.cycles)
        assertTrue(db.toolDao().findMemoByUuid("memo-1")!!.isPinned)
        assertEquals(72.5, db.bodyMetricDao().findByUuid("bm-1")!!.weightKg!!, 0.001)
        assertEquals(1, db.dietDao().getAllEntries().size)
        assertEquals(1, db.dietDao().getAllCustomFoods().size)
        assertEquals(500, db.dietDao().getAllWaterLogs().first().amountMl)
        assertTrue(db.dietDao().getAllCarbCycleTemplates().first().isActive)

        val restoredPrefs = prefs.readAppPreferences()
        assertEquals(ThemeMode.OLED_BLACK, restoredPrefs.themeMode)
        assertEquals(30, restoredPrefs.backupReminderDays)
        assertEquals(10, restoredPrefs.backupReminderWorkouts)
        assertEquals(setOf(InjuryTag.SHOULDER, InjuryTag.KNEE), restoredPrefs.injuryTags)
        assertTrue(restoredPrefs.dietEnabled)
    }

    @Test
    fun `mergeIdempotency_andReplaceRollbackOnBrokenReference`() = runTest {
        val db = holder.get()
        val ex = db.exerciseDao().getAll().first()
        val now = 1_735_000_000_000L

        db.withTransaction {
            val sid = db.workoutSessionDao().insertSession(
                WorkoutSessionEntity(uuid = "sess-m1", title = "原标题", startedAtEpochMs = now, finishedAtEpochMs = now, isDraft = false, updatedAtEpochMs = now),
            )
            val weid = db.workoutSessionDao().insertWorkoutExercise(
                WorkoutExerciseEntity(uuid = "we-m1", sessionId = sid, exerciseId = ex.id, orderIndex = 0, updatedAtEpochMs = now),
            )
            db.workoutSessionDao().insertSets(listOf(WorkoutSetEntity(uuid = "ws-m1", workoutExerciseId = weid, setIndex = 1, weightKg = 80.0, reps = 8, isDone = true)))
        }

        val exported = repository.exportJson("0.04a", now)
        val (parsed, _) = repository.parseAndPreview(exported).getOrThrow()

        // 幂等 MERGE：重复导入同一份备份跳过
        val firstMerge = repository.importBackup(parsed, ImportMode.MERGE)
        assertEquals(1, firstMerge.sessionsSkipped)
        assertEquals(0, firstMerge.sessionsAdded)

        // 损坏引用在 REPLACE 模式下触发单事务回滚，旧数据必须完好无损
        val broken = parsed.copy(
            sessions = listOf(
                parsed.sessions.first().copy(
                    uuid = "sess-broken",
                    exercises = listOf(parsed.sessions.first().exercises.first().copy(uuid = "we-broken", exerciseUuid = "nonexistent-ex")),
                ),
            ),
        )
        val attempt = runCatching { repository.importBackup(broken, ImportMode.REPLACE) }
        assertTrue(attempt.isFailure)
        assertNotNull(db.workoutSessionDao().findSessionByUuid("sess-m1"))
        assertNull(db.workoutSessionDao().findSessionByUuid("sess-broken"))
    }

    @Test
    fun `legacyV1Json_importsBackwardCompatiblyAndPreservesV2Prefs`() = runTest {
        val db = holder.get()
        val ex = db.exerciseDao().getAll().first()
        val now = 1_735_000_000_000L

        db.withTransaction {
            val sid = db.workoutSessionDao().insertSession(
                WorkoutSessionEntity(uuid = "sess-v1", title = "旧版训练", startedAtEpochMs = now, finishedAtEpochMs = now, isDraft = false, updatedAtEpochMs = now),
            )
            val weid = db.workoutSessionDao().insertWorkoutExercise(
                WorkoutExerciseEntity(uuid = "we-v1", sessionId = sid, exerciseId = ex.id, orderIndex = 0, updatedAtEpochMs = now),
            )
            db.workoutSessionDao().insertSets(listOf(WorkoutSetEntity(uuid = "ws-v1", workoutExerciseId = weid, setIndex = 1, weightKg = 50.0, reps = 10, isDone = true)))
        }

        prefs.write(BackupPreferences(hideAnimations = true, buttonSize = "LARGE"))
        val v1Json = BackupManager(holder, prefs).exportJson(appVersion = "0.04", exportedAtEpochMs = now)
        assertTrue(v1Json.contains("\"schemaVersion\": 1"))

        // 模拟用户已有 v2 专属偏好，清空旧会话后用 v1 JSON 恢复
        db.workoutSessionDao().deleteAllSessions()
        prefs.update {
            it.copy(
                themeMode = ThemeMode.OLED_BLACK,
                dietEnabled = true,
                hideAnimations = false,
                buttonSize = ButtonSize.STANDARD,
            )
        }

        val (upgraded, preview) = repository.parseAndPreview(v1Json).getOrThrow()
        assertEquals(1, preview.sourceSchemaVersion)
        assertEquals(1, preview.sessionCount)
        assertEquals(1, preview.setCount)

        val result = repository.importBackup(upgraded, ImportMode.MERGE, sourceSchemaVersion = preview.sourceSchemaVersion)
        assertEquals(1, result.sessionsAdded)
        assertEquals("旧版训练", db.workoutSessionDao().findSessionByUuid("sess-v1")!!.title)

        // v1 的 6 项字段已应用，而 v2 新增字段保留原状
        val afterPrefs = prefs.readAppPreferences()
        assertTrue(afterPrefs.hideAnimations)
        assertEquals(ButtonSize.LARGE, afterPrefs.buttonSize)
        assertEquals(ThemeMode.OLED_BLACK, afterPrefs.themeMode)
        assertTrue(afterPrefs.dietEnabled)
    }

    @Test
    fun `unsupportedSchemaVersion_isRejected`() = runTest {
        val badJson = """{"schemaVersion": 99, "exportedAt": 0, "appVersion": "9.9"}"""
        val result = repository.parseAndPreview(badJson)
        assertTrue(result.isFailure)
        assertFalse(result.exceptionOrNull()?.message.isNullOrBlank())
    }

    @Test
    fun `workoutRecords_roundTripPreservesLegacyCompletionRecords`() = runTest {
        val db = holder.get()
        db.workoutRecordDao().insert(
            com.fitness.core.database.entity.WorkoutRecordEntity(
                clientUuid = "legacy-rec-1",
                planSlug = "full_body",
                durationSeconds = 1800,
                completedSets = 12,
                volumeKg = 3200.0,
                finishedAtEpochMs = 1_735_000_000_000L,
                bodyParts = "胸,背",
            ),
        )

        val exported = repository.exportJson(appVersion = "0.04a", exportedAtEpochMs = 1_735_000_100_000L)
        db.workoutRecordDao().deleteAll()
        assertEquals(0, db.workoutRecordDao().count())

        val (backup, _) = repository.parseAndPreview(exported).getOrThrow()
        assertEquals(1, backup.workoutRecords.size)
        repository.importBackup(backup, ImportMode.REPLACE)
        val restored = db.workoutRecordDao().findByClientUuid("legacy-rec-1")
        assertNotNull(restored)
        assertEquals(3200.0, restored!!.volumeKg, 1e-4)
        assertEquals("胸,背", restored.bodyParts)
    }
}
