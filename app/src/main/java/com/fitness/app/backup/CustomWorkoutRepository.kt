package com.fitness.app.backup

import androidx.room.withTransaction
import com.fitness.core.database.DatabaseHolder
import com.fitness.core.database.entity.ExerciseEntity
import com.fitness.core.database.entity.MeasurementType
import com.fitness.core.database.entity.WorkoutSessionEntity
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow

/**
 * 自定义动作与自由训练草稿管理仓库（v0.04）。
 * - 强制单草稿约束：同时最多保留 1 条 isDraft = true 会话；
 * - 自定义动作支持全部 8 种计量类型。
 */
@Singleton
class CustomWorkoutRepository @Inject constructor(
    private val databaseHolder: DatabaseHolder,
) {
    fun observeActiveDraft(): Flow<WorkoutSessionEntity?> =
        databaseHolder.get().workoutSessionDao().observeActiveDraft()

    fun observeCompletedSessionCount(): Flow<Int> =
        databaseHolder.get().workoutSessionDao().observeCompletedCount()

    fun observeCompletedSetCount(): Flow<Int> =
        databaseHolder.get().workoutSessionDao().observeCompletedSetCount()

    suspend fun createFreeWorkoutDraft(
        title: String = "自由训练",
        nowEpochMs: Long = System.currentTimeMillis(),
    ): WorkoutSessionEntity {
        val database = databaseHolder.get()
        return database.withTransaction {
            val dao = database.workoutSessionDao()
            dao.deleteAllDrafts()
            val entity = WorkoutSessionEntity(
                uuid = UUID.randomUUID().toString(),
                title = title.ifBlank { "自由训练" },
                planId = null,
                dayIndex = null,
                startedAtEpochMs = nowEpochMs,
                finishedAtEpochMs = null,
                durationSec = 0,
                note = "",
                isDraft = true,
                updatedAtEpochMs = nowEpochMs,
            )
            val id = dao.insertSession(entity)
            entity.copy(id = id)
        }
    }

    suspend fun discardActiveDraft() {
        databaseHolder.get().workoutSessionDao().deleteAllDrafts()
    }

    suspend fun createCustomExercise(
        nameZh: String,
        bodyPart: String,
        equipment: String,
        measurementType: MeasurementType,
        restSeconds: Int = 90,
        pinnedNote: String = "",
        nowEpochMs: Long = System.currentTimeMillis(),
    ): ExerciseEntity {
        val database = databaseHolder.get()
        return database.withTransaction {
            val cleanName = nameZh.trim()
            require(cleanName.isNotEmpty()) { "动作名称不能为空" }
            val dao = database.exerciseDao()
            val nextId = dao.maxId().coerceAtLeast(1000) + 1
            val uuid = UUID.randomUUID().toString()
            val entity = ExerciseEntity(
                id = nextId,
                slug = "custom_${nextId}_${uuid.take(8)}",
                nameZh = cleanName,
                bodyPart = bodyPart.ifBlank { "胸" },
                equipment = equipment.ifBlank { "徒手" },
                difficulty = 1,
                isFree = true,
                defaultSets = 3,
                defaultReps = 10,
                restSeconds = restSeconds.coerceIn(10, 600),
                stepsJson = "[]",
                mistakesJson = "[]",
                breathingTip = "",
                lottieAsset = "",
                thumbnailAsset = "",
                substitutionIdsJson = "[]",
                secondaryMusclesJson = "[]",
                uuid = uuid,
                measurementType = measurementType.name,
                isCustom = true,
                isPinned = false,
                defaultUnit = "KG",
                barbellWeightKg = 20.0,
                pinnedNote = pinnedNote.trim(),
                updatedAtEpochMs = nowEpochMs,
            )
            dao.upsert(entity)
            entity
        }
    }
}
