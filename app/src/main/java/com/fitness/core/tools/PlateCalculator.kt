package com.fitness.core.tools

import java.util.Locale
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.round
import kotlin.math.roundToInt

/**
 * 杠铃配片计算结果（清晰区分「杆+总片」与「单边片」口径）。
 */
data class PlateBreakdown(
    val targetTotalKg: Double,
    val barWeightKg: Double,
    val platesPerSide: List<Double>,
    val achievedTotalKg: Double,
) {
    val perSideKg: Double get() = platesPerSide.sum()
    val totalPlatesKg: Double get() = perSideKg * 2.0
    val remainderKg: Double get() = targetTotalKg - achievedTotalKg
    val isExact: Boolean get() = abs(remainderKg) <= 0.01
    val isEmptyBar: Boolean get() = platesPerSide.isEmpty()
    val isBelowBarWeight: Boolean get() = targetTotalKg + 1e-6 < barWeightKg

    val totalLabel: String
        get() = if (isBelowBarWeight) {
            "目标低于杆重 ${formatKg(barWeightKg)}kg · 杆+总片 ${formatKg(barWeightKg)}kg"
        } else {
            "杆 ${formatKg(barWeightKg)}kg + 总片 ${formatKg(totalPlatesKg)}kg = ${formatKg(achievedTotalKg)}kg"
        }

    val perSideLabel: String
        get() = if (platesPerSide.isEmpty()) {
            "单边片：不加片（空杆）"
        } else {
            val parts = platesPerSide.joinToString(" + ") { formatKg(it) }
            "单边片：$parts kg（共 ${formatKg(perSideKg)}kg）"
        }

    companion object {
        fun formatKg(value: Double): String {
            val rounded = round(value)
            return if (abs(value - rounded) < 1e-6) {
                rounded.toLong().toString()
            } else {
                val oneDecimal = round(value * 10.0) / 10.0
                if (abs(value - oneDecimal) < 1e-6) {
                    String.format(Locale.US, "%.1f", value)
                } else {
                    String.format(Locale.US, "%.2f", value)
                }
            }
        }
    }
}

/**
 * 纯 JVM 净室 0/1 DP 杠铃配片计算器（零 Android 依赖，供跟练抽屉与 RM 计算器复用）。
 * - 内部放大 4 倍（0.25kg 粒度）以整数精确支持 1.25kg 最小片，避免浮点误差；
 * - 同目标重量下选取「片数最少」组合；
 * - 无法精确整除时回退到最接近的可达较轻重量，并准确报告余数。
 */
object PlateCalculator {
    val STANDARD_BAR_WEIGHTS_KG: List<Double> = listOf(20.0, 15.0, 10.0, 7.5)
    val DEFAULT_PLATES_KG: List<Double> = listOf(25.0, 20.0, 15.0, 10.0, 5.0, 2.5, 1.25)

    private const val SCALE = 4
    private const val MAX_SIDE_KG = 500.0
    private const val INF = Int.MAX_VALUE / 2

    fun solvePerSide(
        targetTotalKg: Double,
        barWeightKg: Double,
        availablePlatesKg: List<Double> = DEFAULT_PLATES_KG,
    ): PlateBreakdown {
        val safeBar = if (barWeightKg.isFinite() && barWeightKg >= 0.0) barWeightKg else 20.0
        val safeTarget = if (targetTotalKg.isFinite()) targetTotalKg.coerceAtLeast(0.0) else safeBar

        if (safeTarget + 1e-6 < safeBar) {
            return PlateBreakdown(
                targetTotalKg = safeTarget,
                barWeightKg = safeBar,
                platesPerSide = emptyList(),
                achievedTotalKg = safeBar,
            )
        }

        val perSideTargetKg = ((safeTarget - safeBar) / 2.0).coerceIn(0.0, MAX_SIDE_KG)
        val sideUnits = floor(perSideTargetKg * SCALE + 1e-9).toInt()
        if (sideUnits <= 0) {
            return PlateBreakdown(
                targetTotalKg = safeTarget,
                barWeightKg = safeBar,
                platesPerSide = emptyList(),
                achievedTotalKg = safeBar,
            )
        }

        val validPlates = availablePlatesKg
            .filter { it.isFinite() && it > 0.0 }
            .distinct()
            .sortedDescending()
        val plateUnits = validPlates.map { (it * SCALE).roundToInt() }

        val dp = IntArray(sideUnits + 1) { INF }
        val choice = IntArray(sideUnits + 1) { -1 }
        dp[0] = 0

        for (u in 1..sideUnits) {
            for (i in plateUnits.indices) {
                val p = plateUnits[i]
                if (p > 0 && u >= p && dp[u - p] + 1 < dp[u]) {
                    dp[u] = dp[u - p] + 1
                    choice[u] = i
                }
            }
        }

        var best = sideUnits
        while (best > 0 && dp[best] >= INF) {
            best--
        }

        val used = mutableListOf<Double>()
        var cur = best
        while (cur > 0 && choice[cur] >= 0) {
            val idx = choice[cur]
            used.add(validPlates[idx])
            cur -= plateUnits[idx]
        }

        val sortedPlates = used.sortedDescending()
        val achievedTotal = sortedPlates.sum() * 2.0 + safeBar
        return PlateBreakdown(
            targetTotalKg = safeTarget,
            barWeightKg = safeBar,
            platesPerSide = sortedPlates,
            achievedTotalKg = achievedTotal,
        )
    }
}
