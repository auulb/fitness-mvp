package com.fitness.core.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import com.fitness.core.database.entity.CarbCycleTemplateEntity
import com.fitness.core.database.entity.CustomFoodEntity
import com.fitness.core.database.entity.DietEntryEntity
import com.fitness.core.database.entity.WaterLogEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface DietDao {
    // 饮食条目
    @Query("SELECT * FROM diet_entries WHERE date_epoch_day = :dateEpochDay ORDER BY updated_at ASC, id ASC")
    fun observeEntriesForDay(dateEpochDay: Long): Flow<List<DietEntryEntity>>

    @Query("SELECT * FROM diet_entries ORDER BY date_epoch_day DESC, id DESC")
    suspend fun getAllEntries(): List<DietEntryEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertEntry(entry: DietEntryEntity): Long

    @Query("DELETE FROM diet_entries WHERE id = :id")
    suspend fun deleteEntryById(id: Long)

    @Query("DELETE FROM diet_entries")
    suspend fun deleteAllEntries()

    // 自定义/收藏食物
    @Query("SELECT * FROM custom_foods ORDER BY is_favorite DESC, updated_at DESC, id DESC")
    fun observeCustomFoods(): Flow<List<CustomFoodEntity>>

    @Query("SELECT * FROM custom_foods ORDER BY is_favorite DESC, updated_at DESC, id DESC")
    suspend fun getAllCustomFoods(): List<CustomFoodEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertCustomFood(food: CustomFoodEntity): Long

    @Query("DELETE FROM custom_foods WHERE id = :id")
    suspend fun deleteCustomFoodById(id: Long)

    @Query("DELETE FROM custom_foods")
    suspend fun deleteAllCustomFoods()

    // 饮水记录
    @Query("SELECT * FROM water_logs WHERE date_epoch_day = :dateEpochDay ORDER BY logged_at ASC, id ASC")
    fun observeWaterLogsForDay(dateEpochDay: Long): Flow<List<WaterLogEntity>>

    @Query("SELECT * FROM water_logs ORDER BY date_epoch_day DESC, logged_at DESC")
    suspend fun getAllWaterLogs(): List<WaterLogEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertWaterLog(log: WaterLogEntity): Long

    @Query("DELETE FROM water_logs WHERE id = :id")
    suspend fun deleteWaterLogById(id: Long)

    @Query("DELETE FROM water_logs WHERE date_epoch_day = :dateEpochDay")
    suspend fun deleteWaterLogsForDay(dateEpochDay: Long)

    @Query("DELETE FROM water_logs")
    suspend fun deleteAllWaterLogs()

    // 碳循环模板
    @Query("SELECT * FROM carb_cycle_templates ORDER BY id ASC")
    fun observeCarbCycleTemplates(): Flow<List<CarbCycleTemplateEntity>>

    @Query("SELECT * FROM carb_cycle_templates ORDER BY id ASC")
    suspend fun getAllCarbCycleTemplates(): List<CarbCycleTemplateEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertCarbCycleTemplate(template: CarbCycleTemplateEntity): Long

    @Query("UPDATE carb_cycle_templates SET is_active = 0")
    suspend fun deactivateAllCarbCycleTemplates()

    @Query("UPDATE carb_cycle_templates SET is_active = 1, updated_at = :updatedAtEpochMs WHERE id = :id")
    suspend fun activateCarbCycleTemplateById(id: Long, updatedAtEpochMs: Long)

    @Transaction
    suspend fun applyCarbCycleTemplateInTransaction(templateId: Long, updatedAtEpochMs: Long) {
        deactivateAllCarbCycleTemplates()
        activateCarbCycleTemplateById(templateId, updatedAtEpochMs)
    }

    @Transaction
    suspend fun upsertCarbCycleTemplatesInTransaction(templates: List<CarbCycleTemplateEntity>) {
        templates.forEach { upsertCarbCycleTemplate(it) }
    }

    @Transaction
    suspend fun seedDefaultCarbCycleTemplatesIfEmpty(templates: List<CarbCycleTemplateEntity>) {
        if (getAllCarbCycleTemplates().isEmpty()) {
            templates.forEach { upsertCarbCycleTemplate(it) }
        }
    }

    @Query("DELETE FROM carb_cycle_templates WHERE id = :id")
    suspend fun deleteCarbCycleTemplateById(id: Long)

    @Query("DELETE FROM carb_cycle_templates")
    suspend fun deleteAllCarbCycleTemplates()
}
