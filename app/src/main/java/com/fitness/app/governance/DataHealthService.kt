package com.fitness.app.governance

import androidx.room.withTransaction
import com.fitness.core.database.DatabaseHolder
import com.fitness.core.database.entity.MeasurementType
import com.fitness.core.database.stats.BodyweightVolumeCalculator
import com.fitness.core.pr.PrSnapshotService
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

data class EmptySessionIssue(
    val sessionId: Long,
    val sessionUuid: String,
    val title: String,
    val startedAtEpochMs: Long,
    val exerciseCount: Int,
    val setCount: Int,
)

data class AbnormalSetIssue(
    val setId: Long,
    val setUuid: String,
    val workoutExerciseId: Long,
    val weightKg: Double?,
    val reps: Int?,
    val durationSec: Int?,
    val distanceM: Double?,
    val rpe: Double?,
    val reasons: List<String>,
)

data class OrphanedWorkoutExerciseIssue(
    val id: Long,
    val uuid: String,
    val sessionId: Long,
    val exerciseId: Int,
    val reason: String,
)

data class OrphanedSetIssue(
    val id: Long,
    val uuid: String,
    val workoutExerciseId: Long,
)

data class DuplicateExerciseSuggestion(
    val normalizedName: String,
    val targetUuid: String,
    val targetName: String,
    val sourceUuids: List<String>,
    val sourceNames: List<String>,
)

data class DataHealthReport(
    val emptyCompletedSessions: List<EmptySessionIssue>,
    val abnormalSets: List<AbnormalSetIssue>,
    val orphanedWorkoutExercises: List<OrphanedWorkoutExerciseIssue>,
    val orphanedSets: List<OrphanedSetIssue>,
    val duplicateExerciseGroups: List<DuplicateExerciseSuggestion>,
) {
    val totalIssueCount: Int
        get() = emptyCompletedSessions.size +
            abnormalSets.size +
            orphanedWorkoutExercises.size +
            orphanedSets.size +
            duplicateExerciseGroups.sumOf { it.sourceUuids.size }
}

enum class AbnormalSetFixMode {
    CLAMP,
    DELETE,
}

data class DataCleanupOptions(
    val deleteEmptySessions: Boolean = false,
    val fixAbnormalSets: AbnormalSetFixMode? = null,
    val deleteOrphanedRecords: Boolean = false,
)

data class DataCleanupResult(
    val emptySessionsDeleted: Int,
    val abnormalSetsFixed: Int,
    val orphanedExercisesDeleted: Int,
    val orphanedSetsDeleted: Int,
)

data class CacheRebuildResult(
    val rebuiltPrCount: Int,
    val completedSessionCount: Int,
    val totalVolumeKg: Double,
    val currentStreakDays: Int,
)

/**
 * 数据健康校验、安全清理与一键缓存重算服务（Story 44）。
 */
@Singleton
class DataHealthService @Inject constructor(
    private val databaseHolder: DatabaseHolder,
    private val prSnapshotService: PrSnapshotService,
) {
    suspend fun scan(): DataHealthReport {
        val database = databaseHolder.get()
        val db = database.openHelper.readableDatabase

        // 1. 空完成会话（仅检查已完成的力量会话 STRENGTH，跳过草稿、REST、CARDIO、HIIT）
        val emptySessions = mutableListOf<EmptySessionIssue>()
        db.query(
            """
            SELECT s.id, s.uuid, s.title, s.started_at,
                   COUNT(DISTINCT we.id) AS ex_cnt,
                   COUNT(ws.id) AS set_cnt
            FROM workout_sessions s
            LEFT JOIN workout_exercises we ON we.session_id = s.id
            LEFT JOIN workout_sets ws ON ws.workout_exercise_id = we.id
            WHERE s.is_draft = 0
              AND UPPER(COALESCE(s.session_type, 'STRENGTH')) = 'STRENGTH'
            GROUP BY s.id
            HAVING ex_cnt = 0 OR set_cnt = 0
            ORDER BY s.started_at DESC
            """.trimIndent(),
        ).use { cursor ->
            while (cursor.moveToNext()) {
                emptySessions.add(
                    EmptySessionIssue(
                        sessionId = cursor.getLong(0),
                        sessionUuid = cursor.getString(1),
                        title = cursor.getString(2),
                        startedAtEpochMs = cursor.getLong(3),
                        exerciseCount = cursor.getInt(4),
                        setCount = cursor.getInt(5),
                    ),
                )
            }
        }

        // 2. 负值或异常范围的组数据
        val abnormalSets = mutableListOf<AbnormalSetIssue>()
        db.query(
            """
            SELECT id, uuid, workout_exercise_id, weight_kg, reps, duration_sec, distance_m, rpe
            FROM workout_sets
            WHERE (weight_kg IS NOT NULL AND weight_kg < 0)
               OR (reps IS NOT NULL AND reps < 0)
               OR (duration_sec IS NOT NULL AND duration_sec < 0)
               OR (distance_m IS NOT NULL AND distance_m < 0)
               OR (rpe IS NOT NULL AND (rpe < 0 OR rpe > 10))
            """.trimIndent(),
        ).use { cursor ->
            while (cursor.moveToNext()) {
                val weight = if (cursor.isNull(3)) null else cursor.getDouble(3)
                val reps = if (cursor.isNull(4)) null else cursor.getInt(4)
                val dur = if (cursor.isNull(5)) null else cursor.getInt(5)
                val dist = if (cursor.isNull(6)) null else cursor.getDouble(6)
                val rpe = if (cursor.isNull(7)) null else cursor.getDouble(7)
                val reasons = buildList {
                    if (weight != null && weight < 0) add("重量为负($weight)")
                    if (reps != null && reps < 0) add("次数为负($reps)")
                    if (dur != null && dur < 0) add("时长为负($dur)")
                    if (dist != null && dist < 0) add("距离为负($dist)")
                    if (rpe != null && (rpe < 0.0 || rpe > 10.0)) add("RPE越界($rpe)")
                }
                abnormalSets.add(
                    AbnormalSetIssue(
                        setId = cursor.getLong(0),
                        setUuid = cursor.getString(1),
                        workoutExerciseId = cursor.getLong(2),
                        weightKg = weight,
                        reps = reps,
                        durationSec = dur,
                        distanceM = dist,
                        rpe = rpe,
                        reasons = reasons,
                    ),
                )
            }
        }

        // 3. 孤立的 workout_exercises（悬空 session_id 或缺失 exercise_id）
        val orphanedExercises = mutableListOf<OrphanedWorkoutExerciseIssue>()
        db.query(
            """
            SELECT we.id, we.uuid, we.session_id, we.exercise_id,
                   CASE WHEN s.id IS NULL THEN 'MISSING_SESSION' ELSE 'MISSING_EXERCISE' END AS reason
            FROM workout_exercises we
            LEFT JOIN workout_sessions s ON s.id = we.session_id
            LEFT JOIN exercises e ON e.id = we.exercise_id
            WHERE s.id IS NULL OR e.id IS NULL
            """.trimIndent(),
        ).use { cursor ->
            while (cursor.moveToNext()) {
                orphanedExercises.add(
                    OrphanedWorkoutExerciseIssue(
                        id = cursor.getLong(0),
                        uuid = cursor.getString(1),
                        sessionId = cursor.getLong(2),
                        exerciseId = cursor.getInt(3),
                        reason = cursor.getString(4),
                    ),
                )
            }
        }

        // 4. 孤立的 workout_sets（悬空 workout_exercise_id）
        val orphanedSets = mutableListOf<OrphanedSetIssue>()
        db.query(
            """
            SELECT ws.id, ws.uuid, ws.workout_exercise_id
            FROM workout_sets ws
            LEFT JOIN workout_exercises we ON we.id = ws.workout_exercise_id
            WHERE we.id IS NULL
            """.trimIndent(),
        ).use { cursor ->
            while (cursor.moveToNext()) {
                orphanedSets.add(
                    OrphanedSetIssue(
                        id = cursor.getLong(0),
                        uuid = cursor.getString(1),
                        workoutExerciseId = cursor.getLong(2),
                    ),
                )
            }
        }

        // 5. 重复动作名建议（仅扫描未归档动作，内置/低 ID 优先作为目标）
        val activeExercises = database.exerciseDao().getActiveExercises()
        val duplicateGroups = activeExercises
            .groupBy { normalizeName(it.nameZh) }
            .filter { (key, list) -> key.isNotEmpty() && list.size > 1 }
            .values
            .map { group ->
                val sorted = group.sortedWith(
                    compareBy<com.fitness.core.database.entity.ExerciseEntity> { it.isCustom }
                        .thenBy { it.id },
                )
                val target = sorted.first()
                val sources = sorted.drop(1)
                DuplicateExerciseSuggestion(
                    normalizedName = normalizeName(target.nameZh),
                    targetUuid = target.uuid,
                    targetName = target.nameZh,
                    sourceUuids = sources.map { it.uuid },
                    sourceNames = sources.map { it.nameZh },
                )
            }

        return DataHealthReport(
            emptyCompletedSessions = emptySessions,
            abnormalSets = abnormalSets,
            orphanedWorkoutExercises = orphanedExercises,
            orphanedSets = orphanedSets,
            duplicateExerciseGroups = duplicateGroups,
        )
    }

    suspend fun cleanup(options: DataCleanupOptions): DataCleanupResult {
        val report = scan()
        var emptyDeleted = 0
        var abnormalFixed = 0
        var orphanExDeleted = 0
        var orphanSetsDeleted = 0

        val database = databaseHolder.get()
        database.withTransaction {
            val writableDb = database.openHelper.writableDatabase

            if (options.deleteOrphanedRecords) {
                for (orphanSet in report.orphanedSets) {
                    writableDb.execSQL("DELETE FROM workout_sets WHERE id = ?", arrayOf<Any>(orphanSet.id))
                    orphanSetsDeleted++
                }
                for (orphanEx in report.orphanedWorkoutExercises) {
                    writableDb.execSQL("DELETE FROM workout_sets WHERE workout_exercise_id = ?", arrayOf<Any>(orphanEx.id))
                    writableDb.execSQL("DELETE FROM workout_exercises WHERE id = ?", arrayOf<Any>(orphanEx.id))
                    orphanExDeleted++
                }
            }

            if (options.fixAbnormalSets != null) {
                for (bad in report.abnormalSets) {
                    when (options.fixAbnormalSets) {
                        AbnormalSetFixMode.DELETE -> {
                            writableDb.execSQL("DELETE FROM workout_sets WHERE id = ?", arrayOf<Any>(bad.setId))
                            abnormalFixed++
                        }
                        AbnormalSetFixMode.CLAMP -> {
                            writableDb.execSQL(
                                """
                                UPDATE workout_sets SET
                                    weight_kg = CASE WHEN weight_kg IS NOT NULL AND weight_kg < 0 THEN 0 ELSE weight_kg END,
                                    reps = CASE WHEN reps IS NOT NULL AND reps < 0 THEN 0 ELSE reps END,
                                    duration_sec = CASE WHEN duration_sec IS NOT NULL AND duration_sec < 0 THEN 0 ELSE duration_sec END,
                                    distance_m = CASE WHEN distance_m IS NOT NULL AND distance_m < 0 THEN 0 ELSE distance_m END,
                                    rpe = CASE
                                        WHEN rpe IS NOT NULL AND rpe < 0 THEN 0
                                        WHEN rpe IS NOT NULL AND rpe > 10 THEN 10
                                        ELSE rpe
                                    END
                                WHERE id = ?
                                """.trimIndent(),
                                arrayOf<Any>(bad.setId),
                            )
                            abnormalFixed++
                        }
                    }
                }
            }

            if (options.deleteEmptySessions) {
                for (empty in report.emptyCompletedSessions) {
                    writableDb.execSQL("DELETE FROM workout_sessions WHERE id = ?", arrayOf<Any>(empty.sessionId))
                    emptyDeleted++
                }
            }
        }

        return DataCleanupResult(
            emptySessionsDeleted = emptyDeleted,
            abnormalSetsFixed = abnormalFixed,
            orphanedExercisesDeleted = orphanExDeleted,
            orphanedSetsDeleted = orphanSetsDeleted,
        )
    }

    /**
     * 一键重建全部 PR 快照，并返回校验后的完成场次、总容量（kg）与连续打卡天数。
     */
    suspend fun rebuildCaches(
        nowEpochMs: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): CacheRebuildResult {
        val rebuiltPrs = prSnapshotService.recomputeAll(nowEpochMs)
        val database = databaseHolder.get()

        val prDao = database.exercisePrDao()
        val completedSessions = prDao.getCompletedSessions()
        val nonRestSessions = completedSessions.filter { !it.sessionType.equals("REST", ignoreCase = true) }
        val nonRestById = nonRestSessions.associateBy { it.id }

        val allWorkoutExercises = prDao.getAllWorkoutExercises()
            .filter { nonRestById.containsKey(it.sessionId) }
        val setsByWeId = if (allWorkoutExercises.isEmpty()) {
            emptyMap()
        } else {
            allWorkoutExercises.chunked(500).flatMap { chunk ->
                prDao.getSetsByWorkoutExerciseIds(chunk.map { it.id })
            }.groupBy { it.workoutExerciseId }
        }
        val bwHistory = database.bodyMetricDao().getAllAscending()
            .filter { BodyweightVolumeCalculator.isValidBodyweight(it.weightKg) }

        var totalVolumeKg = 0.0
        for (we in allWorkoutExercises) {
            val session = nonRestById[we.sessionId] ?: continue
            val dateMs = session.finishedAtEpochMs ?: session.startedAtEpochMs
            val bwKg = bwHistory.lastOrNull { it.recordedAtEpochMs <= dateMs }?.weightKg
            val type = MeasurementType.fromNameOrDefault(we.measurementType)
            for (set in setsByWeId[we.id].orEmpty()) {
                val vol = BodyweightVolumeCalculator.calculateVolumeKgOrNull(type, set, bwKg)
                if (vol != null && vol > 0.0) {
                    totalVolumeKg += vol
                }
            }
        }

        val streakDays = computeStreakDays(
            completedEpochMs = nonRestSessions.map { it.finishedAtEpochMs ?: it.startedAtEpochMs },
            nowEpochMs = nowEpochMs,
            zoneId = zoneId,
        )

        return CacheRebuildResult(
            rebuiltPrCount = rebuiltPrs.size,
            completedSessionCount = nonRestSessions.size,
            totalVolumeKg = totalVolumeKg,
            currentStreakDays = streakDays,
        )
    }

    companion object {
        fun computeStreakDays(
            completedEpochMs: List<Long>,
            nowEpochMs: Long,
            zoneId: ZoneId,
        ): Int {
            if (completedEpochMs.isEmpty()) return 0
            val days = completedEpochMs
                .map { Instant.ofEpochMilli(it).atZone(zoneId).toLocalDate() }
                .toSet()
            val today: LocalDate = Instant.ofEpochMilli(nowEpochMs).atZone(zoneId).toLocalDate()
            val anchor = when {
                days.contains(today) -> today
                days.contains(today.minusDays(1)) -> today.minusDays(1)
                else -> return 0
            }
            var streak = 0
            var cursor = anchor
            while (days.contains(cursor)) {
                streak++
                cursor = cursor.minusDays(1)
            }
            return streak
        }

        private fun normalizeName(raw: String): String = raw
            .trim()
            .lowercase(Locale.ROOT)
            .replace(Regex("[\\s_\\-()（）·/]+"), "")
    }
}
