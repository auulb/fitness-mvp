package com.fitness.core.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.fitness.core.database.entity.TrainingPlanEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface PlanDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(plans: List<TrainingPlanEntity>)

    @Query("SELECT COUNT(*) FROM training_plans")
    suspend fun count(): Int

    @Query("SELECT * FROM training_plans ORDER BY id ASC")
    suspend fun getAll(): List<TrainingPlanEntity>

    @Query("SELECT * FROM training_plans ORDER BY id ASC")
    fun observeAll(): Flow<List<TrainingPlanEntity>>

    @Query("SELECT * FROM training_plans WHERE id = :planId LIMIT 1")
    suspend fun findById(planId: Int): TrainingPlanEntity?

    @Query("SELECT * FROM training_plans WHERE id = :planId LIMIT 1")
    fun observeById(planId: Int): Flow<TrainingPlanEntity?>

    @Query(
        """
        SELECT * FROM training_plans
        WHERE (:goal IS NULL OR goal = :goal)
          AND (:location IS NULL OR location = :location)
          AND (:difficulty IS NULL OR difficulty = :difficulty)
        ORDER BY id ASC
        """,
    )
    fun observeFiltered(goal: String?, location: String?, difficulty: String?): Flow<List<TrainingPlanEntity>>
}
