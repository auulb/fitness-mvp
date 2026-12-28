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

    @Query("SELECT * FROM exercises ORDER BY id ASC")
    suspend fun getAll(): List<ExerciseEntity>

    @Query("SELECT * FROM exercises WHERE id = :id LIMIT 1")
    suspend fun findById(id: Int): ExerciseEntity?

    @Query(
        """
        SELECT * FROM exercises
        WHERE (:query IS NULL OR :query = '' OR name_zh LIKE '%' || :query || '%' OR slug LIKE '%' || :query || '%')
          AND (:bodyPart IS NULL OR body_part = :bodyPart)
          AND (:equipment IS NULL OR equipment = :equipment)
        ORDER BY id ASC
        """,
    )
    suspend fun search(query: String?, bodyPart: String?, equipment: String?): List<ExerciseEntity>

    @Query("SELECT * FROM exercises WHERE id = :id LIMIT 1")
    fun observeById(id: Int): Flow<ExerciseEntity?>

    @Query("SELECT * FROM exercises ORDER BY id ASC")
    fun observeAll(): Flow<List<ExerciseEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(exercises: List<ExerciseEntity>)
}
