package com.fitness.core.database.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * 本地跟练记录（规格 2：一次跟练产生一条 WorkoutRecord，归属本地用户，登录后可上传同步）。
 * clientUuid 唯一约束用于本地去重与后续云端幂等合并。
 * isSynced 供 T04 云同步标记是否已上传（原 uploadedToCloud 字段保留兼容 T01）。
 */
@Entity(
    tableName = "workout_records",
    indices = [Index(value = ["clientUuid"], unique = true)],
)
data class WorkoutRecordEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val clientUuid: String,
    val planSlug: String,
    val durationSeconds: Int,
    val completedSets: Int,
    val volumeKg: Double,
    val finishedAtEpochMs: Long,
    val uploadedToCloud: Boolean = false,
    @ColumnInfo(name = "bodyParts", defaultValue = "''") val bodyParts: String = "",
    @ColumnInfo(name = "isSynced", defaultValue = "0") val isSynced: Boolean = false,
    val planId: Int? = null,
    val dayIndex: Int? = null,
)
