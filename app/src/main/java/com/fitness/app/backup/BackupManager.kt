package com.fitness.app.backup

import androidx.room.withTransaction
import com.fitness.core.database.DatabaseHolder
import com.fitness.core.database.entity.ExerciseEntity
import com.fitness.core.database.entity.TrainingPlanEntity
import com.fitness.core.database.entity.WorkoutExerciseEntity
import com.fitness.core.database.entity.WorkoutSessionEntity
import com.fitness.core.database.entity.WorkoutSetEntity
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.serialization.json.Json

/**
 * 纯本地 JSON v1 全量备份/恢复 与 CSV（UTF-8 BOM）逐组流水导出引擎。
 * - 所有写入都在单个 Room 事务内完成，异常自动回滚，绝不留半导入脏数据；
 * - 导入前强制通过 [parseAndPreview] 校验 schemaVersion 与必填 uuid。
 */
@Singleton
class BackupManager @Inject constructor(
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
        val database = databaseHolder.get()
        val exerciseDao = database.exerciseDao()
        val planDao = database.planDao()
        val sessionDao = database.workoutSessionDao()

        val allExercises = exerciseDao.getAll()
        val exerciseUuidById = allExercises.associate { it.id to it.uuid }
        val allPlans = planDao.getAll()
        val planUuidById = allPlans.associate { it.id to it.uuid }

        val customExercises = exerciseDao.getCustomExercises().map { e ->
            BackupExercise(
                uuid = e.uuid,
                slug = e.slug,
                nameZh = e.nameZh,
                bodyPart = e.bodyPart,
                equipment = e.equipment,
                difficulty = e.difficulty,
                measurementType = e.measurementType,
                defaultSets = e.defaultSets,
                defaultReps = e.defaultReps,
                restSeconds = e.restSeconds,
                defaultUnit = e.defaultUnit,
                barbellWeightKg = e.barbellWeightKg,
                isPinned = e.isPinned,
                pinnedNote = e.pinnedNote,
                breathingTip = e.breathingTip,
                stepsJson = e.stepsJson,
                mistakesJson = e.mistakesJson,
                secondaryMusclesJson = e.secondaryMusclesJson,
                substitutionIdsJson = e.substitutionIdsJson,
                updatedAtEpochMs = e.updatedAtEpochMs,
            )
        }

        val overrides = exerciseDao.getOverriddenBuiltins().map { e ->
            BackupExerciseOverride(
                uuid = e.uuid,
                isPinned = e.isPinned,
                defaultUnit = e.defaultUnit,
                restSeconds = e.restSeconds,
                barbellWeightKg = e.barbellWeightKg,
                pinnedNote = e.pinnedNote,
                substitutionIdsJson = e.substitutionIdsJson,
                updatedAtEpochMs = e.updatedAtEpochMs,
            )
        }

        val customPlans = planDao.getCustomPlans().map { p ->
            BackupPlan(
                uuid = p.uuid,
                slug = p.slug,
                name = p.name,
                goal = p.goal,
                location = p.location,
                difficulty = p.difficulty,
                durationWeeks = p.durationWeeks,
                sessionsPerWeek = p.sessionsPerWeek,
                estimatedMinutes = p.estimatedMinutes,
                targetAudience = p.targetAudience,
                daysJson = p.daysJson,
                updatedAtEpochMs = p.updatedAtEpochMs,
            )
        }

        val sessions = sessionDao.getAllSessions().map { s ->
            val exercises = sessionDao.getExercisesForSession(s.id).map { we ->
                val sets = sessionDao.getSetsForExercise(we.id).map { ws ->
                    BackupWorkoutSet(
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
                BackupWorkoutExercise(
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
            BackupSession(
                uuid = s.uuid,
                title = s.title,
                planUuid = s.planId?.let { planUuidById[it] },
                dayIndex = s.dayIndex,
                startedAtEpochMs = s.startedAtEpochMs,
                finishedAtEpochMs = s.finishedAtEpochMs,
                durationSec = s.durationSec,
                note = s.note,
                isDraft = s.isDraft,
                updatedAtEpochMs = s.updatedAtEpochMs,
                exercises = exercises,
            )
        }

        val backup = FitnessBackupV1(
            schemaVersion = FitnessBackupV1.CURRENT_SCHEMA_VERSION,
            exportedAt = exportedAtEpochMs,
            appVersion = appVersion,
            customExercises = customExercises,
            exerciseOverrides = overrides,
            customPlans = customPlans,
            sessions = sessions,
            preferences = preferencesStore.read(),
        )
        return json.encodeToString(FitnessBackupV1.serializer(), backup)
    }

    fun parseAndPreview(rawJson: String): Result<Pair<FitnessBackupV1, BackupPreview>> = runCatching {
        if (rawJson.isBlank()) {
            throw IllegalArgumentException("备份文件为空")
        }
        val backup = json.decodeFromString(FitnessBackupV1.serializer(), rawJson)
        if (backup.schemaVersion != FitnessBackupV1.CURRENT_SCHEMA_VERSION) {
            throw IllegalArgumentException(
                "不支持的备份版本 schemaVersion=${backup.schemaVersion}（当前仅支持 ${FitnessBackupV1.CURRENT_SCHEMA_VERSION}）",
            )
        }
        validateUuids(backup)
        val totalSets = backup.sessions.sumOf { s -> s.exercises.sumOf { it.sets.size } }
        val preview = BackupPreview(
            schemaVersion = backup.schemaVersion,
            exportedAt = backup.exportedAt,
            appVersion = backup.appVersion,
            sessionCount = backup.sessions.size,
            setCount = totalSets,
            customExerciseCount = backup.customExercises.size,
            overrideCount = backup.exerciseOverrides.size,
            customPlanCount = backup.customPlans.size,
        )
        backup to preview
    }

    private fun validateUuids(backup: FitnessBackupV1) {
        if (backup.customExercises.any { it.uuid.isBlank() || it.nameZh.isBlank() }) {
            throw IllegalArgumentException("自定义动作存在空 uuid 或空名称")
        }
        if (backup.exerciseOverrides.any { it.uuid.isBlank() }) {
            throw IllegalArgumentException("动作个性化配置存在空 uuid")
        }
        if (backup.customPlans.any { it.uuid.isBlank() || it.name.isBlank() }) {
            throw IllegalArgumentException("自定义计划存在空 uuid 或空名称")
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
    }

    suspend fun importBackup(backup: FitnessBackupV1, mode: ImportMode): ImportResult {
        var sessionsAdded = 0
        var sessionsUpdated = 0
        var sessionsSkipped = 0
        var customExercisesUpserted = 0
        var overridesApplied = 0
        var customPlansUpserted = 0
        var setsImported = 0

        val database = databaseHolder.get()
        database.withTransaction {
            val exerciseDao = database.exerciseDao()
            val planDao = database.planDao()
            val sessionDao = database.workoutSessionDao()

            if (mode == ImportMode.REPLACE) {
                sessionDao.deleteAllSessions()
                planDao.deleteAllCustom()
                exerciseDao.deleteAllCustom()
                exerciseDao.resetBuiltinOverrides()
            }

            // 1. 导入自定义动作
            var nextExerciseId = (exerciseDao.maxId()).coerceAtLeast(1000) + 1
            for (item in backup.customExercises) {
                val existing = exerciseDao.findByUuid(item.uuid)
                if (existing != null && mode == ImportMode.MERGE && existing.updatedAtEpochMs > item.updatedAtEpochMs) {
                    continue
                }
                val id = existing?.id ?: nextExerciseId++
                exerciseDao.upsert(
                    ExerciseEntity(
                        id = id,
                        slug = item.slug.ifBlank { "custom_$id" },
                        nameZh = item.nameZh,
                        bodyPart = item.bodyPart,
                        equipment = item.equipment,
                        difficulty = item.difficulty,
                        isFree = true,
                        defaultSets = item.defaultSets,
                        defaultReps = item.defaultReps,
                        restSeconds = item.restSeconds,
                        stepsJson = item.stepsJson,
                        mistakesJson = item.mistakesJson,
                        breathingTip = item.breathingTip,
                        lottieAsset = "",
                        thumbnailAsset = "",
                        substitutionIdsJson = item.substitutionIdsJson,
                        secondaryMusclesJson = item.secondaryMusclesJson,
                        uuid = item.uuid,
                        measurementType = item.measurementType,
                        isCustom = true,
                        isPinned = item.isPinned,
                        defaultUnit = item.defaultUnit,
                        barbellWeightKg = item.barbellWeightKg,
                        pinnedNote = item.pinnedNote,
                        updatedAtEpochMs = item.updatedAtEpochMs,
                    ),
                )
                customExercisesUpserted++
            }

            // 2. 合并内置动作个性化覆盖（置顶/备注/默认单位/默认休息/杆重/备选）
            for (ov in backup.exerciseOverrides) {
                val existing = exerciseDao.findByUuid(ov.uuid) ?: continue
                if (mode == ImportMode.MERGE && existing.updatedAtEpochMs > ov.updatedAtEpochMs) continue
                exerciseDao.applyOverride(
                    uuid = ov.uuid,
                    isPinned = ov.isPinned,
                    defaultUnit = ov.defaultUnit,
                    restSeconds = ov.restSeconds,
                    barbellWeightKg = ov.barbellWeightKg,
                    pinnedNote = ov.pinnedNote,
                    substitutionIdsJson = ov.substitutionIdsJson,
                    updatedAt = ov.updatedAtEpochMs,
                )
                overridesApplied++
            }

            // 3. 导入自定义计划
            var nextPlanId = (planDao.maxId()).coerceAtLeast(1000) + 1
            for (plan in backup.customPlans) {
                val existing = planDao.findByUuid(plan.uuid)
                if (existing != null && mode == ImportMode.MERGE && existing.updatedAtEpochMs > plan.updatedAtEpochMs) {
                    continue
                }
                val id = existing?.id ?: nextPlanId++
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
                    ),
                )
                customPlansUpserted++
            }

            val exerciseIdByUuid = exerciseDao.getAll().associate { it.uuid to it.id }
            val planIdByUuid = planDao.getAll().associate { it.uuid to it.id }

            // 4. 导入训练会话 + 动作实例 + 逐组明细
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

                // 若导入含草稿，保持单草稿约束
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
        }

        // 事务成功提交后再写入偏好设置，避免失败污染
        preferencesStore.write(backup.preferences)

        return ImportResult(
            sessionsAdded = sessionsAdded,
            sessionsUpdated = sessionsUpdated,
            sessionsSkipped = sessionsSkipped,
            customExercisesUpserted = customExercisesUpserted,
            overridesApplied = overridesApplied,
            customPlansUpserted = customPlansUpserted,
            setsImported = setsImported,
        )
    }

    /**
     * 导出 CSV 逐组流水（UTF-8 with BOM，Excel 打开中文无乱码，跳过草稿）。
     */
    suspend fun exportCsv(
        range: CsvRange,
        nowEpochMs: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): String {
        val sinceMs = when (range) {
            CsvRange.ALL -> Long.MIN_VALUE
            CsvRange.LAST_30_DAYS -> nowEpochMs - 30L * 24L * 60L * 60L * 1000L
            CsvRange.THIS_YEAR -> LocalDate.now(zoneId).withDayOfYear(1)
                .atStartOfDay(zoneId).toInstant().toEpochMilli()
        }

        val database = databaseHolder.get()
        val sessionDao = database.workoutSessionDao()
        val exerciseDao = database.exerciseDao()
        val nameByExerciseId = exerciseDao.getAll().associate { it.id to it.nameZh }
        val sessions = sessionDao.getCompletedSessionsSince(sinceMs)
        val dateFormatter = DateTimeFormatter.ISO_LOCAL_DATE

        return buildString {
            append('\uFEFF') // UTF-8 BOM for Excel Chinese compatibility
            append(CSV_HEADER).append('\n')
            for (s in sessions) {
                val dateStr = Instant.ofEpochMilli(s.finishedAtEpochMs ?: s.startedAtEpochMs)
                    .atZone(zoneId)
                    .toLocalDate()
                    .format(dateFormatter)
                val exercises = sessionDao.getExercisesForSession(s.id)
                for (we in exercises) {
                    val exName = nameByExerciseId[we.exerciseId] ?: "#${we.exerciseId}"
                    val sets = sessionDao.getSetsForExercise(we.id)
                    for (ws in sets) {
                        val cols = listOf(
                            dateStr,
                            s.uuid,
                            s.title,
                            exName,
                            we.measurementType,
                            ws.setIndex.toString(),
                            ws.setType,
                            ws.weightKg?.toString().orEmpty(),
                            ws.reps?.toString().orEmpty(),
                            ws.durationSec?.toString().orEmpty(),
                            ws.distanceM?.toString().orEmpty(),
                            ws.side,
                            ws.feel.orEmpty(),
                            ws.rpe?.toString().orEmpty(),
                            ws.note,
                        )
                        append(cols.joinToString(",") { escapeCsv(it) }).append('\n')
                    }
                }
            }
        }
    }

    companion object {
        const val CSV_HEADER =
            "date,session_uuid,session_title,exercise_name,measurement_type,set_index,set_type,weight_kg,reps,duration_sec,distance_m,side,feel,rpe,note"

        fun escapeCsv(value: String): String {
            if (value.isEmpty()) return ""
            val needsQuotes = value.any { it == ',' || it == '"' || it == '\n' || it == '\r' }
            return if (needsQuotes) "\"${value.replace("\"", "\"\"")}\"" else value
        }
    }
}
