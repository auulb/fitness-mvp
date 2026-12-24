package com.fitness.core.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.fitness.core.database.entity.WorkoutRecordEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface WorkoutRecordDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(record: WorkoutRecordEntity): Long

    @Query("SELECT * FROM workout_records ORDER BY finishedAtEpochMs DESC, id DESC")
    suspend fun getAll(): List<WorkoutRecordEntity>

    @Query("SELECT * FROM workout_records ORDER BY finishedAtEpochMs DESC, id DESC")
    fun observeAll(): Flow<List<WorkoutRecordEntity>>

    @Query("SELECT COUNT(*) FROM workout_records")
    suspend fun count(): Int

    @Query("SELECT * FROM workout_records WHERE clientUuid = :clientUuid LIMIT 1")
    suspend fun findByClientUuid(clientUuid: String): WorkoutRecordEntity?

    @Query("SELECT * FROM workout_records WHERE finishedAtEpochMs >= :sinceEpochMs ORDER BY finishedAtEpochMs DESC, id DESC")
    suspend fun getSince(sinceEpochMs: Long): List<WorkoutRecordEntity>

    @Query("SELECT * FROM workout_records WHERE finishedAtEpochMs >= :fromInclusive AND finishedAtEpochMs < :toExclusive ORDER BY finishedAtEpochMs DESC, id DESC")
    suspend fun getBetween(fromInclusive: Long, toExclusive: Long): List<WorkoutRecordEntity>
}
