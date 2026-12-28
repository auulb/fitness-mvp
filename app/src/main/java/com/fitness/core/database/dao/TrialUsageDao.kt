package com.fitness.core.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.fitness.core.database.entity.TrialUsageEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface TrialUsageDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(usage: TrialUsageEntity)

    @Query("SELECT EXISTS(SELECT 1 FROM trial_usages WHERE planId = :planId AND dayIndex = :dayIndex)")
    suspend fun hasUsed(planId: Int, dayIndex: Int): Boolean

    @Query("SELECT * FROM trial_usages WHERE planId = :planId ORDER BY dayIndex ASC")
    fun observeForPlan(planId: Int): Flow<List<TrialUsageEntity>>

    @Query("SELECT * FROM trial_usages")
    fun observeAll(): Flow<List<TrialUsageEntity>>
}
