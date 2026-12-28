package com.fitness.core.database.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/** 个人模板文件夹（v0.04a / DB v5）。 */
@Entity(
    tableName = "template_folders",
    indices = [
        Index(value = ["uuid"], unique = true),
    ],
)
data class TemplateFolderEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val uuid: String,
    val name: String,
    @ColumnInfo(name = "color_hex") val colorHex: String = "",
    @ColumnInfo(name = "sort_order") val sortOrder: Int = 0,
    @ColumnInfo(name = "updated_at") val updatedAtEpochMs: Long = 0L,
)

/** 周期编排表：支持固定周循环（WEEKLY）与自定义 N 天滚动循环（ROLLING）+ 一键顺延偏移量。 */
@Entity(
    tableName = "periodization_schedules",
    indices = [
        Index(value = ["uuid"], unique = true),
    ],
)
data class PeriodizationScheduleEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val uuid: String,
    val name: String,
    @ColumnInfo(name = "schedule_type") val scheduleType: String = "WEEKLY",
    @ColumnInfo(name = "cycle_length_days") val cycleLengthDays: Int = 7,
    @ColumnInfo(name = "slots_json") val slotsJson: String = "[]",
    @ColumnInfo(name = "anchor_date_epoch_day") val anchorDateEpochDay: Long = 0L,
    @ColumnInfo(name = "postpone_offset_days") val postponeOffsetDays: Int = 0,
    @ColumnInfo(name = "is_active") val isActive: Boolean = false,
    @ColumnInfo(name = "updated_at") val updatedAtEpochMs: Long = 0L,
)

/** 动作预设包（供本地智能计划 5 步向导使用，含独立热身池标志）。 */
@Entity(
    tableName = "exercise_preset_packs",
    indices = [
        Index(value = ["uuid"], unique = true),
    ],
)
data class ExercisePresetPackEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val uuid: String,
    val name: String,
    @ColumnInfo(name = "body_part_focus") val bodyPartFocus: String = "",
    @ColumnInfo(name = "exercise_uuids_json") val exerciseUuidsJson: String = "[]",
    @ColumnInfo(name = "is_warmup_pool") val isWarmupPool: Boolean = false,
    @ColumnInfo(name = "is_builtin") val isBuiltin: Boolean = false,
    @ColumnInfo(name = "updated_at") val updatedAtEpochMs: Long = 0L,
)
