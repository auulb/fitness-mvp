package com.fitness.core.database.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/** 固定超级组定义表（v0.04a / DB v5）。 */
@Entity(
    tableName = "superset_groups",
    indices = [
        Index(value = ["uuid"], unique = true),
    ],
)
data class SupersetGroupEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val uuid: String,
    val name: String,
    val note: String = "",
    @ColumnInfo(name = "rest_sec") val restSec: Int = 90,
    @ColumnInfo(name = "created_at") val createdAtEpochMs: Long = 0L,
    @ColumnInfo(name = "updated_at") val updatedAtEpochMs: Long = 0L,
)

/** 固定超级组成员关系表（随超级组级联删除）。 */
@Entity(
    tableName = "superset_group_items",
    foreignKeys = [
        ForeignKey(
            entity = SupersetGroupEntity::class,
            parentColumns = ["id"],
            childColumns = ["group_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(value = ["group_id", "order_index"]),
        Index(value = ["exercise_uuid"]),
    ],
)
data class SupersetGroupItemEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "group_id") val groupId: Long,
    @ColumnInfo(name = "exercise_uuid") val exerciseUuid: String,
    @ColumnInfo(name = "order_index") val orderIndex: Int,
    @ColumnInfo(name = "default_sets") val defaultSets: Int = 3,
    @ColumnInfo(name = "default_reps") val defaultReps: Int = 10,
    @ColumnInfo(name = "rest_sec") val restSec: Int = 0,
)
