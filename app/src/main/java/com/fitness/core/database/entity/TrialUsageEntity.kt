package com.fitness.core.database.entity

import androidx.room.Entity

/**
 * 付费计划首个训练日（体验日）体验记录（规格 4.2 PlanDetail）。
 * (planId, dayIndex) 复合主键保证同一计划同一训练日仅记录一次体验。
 */
@Entity(
    tableName = "trial_usages",
    primaryKeys = ["planId", "dayIndex"],
)
data class TrialUsageEntity(
    val planId: Int,
    val dayIndex: Int,
    val usedAtEpochMs: Long,
)
