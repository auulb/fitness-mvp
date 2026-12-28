package com.fitness.core.database.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * 规范化训练会话表（v0.04）。
 * - planId 为空表示「自由/空白训练」；
 * - 本地同时最多保留 1 条 isDraft = true 的草稿会话（显式恢复/放弃）。
 */
@Entity(
    tableName = "workout_sessions",
    indices = [
        Index(value = ["uuid"], unique = true),
        Index(value = ["is_draft", "updated_at"]),
        Index(value = ["finished_at"]),
    ],
)
data class WorkoutSessionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val uuid: String,
    val title: String,
    @ColumnInfo(name = "plan_id") val planId: Int? = null,
    @ColumnInfo(name = "day_index") val dayIndex: Int? = null,
    @ColumnInfo(name = "started_at") val startedAtEpochMs: Long,
    @ColumnInfo(name = "finished_at") val finishedAtEpochMs: Long? = null,
    @ColumnInfo(name = "duration_sec") val durationSec: Int = 0,
    val note: String = "",
    @ColumnInfo(name = "is_draft") val isDraft: Boolean = true,
    @ColumnInfo(name = "updated_at") val updatedAtEpochMs: Long = startedAtEpochMs,
    @ColumnInfo(name = "session_type", defaultValue = "'STRENGTH'") val sessionType: String = "STRENGTH",
    @ColumnInfo(name = "cardio_mode") val cardioMode: String? = null,
    @ColumnInfo(name = "cardio_activity") val cardioActivity: String? = null,
    @ColumnInfo(name = "distance_m") val distanceM: Double? = null,
    @ColumnInfo(name = "calories_kcal") val caloriesKcal: Int? = null,
    @ColumnInfo(name = "is_calorie_estimate", defaultValue = "0") val isCalorieEstimate: Boolean = false,
    @ColumnInfo(name = "avg_heart_rate") val avgHeartRate: Int? = null,
)

/**
 * 会话内的动作实例表（v0.04）。
 * 外键级联删除，保证删除会话时不留孤儿动作与组记录。
 */
@Entity(
    tableName = "workout_exercises",
    foreignKeys = [
        ForeignKey(
            entity = WorkoutSessionEntity::class,
            parentColumns = ["id"],
            childColumns = ["session_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(value = ["uuid"], unique = true),
        Index(value = ["session_id", "order_index"]),
        Index(value = ["exercise_id"]),
    ],
)
data class WorkoutExerciseEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val uuid: String,
    @ColumnInfo(name = "session_id") val sessionId: Long,
    @ColumnInfo(name = "exercise_id") val exerciseId: Int,
    @ColumnInfo(name = "order_index") val orderIndex: Int,
    val unit: String = WeightUnit.KG.name,
    @ColumnInfo(name = "measurement_type") val measurementType: String = MeasurementType.STRENGTH.name,
    @ColumnInfo(name = "rest_sec") val restSec: Int = 90,
    @ColumnInfo(name = "superset_group") val supersetGroup: Int? = null,
    val note: String = "",
    @ColumnInfo(name = "updated_at") val updatedAtEpochMs: Long = 0L,
)

/**
 * 逐组训练明细表（v0.04）。
 * 支撑历史自动回填、单动作 1RM/容量曲线、无损 JSON 备份与 CSV 流水导出。
 */
@Entity(
    tableName = "workout_sets",
    foreignKeys = [
        ForeignKey(
            entity = WorkoutExerciseEntity::class,
            parentColumns = ["id"],
            childColumns = ["workout_exercise_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(value = ["uuid"], unique = true),
        Index(value = ["workout_exercise_id", "set_index"]),
    ],
)
data class WorkoutSetEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val uuid: String,
    @ColumnInfo(name = "workout_exercise_id") val workoutExerciseId: Long,
    @ColumnInfo(name = "set_index") val setIndex: Int,
    @ColumnInfo(name = "set_type") val setType: String = SetType.WORKING.name,
    @ColumnInfo(name = "weight_kg") val weightKg: Double? = null,
    val reps: Int? = null,
    @ColumnInfo(name = "duration_sec") val durationSec: Int? = null,
    @ColumnInfo(name = "distance_m") val distanceM: Double? = null,
    val side: String = SetSide.BOTH.name,
    val feel: String? = null,
    val rpe: Double? = null,
    @ColumnInfo(name = "is_done") val isDone: Boolean = false,
    val note: String = "",
    @ColumnInfo(name = "updated_at") val updatedAtEpochMs: Long = 0L,
)
