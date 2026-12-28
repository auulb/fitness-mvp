package com.fitness.core.database.plan

import com.fitness.core.database.entity.TrainingPlanEntity

/** 计划库筛选维度常量与纯函数过滤（null 表示「全部」）。 */
object PlanFilter {
    val GOALS: List<String> = listOf("增肌", "减脂", "塑形", "拉伸")
    val LOCATIONS: List<String> = listOf("居家无器械", "居家哑铃", "健身房")
    val DIFFICULTIES: List<String> = listOf("新手", "进阶")

    fun filter(
        plans: List<TrainingPlanEntity>,
        goal: String?,
        location: String?,
        difficulty: String?,
    ): List<TrainingPlanEntity> = plans.filter { plan ->
        (goal == null || plan.goal == goal) &&
            (location == null || plan.location == location) &&
            (difficulty == null || plan.difficulty == difficulty)
    }
}
