package com.fitness.core.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.fitness.core.database.entity.ExercisePrSnapshotEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface ExercisePrDao {
    @Query("SELECT * FROM exercise_pr_snapshots")
    fun observeAll(): Flow<List<ExercisePrSnapshotEntity>>

    @Query("SELECT * FROM exercise_pr_snapshots")
    suspend fun getAll(): List<ExercisePrSnapshotEntity>

    @Query("SELECT * FROM exercise_pr_snapshots WHERE exercise_uuid = :exerciseUuid LIMIT 1")
    fun observeByExerciseUuid(exerciseUuid: String): Flow<ExercisePrSnapshotEntity?>

    @Query("SELECT * FROM exercise_pr_snapshots WHERE exercise_uuid = :exerciseUuid LIMIT 1")
    suspend fun findByExerciseUuid(exerciseUuid: String): ExercisePrSnapshotEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(snapshot: ExercisePrSnapshotEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(snapshots: List<ExercisePrSnapshotEntity>)

    @Query("DELETE FROM exercise_pr_snapshots WHERE exercise_uuid = :exerciseUuid")
    suspend fun deleteByExerciseUuid(exerciseUuid: String)

    @Query("DELETE FROM exercise_pr_snapshots")
    suspend fun deleteAll()
}
