package com.fitness.feature.workout.ui.logger

import androidx.room.withTransaction
import com.fitness.core.database.DatabaseHolder
import com.fitness.core.database.entity.WorkoutExerciseEntity
import com.fitness.core.database.entity.WorkoutSessionEntity
import com.fitness.core.database.entity.WorkoutSetEntity
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 规范化训练记录仓储（v0.04a）：
 * - 读写 workout_sessions / workout_exercises / workout_sets（不碰旧 workout_records）；
 * - 强制单一进行中草稿（is_draft = 1），完训前绝不混入历史统计；
 * - 提供删除快照与无损恢复，支持整场删除 Undo 保护。
 */
@Singleton
class WorkoutLoggerRepository @Inject constructor(
    private val databaseHolder: DatabaseHolder,
) {
    suspend fun loadLastCompletedSets(exerciseId: Int): List<WorkoutSetEntity> =
        databaseHolder.get().workoutSessionDao().getLastCompletedSetsForExercise(exerciseId)

    suspend fun loadLatestBodyweightKg(): Double? =
        databaseHolder.get().bodyMetricDao().getLatestValidWeight()?.weightKg

    suspend fun loadExerciseMetadata(exerciseIds: Set<Int>): Map<Int, com.fitness.core.database.entity.ExerciseEntity> {
        if (exerciseIds.isEmpty()) return emptyMap()
        return databaseHolder.get().exerciseDao().getAll().filter { it.id in exerciseIds }.associateBy { it.id }
    }

    suspend fun loadAllActiveExercises(): List<com.fitness.core.database.entity.ExerciseEntity> =
        databaseHolder.get().exerciseDao().getActiveExercises()

    suspend fun loadExerciseById(exerciseId: Int): com.fitness.core.database.entity.ExerciseEntity? =
        databaseHolder.get().exerciseDao().findById(exerciseId)

    suspend fun loadExercisesByUuids(uuids: List<String>): List<com.fitness.core.database.entity.ExerciseEntity> {
        if (uuids.isEmpty()) return emptyList()
        val byUuid = databaseHolder.get().exerciseDao().getActiveExercises().associateBy { it.uuid }
        return uuids.mapNotNull { byUuid[it] }
    }

    suspend fun updateExerciseDefaultRestSeconds(
        exerciseId: Int,
        restSeconds: Int,
        updatedAtEpochMs: Long,
    ) {
        val dao = databaseHolder.get().exerciseDao()
        val existing = dao.findById(exerciseId) ?: return
        dao.updateConfig(
            id = existing.id,
            isPinned = existing.isPinned,
            defaultUnit = existing.defaultUnit,
            barbellWeightKg = existing.barbellWeightKg,
            restSeconds = restSeconds,
            pinnedNote = existing.pinnedNote,
            updatedAt = updatedAtEpochMs,
        )
    }

    suspend fun deleteAllDrafts() {
        databaseHolder.get().workoutSessionDao().deleteAllDrafts()
    }

    suspend fun loadActiveDraftSnapshot(): DeletedSessionSnapshot? {
        val sessionDao = databaseHolder.get().workoutSessionDao()
        val draft = sessionDao.getActiveDraft() ?: return null
        val exercises = sessionDao.getExercisesForSession(draft.id)
        val pairs = exercises.map { we -> we to sessionDao.getSetsForExercise(we.id) }
        return DeletedSessionSnapshot(draft, pairs)
    }

    suspend fun persistDraft(
        session: WorkoutSessionEntity,
        blocks: List<LoggerExerciseBlock>,
    ): Long {
        val database = databaseHolder.get()
        return database.withTransaction {
            val sessionDao = database.workoutSessionDao()
            sessionDao.deleteAllDrafts()
            val sessionId = sessionDao.insertSession(session.copy(id = 0L, isDraft = true))
            blocks.forEachIndexed { orderIdx, block ->
                val weId = sessionDao.insertWorkoutExercise(
                    WorkoutExerciseEntity(
                        uuid = block.uuid,
                        sessionId = sessionId,
                        exerciseId = block.exerciseId,
                        orderIndex = orderIdx,
                        unit = block.unit.name,
                        measurementType = block.measurementType.name,
                        restSec = block.restSeconds,
                        supersetGroup = block.supersetGroup,
                        updatedAtEpochMs = session.updatedAtEpochMs,
                    ),
                )
                val setEntities = block.sets.map { row ->
                    row.toEntity(workoutExerciseId = weId, updatedAtEpochMs = session.updatedAtEpochMs)
                }
                if (setEntities.isNotEmpty()) {
                    sessionDao.insertSets(setEntities)
                }
            }
            sessionId
        }
    }

    suspend fun finalizeSession(
        session: WorkoutSessionEntity,
        blocks: List<LoggerExerciseBlock>,
    ): WorkoutSessionEntity {
        val database = databaseHolder.get()
        return database.withTransaction {
            val sessionDao = database.workoutSessionDao()
            sessionDao.deleteSessionByUuid(session.uuid)
            sessionDao.deleteAllDrafts()
            val completed = session.copy(id = 0L, isDraft = false)
            val sessionId = sessionDao.insertSession(completed)
            blocks.forEachIndexed { orderIdx, block ->
                val weId = sessionDao.insertWorkoutExercise(
                    WorkoutExerciseEntity(
                        uuid = block.uuid,
                        sessionId = sessionId,
                        exerciseId = block.exerciseId,
                        orderIndex = orderIdx,
                        unit = block.unit.name,
                        measurementType = block.measurementType.name,
                        restSec = block.restSeconds,
                        supersetGroup = block.supersetGroup,
                        updatedAtEpochMs = completed.updatedAtEpochMs,
                    ),
                )
                val persistedRows = block.sets
                    .filter { it.isDone || it.weightKg != null || it.reps != null }
                    .mapIndexed { idx, row ->
                        row.copy(setIndex = idx).toEntity(
                            workoutExerciseId = weId,
                            updatedAtEpochMs = completed.updatedAtEpochMs,
                        )
                    }
                if (persistedRows.isNotEmpty()) {
                    sessionDao.insertSets(persistedRows)
                }
            }
            completed.copy(id = sessionId)
        }
    }

    suspend fun updateSessionTimestamps(
        sessionUuid: String,
        startedAtEpochMs: Long,
        finishedAtEpochMs: Long?,
        durationSec: Int,
        updatedAtEpochMs: Long,
    ): Boolean {
        val database = databaseHolder.get()
        return database.withTransaction {
            val sessionDao = database.workoutSessionDao()
            val existing = sessionDao.findSessionByUuid(sessionUuid) ?: return@withTransaction false
            sessionDao.updateSession(
                existing.copy(
                    startedAtEpochMs = startedAtEpochMs,
                    finishedAtEpochMs = finishedAtEpochMs,
                    durationSec = durationSec,
                    updatedAtEpochMs = updatedAtEpochMs,
                ),
            )
            true
        }
    }

    suspend fun deleteSessionWithSnapshot(sessionUuid: String): DeletedSessionSnapshot? {
        val database = databaseHolder.get()
        return database.withTransaction {
            val sessionDao = database.workoutSessionDao()
            val existing = sessionDao.findSessionByUuid(sessionUuid) ?: return@withTransaction null
            val exercises = sessionDao.getExercisesForSession(existing.id)
            val pairs = exercises.map { we -> we to sessionDao.getSetsForExercise(we.id) }
            sessionDao.deleteSessionByUuid(sessionUuid)
            DeletedSessionSnapshot(existing, pairs)
        }
    }

    suspend fun restoreSessionSnapshot(snapshot: DeletedSessionSnapshot): Long {
        val database = databaseHolder.get()
        return database.withTransaction {
            val sessionDao = database.workoutSessionDao()
            if (snapshot.session.isDraft) {
                sessionDao.deleteAllDrafts()
            } else {
                sessionDao.deleteSessionByUuid(snapshot.session.uuid)
            }
            val sessionId = sessionDao.insertSession(snapshot.session.copy(id = 0L))
            for ((we, sets) in snapshot.exercises) {
                val weId = sessionDao.insertWorkoutExercise(we.copy(id = 0L, sessionId = sessionId))
                if (sets.isNotEmpty()) {
                    sessionDao.insertSets(sets.map { it.copy(id = 0L, workoutExerciseId = weId) })
                }
            }
            sessionId
        }
    }
}
