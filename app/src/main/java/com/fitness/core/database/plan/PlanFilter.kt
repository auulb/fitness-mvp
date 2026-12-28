package com.fitness.core.database.plan

import com.fitness.core.database.entity.TrainingPlanEntity

/** 计划库筛选维度常量与纯函数过滤（null 表示「全部」）。 */
object PlanFilter {
    const val SOURCE_BUILTIN = "BUILTIN"
    const val SOURCE_TEMPLATE = "TEMPLATE"
    const val SOURCE_GENERATED = "GENERATED"

    val GOALS: List<String> = listOf("增肌", "减脂", "塑形", "拉伸")
    val LOCATIONS: List<String> = listOf("居家无器械", "居家哑铃", "健身房")
    val DIFFICULTIES: List<String> = listOf("新手", "进阶")

    /** 精简「器械」维度展示名 ↔ 数据库 location 字段映射（保持 v4/v5 种子兼容）。 */
    val EQUIPMENT_FILTER_OPTIONS: List<Pair<String, String>> = listOf(
        "居家无器械" to "自重/无器械",
        "居家哑铃" to "哑铃",
        "健身房" to "健身房器械",
    )

    fun equipmentLabelForLocation(location: String): Pair<String, String> =
        EQUIPMENT_FILTER_OPTIONS.firstOrNull { it.first == location } ?: (location to location)

    fun filter(
        plans: List<TrainingPlanEntity>,
        goal: String?,
        location: String?,
        difficulty: String?,
        source: String? = null,
        folderId: Long? = null,
    ): List<TrainingPlanEntity> = plans.filter { plan ->
        (goal == null || plan.goal == goal) &&
            (location == null || plan.location == location) &&
            (difficulty == null || plan.difficulty == difficulty) &&
            (source == null || resolveSource(plan) == source) &&
            (folderId == null || plan.folderId == folderId)
    }

    fun resolveSource(plan: TrainingPlanEntity): String = when {
        plan.source == SOURCE_GENERATED -> SOURCE_GENERATED
        plan.source == SOURCE_TEMPLATE -> SOURCE_TEMPLATE
        plan.isCustom -> SOURCE_TEMPLATE
        else -> SOURCE_BUILTIN
    }
}
