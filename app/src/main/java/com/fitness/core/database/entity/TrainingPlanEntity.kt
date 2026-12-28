package com.fitness.core.database.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

private val planDaysJson = Json { ignoreUnknownKeys = true }

/** 预制与自定义训练计划实体（v0.04 扩展：uuid、is_custom、updated_at）。 */
@Entity(
    tableName = "training_plans",
    indices = [
        Index(value = ["slug"], unique = true),
        Index(value = ["uuid"], unique = true),
    ],
)
data class TrainingPlanEntity(
    @PrimaryKey val id: Int,
    val slug: String,
    val name: String,
    val goal: String,
    val location: String,
    val difficulty: String,
    @ColumnInfo(name = "duration_weeks") val durationWeeks: Int,
    @ColumnInfo(name = "sessions_per_week") val sessionsPerWeek: Int,
    @ColumnInfo(name = "estimated_minutes") val estimatedMinutes: Int,
    @ColumnInfo(name = "target_audience") val targetAudience: String,
    @ColumnInfo(name = "required_tier") val requiredTier: String,
    @ColumnInfo(name = "days_json") val daysJson: String,
    @ColumnInfo(name = "uuid", defaultValue = "''") val uuid: String = "builtin-plan-$id",
    @ColumnInfo(name = "is_custom", defaultValue = "0") val isCustom: Boolean = false,
    @ColumnInfo(name = "updated_at", defaultValue = "0") val updatedAtEpochMs: Long = 0L,
    @ColumnInfo(name = "folder_id") val folderId: Long? = null,
    @ColumnInfo(name = "color_hex", defaultValue = "''") val colorHex: String = "",
    @ColumnInfo(name = "source", defaultValue = "'BUILTIN'") val source: String = "BUILTIN",
) {
    val isFree: Boolean
        get() = requiredTier == "FREE"

    val days: List<PlanDay>
        get() = planDaysJson.decodeFromString(ListSerializer(PlanDay.serializer()), daysJson)

    fun findDay(dayIndex: Int): PlanDay? = days.firstOrNull { it.dayIndex == dayIndex }
}
