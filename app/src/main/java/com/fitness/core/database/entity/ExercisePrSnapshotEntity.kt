package com.fitness.core.database.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

/** 预计算动作 PR 快照表（完训/导入/重建时更新，列表徽章零卡顿读取）。 */
@Entity(tableName = "exercise_pr_snapshots")
data class ExercisePrSnapshotEntity(
    @PrimaryKey
    @ColumnInfo(name = "exercise_uuid")
    val exerciseUuid: String,
    @ColumnInfo(name = "exercise_id") val exerciseId: Int,
    @ColumnInfo(name = "max_weight_kg") val maxWeightKg: Double = 0.0,
    @ColumnInfo(name = "max_weight_session_uuid") val maxWeightSessionUuid: String = "",
    @ColumnInfo(name = "max_weight_date_epoch_ms") val maxWeightDateEpochMs: Long = 0L,
    @ColumnInfo(name = "max_volume_kg") val maxVolumeKg: Double = 0.0,
    @ColumnInfo(name = "max_volume_session_uuid") val maxVolumeSessionUuid: String = "",
    @ColumnInfo(name = "max_volume_date_epoch_ms") val maxVolumeDateEpochMs: Long = 0L,
    @ColumnInfo(name = "best_e1rm_kg") val bestE1rmKg: Double = 0.0,
    @ColumnInfo(name = "best_e1rm_session_uuid") val bestE1rmSessionUuid: String = "",
    @ColumnInfo(name = "best_e1rm_date_epoch_ms") val bestE1rmDateEpochMs: Long = 0L,
    @ColumnInfo(name = "updated_at") val updatedAtEpochMs: Long = 0L,
)
