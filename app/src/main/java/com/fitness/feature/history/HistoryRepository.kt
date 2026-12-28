package com.fitness.feature.history

import androidx.room.withTransaction
import com.fitness.core.database.DatabaseHolder
import com.fitness.core.database.entity.ExerciseEntity
import com.fitness.core.database.entity.ExercisePrSnapshotEntity
import com.fitness.core.database.entity.TrainingPlanEntity
import com.fitness.core.database.entity.WorkoutExerciseEntity
import com.fitness.core.database.entity.WorkoutSessionEntity
import com.fitness.core.database.entity.WorkoutSetEntity
import com.fitness.core.pr.PrSnapshotService
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow

/**
 * 历史月历与单日补录全家桶仓储（所有写操作均在单事务内完成，并自动刷新受影响动作的 PR 快照）。
 */
@Singleton
class HistoryRepository @Inject constructor(
    private val databaseHolder: DatabaseHolder,
    private val prSnapshotService: PrSnapshotService,
) {
    fun observeCompletedSessions(): Flow<List<WorkoutSessionEntity>> =
        databaseHolder.get().exercisePrDao().observeCompletedSessions()

    fun observeAllWorkoutExercises(): Flow<List<WorkoutExerciseEntity>> =
        databaseHolder.get().exercisePrDao().observeAllWorkoutExercises()

    fun observeAllWorkoutSets(): Flow<List<WorkoutSetEntity>> =
        databaseHolder.get().exercisePrDao().observeAllWorkoutSets()

    fun observeExercises(): Flow<List<ExerciseEntity>> =
        databaseHolder.get().exerciseDao().observeAll()

    fun observePlans(): Flow<List<TrainingPlanEntity>> =
        databaseHolder.get().planDao().observeAll()

    fun observePrSnapshots(): Flow<List<ExercisePrSnapshotEntity>> =
        databaseHolder.get().exercisePrDao().observeAll()

    /**
     * 一键打勾：将指定日期内全部已完成会话的所有组标记为 `is_done = true`，
     * 并刷新涉及动作的 PR 快照。返回更新的组数。
     */
    suspend fun markAllSetsDoneForDate(
        date: LocalDate,
        zoneId: ZoneId = ZoneId.systemDefault(),
        nowEpochMs: Long = System.currentTimeMillis(),
    ): Int {
        val affectedExerciseIds = mutableSetOf<Int>()
        var updatedCount = 0
        val database = databaseHolder.get()

        database.withTransaction {
            val prDao = database.exercisePrDao()
            val daySessions = prDao.getCompletedSessions().filter { session ->
                HistoryCalendarCalculator.sessionLocalDate(session, zoneId) == date
            }
            for (session in daySessions) {
                val wes = database.workoutSessionDao().getExercisesForSession(session.id)
                wes.forEach { affectedExerciseIds.add(it.exerciseId) }
                updatedCount += prDao.markAllSetsDoneForSession(session.id, nowEpochMs)
            }
        }

        if (affectedExerciseIds.isNotEmpty()) {
            prSnapshotService.recomputeForExerciseIds(affectedExerciseIds, nowEpochMs)
        }
        return updatedCount
    }

    /**
     * 复制整场训练到指定日期（深度拷贝全部动作与组明细、备注、RPE/体感，生成全新 UUID，零丢失），
     * 并刷新受影响动作的 PR 快照。
     */
    suspend fun copySessionToDate(
        sessionUuid: String,
        targetDate: LocalDate,
        zoneId: ZoneId = ZoneId.systemDefault(),
        nowEpochMs: Long = System.currentTimeMillis(),
    ): WorkoutSessionEntity? {
        val affectedExerciseIds = mutableSetOf<Int>()
        val database = databaseHolder.get()
        val copied: WorkoutSessionEntity? = database.withTransaction {
            val sessionDao = database.workoutSessionDao()
            val source = sessionDao.findSessionByUuid(sessionUuid) ?: return@withTransaction null
            val sourceExercises = sessionDao.getExercisesForSession(source.id)
            val shifted = HistoryCalendarCalculator.shiftSessionToDate(source, targetDate, zoneId)
            val newSession = shifted.copy(
                id = 0L,
                uuid = UUID.randomUUID().toString(),
                isDraft = false,
                updatedAtEpochMs = nowEpochMs,
            )
            val newSessionId = sessionDao.insertSession(newSession)

            for (we in sourceExercises) {
                affectedExerciseIds.add(we.exerciseId)
                val sourceSets = sessionDao.getSetsForExercise(we.id)
                val newWeId = sessionDao.insertWorkoutExercise(
                    we.copy(
                        id = 0L,
                        uuid = UUID.randomUUID().toString(),
                        sessionId = newSessionId,
                        updatedAtEpochMs = nowEpochMs,
                    ),
                )
                if (sourceSets.isNotEmpty()) {
                    sessionDao.insertSets(
                        sourceSets.map { s ->
                            s.copy(
                                id = 0L,
                                uuid = UUID.randomUUID().toString(),
                                workoutExerciseId = newWeId,
                                updatedAtEpochMs = nowEpochMs,
                            )
                        },
                    )
                }
            }
            newSession.copy(id = newSessionId)
        }

        if (copied != null && affectedExerciseIds.isNotEmpty()) {
            prSnapshotService.recomputeForExerciseIds(affectedExerciseIds, nowEpochMs)
        }
        return copied
    }

    /**
     * 移动整场训练至指定日期（保留全部动作/组明细/备注），并刷新 PR 快照日期。
     */
    suspend fun moveSessionToDate(
        sessionUuid: String,
        targetDate: LocalDate,
        zoneId: ZoneId = ZoneId.systemDefault(),
        nowEpochMs: Long = System.currentTimeMillis(),
    ): Boolean {
        val affectedExerciseIds = mutableSetOf<Int>()
        val database = databaseHolder.get()
        val moved = database.withTransaction {
            val sessionDao = database.workoutSessionDao()
            val existing = sessionDao.findSessionByUuid(sessionUuid) ?: return@withTransaction false
            val exercises = sessionDao.getExercisesForSession(existing.id)
            exercises.forEach { affectedExerciseIds.add(it.exerciseId) }
            val shifted = HistoryCalendarCalculator.shiftSessionToDate(existing, targetDate, zoneId)
                .copy(updatedAtEpochMs = nowEpochMs)
            sessionDao.updateSession(shifted)
            true
        }

        if (moved && affectedExerciseIds.isNotEmpty()) {
            prSnapshotService.recomputeForExerciseIds(affectedExerciseIds, nowEpochMs)
        }
        return moved
    }

    /** 编辑训练心得/备注。 */
    suspend fun updateSessionNote(
        sessionUuid: String,
        note: String,
        nowEpochMs: Long = System.currentTimeMillis(),
    ): Boolean {
        val database = databaseHolder.get()
        return database.withTransaction {
            val sessionDao = database.workoutSessionDao()
            val existing = sessionDao.findSessionByUuid(sessionUuid) ?: return@withTransaction false
            sessionDao.updateSession(existing.copy(note = note.trim(), updatedAtEpochMs = nowEpochMs))
            true
        }
    }

    /** 新增补录记录（力量 / 有氧 / HIIT / 休息日），直接标记为已完成（非草稿）。 */
    suspend fun addBackfillSession(
        date: LocalDate,
        sessionType: HistorySessionType,
        title: String,
        durationMinutes: Int,
        note: String = "",
        cardioActivity: String? = null,
        distanceMeters: Double? = null,
        zoneId: ZoneId = ZoneId.systemDefault(),
        nowEpochMs: Long = System.currentTimeMillis(),
    ): WorkoutSessionEntity {
        val safeDurationSec = if (sessionType == HistorySessionType.REST) 0 else durationMinutes.coerceAtLeast(1) * 60
        val defaultTitle = when (sessionType) {
            HistorySessionType.STRENGTH -> "力量补录"
            HistorySessionType.CARDIO -> cardioActivity?.takeIf { it.isNotBlank() } ?: "有氧补录"
            HistorySessionType.HIIT -> "HIIT 补录"
            HistorySessionType.REST -> "休息日"
        }
        val startMs = date.atTime(LocalTime.of(18, 0)).atZone(zoneId).toInstant().toEpochMilli()
        val finishedMs = startMs + safeDurationSec * 1000L
        val database = databaseHolder.get()
        val estimatedKcal = HistoryCalendarCalculator.estimateLocalCaloriesKcal(
            sessionType = sessionType,
            durationSec = safeDurationSec,
            totalSets = 0,
            totalVolumeKg = 0.0,
            bodyweightKg = database.bodyMetricDao().getLatestValidWeight()?.weightKg,
        )
        val entity = WorkoutSessionEntity(
            uuid = UUID.randomUUID().toString(),
            title = title.trim().ifBlank { defaultTitle },
            startedAtEpochMs = startMs,
            finishedAtEpochMs = finishedMs,
            durationSec = safeDurationSec,
            note = note.trim(),
            isDraft = false,
            updatedAtEpochMs = nowEpochMs,
            sessionType = sessionType.name,
            cardioActivity = cardioActivity?.trim()?.takeIf { it.isNotEmpty() },
            distanceM = distanceMeters?.takeIf { it > 0.0 },
            caloriesKcal = estimatedKcal,
            isCalorieEstimate = true,
        )
        val id = database.workoutSessionDao().insertSession(entity)
        return entity.copy(id = id)
    }

    /** 删除整场会话（FK 级联清理动作与组明细）并刷新受影响动作的 PR 快照。 */
    suspend fun deleteSession(
        sessionUuid: String,
        nowEpochMs: Long = System.currentTimeMillis(),
    ): Boolean {
        val affectedExerciseIds = mutableSetOf<Int>()
        val database = databaseHolder.get()
        val deleted = database.withTransaction {
            val sessionDao = database.workoutSessionDao()
            val existing = sessionDao.findSessionByUuid(sessionUuid) ?: return@withTransaction false
            sessionDao.getExercisesForSession(existing.id).forEach { affectedExerciseIds.add(it.exerciseId) }
            sessionDao.deleteSessionByUuid(sessionUuid)
            true
        }
        if (deleted && affectedExerciseIds.isNotEmpty()) {
            prSnapshotService.recomputeForExerciseIds(affectedExerciseIds, nowEpochMs)
        }
        return deleted
    }
}
