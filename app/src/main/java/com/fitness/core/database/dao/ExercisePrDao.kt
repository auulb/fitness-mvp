package com.fitness.core.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.fitness.core.database.entity.ExercisePrSnapshotEntity
import com.fitness.core.database.entity.WorkoutExerciseEntity
import com.fitness.core.database.entity.WorkoutSessionEntity
import com.fitness.core.database.entity.WorkoutSetEntity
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

    // --- Read/Update helpers owned by Ticket 06 (avoids touching WorkoutSessionDao) ---

    @Query("SELECT * FROM workout_sessions WHERE is_draft = 0 ORDER BY COALESCE(finished_at, started_at) DESC, id DESC")
    fun observeCompletedSessions(): Flow<List<WorkoutSessionEntity>>

    @Query("SELECT * FROM workout_sessions WHERE is_draft = 0 ORDER BY COALESCE(finished_at, started_at) DESC, id DESC")
    suspend fun getCompletedSessions(): List<WorkoutSessionEntity>

    @Query("SELECT * FROM workout_exercises")
    fun observeAllWorkoutExercises(): Flow<List<WorkoutExerciseEntity>>

    @Query("SELECT * FROM workout_exercises")
    suspend fun getAllWorkoutExercises(): List<WorkoutExerciseEntity>

    @Query("SELECT * FROM workout_exercises WHERE exercise_id = :exerciseId")
    fun observeWorkoutExercisesByExerciseId(exerciseId: Int): Flow<List<WorkoutExerciseEntity>>

    @Query("SELECT * FROM workout_exercises WHERE exercise_id = :exerciseId")
    suspend fun getWorkoutExercisesByExerciseId(exerciseId: Int): List<WorkoutExerciseEntity>

    @Query("SELECT * FROM workout_sets ORDER BY set_index ASC")
    fun observeAllWorkoutSets(): Flow<List<WorkoutSetEntity>>

    @Query("SELECT * FROM workout_sets WHERE workout_exercise_id IN (:workoutExerciseIds) ORDER BY set_index ASC")
    suspend fun getSetsByWorkoutExerciseIds(workoutExerciseIds: List<Long>): List<WorkoutSetEntity>

    @Update
    suspend fun updateSets(sets: List<WorkoutSetEntity>)

    @Query(
        """
        UPDATE workout_sets
        SET is_done = 1, updated_at = :updatedAt
        WHERE workout_exercise_id IN (
            SELECT id FROM workout_exercises WHERE session_id = :sessionId
        )
        """,
    )
    suspend fun markAllSetsDoneForSession(sessionId: Long, updatedAt: Long): Int
}
