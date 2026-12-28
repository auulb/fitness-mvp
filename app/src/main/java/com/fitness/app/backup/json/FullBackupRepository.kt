package com.fitness.app.backup.json

import androidx.room.withTransaction
import com.fitness.app.backup.BackupManager
import com.fitness.app.backup.BackupPreferences
import com.fitness.app.backup.ButtonSize
import com.fitness.app.backup.FitnessBackupV1
import com.fitness.app.backup.ImportMode
import com.fitness.app.backup.InputColumnOrder
import com.fitness.app.backup.LocalPreferencesStore
import com.fitness.app.backup.RestTimerMode
import com.fitness.core.database.DatabaseHolder
import com.fitness.core.database.entity.BodyMetricEntity
import com.fitness.core.database.entity.CarbCycleTemplateEntity
import com.fitness.core.database.entity.CustomFoodEntity
import com.fitness.core.database.entity.DietEntryEntity
import com.fitness.core.database.entity.ExerciseEntity
import com.fitness.core.database.entity.ExercisePrSnapshotEntity
import com.fitness.core.database.entity.ExercisePresetPackEntity
import com.fitness.core.database.entity.HiitTemplateEntity
import com.fitness.core.database.entity.PeriodizationScheduleEntity
import com.fitness.core.database.entity.SupersetGroupEntity
import com.fitness.core.database.entity.SupersetGroupItemEntity
import com.fitness.core.database.entity.TemplateFolderEntity
import com.fitness.core.database.entity.TrainingMemoEntity
import com.fitness.core.database.entity.TrainingPlanEntity
import com.fitness.core.database.entity.WaterLogEntity
import com.fitness.core.database.entity.WorkoutExerciseEntity
import com.fitness.core.database.entity.WorkoutRecordEntity
import com.fitness.core.database.entity.WorkoutSessionEntity
import com.fitness.core.database.entity.WorkoutSetEntity
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * 升级版全量 JSON 备份/恢复仓库（schemaVersion = 2，向后兼容 v1）。
 *
 * - 通过 [DatabaseHolder] 动态获取当前活跃 DB 实例，确保在 `.db` 整库恢复重开后无陈旧引用；
 * - 覆盖 v0.04a 全部业务表（动作/归档/伤痛/备选/超级组/文件夹/计划/周期/预设包/会话/有氧/组/PR缓存/HIIT/备忘录/身体数据/饮食/饮水/自定义食物/碳循环）与全量非敏感偏好；
 * - 单事务原子写入，失败整体回滚；偏好仅在 DB 事务提交成功后写入；
 * - 解析 `schemaVersion == 1` 时复用既有 [BackupManager.parseAndPreview] 做无损转换。
 */
@Singleton
class FullBackupRepository @Inject constructor(
    private val databaseHolder: DatabaseHolder,
    private val preferencesStore: LocalPreferencesStore,
) {
    private val json = Json {
        prettyPrint = true
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    suspend fun exportJson(
        appVersion: String,
        exportedAtEpochMs: Long = System.currentTimeMillis(),
    ): String {
        val db = databaseHolder.get()
        val exerciseDao = db.exerciseDao()
        val planDao = db.planDao()
        val sessionDao = db.workoutSessionDao()
        val supersetDao = db.supersetDao()
        val periodizationDao = db.periodizationDao()
        val prDao = db.exercisePrDao()
        val toolDao = db.toolDao()
        val bodyDao = db.bodyMetricDao()
        val dietDao = db.dietDao()

        val allExercises = exerciseDao.getAll()
        val exerciseUuidById = allExercises.associate { it.id to it.uuid }
        val allPlans = planDao.getAll()
        val planUuidById = allPlans.associate { it.id to it.uuid }
        val allFolders = periodizationDao.getAllFolders()
        val folderUuidById = allFolders.associate { it.id to it.uuid }

        val customExercises = exerciseDao.getCustomExercises().map { e -> e.toBackupV2() }
        val overrides = exerciseDao.getOverriddenBuiltins().map { e -> e.toOverrideV2() }

        val templateFolders = allFolders.map { f ->
            BackupTemplateFolder(
                uuid = f.uuid,
                name = f.name,
                colorHex = f.colorHex,
                sortOrder = f.sortOrder,
                updatedAtEpochMs = f.updatedAtEpochMs,
            )
        }

        val customPlans = planDao.getCustomPlans().map { p -> p.toBackupV2(folderUuidById) }

        val periodizations = periodizationDao.getAllSchedules().map { s ->
            BackupPeriodizationSchedule(
                uuid = s.uuid,
                name = s.name,
                scheduleType = s.scheduleType,
                cycleLengthDays = s.cycleLengthDays,
                slotsJson = s.slotsJson,
                anchorDateEpochDay = s.anchorDateEpochDay,
                postponeOffsetDays = s.postponeOffsetDays,
                isActive = s.isActive,
                updatedAtEpochMs = s.updatedAtEpochMs,
            )
        }

        val presetPacks = periodizationDao.getAllPresetPacks().map { p ->
            BackupExercisePresetPack(
                uuid = p.uuid,
                name = p.name,
                bodyPartFocus = p.bodyPartFocus,
                exerciseUuidsJson = p.exerciseUuidsJson,
                isWarmupPool = p.isWarmupPool,
                isBuiltin = p.isBuiltin,
                updatedAtEpochMs = p.updatedAtEpochMs,
            )
        }

        val supersetItemsByGroupId = supersetDao.getAllItems().groupBy { it.groupId }
        val supersetGroups = supersetDao.getAllGroups().map { g ->
            BackupSupersetGroup(
                uuid = g.uuid,
                name = g.name,
                note = g.note,
                restSec = g.restSec,
                createdAtEpochMs = g.createdAtEpochMs,
                updatedAtEpochMs = g.updatedAtEpochMs,
                items = supersetItemsByGroupId[g.id].orEmpty().map { item ->
                    BackupSupersetGroupItem(
                        exerciseUuid = item.exerciseUuid,
                        orderIndex = item.orderIndex,
                        defaultSets = item.defaultSets,
                        defaultReps = item.defaultReps,
                        restSec = item.restSec,
                    )
                },
            )
        }

        val sessions = sessionDao.getAllSessions().map { s ->
            val workoutExercises = sessionDao.getExercisesForSession(s.id).map { we ->
                val sets = sessionDao.getSetsForExercise(we.id).map { ws ->
                    com.fitness.app.backup.BackupWorkoutSet(
                        uuid = ws.uuid,
                        setIndex = ws.setIndex,
                        setType = ws.setType,
                        weightKg = ws.weightKg,
                        reps = ws.reps,
                        durationSec = ws.durationSec,
                        distanceM = ws.distanceM,
                        side = ws.side,
                        feel = ws.feel,
                        rpe = ws.rpe,
                        isDone = ws.isDone,
                        note = ws.note,
                        updatedAtEpochMs = ws.updatedAtEpochMs,
                    )
                }
                com.fitness.app.backup.BackupWorkoutExercise(
                    uuid = we.uuid,
                    exerciseUuid = exerciseUuidById[we.exerciseId] ?: "builtin-ex-${we.exerciseId}",
                    orderIndex = we.orderIndex,
                    unit = we.unit,
                    measurementType = we.measurementType,
                    restSec = we.restSec,
                    supersetGroup = we.supersetGroup,
                    note = we.note,
                    updatedAtEpochMs = we.updatedAtEpochMs,
                    sets = sets,
                )
            }
            BackupSessionV2(
                uuid = s.uuid,
                title = s.title,
                planUuid = s.planId?.let { planUuidById[it] },
                dayIndex = s.dayIndex,
                startedAtEpochMs = s.startedAtEpochMs,
                finishedAtEpochMs = s.finishedAtEpochMs,
                durationSec = s.durationSec,
                note = s.note,
                isDraft = s.isDraft,
                sessionType = s.sessionType,
                cardioMode = s.cardioMode,
                cardioActivity = s.cardioActivity,
                distanceM = s.distanceM,
                caloriesKcal = s.caloriesKcal,
                isCalorieEstimate = s.isCalorieEstimate,
                avgHeartRate = s.avgHeartRate,
                updatedAtEpochMs = s.updatedAtEpochMs,
                exercises = workoutExercises,
            )
        }

        val prSnapshots = prDao.getAll().map { pr ->
            BackupExercisePrSnapshot(
                exerciseUuid = pr.exerciseUuid,
                maxWeightKg = pr.maxWeightKg,
                maxWeightSessionUuid = pr.maxWeightSessionUuid,
                maxWeightDateEpochMs = pr.maxWeightDateEpochMs,
                maxVolumeKg = pr.maxVolumeKg,
                maxVolumeSessionUuid = pr.maxVolumeSessionUuid,
                maxVolumeDateEpochMs = pr.maxVolumeDateEpochMs,
                bestE1rmKg = pr.bestE1rmKg,
                bestE1rmSessionUuid = pr.bestE1rmSessionUuid,
                bestE1rmDateEpochMs = pr.bestE1rmDateEpochMs,
                updatedAtEpochMs = pr.updatedAtEpochMs,
            )
        }

        val hiitTemplates = toolDao.getAllHiitTemplates().map { h ->
            BackupHiitTemplate(
                uuid = h.uuid,
                name = h.name,
                warmupSec = h.warmupSec,
                workSec = h.workSec,
                restSec = h.restSec,
                rounds = h.rounds,
                cycles = h.cycles,
                roundRestSec = h.roundRestSec,
                cooldownSec = h.cooldownSec,
                updatedAtEpochMs = h.updatedAtEpochMs,
            )
        }

        val memos = toolDao.getAllMemos().map { m ->
            BackupTrainingMemo(
                uuid = m.uuid,
                title = m.title,
                content = m.content,
                tags = m.tags,
                isPinned = m.isPinned,
                createdAtEpochMs = m.createdAtEpochMs,
                updatedAtEpochMs = m.updatedAtEpochMs,
            )
        }

        val bodyMetrics = bodyDao.getAllAscending().map { b ->
            BackupBodyMetric(
                uuid = b.uuid,
                recordedAtEpochMs = b.recordedAtEpochMs,
                weightKg = b.weightKg,
                targetWeightKg = b.targetWeightKg,
                bodyFatPct = b.bodyFatPct,
                chestCm = b.chestCm,
                waistCm = b.waistCm,
                hipCm = b.hipCm,
                armCm = b.armCm,
                thighCm = b.thighCm,
                note = b.note,
                updatedAtEpochMs = b.updatedAtEpochMs,
            )
        }

        val dietEntries = dietDao.getAllEntries().map { d ->
            BackupDietEntry(
                uuid = d.uuid,
                dateEpochDay = d.dateEpochDay,
                mealType = d.mealType,
                name = d.name,
                proteinG = d.proteinG,
                carbsG = d.carbsG,
                fatG = d.fatG,
                caloriesKcal = d.caloriesKcal,
                note = d.note,
                updatedAtEpochMs = d.updatedAtEpochMs,
            )
        }

        val customFoods = dietDao.getAllCustomFoods().map { f ->
            BackupCustomFood(
                uuid = f.uuid,
                name = f.name,
                servingDesc = f.servingDesc,
                proteinG = f.proteinG,
                carbsG = f.carbsG,
                fatG = f.fatG,
                caloriesKcal = f.caloriesKcal,
                isFavorite = f.isFavorite,
                updatedAtEpochMs = f.updatedAtEpochMs,
            )
        }

        val waterLogs = dietDao.getAllWaterLogs().map { w ->
            BackupWaterLog(
                uuid = w.uuid,
                dateEpochDay = w.dateEpochDay,
                amountMl = w.amountMl,
                loggedAtEpochMs = w.loggedAtEpochMs,
                updatedAtEpochMs = w.updatedAtEpochMs,
            )
        }

        val carbCycleTemplates = dietDao.getAllCarbCycleTemplates().map { c ->
            BackupCarbCycleTemplate(
                uuid = c.uuid,
                name = c.name,
                tier = c.tier,
                proteinG = c.proteinG,
                carbsG = c.carbsG,
                fatG = c.fatG,
                caloriesKcal = c.caloriesKcal,
                isActive = c.isActive,
                updatedAtEpochMs = c.updatedAtEpochMs,
            )
        }

        val workoutRecords = db.workoutRecordDao().getAll().map { r ->
            BackupWorkoutRecord(
                clientUuid = r.clientUuid,
                planSlug = r.planSlug,
                durationSeconds = r.durationSeconds,
                completedSets = r.completedSets,
                volumeKg = r.volumeKg,
                finishedAtEpochMs = r.finishedAtEpochMs,
                uploadedToCloud = r.uploadedToCloud,
                bodyParts = r.bodyParts,
                isSynced = r.isSynced,
                planUuid = r.planId?.let { planUuidById[it] },
                dayIndex = r.dayIndex,
            )
        }

        val backup = FitnessBackupV2(
            schemaVersion = FitnessBackupV2.CURRENT_SCHEMA_VERSION,
            exportedAt = exportedAtEpochMs,
            appVersion = appVersion,
            customExercises = customExercises,
            exerciseOverrides = overrides,
            templateFolders = templateFolders,
            customPlans = customPlans,
            periodizationSchedules = periodizations,
            exercisePresetPacks = presetPacks,
            supersetGroups = supersetGroups,
            sessions = sessions,
            prSnapshots = prSnapshots,
            hiitTemplates = hiitTemplates,
            trainingMemos = memos,
            bodyMetrics = bodyMetrics,
            dietEntries = dietEntries,
            customFoods = customFoods,
            waterLogs = waterLogs,
            carbCycleTemplates = carbCycleTemplates,
            workoutRecords = workoutRecords,
            preferences = BackupPreferencesV2.fromAppPreferences(preferencesStore.readAppPreferences()),
        )
        return json.encodeToString(FitnessBackupV2.serializer(), backup)
    }

    fun parseAndPreview(rawJson: String): Result<Pair<FitnessBackupV2, BackupV2Preview>> = runCatching {
        if (rawJson.isBlank()) {
            throw IllegalArgumentException("备份文件为空")
        }
        val root = json.parseToJsonElement(rawJson).jsonObject
        val schemaVersion = root["schemaVersion"]?.jsonPrimitive?.intOrNull
            ?: throw IllegalArgumentException("备份文件缺少 schemaVersion 字段")

        val backup = when (schemaVersion) {
            FitnessBackupV2.CURRENT_SCHEMA_VERSION -> {
                json.decodeFromString(FitnessBackupV2.serializer(), rawJson).also(::validateBackupV2)
            }
            FitnessBackupV1.CURRENT_SCHEMA_VERSION -> {
                // 复用既有 v1 BackupManager 校验与解析逻辑
                val v1Manager = BackupManager(databaseHolder, preferencesStore)
                val (v1, _) = v1Manager.parseAndPreview(rawJson).getOrThrow()
                upgradeV1ToV2(v1)
            }
            else -> {
                throw IllegalArgumentException(
                    "不支持的备份版本 schemaVersion=$schemaVersion（当前支持 v1 / v2）",
                )
            }
        }

        val preview = BackupV2Preview(
            sourceSchemaVersion = schemaVersion,
            exportedAt = backup.exportedAt,
            appVersion = backup.appVersion,
            sessionCount = backup.sessions.size,
            setCount = backup.sessions.sumOf { s -> s.exercises.sumOf { it.sets.size } },
            customExerciseCount = backup.customExercises.size,
            overrideCount = backup.exerciseOverrides.size,
            supersetCount = backup.supersetGroups.size,
            templateFolderCount = backup.templateFolders.size,
            customPlanCount = backup.customPlans.size,
            periodizationCount = backup.periodizationSchedules.size,
            presetPackCount = backup.exercisePresetPacks.size,
            prSnapshotCount = backup.prSnapshots.size,
            hiitTemplateCount = backup.hiitTemplates.size,
            memoCount = backup.trainingMemos.size,
            bodyMetricCount = backup.bodyMetrics.size,
            dietEntryCount = backup.dietEntries.size,
            customFoodCount = backup.customFoods.size,
            waterLogCount = backup.waterLogs.size,
            carbCycleCount = backup.carbCycleTemplates.size,
        )
        backup to preview
    }

    suspend fun importBackup(
        backup: FitnessBackupV2,
        mode: ImportMode,
        sourceSchemaVersion: Int = backup.schemaVersion,
    ): ImportV2Result {
        var sessionsAdded = 0
        var sessionsUpdated = 0
        var sessionsSkipped = 0
        var setsImported = 0
        var customExercisesUpserted = 0
        var overridesApplied = 0
        var supersetGroupsUpserted = 0
        var templateFoldersUpserted = 0
        var customPlansUpserted = 0
        var periodizationsUpserted = 0
        var presetPacksUpserted = 0
        var prSnapshotsUpserted = 0
        var hiitTemplatesUpserted = 0
        var memosUpserted = 0
        var bodyMetricsUpserted = 0
        var dietEntriesUpserted = 0
        var customFoodsUpserted = 0
        var waterLogsUpserted = 0
        var carbCycleTemplatesUpserted = 0

        val db = databaseHolder.get()
        db.withTransaction {
            val exerciseDao = db.exerciseDao()
            val planDao = db.planDao()
            val sessionDao = db.workoutSessionDao()
            val supersetDao = db.supersetDao()
            val periodizationDao = db.periodizationDao()
            val prDao = db.exercisePrDao()
            val toolDao = db.toolDao()
            val bodyDao = db.bodyMetricDao()
            val dietDao = db.dietDao()
            val recordDao = db.workoutRecordDao()

            if (mode == ImportMode.REPLACE) {
                recordDao.deleteAll()
                prDao.deleteAll()
                sessionDao.deleteAllSessions()
                supersetDao.deleteAllGroups()
                periodizationDao.deleteAllSchedules()
                periodizationDao.deleteAllPresetPacks()
                planDao.deleteAllCustom()
                periodizationDao.deleteAllFolders()
                exerciseDao.deleteAllCustom()
                db.openHelper.writableDatabase.execSQL(
                    """
                    UPDATE exercises SET
                        is_pinned = 0,
                        default_unit = 'KG',
                        barbell_weight_kg = 20.0,
                        pinned_note = '',
                        is_archived = 0,
                        injury_tags = '',
                        alternative_exercise_uuids = '',
                        updated_at = 0
                    WHERE is_custom = 0
                    """.trimIndent(),
                )
                toolDao.deleteAllHiitTemplates()
                toolDao.deleteAllMemos()
                bodyDao.deleteAll()
                dietDao.deleteAllEntries()
                dietDao.deleteAllCustomFoods()
                dietDao.deleteAllWaterLogs()
                dietDao.deleteAllCarbCycleTemplates()
            }

            // 1. 自定义动作
            var nextExerciseId = (exerciseDao.maxId()).coerceAtLeast(1000) + 1
            for (item in backup.customExercises) {
                val existing = exerciseDao.findByUuid(item.uuid)
                if (existing != null && mode == ImportMode.MERGE && existing.updatedAtEpochMs > item.updatedAtEpochMs) {
                    continue
                }
                val id = existing?.id ?: nextExerciseId++
                exerciseDao.upsert(item.toEntity(id))
                customExercisesUpserted++
            }

            // 2. 内置动作个性化覆盖（完整保留归档/伤痛/备选/置顶备注）
            for (ov in backup.exerciseOverrides) {
                val existing = exerciseDao.findByUuid(ov.uuid) ?: continue
                if (mode == ImportMode.MERGE && existing.updatedAtEpochMs > ov.updatedAtEpochMs) continue
                exerciseDao.upsert(
                    existing.copy(
                        isPinned = ov.isPinned,
                        defaultUnit = ov.defaultUnit,
                        restSeconds = ov.restSeconds,
                        barbellWeightKg = ov.barbellWeightKg,
                        pinnedNote = ov.pinnedNote,
                        substitutionIdsJson = ov.substitutionIdsJson,
                        isArchived = ov.isArchived,
                        injuryTags = ov.injuryTags,
                        alternativeExerciseUuids = ov.alternativeExerciseUuids,
                        updatedAtEpochMs = ov.updatedAtEpochMs,
                    ),
                )
                overridesApplied++
            }

            // 3. 模板文件夹（先导入以解析 plan.folderUuid -> folderId）
            for (folder in backup.templateFolders) {
                val existing = periodizationDao.findFolderByUuid(folder.uuid)
                if (existing != null && mode == ImportMode.MERGE && existing.updatedAtEpochMs > folder.updatedAtEpochMs) {
                    continue
                }
                periodizationDao.upsertFolder(
                    TemplateFolderEntity(
                        id = existing?.id ?: 0L,
                        uuid = folder.uuid,
                        name = folder.name,
                        colorHex = folder.colorHex,
                        sortOrder = folder.sortOrder,
                        updatedAtEpochMs = folder.updatedAtEpochMs,
                    ),
                )
                templateFoldersUpserted++
            }
            val folderIdByUuid = periodizationDao.getAllFolders().associate { it.uuid to it.id }

            // 4. 自定义计划 / 模板 / 智能生成计划
            var nextPlanId = (planDao.maxId()).coerceAtLeast(1000) + 1
            for (plan in backup.customPlans) {
                val existing = planDao.findByUuid(plan.uuid)
                if (existing != null && mode == ImportMode.MERGE && existing.updatedAtEpochMs > plan.updatedAtEpochMs) {
                    continue
                }
                val id = existing?.id ?: nextPlanId++
                val resolvedFolderId = plan.folderUuid?.let { folderIdByUuid[it] }
                planDao.upsert(
                    TrainingPlanEntity(
                        id = id,
                        slug = plan.slug.ifBlank { "custom_plan_$id" },
                        name = plan.name,
                        goal = plan.goal,
                        location = plan.location,
                        difficulty = plan.difficulty,
                        durationWeeks = plan.durationWeeks,
                        sessionsPerWeek = plan.sessionsPerWeek,
                        estimatedMinutes = plan.estimatedMinutes,
                        targetAudience = plan.targetAudience,
                        requiredTier = "FREE",
                        daysJson = plan.daysJson,
                        uuid = plan.uuid,
                        isCustom = true,
                        updatedAtEpochMs = plan.updatedAtEpochMs,
                        folderId = resolvedFolderId,
                        colorHex = plan.colorHex,
                        source = plan.source.ifBlank { "TEMPLATE" },
                    ),
                )
                customPlansUpserted++
            }

            // 5. 周期编排
            for (sched in backup.periodizationSchedules) {
                val existing = periodizationDao.findScheduleByUuid(sched.uuid)
                if (existing != null && mode == ImportMode.MERGE && existing.updatedAtEpochMs > sched.updatedAtEpochMs) {
                    continue
                }
                periodizationDao.upsertSchedule(
                    PeriodizationScheduleEntity(
                        id = existing?.id ?: 0L,
                        uuid = sched.uuid,
                        name = sched.name,
                        scheduleType = sched.scheduleType,
                        cycleLengthDays = sched.cycleLengthDays,
                        slotsJson = sched.slotsJson,
                        anchorDateEpochDay = sched.anchorDateEpochDay,
                        postponeOffsetDays = sched.postponeOffsetDays,
                        isActive = sched.isActive,
                        updatedAtEpochMs = sched.updatedAtEpochMs,
                    ),
                )
                periodizationsUpserted++
            }

            // 6. 动作预设包
            for (pack in backup.exercisePresetPacks) {
                val existing = periodizationDao.findPresetPackByUuid(pack.uuid)
                if (existing != null && mode == ImportMode.MERGE && existing.updatedAtEpochMs > pack.updatedAtEpochMs) {
                    continue
                }
                periodizationDao.upsertPresetPack(
                    ExercisePresetPackEntity(
                        id = existing?.id ?: 0L,
                        uuid = pack.uuid,
                        name = pack.name,
                        bodyPartFocus = pack.bodyPartFocus,
                        exerciseUuidsJson = pack.exerciseUuidsJson,
                        isWarmupPool = pack.isWarmupPool,
                        isBuiltin = pack.isBuiltin,
                        updatedAtEpochMs = pack.updatedAtEpochMs,
                    ),
                )
                presetPacksUpserted++
            }

            // 7. 固定超级组及成员
            for (group in backup.supersetGroups) {
                val existing = supersetDao.findGroupByUuid(group.uuid)
                if (existing != null && mode == ImportMode.MERGE && existing.updatedAtEpochMs > group.updatedAtEpochMs) {
                    continue
                }
                supersetDao.saveGroupWithItems(
                    group = SupersetGroupEntity(
                        id = existing?.id ?: 0L,
                        uuid = group.uuid,
                        name = group.name,
                        note = group.note,
                        restSec = group.restSec,
                        createdAtEpochMs = group.createdAtEpochMs,
                        updatedAtEpochMs = group.updatedAtEpochMs,
                    ),
                    items = group.items.map { item ->
                        SupersetGroupItemEntity(
                            groupId = existing?.id ?: 0L,
                            exerciseUuid = item.exerciseUuid,
                            orderIndex = item.orderIndex,
                            defaultSets = item.defaultSets,
                            defaultReps = item.defaultReps,
                            restSec = item.restSec,
                        )
                    },
                )
                supersetGroupsUpserted++
            }

            val exerciseIdByUuid = exerciseDao.getAll().associate { it.uuid to it.id }
            val planIdByUuid = planDao.getAll().associate { it.uuid to it.id }

            // 8. 训练会话 + 动作实例 + 组明细
            for (session in backup.sessions) {
                val existing = sessionDao.findSessionByUuid(session.uuid)
                if (existing != null) {
                    if (mode == ImportMode.MERGE && existing.updatedAtEpochMs >= session.updatedAtEpochMs) {
                        sessionsSkipped++
                        continue
                    }
                    sessionDao.deleteSessionByUuid(session.uuid)
                    sessionsUpdated++
                } else {
                    sessionsAdded++
                }

                if (session.isDraft) {
                    sessionDao.deleteAllDrafts()
                }

                val sessionId = sessionDao.insertSession(
                    WorkoutSessionEntity(
                        uuid = session.uuid,
                        title = session.title,
                        planId = session.planUuid?.let { planIdByUuid[it] },
                        dayIndex = session.dayIndex,
                        startedAtEpochMs = session.startedAtEpochMs,
                        finishedAtEpochMs = session.finishedAtEpochMs,
                        durationSec = session.durationSec,
                        note = session.note,
                        isDraft = session.isDraft,
                        updatedAtEpochMs = session.updatedAtEpochMs,
                        sessionType = session.sessionType,
                        cardioMode = session.cardioMode,
                        cardioActivity = session.cardioActivity,
                        distanceM = session.distanceM,
                        caloriesKcal = session.caloriesKcal,
                        isCalorieEstimate = session.isCalorieEstimate,
                        avgHeartRate = session.avgHeartRate,
                    ),
                )

                for (we in session.exercises) {
                    val resolvedExerciseId = exerciseIdByUuid[we.exerciseUuid]
                        ?: throw IllegalArgumentException("找不到动作 uuid=${we.exerciseUuid}，已整体回滚")
                    val weId = sessionDao.insertWorkoutExercise(
                        WorkoutExerciseEntity(
                            uuid = we.uuid,
                            sessionId = sessionId,
                            exerciseId = resolvedExerciseId,
                            orderIndex = we.orderIndex,
                            unit = we.unit,
                            measurementType = we.measurementType,
                            restSec = we.restSec,
                            supersetGroup = we.supersetGroup,
                            note = we.note,
                            updatedAtEpochMs = we.updatedAtEpochMs,
                        ),
                    )
                    val setEntities = we.sets.map { ws ->
                        WorkoutSetEntity(
                            uuid = ws.uuid,
                            workoutExerciseId = weId,
                            setIndex = ws.setIndex,
                            setType = ws.setType,
                            weightKg = ws.weightKg,
                            reps = ws.reps,
                            durationSec = ws.durationSec,
                            distanceM = ws.distanceM,
                            side = ws.side,
                            feel = ws.feel,
                            rpe = ws.rpe,
                            isDone = ws.isDone,
                            note = ws.note,
                            updatedAtEpochMs = ws.updatedAtEpochMs,
                        )
                    }
                    if (setEntities.isNotEmpty()) {
                        sessionDao.insertSets(setEntities)
                        setsImported += setEntities.size
                    }
                }
            }

            // 9. PR 快照
            for (pr in backup.prSnapshots) {
                val resolvedExerciseId = exerciseIdByUuid[pr.exerciseUuid] ?: continue
                val existing = prDao.findByExerciseUuid(pr.exerciseUuid)
                if (existing != null && mode == ImportMode.MERGE && existing.updatedAtEpochMs > pr.updatedAtEpochMs) {
                    continue
                }
                prDao.upsert(
                    ExercisePrSnapshotEntity(
                        exerciseUuid = pr.exerciseUuid,
                        exerciseId = resolvedExerciseId,
                        maxWeightKg = pr.maxWeightKg,
                        maxWeightSessionUuid = pr.maxWeightSessionUuid,
                        maxWeightDateEpochMs = pr.maxWeightDateEpochMs,
                        maxVolumeKg = pr.maxVolumeKg,
                        maxVolumeSessionUuid = pr.maxVolumeSessionUuid,
                        maxVolumeDateEpochMs = pr.maxVolumeDateEpochMs,
                        bestE1rmKg = pr.bestE1rmKg,
                        bestE1rmSessionUuid = pr.bestE1rmSessionUuid,
                        bestE1rmDateEpochMs = pr.bestE1rmDateEpochMs,
                        updatedAtEpochMs = pr.updatedAtEpochMs,
                    ),
                )
                prSnapshotsUpserted++
            }

            // 10. HIIT 模板
            for (h in backup.hiitTemplates) {
                val existing = toolDao.findHiitTemplateByUuid(h.uuid)
                if (existing != null && mode == ImportMode.MERGE && existing.updatedAtEpochMs > h.updatedAtEpochMs) {
                    continue
                }
                toolDao.upsertHiitTemplate(
                    HiitTemplateEntity(
                        id = existing?.id ?: 0L,
                        uuid = h.uuid,
                        name = h.name,
                        warmupSec = h.warmupSec,
                        workSec = h.workSec,
                        restSec = h.restSec,
                        rounds = h.rounds,
                        cycles = h.cycles,
                        roundRestSec = h.roundRestSec,
                        cooldownSec = h.cooldownSec,
                        updatedAtEpochMs = h.updatedAtEpochMs,
                    ),
                )
                hiitTemplatesUpserted++
            }

            // 11. 训练备忘录
            for (m in backup.trainingMemos) {
                val existing = toolDao.findMemoByUuid(m.uuid)
                if (existing != null && mode == ImportMode.MERGE && existing.updatedAtEpochMs > m.updatedAtEpochMs) {
                    continue
                }
                toolDao.upsertMemo(
                    TrainingMemoEntity(
                        id = existing?.id ?: 0L,
                        uuid = m.uuid,
                        title = m.title,
                        content = m.content,
                        tags = m.tags,
                        isPinned = m.isPinned,
                        createdAtEpochMs = m.createdAtEpochMs,
                        updatedAtEpochMs = m.updatedAtEpochMs,
                    ),
                )
                memosUpserted++
            }

            // 12. 身体数据
            for (b in backup.bodyMetrics) {
                val existing = bodyDao.findByUuid(b.uuid)
                if (existing != null && mode == ImportMode.MERGE && existing.updatedAtEpochMs > b.updatedAtEpochMs) {
                    continue
                }
                bodyDao.upsert(
                    BodyMetricEntity(
                        id = existing?.id ?: 0L,
                        uuid = b.uuid,
                        recordedAtEpochMs = b.recordedAtEpochMs,
                        weightKg = b.weightKg,
                        targetWeightKg = b.targetWeightKg,
                        bodyFatPct = b.bodyFatPct,
                        chestCm = b.chestCm,
                        waistCm = b.waistCm,
                        hipCm = b.hipCm,
                        armCm = b.armCm,
                        thighCm = b.thighCm,
                        note = b.note,
                        updatedAtEpochMs = b.updatedAtEpochMs,
                    ),
                )
                bodyMetricsUpserted++
            }

            // 13. 饮食条目 / 自定义食物 / 饮水 / 碳循环模板（一次性建索引避免 N+1）
            val existingDietByUuid = dietDao.getAllEntries().associateBy { it.uuid }
            for (d in backup.dietEntries) {
                val existing = existingDietByUuid[d.uuid]
                if (existing != null && mode == ImportMode.MERGE && existing.updatedAtEpochMs > d.updatedAtEpochMs) {
                    continue
                }
                dietDao.upsertEntry(
                    DietEntryEntity(
                        id = existing?.id ?: 0L,
                        uuid = d.uuid,
                        dateEpochDay = d.dateEpochDay,
                        mealType = d.mealType,
                        name = d.name,
                        proteinG = d.proteinG,
                        carbsG = d.carbsG,
                        fatG = d.fatG,
                        caloriesKcal = d.caloriesKcal,
                        note = d.note,
                        updatedAtEpochMs = d.updatedAtEpochMs,
                    ),
                )
                dietEntriesUpserted++
            }

            val existingFoodsByUuid = dietDao.getAllCustomFoods().associateBy { it.uuid }
            for (f in backup.customFoods) {
                val existing = existingFoodsByUuid[f.uuid]
                if (existing != null && mode == ImportMode.MERGE && existing.updatedAtEpochMs > f.updatedAtEpochMs) {
                    continue
                }
                dietDao.upsertCustomFood(
                    CustomFoodEntity(
                        id = existing?.id ?: 0L,
                        uuid = f.uuid,
                        name = f.name,
                        servingDesc = f.servingDesc,
                        proteinG = f.proteinG,
                        carbsG = f.carbsG,
                        fatG = f.fatG,
                        caloriesKcal = f.caloriesKcal,
                        isFavorite = f.isFavorite,
                        updatedAtEpochMs = f.updatedAtEpochMs,
                    ),
                )
                customFoodsUpserted++
            }

            val existingWaterByUuid = dietDao.getAllWaterLogs().associateBy { it.uuid }
            for (w in backup.waterLogs) {
                val existing = existingWaterByUuid[w.uuid]
                if (existing != null && mode == ImportMode.MERGE && existing.updatedAtEpochMs > w.updatedAtEpochMs) {
                    continue
                }
                dietDao.upsertWaterLog(
                    WaterLogEntity(
                        id = existing?.id ?: 0L,
                        uuid = w.uuid,
                        dateEpochDay = w.dateEpochDay,
                        amountMl = w.amountMl,
                        loggedAtEpochMs = w.loggedAtEpochMs,
                        updatedAtEpochMs = w.updatedAtEpochMs,
                    ),
                )
                waterLogsUpserted++
            }

            val existingCarbByUuid = dietDao.getAllCarbCycleTemplates().associateBy { it.uuid }
            for (c in backup.carbCycleTemplates) {
                val existing = existingCarbByUuid[c.uuid]
                if (existing != null && mode == ImportMode.MERGE && existing.updatedAtEpochMs > c.updatedAtEpochMs) {
                    continue
                }
                dietDao.upsertCarbCycleTemplate(
                    CarbCycleTemplateEntity(
                        id = existing?.id ?: 0L,
                        uuid = c.uuid,
                        name = c.name,
                        tier = c.tier,
                        proteinG = c.proteinG,
                        carbsG = c.carbsG,
                        fatG = c.fatG,
                        caloriesKcal = c.caloriesKcal,
                        isActive = c.isActive,
                        updatedAtEpochMs = c.updatedAtEpochMs,
                    ),
                )
                carbCycleTemplatesUpserted++
            }

            // 14. 兼容旧版打卡完成页记录（workout_records，schema v2 可选默认空列表）
            if (backup.workoutRecords.isNotEmpty()) {
                val recordsToInsert = backup.workoutRecords.map { r ->
                    WorkoutRecordEntity(
                        clientUuid = r.clientUuid,
                        planSlug = r.planSlug,
                        durationSeconds = r.durationSeconds,
                        completedSets = r.completedSets,
                        volumeKg = r.volumeKg,
                        finishedAtEpochMs = r.finishedAtEpochMs,
                        uploadedToCloud = r.uploadedToCloud,
                        bodyParts = r.bodyParts,
                        isSynced = r.isSynced,
                        planId = r.planUuid?.let { planIdByUuid[it] },
                        dayIndex = r.dayIndex,
                    )
                }
                recordDao.insertAllIgnore(recordsToInsert)
            }
        }

        // 仅在事务提交成功后写入偏好；v1 备份仅覆盖其原有的 6 项字段以保留 v2 新设置
        if (sourceSchemaVersion == FitnessBackupV1.CURRENT_SCHEMA_VERSION) {
            val p = backup.preferences
            preferencesStore.write(
                BackupPreferences(
                    hideAnimations = p.hideAnimations,
                    keepScreenOn = p.keepScreenOn,
                    vibrateOnButton = p.vibrateOnButton,
                    inputColumnOrder = p.inputColumnOrder,
                    buttonSize = p.buttonSize,
                    restTimerMode = p.restTimerMode,
                ),
            )
        } else {
            preferencesStore.writeAppPreferences(backup.preferences.toAppPreferences())
        }

        return ImportV2Result(
            sourceSchemaVersion = sourceSchemaVersion,
            sessionsAdded = sessionsAdded,
            sessionsUpdated = sessionsUpdated,
            sessionsSkipped = sessionsSkipped,
            setsImported = setsImported,
            customExercisesUpserted = customExercisesUpserted,
            overridesApplied = overridesApplied,
            supersetGroupsUpserted = supersetGroupsUpserted,
            templateFoldersUpserted = templateFoldersUpserted,
            customPlansUpserted = customPlansUpserted,
            periodizationsUpserted = periodizationsUpserted,
            presetPacksUpserted = presetPacksUpserted,
            prSnapshotsUpserted = prSnapshotsUpserted,
            hiitTemplatesUpserted = hiitTemplatesUpserted,
            memosUpserted = memosUpserted,
            bodyMetricsUpserted = bodyMetricsUpserted,
            dietEntriesUpserted = dietEntriesUpserted,
            customFoodsUpserted = customFoodsUpserted,
            waterLogsUpserted = waterLogsUpserted,
            carbCycleTemplatesUpserted = carbCycleTemplatesUpserted,
        )
    }

    private fun upgradeV1ToV2(v1: FitnessBackupV1): FitnessBackupV2 {
        val currentPrefs = BackupPreferencesV2.fromAppPreferences(preferencesStore.readAppPreferences())
        return FitnessBackupV2(
            schemaVersion = FitnessBackupV2.CURRENT_SCHEMA_VERSION,
            exportedAt = v1.exportedAt,
            appVersion = v1.appVersion,
            customExercises = v1.customExercises.map { BackupExerciseV2.fromV1(it) },
            exerciseOverrides = v1.exerciseOverrides.map { BackupExerciseOverrideV2.fromV1(it) },
            customPlans = v1.customPlans.map { BackupPlanV2.fromV1(it) },
            sessions = v1.sessions.map { BackupSessionV2.fromV1(it) },
            preferences = currentPrefs.copy(
                hideAnimations = v1.preferences.hideAnimations,
                keepScreenOn = v1.preferences.keepScreenOn,
                vibrateOnButton = v1.preferences.vibrateOnButton,
                inputColumnOrder = InputColumnOrder.fromNameOrDefault(v1.preferences.inputColumnOrder).name,
                buttonSize = ButtonSize.fromNameOrDefault(v1.preferences.buttonSize).name,
                restTimerMode = RestTimerMode.fromNameOrDefault(v1.preferences.restTimerMode).name,
            ),
        )
    }

    private fun validateBackupV2(backup: FitnessBackupV2) {
        if (backup.customExercises.any { it.uuid.isBlank() || it.nameZh.isBlank() }) {
            throw IllegalArgumentException("自定义动作存在空 uuid 或空名称")
        }
        if (backup.exerciseOverrides.any { it.uuid.isBlank() }) {
            throw IllegalArgumentException("动作个性化配置存在空 uuid")
        }
        if (backup.templateFolders.any { it.uuid.isBlank() || it.name.isBlank() }) {
            throw IllegalArgumentException("模板文件夹存在空 uuid 或空名称")
        }
        if (backup.customPlans.any { it.uuid.isBlank() || it.name.isBlank() }) {
            throw IllegalArgumentException("自定义计划存在空 uuid 或空名称")
        }
        if (backup.periodizationSchedules.any { it.uuid.isBlank() || it.name.isBlank() }) {
            throw IllegalArgumentException("周期编排存在空 uuid 或空名称")
        }
        if (backup.exercisePresetPacks.any { it.uuid.isBlank() || it.name.isBlank() }) {
            throw IllegalArgumentException("动作预设包存在空 uuid 或空名称")
        }
        if (backup.supersetGroups.any { it.uuid.isBlank() || it.name.isBlank() }) {
            throw IllegalArgumentException("固定超级组存在空 uuid 或空名称")
        }
        for (session in backup.sessions) {
            if (session.uuid.isBlank()) throw IllegalArgumentException("训练记录存在空 uuid")
            for (we in session.exercises) {
                if (we.uuid.isBlank() || we.exerciseUuid.isBlank()) {
                    throw IllegalArgumentException("训练动作实例存在空 uuid")
                }
                if (we.sets.any { it.uuid.isBlank() }) {
                    throw IllegalArgumentException("训练组记录存在空 uuid")
                }
            }
        }
        if (backup.hiitTemplates.any { it.uuid.isBlank() || it.name.isBlank() }) {
            throw IllegalArgumentException("HIIT 模板存在空 uuid 或空名称")
        }
        if (backup.trainingMemos.any { it.uuid.isBlank() }) {
            throw IllegalArgumentException("训练备忘录存在空 uuid")
        }
        if (backup.bodyMetrics.any { it.uuid.isBlank() }) {
            throw IllegalArgumentException("身体数据存在空 uuid")
        }
        if (backup.dietEntries.any { it.uuid.isBlank() }) {
            throw IllegalArgumentException("饮食记录存在空 uuid")
        }
        if (backup.customFoods.any { it.uuid.isBlank() || it.name.isBlank() }) {
            throw IllegalArgumentException("自定义食物存在空 uuid 或空名称")
        }
        if (backup.waterLogs.any { it.uuid.isBlank() }) {
            throw IllegalArgumentException("饮水记录存在空 uuid")
        }
        if (backup.carbCycleTemplates.any { it.uuid.isBlank() || it.name.isBlank() }) {
            throw IllegalArgumentException("碳循环模板存在空 uuid 或空名称")
        }
        if (backup.workoutRecords.any { it.clientUuid.isBlank() }) {
            throw IllegalArgumentException("旧版打卡记录存在空 clientUuid")
        }
    }
}

internal fun ExerciseEntity.toBackupV2(): BackupExerciseV2 = BackupExerciseV2(
    uuid = uuid,
    slug = slug,
    nameZh = nameZh,
    bodyPart = bodyPart,
    equipment = equipment,
    difficulty = difficulty,
    measurementType = measurementType,
    defaultSets = defaultSets,
    defaultReps = defaultReps,
    restSeconds = restSeconds,
    defaultUnit = defaultUnit,
    barbellWeightKg = barbellWeightKg,
    isPinned = isPinned,
    pinnedNote = pinnedNote,
    breathingTip = breathingTip,
    stepsJson = stepsJson,
    mistakesJson = mistakesJson,
    secondaryMusclesJson = secondaryMusclesJson,
    substitutionIdsJson = substitutionIdsJson,
    isArchived = isArchived,
    injuryTags = injuryTags,
    alternativeExerciseUuids = alternativeExerciseUuids,
    updatedAtEpochMs = updatedAtEpochMs,
)

internal fun ExerciseEntity.toOverrideV2(): BackupExerciseOverrideV2 = BackupExerciseOverrideV2(
    uuid = uuid,
    isPinned = isPinned,
    defaultUnit = defaultUnit,
    restSeconds = restSeconds,
    barbellWeightKg = barbellWeightKg,
    pinnedNote = pinnedNote,
    substitutionIdsJson = substitutionIdsJson,
    isArchived = isArchived,
    injuryTags = injuryTags,
    alternativeExerciseUuids = alternativeExerciseUuids,
    updatedAtEpochMs = updatedAtEpochMs,
)

internal fun BackupExerciseV2.toEntity(id: Int): ExerciseEntity = ExerciseEntity(
    id = id,
    slug = slug.ifBlank { "custom_$id" },
    nameZh = nameZh,
    bodyPart = bodyPart,
    equipment = equipment,
    difficulty = difficulty,
    isFree = true,
    defaultSets = defaultSets,
    defaultReps = defaultReps,
    restSeconds = restSeconds,
    stepsJson = stepsJson,
    mistakesJson = mistakesJson,
    breathingTip = breathingTip,
    lottieAsset = "",
    thumbnailAsset = "",
    substitutionIdsJson = substitutionIdsJson,
    secondaryMusclesJson = secondaryMusclesJson,
    uuid = uuid,
    measurementType = measurementType,
    isCustom = true,
    isPinned = isPinned,
    defaultUnit = defaultUnit,
    barbellWeightKg = barbellWeightKg,
    pinnedNote = pinnedNote,
    updatedAtEpochMs = updatedAtEpochMs,
    isArchived = isArchived,
    injuryTags = injuryTags,
    alternativeExerciseUuids = alternativeExerciseUuids,
)

internal fun TrainingPlanEntity.toBackupV2(folderUuidById: Map<Long, String>): BackupPlanV2 = BackupPlanV2(
    uuid = uuid,
    slug = slug,
    name = name,
    goal = goal,
    location = location,
    difficulty = difficulty,
    durationWeeks = durationWeeks,
    sessionsPerWeek = sessionsPerWeek,
    estimatedMinutes = estimatedMinutes,
    targetAudience = targetAudience,
    daysJson = daysJson,
    folderUuid = folderId?.let { folderUuidById[it] },
    colorHex = colorHex,
    source = source,
    updatedAtEpochMs = updatedAtEpochMs,
)
