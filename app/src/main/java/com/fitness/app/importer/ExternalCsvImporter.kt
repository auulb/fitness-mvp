package com.fitness.app.importer

import androidx.room.withTransaction
import com.fitness.core.database.DatabaseHolder
import com.fitness.core.database.entity.ExerciseEntity
import com.fitness.core.database.entity.MeasurementType
import com.fitness.core.database.entity.WorkoutExerciseEntity
import com.fitness.core.database.entity.WorkoutSessionEntity
import com.fitness.core.database.entity.WorkoutSetEntity
import com.fitness.core.pr.PrSnapshotService
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.time.ZoneId
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 外部 CSV 导入引擎（Hevy / Strong / 训记 / 本机导出 CSV）：
 * - 自动识别表头并归一化为 [ExternalSessionDraft]
 * - 生成确定性 sessionUuid 实现幂等去重（重复导入 0 重复记录）
 * - 支持未匹配动作手动映射至已有动作或一键新建自定义动作（`is_custom = true`）
 * - 单事务写入并在提交后触发 [PrSnapshotService.recomputeAll] 重建 PR 快照
 */
@Singleton
class ExternalCsvImporter @Inject constructor(
    private val databaseHolder: DatabaseHolder,
    private val prSnapshotService: PrSnapshotService,
) {
    suspend fun preview(
        rawCsv: String,
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): Result<ExternalCsvPreview> = runCatching {
        val db = databaseHolder.get()
        val parsed = CsvAdapterRegistry.parseAuto(rawCsv, zoneId).getOrThrow()
        val allExercises = db.exerciseDao().getAll()
        val existingSessionUuids = db.workoutSessionDao()
            .getAllSessions()
            .map { it.uuid }
            .toSet()

        val sessions = buildSessionDrafts(parsed.source, parsed.rows, existingSessionUuids)

        val matched = linkedMapOf<String, String>()
        val unmatched = linkedSetOf<String>()
        val seenNames = linkedSetOf<String>()
        for (row in parsed.rows) {
            val rawName = row.exerciseName.trim()
            if (rawName.isEmpty() || !seenNames.add(rawName)) continue
            val hit = matchExercise(rawName, allExercises)
            if (hit != null) {
                matched[rawName] = hit.uuid
            } else {
                unmatched.add(rawName)
            }
        }

        val startRange = sessions.minOfOrNull { it.startedAtEpochMs }
        val endRange = sessions.maxOfOrNull { it.finishedAtEpochMs }

        ExternalCsvPreview(
            source = parsed.source,
            totalRows = parsed.rows.size,
            distinctSessions = sessions.size,
            dateRangeStartEpochMs = startRange,
            dateRangeEndEpochMs = endRange,
            duplicateSessionCount = sessions.count { it.isDuplicate },
            matchedExercises = matched,
            unmatchedExercises = unmatched.toList(),
            sessions = sessions,
        )
    }

    /**
     * 执行单事务导入：
     * - [resolutions] 可指定外部动作名对应的 [ExerciseResolution.MapExisting] 或 [ExerciseResolution.CreateCustom]
     * - 若 [autoCreateUnmatched] 为 true，未在 [matchedExercises] 与 [resolutions] 中出现的动作将自动创建为自定义动作
     * - 导入完成后触发 [PrSnapshotService.recomputeAll]
     */
    suspend fun import(
        preview: ExternalCsvPreview,
        resolutions: Map<String, ExerciseResolution> = emptyMap(),
        autoCreateUnmatched: Boolean = true,
        nowEpochMs: Long = System.currentTimeMillis(),
    ): ExternalCsvImportResult {
        var sessionsImported = 0
        var sessionsSkipped = 0
        var exercisesCreated = 0
        var workoutExercisesInserted = 0
        var setsInserted = 0

        val database = databaseHolder.get()
        database.withTransaction {
            val exerciseDao = database.exerciseDao()
            val sessionDao = database.workoutSessionDao()
            val existingExercises = exerciseDao.getAll().toMutableList()
            val exerciseByUuid = existingExercises.associateBy { it.uuid }.toMutableMap()
            var nextExerciseId = (exerciseDao.maxId()).coerceAtLeast(1000) + 1

            // 解析每个外部动作名 -> ExerciseEntity
            val resolvedEntityByExternalName = mutableMapOf<String, ExerciseEntity>()
            val allExternalNames = preview.sessions
                .flatMap { s -> s.exercises.map { it.exerciseName.trim() } }
                .distinct()

            for (externalName in allExternalNames) {
                val explicit = resolutions[externalName]
                val entity = when (explicit) {
                    is ExerciseResolution.MapExisting -> {
                        exerciseByUuid[explicit.exerciseUuid]
                            ?: throw IllegalArgumentException("映射目标动作不存在：uuid=${explicit.exerciseUuid}")
                    }
                    is ExerciseResolution.CreateCustom -> {
                        val created = createCustomExerciseEntity(
                            id = nextExerciseId++,
                            nameZh = explicit.nameZh.ifBlank { externalName },
                            bodyPart = explicit.bodyPart.ifBlank { "其他" },
                            equipment = explicit.equipment.ifBlank { "其他" },
                            measurementType = explicit.measurementType,
                            nowEpochMs = nowEpochMs,
                        )
                        exerciseDao.upsert(created)
                        exerciseByUuid[created.uuid] = created
                        existingExercises.add(created)
                        exercisesCreated++
                        created
                    }
                    null -> {
                        val matchedUuid = preview.matchedExercises[externalName]
                        val matched = matchedUuid?.let { exerciseByUuid[it] }
                        if (matched != null) {
                            matched
                        } else if (autoCreateUnmatched) {
                            val hintType = preview.sessions
                                .asSequence()
                                .flatMap { it.exercises.asSequence() }
                                .firstOrNull { it.exerciseName.trim() == externalName }
                                ?.measurementTypeHint
                                ?: MeasurementType.STRENGTH
                            val created = createCustomExerciseEntity(
                                id = nextExerciseId++,
                                nameZh = externalName,
                                bodyPart = "其他",
                                equipment = "其他",
                                measurementType = hintType,
                                nowEpochMs = nowEpochMs,
                            )
                            exerciseDao.upsert(created)
                            exerciseByUuid[created.uuid] = created
                            existingExercises.add(created)
                            exercisesCreated++
                            created
                        } else {
                            throw IllegalArgumentException("存在未映射的外部动作：$externalName")
                        }
                    }
                }
                resolvedEntityByExternalName[externalName] = entity
            }

            // 导入每个会话（按确定性 sessionUuid 幂等去重）
            for (sessionDraft in preview.sessions) {
                if (sessionDao.findSessionByUuid(sessionDraft.sessionUuid) != null) {
                    sessionsSkipped++
                    continue
                }
                val sessionId = sessionDao.insertSession(
                    WorkoutSessionEntity(
                        uuid = sessionDraft.sessionUuid,
                        title = sessionDraft.title,
                        planId = null,
                        dayIndex = null,
                        startedAtEpochMs = sessionDraft.startedAtEpochMs,
                        finishedAtEpochMs = sessionDraft.finishedAtEpochMs,
                        durationSec = sessionDraft.durationSec,
                        note = sessionDraft.note,
                        isDraft = false,
                        updatedAtEpochMs = nowEpochMs,
                        sessionType = "STRENGTH",
                    ),
                )
                sessionsImported++

                sessionDraft.exercises.forEachIndexed { exOrder, exDraft ->
                    val exercise = resolvedEntityByExternalName.getValue(exDraft.exerciseName.trim())
                    val weUuid = deterministicUuid("we|${sessionDraft.sessionUuid}|$exOrder|${exercise.uuid}")
                    val weId = sessionDao.insertWorkoutExercise(
                        WorkoutExerciseEntity(
                            uuid = weUuid,
                            sessionId = sessionId,
                            exerciseId = exercise.id,
                            orderIndex = exOrder,
                            unit = exDraft.unit.name,
                            measurementType = (exDraft.measurementTypeHint ?: exercise.measurementTypeEnum).name,
                            restSec = exercise.restSeconds,
                            supersetGroup = exDraft.supersetGroup,
                            note = exDraft.note,
                            updatedAtEpochMs = nowEpochMs,
                        ),
                    )
                    workoutExercisesInserted++

                    val sets = exDraft.sets.mapIndexed { setOrder, row ->
                        WorkoutSetEntity(
                            uuid = deterministicUuid("ws|$weUuid|$setOrder"),
                            workoutExerciseId = weId,
                            setIndex = setOrder,
                            setType = row.setType.name,
                            weightKg = row.weightKg,
                            reps = row.reps,
                            durationSec = row.durationSec,
                            distanceM = row.distanceM,
                            side = row.side.name,
                            feel = row.feel?.name,
                            rpe = row.rpe,
                            isDone = true,
                            note = row.setNote,
                            updatedAtEpochMs = nowEpochMs,
                        )
                    }
                    if (sets.isNotEmpty()) {
                        sessionDao.insertSets(sets)
                        setsInserted += sets.size
                    }
                }
            }
        }

        val rebuiltPrs = prSnapshotService.recomputeAll(nowEpochMs)
        return ExternalCsvImportResult(
            source = preview.source,
            sessionsImported = sessionsImported,
            sessionsSkippedAsDuplicate = sessionsSkipped,
            exercisesCreated = exercisesCreated,
            workoutExercisesInserted = workoutExercisesInserted,
            setsInserted = setsInserted,
            rebuiltPrCount = rebuiltPrs.size,
        )
    }

    private fun buildSessionDrafts(
        source: ExternalCsvSource,
        rows: List<ExternalWorkoutRow>,
        existingSessionUuids: Set<String>,
    ): List<ExternalSessionDraft> {
        val grouped = linkedMapOf<String, MutableList<ExternalWorkoutRow>>()
        for (row in rows) {
            val key = if (!row.explicitSessionUuid.isNullOrBlank()) {
                "explicit|${row.explicitSessionUuid}"
            } else {
                val startMinute = row.sessionStartEpochMs / 60_000L
                "sig|${source.name}|$startMinute|${row.sessionTitle.trim()}"
            }
            grouped.getOrPut(key) { mutableListOf() }.add(row)
        }

        return grouped.values.map { sessionRows ->
            val first = sessionRows.first()
            val startedAt = sessionRows.minOf { it.sessionStartEpochMs }
            val maxDurationSec = sessionRows.maxOf { it.durationSecSession }
            val finishedAt = sessionRows.mapNotNull { it.sessionEndEpochMs }.maxOrNull()
                ?: (startedAt + maxDurationSec * 1000L)
            val durationSec = if (maxDurationSec > 0) {
                maxDurationSec
            } else {
                ((finishedAt - startedAt) / 1000L).toInt().coerceAtLeast(0)
            }
            val sessionNote = sessionRows.firstOrNull { it.sessionNote.isNotBlank() }?.sessionNote.orEmpty()

            val exGroups = linkedMapOf<String, MutableList<ExternalWorkoutRow>>()
            for (r in sessionRows) {
                val exKey = "${r.exerciseName.trim()}|${r.supersetGroup ?: ""}"
                exGroups.getOrPut(exKey) { mutableListOf() }.add(r)
            }

            val exercises = exGroups.values.map { exRows ->
                val exFirst = exRows.first()
                ExternalExerciseDraft(
                    exerciseName = exFirst.exerciseName.trim(),
                    measurementTypeHint = exRows.firstOrNull { it.measurementTypeHint != null }?.measurementTypeHint,
                    supersetGroup = exFirst.supersetGroup,
                    note = exRows.firstOrNull { it.exerciseNote.isNotBlank() }?.exerciseNote.orEmpty(),
                    unit = exFirst.unit,
                    sets = exRows.sortedBy { it.setIndex },
                )
            }

            val totalSets = exercises.sumOf { it.sets.size }
            val startEpochMinute = startedAt / 60_000L
            val sessionUuid = first.explicitSessionUuid?.takeIf { it.isNotBlank() }
                ?: deterministicUuid(
                    "csv|${source.name}|$startEpochMinute|${first.sessionTitle.trim()}|${exercises.size}|$totalSets",
                )

            ExternalSessionDraft(
                sessionUuid = sessionUuid,
                source = source,
                title = first.sessionTitle.trim(),
                startedAtEpochMs = startedAt,
                finishedAtEpochMs = finishedAt,
                durationSec = durationSec,
                note = sessionNote,
                exercises = exercises,
                isDuplicate = sessionUuid in existingSessionUuids,
            )
        }.sortedBy { it.startedAtEpochMs }
    }

    private fun matchExercise(externalName: String, catalog: List<ExerciseEntity>): ExerciseEntity? {
        val trimmed = externalName.trim()
        val norm = normalizeName(trimmed)
        if (norm.isEmpty()) return null
        val activeFirst = catalog.sortedBy { if (it.isArchived) 1 else 0 }

        activeFirst.firstOrNull { it.nameZh.trim().equals(trimmed, ignoreCase = true) }?.let { return it }
        activeFirst.firstOrNull { it.slug.equals(trimmed, ignoreCase = true) }?.let { return it }
        activeFirst.firstOrNull { normalizeName(it.nameZh) == norm }?.let { return it }
        activeFirst.firstOrNull { normalizeName(it.slug) == norm }?.let { return it }
        return null
    }

    private fun createCustomExerciseEntity(
        id: Int,
        nameZh: String,
        bodyPart: String,
        equipment: String,
        measurementType: MeasurementType,
        nowEpochMs: Long,
    ): ExerciseEntity {
        val uuid = deterministicUuid("custom-csv|${normalizeName(nameZh)}")
        val safeSlug = "custom_csv_${id}_${uuid.take(8)}"
        return ExerciseEntity(
            id = id,
            slug = safeSlug,
            nameZh = nameZh.trim(),
            bodyPart = bodyPart,
            equipment = equipment,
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
            uuid = uuid,
            measurementType = measurementType.name,
            isCustom = true,
            updatedAtEpochMs = nowEpochMs,
        )
    }

    companion object {
        fun normalizeName(raw: String): String = raw
            .trim()
            .lowercase(Locale.ROOT)
            .replace(Regex("[\\s_\\-()（）·/]+"), "")

        /** 生成确定性 RFC-4122 风格 UUID（SHA-256 前 16 字节，用于幂等去重）。 */
        fun deterministicUuid(seed: String): String {
            val digest = MessageDigest.getInstance("SHA-256")
                .digest(seed.toByteArray(StandardCharsets.UTF_8))
            val bytes = digest.copyOf(16)
            bytes[6] = ((bytes[6].toInt() and 0x0F) or 0x50).toByte() // version 5 style
            bytes[8] = ((bytes[8].toInt() and 0x3F) or 0x80).toByte() // RFC 4122 variant
            val hex = bytes.joinToString("") { "%02x".format(it) }
            return buildString {
                append(hex, 0, 8).append('-')
                append(hex, 8, 12).append('-')
                append(hex, 12, 16).append('-')
                append(hex, 16, 20).append('-')
                append(hex, 20, 32)
            }
        }
    }
}
