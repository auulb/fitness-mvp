package com.fitness.core.engine

/** Kotlin 参考实现占位（ADR-0002：上线前与 Rust 实现做同接口基准对比）。 */
class KotlinAdaptiveEngine : AdaptiveEngine {
    override fun generatePlan(request: AdaptivePlanRequest, seed: Long): AdaptivePlan =
        AdaptivePlan(
            engineTag = "kotlin-reference",
            weekCount = 4,
            summary = "目标=${request.goal}，每周${request.daysPerWeek}练",
        )
}
