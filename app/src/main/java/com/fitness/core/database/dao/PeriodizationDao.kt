package com.fitness.core.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.fitness.core.database.entity.ExercisePresetPackEntity
import com.fitness.core.database.entity.PeriodizationScheduleEntity
import com.fitness.core.database.entity.TemplateFolderEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface PeriodizationDao {
    // 模板文件夹
    @Query("SELECT * FROM template_folders ORDER BY sort_order ASC, id ASC")
    fun observeFolders(): Flow<List<TemplateFolderEntity>>

    @Query("SELECT * FROM template_folders ORDER BY sort_order ASC, id ASC")
    suspend fun getAllFolders(): List<TemplateFolderEntity>

    @Query("SELECT * FROM template_folders WHERE uuid = :uuid LIMIT 1")
    suspend fun findFolderByUuid(uuid: String): TemplateFolderEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertFolder(folder: TemplateFolderEntity): Long

    @Query("DELETE FROM template_folders WHERE id = :id")
    suspend fun deleteFolderById(id: Long)

    @Query("DELETE FROM template_folders")
    suspend fun deleteAllFolders()

    // 周期编排
    @Query("SELECT * FROM periodization_schedules ORDER BY is_active DESC, updated_at DESC")
    fun observeSchedules(): Flow<List<PeriodizationScheduleEntity>>

    @Query("SELECT * FROM periodization_schedules WHERE is_active = 1 LIMIT 1")
    fun observeActiveSchedule(): Flow<PeriodizationScheduleEntity?>

    @Query("SELECT * FROM periodization_schedules ORDER BY is_active DESC, updated_at DESC")
    suspend fun getAllSchedules(): List<PeriodizationScheduleEntity>

    @Query("SELECT * FROM periodization_schedules WHERE uuid = :uuid LIMIT 1")
    suspend fun findScheduleByUuid(uuid: String): PeriodizationScheduleEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSchedule(schedule: PeriodizationScheduleEntity): Long

    @Query("UPDATE periodization_schedules SET is_active = 0")
    suspend fun deactivateAllSchedules()

    @Query("UPDATE periodization_schedules SET postpone_offset_days = postpone_offset_days + 1, updated_at = :updatedAt WHERE id = :id")
    suspend fun postponeScheduleByOneDay(id: Long, updatedAt: Long)

    @Query("UPDATE periodization_schedules SET postpone_offset_days = :offset, updated_at = :updatedAt WHERE id = :id")
    suspend fun updateSchedulePostponeOffset(id: Long, offset: Int, updatedAt: Long)

    @Query("DELETE FROM periodization_schedules WHERE id = :id")
    suspend fun deleteScheduleById(id: Long)

    @Query("DELETE FROM periodization_schedules")
    suspend fun deleteAllSchedules()

    // 动作预设包
    @Query("SELECT * FROM exercise_preset_packs ORDER BY is_builtin DESC, id ASC")
    fun observePresetPacks(): Flow<List<ExercisePresetPackEntity>>

    @Query("SELECT * FROM exercise_preset_packs ORDER BY is_builtin DESC, id ASC")
    suspend fun getAllPresetPacks(): List<ExercisePresetPackEntity>

    @Query("SELECT * FROM exercise_preset_packs WHERE uuid = :uuid LIMIT 1")
    suspend fun findPresetPackByUuid(uuid: String): ExercisePresetPackEntity?

    @Query("SELECT * FROM exercise_preset_packs WHERE is_warmup_pool = :isWarmup ORDER BY is_builtin DESC, id ASC")
    fun observePresetPacksByWarmup(isWarmup: Boolean): Flow<List<ExercisePresetPackEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPresetPack(pack: ExercisePresetPackEntity): Long

    @Query("DELETE FROM exercise_preset_packs WHERE id = :id")
    suspend fun deletePresetPackById(id: Long)

    @Query("DELETE FROM exercise_preset_packs")
    suspend fun deleteAllPresetPacks()
}
