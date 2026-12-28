package com.fitness.core.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.fitness.core.database.entity.ExerciseEntity
import kotlinx.coroutines.flow.Flow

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
        WHERE (:query IS NULL OR :query = '' OR name_zh LIKE '%' || :query || '%' OR slug LIKE '%' || :query || '%')
          AND (:bodyPart IS NULL OR body_part = :bodyPart)
          AND (:equipment IS NULL OR equipment = :equipment)
        ORDER BY is_pinned DESC, id ASC
        """,
    )
    suspend fun search(query: String?, bodyPart: String?, equipment: String?): List<ExerciseEntity>

    @Query("SELECT * FROM exercises WHERE id = :id LIMIT 1")
    fun observeById(id: Int): Flow<ExerciseEntity?>

    @Query("SELECT * FROM exercises ORDER BY is_pinned DESC, id ASC")
    fun observeAll(): Flow<List<ExerciseEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(exercises: List<ExerciseEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(exercise: ExerciseEntity)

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
