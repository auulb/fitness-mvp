package com.fitness.app.backup.json

import androidx.room.withTransaction
import com.fitness.app.backup.BackupManager
import com.fitness.app.backup.ImportMode
import com.fitness.core.database.DatabaseHolder
import com.fitness.core.database.entity.ExercisePresetPackEntity
import com.fitness.core.database.entity.PeriodizationScheduleEntity
import com.fitness.core.database.entity.TemplateFolderEntity
import com.fitness.core.database.entity.TrainingPlanEntity
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.serialization.json.Json

data class ExercisesFragmentImportResult(
    val customExercisesUpserted: Int,
    val overridesApplied: Int,
)

data class TemplatesFragmentImportResult(
    val foldersUpserted: Int,
    val plansUpserted: Int,
    val periodizationsUpserted: Int,
    val presetPacksUpserted: Int,
)

/**
 * 细粒度数据片段导入/导出服务（复用 v2 序列化结构与 RFC-4180 UTF-8 BOM CSV）。
 * - 单动作历史 CSV（跳过草稿）
 * - 自定义动作 + 置顶备注 JSON 片段（导入/导出）
 * - 个人模板 + 文件夹 + 周期安排 JSON 片段（导入/导出）
 * - 自定义日期区间 CSV + Markdown 摘要（跳过草稿）
 */
@Singleton
class FragmentBackupService @Inject constructor(
    private val databaseHolder: DatabaseHolder,
) {
    private val json = Json {
        prettyPrint = true
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    // ==================== 1. 单动作历史 CSV ====================

    suspend fun exportExerciseHistoryCsv(
        exerciseUuid: String,
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): String {
        val db = databaseHolder.get()
        val exercise = db.exerciseDao().findByUuid(exerciseUuid)
            ?: throw IllegalArgumentException("找不到动作 uuid=$exerciseUuid")
        val sessionDao = db.workoutSessionDao()
        val completedSessions = sessionDao.getAllSessions()
            .filter { !it.isDraft }
            .sortedBy { it.finishedAtEpochMs ?: it.startedAtEpochMs }
        val dateFormatter = DateTimeFormatter.ISO_LOCAL_DATE

        return buildString {
            append('\uFEFF')
            append(BackupManager.CSV_HEADER).append('\n')
            for (s in completedSessions) {
                val dateStr = Instant.ofEpochMilli(s.finishedAtEpochMs ?: s.startedAtEpochMs)
                    .atZone(zoneId)
                    .toLocalDate()
                    .format(dateFormatter)
                val matchingExercises = sessionDao.getExercisesForSession(s.id)
                    .filter { it.exerciseId == exercise.id }
                for (we in matchingExercises) {
                    val sets = sessionDao.getSetsForExercise(we.id).filter { it.isDone }
                    for (ws in sets) {
                        append(
                            formatCsvRow(
                                dateStr = dateStr,
                                sessionUuid = s.uuid,
                                sessionTitle = s.title,
                                exerciseName = exercise.nameZh,
                                measurementType = we.measurementType,
                                set = ws,
                            ),
                        ).append('\n')
                    }
                }
            }
        }
    }

    // ==================== 2. 自定义动作 + 置顶备注 JSON 片段 ====================

    suspend fun exportExercisesFragment(
        exportedAtEpochMs: Long = System.currentTimeMillis(),
    ): String {
        val exerciseDao = databaseHolder.get().exerciseDao()
        val fragment = ExercisesFragmentV1(
            exportedAt = exportedAtEpochMs,
            customExercises = exerciseDao.getCustomExercises().map { it.toBackupV2() },
            exerciseOverrides = exerciseDao.getOverriddenBuiltins().map { it.toOverrideV2() },
        )
        return json.encodeToString(ExercisesFragmentV1.serializer(), fragment)
    }

    fun parseExercisesFragment(rawJson: String): Result<ExercisesFragmentV1> = runCatching {
        if (rawJson.isBlank()) throw IllegalArgumentException("动作片段文件为空")
        val fragment = json.decodeFromString(ExercisesFragmentV1.serializer(), rawJson)
        if (fragment.format != ExercisesFragmentV1.FORMAT_ID) {
            throw IllegalArgumentException("文件格式不匹配：期望 ${ExercisesFragmentV1.FORMAT_ID}，实际 ${fragment.format}")
        }
        if (fragment.customExercises.any { it.uuid.isBlank() || it.nameZh.isBlank() }) {
            throw IllegalArgumentException("自定义动作存在空 uuid 或空名称")
        }
        if (fragment.exerciseOverrides.any { it.uuid.isBlank() }) {
            throw IllegalArgumentException("动作配置存在空 uuid")
        }
        fragment
    }

    suspend fun importExercisesFragment(
        fragment: ExercisesFragmentV1,
        mode: ImportMode = ImportMode.MERGE,
    ): ExercisesFragmentImportResult {
        var customUpserted = 0
        var overridesApplied = 0
        val db = databaseHolder.get()
        db.withTransaction {
            val exerciseDao = db.exerciseDao()
            var nextId = (exerciseDao.maxId()).coerceAtLeast(1000) + 1
            for (item in fragment.customExercises) {
                val existing = exerciseDao.findByUuid(item.uuid)
                if (existing != null && mode == ImportMode.MERGE && existing.updatedAtEpochMs > item.updatedAtEpochMs) {
                    continue
                }
                val id = existing?.id ?: nextId++
                exerciseDao.upsert(item.toEntity(id))
                customUpserted++
            }
            for (ov in fragment.exerciseOverrides) {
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
        }
        return ExercisesFragmentImportResult(
            customExercisesUpserted = customUpserted,
            overridesApplied = overridesApplied,
        )
    }

    // ==================== 3. 个人模板 + 文件夹 + 周期安排 JSON 片段 ====================

    suspend fun exportTemplatesFragment(
        exportedAtEpochMs: Long = System.currentTimeMillis(),
    ): String {
        val db = databaseHolder.get()
        val periodizationDao = db.periodizationDao()
        val folders = periodizationDao.getAllFolders()
        val folderUuidById = folders.associate { it.id to it.uuid }
        val fragment = TemplatesFragmentV1(
            exportedAt = exportedAtEpochMs,
            templateFolders = folders.map { f ->
                BackupTemplateFolder(
                    uuid = f.uuid,
                    name = f.name,
                    colorHex = f.colorHex,
                    sortOrder = f.sortOrder,
                    updatedAtEpochMs = f.updatedAtEpochMs,
                )
            },
            customPlans = db.planDao().getCustomPlans().map { it.toBackupV2(folderUuidById) },
            periodizationSchedules = periodizationDao.getAllSchedules().map { s ->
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
            },
            exercisePresetPacks = periodizationDao.getAllPresetPacks().map { p ->
                BackupExercisePresetPack(
                    uuid = p.uuid,
                    name = p.name,
                    bodyPartFocus = p.bodyPartFocus,
                    exerciseUuidsJson = p.exerciseUuidsJson,
                    isWarmupPool = p.isWarmupPool,
                    isBuiltin = p.isBuiltin,
                    updatedAtEpochMs = p.updatedAtEpochMs,
                )
            },
        )
        return json.encodeToString(TemplatesFragmentV1.serializer(), fragment)
    }

    fun parseTemplatesFragment(rawJson: String): Result<TemplatesFragmentV1> = runCatching {
        if (rawJson.isBlank()) throw IllegalArgumentException("模板片段文件为空")
        val fragment = json.decodeFromString(TemplatesFragmentV1.serializer(), rawJson)
        if (fragment.format != TemplatesFragmentV1.FORMAT_ID) {
            throw IllegalArgumentException("文件格式不匹配：期望 ${TemplatesFragmentV1.FORMAT_ID}，实际 ${fragment.format}")
        }
        if (fragment.templateFolders.any { it.uuid.isBlank() || it.name.isBlank() }) {
            throw IllegalArgumentException("模板文件夹存在空 uuid 或空名称")
        }
        if (fragment.customPlans.any { it.uuid.isBlank() || it.name.isBlank() }) {
            throw IllegalArgumentException("模板/计划存在空 uuid 或空名称")
        }
        if (fragment.periodizationSchedules.any { it.uuid.isBlank() || it.name.isBlank() }) {
            throw IllegalArgumentException("周期安排存在空 uuid 或空名称")
        }
        fragment
    }

    suspend fun importTemplatesFragment(
        fragment: TemplatesFragmentV1,
        mode: ImportMode = ImportMode.MERGE,
    ): TemplatesFragmentImportResult {
        var foldersUpserted = 0
        var plansUpserted = 0
        var periodizationsUpserted = 0
        var presetPacksUpserted = 0

        val db = databaseHolder.get()
        db.withTransaction {
            val periodizationDao = db.periodizationDao()
            val planDao = db.planDao()

            for (folder in fragment.templateFolders) {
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
                foldersUpserted++
            }
            val folderIdByUuid = periodizationDao.getAllFolders().associate { it.uuid to it.id }

            var nextPlanId = (planDao.maxId()).coerceAtLeast(1000) + 1
            for (plan in fragment.customPlans) {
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
                        folderId = plan.folderUuid?.let { folderIdByUuid[it] },
                        colorHex = plan.colorHex,
                        source = plan.source.ifBlank { "TEMPLATE" },
                    ),
                )
                plansUpserted++
            }

            for (sched in fragment.periodizationSchedules) {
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

            for (pack in fragment.exercisePresetPacks) {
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
        }
        return TemplatesFragmentImportResult(
            foldersUpserted = foldersUpserted,
            plansUpserted = plansUpserted,
            periodizationsUpserted = periodizationsUpserted,
            presetPacksUpserted = presetPacksUpserted,
        )
    }

    // ==================== 4. 自定义日期区间 CSV + Markdown 摘要 ====================

    suspend fun exportDateRangeCsv(
        startDate: LocalDate,
        endDate: LocalDate,
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): String {
        require(!endDate.isBefore(startDate)) { "结束日期不能早于开始日期" }
        val startMs = startDate.atStartOfDay(zoneId).toInstant().toEpochMilli()
        val endExclusiveMs = endDate.plusDays(1).atStartOfDay(zoneId).toInstant().toEpochMilli()

        val db = databaseHolder.get()
        val sessionDao = db.workoutSessionDao()
        val nameByExerciseId = db.exerciseDao().getAll().associate { it.id to it.nameZh }
        val dateFormatter = DateTimeFormatter.ISO_LOCAL_DATE

        val sessions = sessionDao.getAllSessions()
            .filter { s ->
                !s.isDraft && (s.finishedAtEpochMs ?: s.startedAtEpochMs).let { it in startMs until endExclusiveMs }
            }
            .sortedBy { it.finishedAtEpochMs ?: it.startedAtEpochMs }

        return buildString {
            append('\uFEFF')
            append(BackupManager.CSV_HEADER).append('\n')
            for (s in sessions) {
                val dateStr = Instant.ofEpochMilli(s.finishedAtEpochMs ?: s.startedAtEpochMs)
                    .atZone(zoneId)
                    .toLocalDate()
                    .format(dateFormatter)
                for (we in sessionDao.getExercisesForSession(s.id)) {
                    val exName = nameByExerciseId[we.exerciseId] ?: "#${we.exerciseId}"
                    for (ws in sessionDao.getSetsForExercise(we.id).filter { it.isDone }) {
                        append(
                            formatCsvRow(
                                dateStr = dateStr,
                                sessionUuid = s.uuid,
                                sessionTitle = s.title,
                                exerciseName = exName,
                                measurementType = we.measurementType,
                                set = ws,
                            ),
                        ).append('\n')
                    }
                }
            }
        }
    }

    suspend fun exportDateRangeMarkdown(
        startDate: LocalDate,
        endDate: LocalDate,
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): String {
        require(!endDate.isBefore(startDate)) { "结束日期不能早于开始日期" }
        val startMs = startDate.atStartOfDay(zoneId).toInstant().toEpochMilli()
        val endExclusiveMs = endDate.plusDays(1).atStartOfDay(zoneId).toInstant().toEpochMilli()

        val db = databaseHolder.get()
        val sessionDao = db.workoutSessionDao()
        val nameByExerciseId = db.exerciseDao().getAll().associate { it.id to it.nameZh }

        val sessions = sessionDao.getAllSessions()
            .filter { s ->
                !s.isDraft && (s.finishedAtEpochMs ?: s.startedAtEpochMs).let { it in startMs until endExclusiveMs }
            }
            .sortedBy { it.finishedAtEpochMs ?: it.startedAtEpochMs }

        val totalMinutes = sessions.sumOf { it.durationSec } / 60
        var totalSets = 0
        var totalVolumeKg = 0.0

        val sessionBlocks = sessions.map { s ->
            val dateStr = Instant.ofEpochMilli(s.finishedAtEpochMs ?: s.startedAtEpochMs)
                .atZone(zoneId)
                .toLocalDate()
                .format(DateTimeFormatter.ISO_LOCAL_DATE)
            val lines = mutableListOf<String>()
            for (we in sessionDao.getExercisesForSession(s.id)) {
                val exName = nameByExerciseId[we.exerciseId] ?: "#${we.exerciseId}"
                val sets = sessionDao.getSetsForExercise(we.id)
                totalSets += sets.count { it.isDone }
                val summarySets = sets.joinToString(" / ") { ws ->
                    val w = ws.weightKg
                    val r = ws.reps
                    if (w != null && r != null && ws.isDone && ws.setType != "WARMUP") {
                        totalVolumeKg += w * r
                    }
                    when {
                        w != null && r != null -> "${formatNumber(w)}kg×$r"
                        r != null -> "${r}次"
                        ws.durationSec != null -> "${ws.durationSec}s"
                        else -> "完成"
                    }
                }
                lines.add("- **$exName**：$summarySets")
            }
            Triple(dateStr, s, lines)
        }

        return buildString {
            appendLine("# 训练区间摘要（$startDate ~ $endDate）")
            appendLine()
            appendLine("- 完成训练：**${sessions.size}** 场")
            appendLine("- 累计时长：**${totalMinutes}** 分钟")
            appendLine("- 已完成组数：**$totalSets** 组")
            appendLine("- 力量容量（粗计）：**${totalVolumeKg.toLong()}** kg")
            appendLine()
            if (sessionBlocks.isEmpty()) {
                appendLine("> 该区间暂无已完成训练记录。")
            } else {
                for ((dateStr, s, lines) in sessionBlocks) {
                    appendLine("## $dateStr · ${s.title}（${s.durationSec / 60} 分钟）")
                    if (s.note.isNotBlank()) {
                        appendLine("> ${s.note}")
                    }
                    if (s.cardioActivity != null) {
                        appendLine("- 有氧：${s.cardioActivity}${s.distanceM?.let { " · ${formatNumber(it / 1000.0)} km" }.orEmpty()}")
                    }
                    lines.forEach { appendLine(it) }
                    appendLine()
                }
            }
        }.trimEnd() + "\n"
    }

    private fun formatCsvRow(
        dateStr: String,
        sessionUuid: String,
        sessionTitle: String,
        exerciseName: String,
        measurementType: String,
        set: com.fitness.core.database.entity.WorkoutSetEntity,
    ): String {
        val cols = listOf(
            dateStr,
            sessionUuid,
            sessionTitle,
            exerciseName,
            measurementType,
            set.setIndex.toString(),
            set.setType,
            set.weightKg?.toString().orEmpty(),
            set.reps?.toString().orEmpty(),
            set.durationSec?.toString().orEmpty(),
            set.distanceM?.toString().orEmpty(),
            set.side,
            set.feel.orEmpty(),
            set.rpe?.toString().orEmpty(),
            set.note,
        )
        return cols.joinToString(",") { BackupManager.escapeCsv(it) }
    }

    private fun formatNumber(value: Double): String =
        if (value % 1.0 == 0.0) value.toLong().toString() else String.format("%.1f", value)
}
