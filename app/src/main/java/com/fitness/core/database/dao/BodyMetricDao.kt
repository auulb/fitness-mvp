package com.fitness.core.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.fitness.core.database.entity.BodyMetricEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface BodyMetricDao {
    @Query("SELECT * FROM body_metrics ORDER BY recorded_at DESC, id DESC")
    fun observeAll(): Flow<List<BodyMetricEntity>>

    @Query("SELECT * FROM body_metrics ORDER BY recorded_at ASC, id ASC")
    suspend fun getAllAscending(): List<BodyMetricEntity>

    @Query("SELECT * FROM body_metrics WHERE weight_kg IS NOT NULL ORDER BY recorded_at DESC LIMIT 1")
    fun observeLatestWeight(): Flow<BodyMetricEntity?>

    @Query("SELECT * FROM body_metrics WHERE weight_kg IS NOT NULL AND recorded_at <= :atEpochMs ORDER BY recorded_at DESC LIMIT 1")
    suspend fun getLatestWeightAtOrBefore(atEpochMs: Long): BodyMetricEntity?

    @Query("SELECT * FROM body_metrics WHERE uuid = :uuid LIMIT 1")
    suspend fun findByUuid(uuid: String): BodyMetricEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(metric: BodyMetricEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(metrics: List<BodyMetricEntity>)

    @Query("DELETE FROM body_metrics WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM body_metrics")
    suspend fun deleteAll()
}
