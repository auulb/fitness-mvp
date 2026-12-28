package com.fitness.core.pr

import androidx.room.withTransaction
import com.fitness.core.database.DatabaseHolder
import com.fitness.core.database.entity.ExerciseEntity
import com.fitness.core.database.entity.ExercisePrSnapshotEntity
import com.fitness.core.database.entity.MeasurementType
import com.fitness.core.database.entity.WorkoutExerciseEntity
import com.fitness.core.database.entity.WorkoutSessionEntity
import com.fitness.core.database.entity.WorkoutSetEntity
import com.fitness.core.database.stats.BodyweightVolumeCalculator
import com.fitness.core.database.stats.VolumeResult
import com.fitness.core.tools.OneRepMaxCalculator
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow

/** 单动作单次会话的聚合数据（供 PR 计算与动作详情历史/图表共用）。 */
data class SessionExerciseAggregate(
    val session: WorkoutSessionEntity,
    val workoutExercise: WorkoutExerciseEntity,
    val sets: List<WorkoutSetEntity>,
    val measurementType: MeasurementType,
    val sessionDateEpochMs: Long,
    val sessionVolumeKg: Double,
    val hasUnavailableVolume: Boolean,
    val maxWeightKg: Double,
    val bestE1rmKg: Double,
    val workingSetCount: Int,
)

/**
 * 纯 JVM PR 快照计算器（复用 [OneRepMaxCalculator.brzycki] 与 [BodyweightVolumeCalculator]）。
 * - 自动跳过草稿会话（`isDraft == true`）、未勾选组（`!isDone`）与热身组（`WARMUP`）。
 * - 自重加重/辅助动作绝不编造默认体重：缺少有效体重时跳过容量与 1RM 计算。
 */
object PrSnapshotCalculator {

    fun aggregateSession(
        session: WorkoutSessionEntity,
        workoutExercise: WorkoutExerciseEntity,
        sets: List<WorkoutSetEntity>,
        bodyweightKg: Double?,
    ): SessionExerciseAggregate {
        val measurementType = MeasurementType.fromNameOrDefault(workoutExercise.measurementType)
        val dateMs = session.finishedAtEpochMs ?: session.startedAtEpochMs
        var volumeKg = 0.0
        var hasUnavailableVolume = false
        var maxWeightKg = 0.0
        var bestE1rmKg = 0.0
        var workingSetCount = 0

        for (set in sets) {
            when (val result = BodyweightVolumeCalculator.evaluate(measurementType, set, bodyweightKg)) {
                is VolumeResult.Computed -> {
                    workingSetCount++
                    volumeKg += result.volumeKg
                    if (result.effectiveLoadKg > maxWeightKg) {
                        maxWeightKg = result.effectiveLoadKg
                    }
                    val e1rm = OneRepMaxCalculator.brzycki(result.effectiveLoadKg, result.reps)
                    if (e1rm > bestE1rmKg) {
                        bestE1rmKg = e1rm
                    }
                }
                is VolumeResult.NeedsBodyweight -> {
                    workingSetCount++
                    hasUnavailableVolume = true
                }
                VolumeResult.NotApplicable -> Unit
            }
        }

        return SessionExerciseAggregate(
            session = session,
            workoutExercise = workoutExercise,
            sets = sets,
            measurementType = measurementType,
            sessionDateEpochMs = dateMs,
            sessionVolumeKg = volumeKg,
            hasUnavailableVolume = hasUnavailableVolume,
            maxWeightKg = maxWeightKg,
            bestE1rmKg = bestE1rmKg,
            workingSetCount = workingSetCount,
        )
    }

    fun computeSnapshot(
        exercise: ExerciseEntity,
        aggregates: List<SessionExerciseAggregate>,
        nowEpochMs: Long = System.currentTimeMillis(),
    ): ExercisePrSnapshotEntity? {
        var maxWeightKg = 0.0
        var maxWeightSessionUuid = ""
        var maxWeightDateEpochMs = 0L

        var maxVolumeKg = 0.0
        var maxVolumeSessionUuid = ""
        var maxVolumeDateEpochMs = 0L

        var bestE1rmKg = 0.0
        var bestE1rmSessionUuid = ""
        var bestE1rmDateEpochMs = 0L

        val chronological = aggregates
            .filter { !it.session.isDraft }
            .sortedBy { it.sessionDateEpochMs }

        for (agg in chronological) {
            if (agg.maxWeightKg > maxWeightKg) {
                maxWeightKg = agg.maxWeightKg
                maxWeightSessionUuid = agg.session.uuid
                maxWeightDateEpochMs = agg.sessionDateEpochMs
            }
            if (agg.sessionVolumeKg > maxVolumeKg) {
                maxVolumeKg = agg.sessionVolumeKg
                maxVolumeSessionUuid = agg.session.uuid
                maxVolumeDateEpochMs = agg.sessionDateEpochMs
            }
            if (agg.bestE1rmKg > bestE1rmKg) {
                bestE1rmKg = agg.bestE1rmKg
                bestE1rmSessionUuid = agg.session.uuid
                bestE1rmDateEpochMs = agg.sessionDateEpochMs
            }
        }

        if (maxWeightKg <= 0.0 && maxVolumeKg <= 0.0 && bestE1rmKg <= 0.0) {
            return null
        }

        return ExercisePrSnapshotEntity(
            exerciseUuid = exercise.uuid,
            exerciseId = exercise.id,
            maxWeightKg = maxWeightKg,
            maxWeightSessionUuid = maxWeightSessionUuid,
            maxWeightDateEpochMs = maxWeightDateEpochMs,
            maxVolumeKg = maxVolumeKg,
            maxVolumeSessionUuid = maxVolumeSessionUuid,
            maxVolumeDateEpochMs = maxVolumeDateEpochMs,
            bestE1rmKg = bestE1rmKg,
            bestE1rmSessionUuid = bestE1rmSessionUuid,
            bestE1rmDateEpochMs = bestE1rmDateEpochMs,
            updatedAtEpochMs = nowEpochMs,
        )
    }
}

/**
 * 预计算动作 PR 快照持久化服务（供完训/编辑/删除/导入/重建复用：Tickets 06, 08, 11, 12）。
 */
@Singleton
class PrSnapshotService @Inject constructor(
    private val databaseHolder: DatabaseHolder,
) {
    fun observeSnapshot(exerciseUuid: String): Flow<ExercisePrSnapshotEntity?> =
        databaseHolder.get().exercisePrDao().observeByExerciseUuid(exerciseUuid)

    fun observeAllSnapshots(): Flow<List<ExercisePrSnapshotEntity>> =
        databaseHolder.get().exercisePrDao().observeAll()

    suspend fun getAllSnapshots(): List<ExercisePrSnapshotEntity> =
        databaseHolder.get().exercisePrDao().getAll()

    /** 按动作 UUID 增量重算单个动作 PR 快照；若无有效完成记录则删除旧快照。 */
    suspend fun recomputeForExercise(
        exerciseUuid: String,
        nowEpochMs: Long = System.currentTimeMillis(),
    ): ExercisePrSnapshotEntity? {
        val db = databaseHolder.get()
        return db.withTransaction {
            val exercise = db.exerciseDao().findByUuid(exerciseUuid)
            if (exercise == null) {
                db.exercisePrDao().deleteByExerciseUuid(exerciseUuid)
                return@withTransaction null
            }
            recomputeExerciseLocked(db, exercise, nowEpochMs)
        }
    }

    /** 按动作 ID 增量重算单个动作 PR 快照。 */
    suspend fun recomputeForExerciseId(
        exerciseId: Int,
        nowEpochMs: Long = System.currentTimeMillis(),
    ): ExercisePrSnapshotEntity? {
        val db = databaseHolder.get()
        return db.withTransaction {
            val exercise = db.exerciseDao().findById(exerciseId) ?: return@withTransaction null
            recomputeExerciseLocked(db, exercise, nowEpochMs)
        }
    }

    /** 批量增量重算多个动作 ID（如会话删除/复制/一键打勾后）。 */
    suspend fun recomputeForExerciseIds(
        exerciseIds: Collection<Int>,
        nowEpochMs: Long = System.currentTimeMillis(),
    ) {
        if (exerciseIds.isEmpty()) return
        val db = databaseHolder.get()
        db.withTransaction {
            val exerciseDao = db.exerciseDao()
            for (id in exerciseIds.distinct()) {
                val exercise = exerciseDao.findById(id) ?: continue
                recomputeExerciseLocked(db, exercise, nowEpochMs)
            }
        }
    }

    /** 全量重建全部动作的 PR 快照，自动清理已失效/孤立快照。 */
    suspend fun recomputeAll(
        nowEpochMs: Long = System.currentTimeMillis(),
    ): List<ExercisePrSnapshotEntity> {
        val db = databaseHolder.get()
        return db.withTransaction {
            val prDao = db.exercisePrDao()
            val exercisesById = db.exerciseDao().getAll().associateBy { it.id }
            val completedSessions = prDao.getCompletedSessions().associateBy { it.id }
            val allWorkoutExercises = prDao.getAllWorkoutExercises()
                .filter { completedSessions.containsKey(it.sessionId) }
            val bodyweightHistory = db.bodyMetricDao().getAllAscending()
                .filter { BodyweightVolumeCalculator.isValidBodyweight(it.weightKg) }

            val setsByWeId = if (allWorkoutExercises.isEmpty()) {
                emptyMap()
            } else {
                allWorkoutExercises.chunked(500).flatMap { chunk ->
                    prDao.getSetsByWorkoutExerciseIds(chunk.map { it.id })
                }.groupBy { it.workoutExerciseId }
            }

            val aggregatesByExerciseId = mutableMapOf<Int, MutableList<SessionExerciseAggregate>>()
            for (we in allWorkoutExercises) {
                val session = completedSessions[we.sessionId] ?: continue
                val sets = setsByWeId[we.id].orEmpty()
                val dateMs = session.finishedAtEpochMs ?: session.startedAtEpochMs
                val bwKg = latestBodyweightAtOrBefore(bodyweightHistory, dateMs)
                val agg = PrSnapshotCalculator.aggregateSession(session, we, sets, bwKg)
                aggregatesByExerciseId.getOrPut(we.exerciseId) { mutableListOf() }.add(agg)
            }

            val rebuilt = mutableListOf<ExercisePrSnapshotEntity>()
            for ((exerciseId, aggregates) in aggregatesByExerciseId) {
                val exercise = exercisesById[exerciseId] ?: continue
                val snap = PrSnapshotCalculator.computeSnapshot(exercise, aggregates, nowEpochMs)
                if (snap != null) {
                    rebuilt.add(snap)
                }
            }

            prDao.deleteAll()
            if (rebuilt.isNotEmpty()) {
                prDao.upsertAll(rebuilt)
            }
            rebuilt
        }
    }

    private suspend fun recomputeExerciseLocked(
        database: com.fitness.core.database.FitnessDatabase,
        exercise: ExerciseEntity,
        nowEpochMs: Long,
    ): ExercisePrSnapshotEntity? {
        val prDao = database.exercisePrDao()
        val completedSessions = prDao.getCompletedSessions().associateBy { it.id }
        val workoutExercises = prDao.getWorkoutExercisesByExerciseId(exercise.id)
            .filter { completedSessions.containsKey(it.sessionId) }

        if (workoutExercises.isEmpty()) {
            prDao.deleteByExerciseUuid(exercise.uuid)
            return null
        }

        val setsByWeId = workoutExercises.chunked(500).flatMap { chunk ->
            prDao.getSetsByWorkoutExerciseIds(chunk.map { it.id })
        }.groupBy { it.workoutExerciseId }

        val aggregates = workoutExercises.mapNotNull { we ->
            val session = completedSessions[we.sessionId] ?: return@mapNotNull null
            val dateMs = session.finishedAtEpochMs ?: session.startedAtEpochMs
            val bwKg = database.bodyMetricDao().getLatestWeightAtOrBefore(dateMs)
                ?.weightKg
                ?.takeIf { BodyweightVolumeCalculator.isValidBodyweight(it) }
            PrSnapshotCalculator.aggregateSession(session, we, setsByWeId[we.id].orEmpty(), bwKg)
        }

        val snapshot = PrSnapshotCalculator.computeSnapshot(exercise, aggregates, nowEpochMs)
        if (snapshot == null) {
            prDao.deleteByExerciseUuid(exercise.uuid)
        } else {
            prDao.upsert(snapshot)
        }
        return snapshot
    }

    private fun latestBodyweightAtOrBefore(
        ascendingMetrics: List<com.fitness.core.database.entity.BodyMetricEntity>,
        atEpochMs: Long,
    ): Double? = ascendingMetrics.lastOrNull { it.recordedAtEpochMs <= atEpochMs }?.weightKg
}
