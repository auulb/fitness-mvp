package com.fitness.core.database.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/** HIIT 计时器可复用模板表（v0.04a / DB v5）。 */
@Entity(
    tableName = "hiit_templates",
    indices = [
        Index(value = ["uuid"], unique = true),
    ],
)
data class HiitTemplateEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val uuid: String,
    val name: String,
    @ColumnInfo(name = "warmup_sec") val warmupSec: Int = 30,
    @ColumnInfo(name = "work_sec") val workSec: Int = 40,
    @ColumnInfo(name = "rest_sec") val restSec: Int = 20,
    val rounds: Int = 8,
    val cycles: Int = 1,
    @ColumnInfo(name = "round_rest_sec") val roundRestSec: Int = 60,
    @ColumnInfo(name = "cooldown_sec") val cooldownSec: Int = 30,
    @ColumnInfo(name = "updated_at") val updatedAtEpochMs: Long = 0L,
)

/** 训练备忘录表（支持置顶、搜索与 Markdown/TXT 导出）。 */
@Entity(
    tableName = "training_memos",
    indices = [
        Index(value = ["uuid"], unique = true),
    ],
)
data class TrainingMemoEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val uuid: String,
    val title: String,
    val content: String,
    val tags: String = "",
    @ColumnInfo(name = "is_pinned") val isPinned: Boolean = false,
    @ColumnInfo(name = "created_at") val createdAtEpochMs: Long = 0L,
    @ColumnInfo(name = "updated_at") val updatedAtEpochMs: Long = 0L,
)
