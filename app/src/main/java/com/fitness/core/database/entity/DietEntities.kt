package com.fitness.core.database.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/** 极简饮食记录表（默认关闭模块使用）。 */
@Entity(
    tableName = "diet_entries",
    indices = [
        Index(value = ["uuid"], unique = true),
        Index(value = ["date_epoch_day"]),
    ],
)
data class DietEntryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val uuid: String,
    @ColumnInfo(name = "date_epoch_day") val dateEpochDay: Long,
    @ColumnInfo(name = "meal_type") val mealType: String = "LUNCH",
    val name: String,
    @ColumnInfo(name = "protein_g") val proteinG: Double = 0.0,
    @ColumnInfo(name = "carbs_g") val carbsG: Double = 0.0,
    @ColumnInfo(name = "fat_g") val fatG: Double = 0.0,
    @ColumnInfo(name = "calories_kcal") val caloriesKcal: Int = 0,
    val note: String = "",
    @ColumnInfo(name = "updated_at") val updatedAtEpochMs: Long = 0L,
)

/** 个人自定义与常用收藏食物表。 */
@Entity(
    tableName = "custom_foods",
    indices = [
        Index(value = ["uuid"], unique = true),
    ],
)
data class CustomFoodEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val uuid: String,
    val name: String,
    @ColumnInfo(name = "serving_desc") val servingDesc: String = "1 份",
    @ColumnInfo(name = "protein_g") val proteinG: Double = 0.0,
    @ColumnInfo(name = "carbs_g") val carbsG: Double = 0.0,
    @ColumnInfo(name = "fat_g") val fatG: Double = 0.0,
    @ColumnInfo(name = "calories_kcal") val caloriesKcal: Int = 0,
    @ColumnInfo(name = "is_favorite") val isFavorite: Boolean = false,
    @ColumnInfo(name = "updated_at") val updatedAtEpochMs: Long = 0L,
)

/** 饮水打卡记录表。 */
@Entity(
    tableName = "water_logs",
    indices = [
        Index(value = ["uuid"], unique = true),
        Index(value = ["date_epoch_day"]),
    ],
)
data class WaterLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val uuid: String,
    @ColumnInfo(name = "date_epoch_day") val dateEpochDay: Long,
    @ColumnInfo(name = "amount_ml") val amountMl: Int,
    @ColumnInfo(name = "logged_at") val loggedAtEpochMs: Long,
    @ColumnInfo(name = "updated_at") val updatedAtEpochMs: Long = loggedAtEpochMs,
)

/** 三档碳循环模板表（HIGH / MEDIUM / LOW）。 */
@Entity(
    tableName = "carb_cycle_templates",
    indices = [
        Index(value = ["uuid"], unique = true),
    ],
)
data class CarbCycleTemplateEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val uuid: String,
    val name: String,
    val tier: String = "MEDIUM",
    @ColumnInfo(name = "protein_g") val proteinG: Double = 0.0,
    @ColumnInfo(name = "carbs_g") val carbsG: Double = 0.0,
    @ColumnInfo(name = "fat_g") val fatG: Double = 0.0,
    @ColumnInfo(name = "calories_kcal") val caloriesKcal: Int = 0,
    @ColumnInfo(name = "is_active") val isActive: Boolean = false,
    @ColumnInfo(name = "updated_at") val updatedAtEpochMs: Long = 0L,
)
