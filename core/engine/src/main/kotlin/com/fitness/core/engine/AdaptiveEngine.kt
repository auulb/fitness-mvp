package com.fitness.core.engine

/**
 * 自适应计划引擎统一接口（ADR-0002：Kotlin 参考实现与 Rust UniFFI 实现可切换，接口不变）。
 * 完整字段与约束算法由后续自适应引擎票据扩展。
 */
interface AdaptiveEngine {
    fun generatePlan(request: AdaptivePlanRequest, seed: Long): AdaptivePlan
}

data class AdaptivePlanRequest(
    val goal: String,
    val equipment: List<String>,
    val daysPerWeek: Int,
    val durationMinutesPerSession: Int,
)

data class AdaptivePlan(
    val engineTag: String,
    val weekCount: Int,
    val summary: String,
)
