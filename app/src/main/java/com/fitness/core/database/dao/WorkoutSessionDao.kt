package com.fitness.core.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.fitness.core.database.entity.WorkoutExerciseEntity
import com.fitness.core.database.entity.WorkoutSessionEntity
import com.fitness.core.database.entity.WorkoutSetEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface WorkoutSessionDao {
    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertSession(session: WorkoutSessionEntity): Long

    @Update
    suspend fun updateSession(session: WorkoutSessionEntity)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertWorkoutExercise(exercise: WorkoutExerciseEntity): Long

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertSets(sets: List<WorkoutSetEntity>)

    @Query("SELECT * FROM workout_sessions WHERE is_draft = 1 ORDER BY updated_at DESC LIMIT 1")
    fun observeActiveDraft(): Flow<WorkoutSessionEntity?>

    @Query("SELECT * FROM workout_sessions WHERE is_draft = 1 ORDER BY updated_at DESC LIMIT 1")
    suspend fun getActiveDraft(): WorkoutSessionEntity?

    @Query("SELECT * FROM workout_sessions ORDER BY started_at DESC")
    suspend fun getAllSessions(): List<WorkoutSessionEntity>

    @Query("SELECT * FROM workout_sessions WHERE is_draft = 0 AND finished_at IS NOT NULL AND finished_at >= :sinceEpochMs ORDER BY finished_at ASC")
    suspend fun getCompletedSessionsSince(sinceEpochMs: Long): List<WorkoutSessionEntity>

    @Query("SELECT * FROM workout_sessions WHERE uuid = :uuid LIMIT 1")
    suspend fun findSessionByUuid(uuid: String): WorkoutSessionEntity?

    @Query("SELECT COUNT(*) FROM workout_sessions WHERE is_draft = 0")
    fun observeCompletedCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM workout_sets WHERE is_done = 1")
    fun observeCompletedSetCount(): Flow<Int>

    @Query("SELECT * FROM workout_exercises WHERE session_id = :sessionId ORDER BY order_index ASC")
    suspend fun getExercisesForSession(sessionId: Long): List<WorkoutExerciseEntity>

    @Query("SELECT * FROM workout_sets WHERE workout_exercise_id = :workoutExerciseId ORDER BY set_index ASC")
    suspend fun getSetsForExercise(workoutExerciseId: Long): List<WorkoutSetEntity>

    /** 供 PR3 历史自动回填：查某动作最近一次已完成训练里的所有组明细。 */
    @Query(
        """
        SELECT ws.* FROM workout_sets ws
        INNER JOIN workout_exercises we ON ws.workout_exercise_id = we.id
        INNER JOIN workout_sessions s ON we.session_id = s.id
        WHERE we.exercise_id = :exerciseId
          AND s.is_draft = 0
          AND we.id = (
              SELECT we2.id FROM workout_exercises we2
              INNER JOIN workout_sessions s2 ON we2.session_id = s2.id
              WHERE we2.exercise_id = :exerciseId AND s2.is_draft = 0
              ORDER BY COALESCE(s2.finished_at, s2.started_at) DESC, we2.id DESC
              LIMIT 1
          )
        ORDER BY ws.set_index ASC
        """,
    )
    suspend fun getLastCompletedSetsForExercise(exerciseId: Int): List<WorkoutSetEntity>

    @Query("DELETE FROM workout_sessions WHERE uuid = :uuid")
    suspend fun deleteSessionByUuid(uuid: String)

    @Query("DELETE FROM workout_sessions WHERE is_draft = 1")
    suspend fun deleteAllDrafts()

    @Query("DELETE FROM workout_sessions")
    suspend fun deleteAllSessions()
}
