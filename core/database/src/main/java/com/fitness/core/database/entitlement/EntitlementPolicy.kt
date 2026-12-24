package com.fitness.core.database.entitlement

/**
 * 集中档位能力策略（对齐规格 3.1 权益矩阵）：
 * 避免各处散落 `tier != Tier.FREE` 魔法判断导致边界语义分叉。
 */
object EntitlementPolicy {
    fun canCustomizeWorkout(tier: Tier): Boolean = tier != Tier.FREE

    fun canViewMonthlyStats(tier: Tier): Boolean = tier != Tier.FREE

    fun canViewDepthReport(tier: Tier): Boolean = tier == Tier.MAX
}

fun Tier.canCustomizeWorkout(): Boolean = EntitlementPolicy.canCustomizeWorkout(this)
fun Tier.canViewMonthlyStats(): Boolean = EntitlementPolicy.canViewMonthlyStats(this)
fun Tier.canViewDepthReport(): Boolean = EntitlementPolicy.canViewDepthReport(this)
