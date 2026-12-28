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

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(plan: TrainingPlanEntity)

    @Query("SELECT COALESCE(MAX(id), 1000) FROM training_plans")
    suspend fun maxId(): Int

    @Query("SELECT COUNT(*) FROM training_plans")
    suspend fun count(): Int

    @Query("SELECT * FROM training_plans ORDER BY id ASC")
    suspend fun getAll(): List<TrainingPlanEntity>

    @Query("SELECT * FROM training_plans WHERE is_custom = 1 ORDER BY id ASC")
    suspend fun getCustomPlans(): List<TrainingPlanEntity>

    @Query("SELECT * FROM training_plans WHERE uuid = :uuid LIMIT 1")
    suspend fun findByUuid(uuid: String): TrainingPlanEntity?

    @Query("DELETE FROM training_plans WHERE is_custom = 1")
    suspend fun deleteAllCustom()

    @Query("DELETE FROM training_plans WHERE id = :planId AND is_custom = 1")
    suspend fun deleteCustomById(planId: Int)

    @Query("UPDATE training_plans SET folder_id = :folderId, color_hex = :colorHex, updated_at = :updatedAt WHERE id = :planId")
    suspend fun updateOrganization(planId: Int, folderId: Long?, colorHex: String, updatedAt: Long)

    @Query("UPDATE training_plans SET folder_id = NULL, updated_at = :updatedAt WHERE folder_id = :folderId")
    suspend fun clearFolderFromPlans(folderId: Long, updatedAt: Long)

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
