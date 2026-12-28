package com.fitness.core.database.entitlement

/** 订阅套餐档位（对齐规格 3.1 / user_entitlements.tier CHECK 约束 FREE/PRO/MAX）。 */
enum class Tier(val displayName: String) {
    FREE("Free"),
    PRO("Pro"),
    MAX("Max"),
}
