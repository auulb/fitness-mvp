package com.fitness.core.database.entity

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** 训练计划内单个动作的组次与休息编排。 */
@Serializable
data class PlanExerciseItem(
    @SerialName("exercise_id") val exerciseId: Int,
    val sets: Int,
    val reps: Int,
    @SerialName("rest_seconds") val restSeconds: Int,
)

/** 训练计划内的一个训练日（Day 1、Day 2 ……）。 */
@Serializable
data class PlanDay(
    @SerialName("day_index") val dayIndex: Int,
    val title: String,
    val exercises: List<PlanExerciseItem>,
)
