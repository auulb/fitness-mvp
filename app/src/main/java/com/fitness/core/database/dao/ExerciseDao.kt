package com.fitness.core.database.dao

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import com.fitness.core.database.entity.ExerciseEntity
import kotlinx.coroutines.flow.Flow

/** 动作历史完成频次与最近使用时间（排除草稿会话）。 */
data class ExerciseUsageStats(
    @ColumnInfo(name = "exercise_id") val exerciseId: Int,
    @ColumnInfo(name = "completion_count") val completionCount: Int,
    @ColumnInfo(name = "last_used_at") val lastUsedAtEpochMs: Long,
)

@Dao
interface ExerciseDao {
    @Query("SELECT COUNT(*) FROM exercises")
    suspend fun count(): Int

    @Query("SELECT COUNT(*) FROM exercises WHERE is_free = 1")
    suspend fun countFree(): Int

    @Query("SELECT COALESCE(MAX(id), 1000) FROM exercises")
    suspend fun maxId(): Int

    @Query("SELECT * FROM exercises ORDER BY is_pinned DESC, id ASC")
    suspend fun getAll(): List<ExerciseEntity>

    @Query("SELECT * FROM exercises WHERE id = :id LIMIT 1")
    suspend fun findById(id: Int): ExerciseEntity?

    @Query("SELECT * FROM exercises WHERE uuid = :uuid LIMIT 1")
    suspend fun findByUuid(uuid: String): ExerciseEntity?

    @Query("SELECT * FROM exercises WHERE is_custom = 1 ORDER BY id ASC")
    suspend fun getCustomExercises(): List<ExerciseEntity>

    @Query("SELECT * FROM exercises WHERE is_custom = 0 AND updated_at > 0 ORDER BY id ASC")
    suspend fun getOverriddenBuiltins(): List<ExerciseEntity>

    @Query(
        """
        SELECT * FROM exercises
        WHERE is_archived = 0
          AND (:query IS NULL OR :query = '' OR name_zh LIKE '%' || :query || '%' OR slug LIKE '%' || :query || '%')
          AND (:bodyPart IS NULL OR body_part = :bodyPart)
          AND (:equipment IS NULL OR equipment = :equipment)
        ORDER BY is_pinned DESC, id ASC
        """,
    )
    suspend fun search(query: String?, bodyPart: String?, equipment: String?): List<ExerciseEntity>

    @Query("SELECT * FROM exercises WHERE is_archived = 0 ORDER BY is_pinned DESC, id ASC")
    suspend fun getActiveExercises(): List<ExerciseEntity>

    @Query("SELECT * FROM exercises WHERE is_archived = 0 ORDER BY is_pinned DESC, id ASC")
    fun observeActiveExercises(): Flow<List<ExerciseEntity>>

    @Query("SELECT * FROM exercises WHERE is_archived = 1 ORDER BY updated_at DESC, id ASC")
    suspend fun getArchivedExercises(): List<ExerciseEntity>

    @Query("SELECT * FROM exercises WHERE is_archived = 1 ORDER BY updated_at DESC, id ASC")
    fun observeArchivedExercises(): Flow<List<ExerciseEntity>>

    @Query(
        """
        SELECT we.exercise_id AS exercise_id,
               COUNT(DISTINCT s.id) AS completion_count,
               MAX(COALESCE(s.finished_at, s.started_at)) AS last_used_at
        FROM workout_exercises we
        INNER JOIN workout_sessions s ON we.session_id = s.id
        WHERE s.is_draft = 0
        GROUP BY we.exercise_id
        """,
    )
    fun observeUsageStats(): Flow<List<ExerciseUsageStats>>

    @Query(
        """
        SELECT we.exercise_id AS exercise_id,
               COUNT(DISTINCT s.id) AS completion_count,
               MAX(COALESCE(s.finished_at, s.started_at)) AS last_used_at
        FROM workout_exercises we
        INNER JOIN workout_sessions s ON we.session_id = s.id
        WHERE s.is_draft = 0
        GROUP BY we.exercise_id
        """,
    )
    suspend fun getUsageStats(): List<ExerciseUsageStats>

    @Query("UPDATE exercises SET is_archived = :isArchived, updated_at = :updatedAt WHERE id = :id")
    suspend fun setArchivedById(id: Int, isArchived: Boolean, updatedAt: Long)

    @Query("UPDATE exercises SET is_pinned = :isPinned, updated_at = :updatedAt WHERE id = :id")
    suspend fun setPinnedById(id: Int, isPinned: Boolean, updatedAt: Long)

    @Query(
        """
        UPDATE exercises SET
            is_pinned = :isPinned,
            default_unit = :defaultUnit,
            barbell_weight_kg = :barbellWeightKg,
            rest_seconds = :restSeconds,
            pinned_note = :pinnedNote,
            updated_at = :updatedAt
        WHERE id = :id
        """,
    )
    suspend fun updateConfig(
        id: Int,
        isPinned: Boolean,
        defaultUnit: String,
        barbellWeightKg: Double,
        restSeconds: Int,
        pinnedNote: String,
        updatedAt: Long,
    )

    @Query(
        """
        UPDATE exercises SET
            name_zh = :nameZh,
            body_part = :bodyPart,
            equipment = :equipment,
            measurement_type = :measurementType,
            is_pinned = :isPinned,
            default_unit = :defaultUnit,
            barbell_weight_kg = :barbellWeightKg,
            rest_seconds = :restSeconds,
            pinned_note = :pinnedNote,
            updated_at = :updatedAt
        WHERE id = :id AND is_custom = 1
        """,
    )
    suspend fun updateCustomExercise(
        id: Int,
        nameZh: String,
        bodyPart: String,
        equipment: String,
        measurementType: String,
        isPinned: Boolean,
        defaultUnit: String,
        barbellWeightKg: Double,
        restSeconds: Int,
        pinnedNote: String,
        updatedAt: Long,
    )

    @Query("SELECT * FROM exercises WHERE id = :id LIMIT 1")
    fun observeById(id: Int): Flow<ExerciseEntity?>

    @Query("SELECT * FROM exercises ORDER BY is_pinned DESC, id ASC")
    fun observeAll(): Flow<List<ExerciseEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(exercises: List<ExerciseEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(exercise: ExerciseEntity)

    @Transaction
    suspend fun insertWithNextId(exercise: ExerciseEntity): Int {
        val nextId = (maxId() + 1).coerceAtLeast(1001)
        upsert(exercise.copy(id = nextId))
        return nextId
    }

    @Query("DELETE FROM exercises WHERE is_custom = 1")
    suspend fun deleteAllCustom()

    @Query(
        """
        UPDATE exercises SET
            is_pinned = :isPinned,
            default_unit = :defaultUnit,
            rest_seconds = :restSeconds,
            barbell_weight_kg = :barbellWeightKg,
            pinned_note = :pinnedNote,
            substitution_ids_json = :substitutionIdsJson,
            updated_at = :updatedAt
        WHERE uuid = :uuid
        """,
    )
    suspend fun applyOverride(
        uuid: String,
        isPinned: Boolean,
        defaultUnit: String,
        restSeconds: Int,
        barbellWeightKg: Double,
        pinnedNote: String,
        substitutionIdsJson: String,
        updatedAt: Long,
    )

    @Query(
        """
        UPDATE exercises SET
            is_pinned = 0,
            default_unit = 'KG',
            barbell_weight_kg = 20.0,
            pinned_note = '',
            updated_at = 0
        WHERE is_custom = 0
        """,
    )
    suspend fun resetBuiltinOverrides()
}
