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

    /** 云端拉取记录落库：仅插入本地不存在的 clientUuid，不覆盖本地已有行（不改表结构/版本）。 */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAllIgnore(records: List<WorkoutRecordEntity>): List<Long>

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

    /** T04：查询本地尚未同步云端的记录。 */
    @Query("SELECT * FROM workout_records WHERE isSynced = 0 ORDER BY finishedAtEpochMs ASC, id ASC")
    suspend fun getUnsynced(): List<WorkoutRecordEntity>

    @Query("SELECT COUNT(*) FROM workout_records WHERE isSynced = 0")
    suspend fun countUnsynced(): Int

    @Query("SELECT COUNT(*) FROM workout_records WHERE isSynced = 0")
    fun observeUnsyncedCount(): Flow<Int>

    /** T04：云端确认后批量标记已同步（isSynced 与兼容字段 uploadedToCloud 同步置真）。 */
    @Query("UPDATE workout_records SET isSynced = 1, uploadedToCloud = 1 WHERE clientUuid IN (:clientUuids)")
    suspend fun markSyncedByClientUuids(clientUuids: List<String>): Int

    /** T10：账号注销时清空本地打卡记录（不改表结构/版本，预置种子表不动）。 */
    @Query("DELETE FROM workout_records")
    suspend fun deleteAll()
}
