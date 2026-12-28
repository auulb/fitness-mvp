package com.fitness.core.tools

/**
 * 纯 JVM 极限重量估算工具（零 Android 依赖，供跟练页与 RM 计算器工具复用）。
 */
object OneRepMaxCalculator {
    const val MAX_BRZYCKI_REPS = 15

    /**
     * Brzycki 1RM 公式：`weightKg * 36 / (37 - clampedReps)`。
     * - 权重 <= 0 / 非有限数 或 次数 <= 0 返回 0.0
     * - 次数 == 1 直接返回原重量
     * - 次数 > 15 截断到 15 以防公式失真
     */
    fun brzycki(weightKg: Double, reps: Int): Double {
        if (!weightKg.isFinite() || weightKg <= 0.0 || reps <= 0) return 0.0
        if (reps == 1) return weightKg
        val clamped = reps.coerceAtMost(MAX_BRZYCKI_REPS)
        return weightKg * 36.0 / (37.0 - clamped)
    }

    /** 根据 1RM 生成常用百分比训练参考表。 */
    fun trainingPercentages(
        oneRepMaxKg: Double,
        percentages: List<Int> = listOf(50, 60, 70, 75, 80, 85, 90, 95, 100),
    ): List<Pair<Int, Double>> {
        if (!oneRepMaxKg.isFinite() || oneRepMaxKg <= 0.0) {
            return percentages.map { it to 0.0 }
        }
        return percentages.map { pct -> pct to (oneRepMaxKg * pct / 100.0) }
    }
}
