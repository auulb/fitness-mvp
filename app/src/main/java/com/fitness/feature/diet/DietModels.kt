package com.fitness.feature.diet

enum class DietTab(val label: String) {
    TODAY("今日"),
    FOODS("常用食物"),
    CARB_CYCLE("碳循环"),
}

enum class MealType(val label: String) {
    BREAKFAST("早餐"),
    LUNCH("午餐"),
    DINNER("晚餐"),
    SNACK("加餐"),
    ;

    companion object {
        fun fromToken(raw: String?): MealType =
            entries.firstOrNull { it.name.equals(raw?.trim(), ignoreCase = true) } ?: LUNCH
    }
}

enum class CarbCycleTier(
    val label: String,
    val description: String,
    val proteinPerKg: Double,
    val carbsPerKg: Double,
    val fatPerKg: Double,
    val manualProteinG: Double,
    val manualCarbsG: Double,
    val manualFatG: Double,
) {
    HIGH(
        label = "高碳日",
        description = "适合大肌群训练日，补糖恢复",
        proteinPerKg = 2.0,
        carbsPerKg = 4.0,
        fatPerKg = 0.6,
        manualProteinG = 150.0,
        manualCarbsG = 280.0,
        manualFatG = 50.0,
    ),
    MEDIUM(
        label = "中碳日",
        description = "适合常规训练日，均衡供能",
        proteinPerKg = 2.0,
        carbsPerKg = 2.5,
        fatPerKg = 0.8,
        manualProteinG = 150.0,
        manualCarbsG = 180.0,
        manualFatG = 60.0,
    ),
    LOW(
        label = "低碳日",
        description = "适合休息或有氧日，控碳减脂",
        proteinPerKg = 2.2,
        carbsPerKg = 1.0,
        fatPerKg = 1.0,
        manualProteinG = 160.0,
        manualCarbsG = 80.0,
        manualFatG = 75.0,
    ),
    ;

    companion object {
        fun fromToken(raw: String?): CarbCycleTier =
            entries.firstOrNull { it.name.equals(raw?.trim(), ignoreCase = true) } ?: MEDIUM
    }
}

data class MacroTotals(
    val proteinG: Double = 0.0,
    val carbsG: Double = 0.0,
    val fatG: Double = 0.0,
    val caloriesKcal: Int = 0,
)

data class WaterProgress(
    val totalMl: Int = 0,
    val targetMl: Int = DEFAULT_WATER_TARGET_ML,
) {
    val ratio: Float
        get() = if (targetMl <= 0) 0f else (totalMl.toFloat() / targetMl.toFloat()).coerceIn(0f, 1f)

    val remainingMl: Int
        get() = (targetMl - totalMl).coerceAtLeast(0)

    val overTargetMl: Int
        get() = (totalMl - targetMl).coerceAtLeast(0)

    companion object {
        const val DEFAULT_WATER_TARGET_ML = 2500
    }
}

data class CarbCycleSuggestion(
    val tier: CarbCycleTier,
    val proteinG: Double,
    val carbsG: Double,
    val fatG: Double,
    val caloriesKcal: Int,
    val isEstimatedFromWeight: Boolean,
    val basisLabel: String,
)
