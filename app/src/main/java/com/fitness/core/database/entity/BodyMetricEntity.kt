package com.fitness.core.database.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/** 轻量身体数据记录表（体重/目标体重/体脂率/围度，用于 7 日移动平均线与自重容量公式）。 */
@Entity(
    tableName = "body_metrics",
    indices = [
        Index(value = ["uuid"], unique = true),
        Index(value = ["recorded_at"]),
    ],
)
data class BodyMetricEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val uuid: String,
    @ColumnInfo(name = "recorded_at") val recordedAtEpochMs: Long,
    @ColumnInfo(name = "weight_kg") val weightKg: Double? = null,
    @ColumnInfo(name = "target_weight_kg") val targetWeightKg: Double? = null,
    @ColumnInfo(name = "body_fat_pct") val bodyFatPct: Double? = null,
    @ColumnInfo(name = "chest_cm") val chestCm: Double? = null,
    @ColumnInfo(name = "waist_cm") val waistCm: Double? = null,
    @ColumnInfo(name = "hip_cm") val hipCm: Double? = null,
    @ColumnInfo(name = "arm_cm") val armCm: Double? = null,
    @ColumnInfo(name = "thigh_cm") val thighCm: Double? = null,
    val note: String = "",
    @ColumnInfo(name = "updated_at") val updatedAtEpochMs: Long = recordedAtEpochMs,
)
