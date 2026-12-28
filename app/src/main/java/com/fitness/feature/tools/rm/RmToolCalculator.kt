package com.fitness.feature.tools.rm

import com.fitness.core.database.entity.WeightUnit
import com.fitness.core.tools.OneRepMaxCalculator
import com.fitness.core.tools.PlateBreakdown
import com.fitness.core.tools.PlateCalculator
import java.util.Locale

data class RmPredictionRow(
    val reps: Int,
    val weightKg: Double,
    val displayWeight: Double,
    val plateBreakdown: PlateBreakdown,
)

data class PercentagePredictionRow(
    val percent: Int,
    val weightKg: Double,
    val displayWeight: Double,
    val plateBreakdown: PlateBreakdown,
)

data class RmCalculationResult(
    val inputWeight: Double,
    val reps: Int,
    val unit: WeightUnit,
    val barWeightKg: Double,
    val wasRepsClamped: Boolean,
    val oneRepMaxKg: Double,
    val oneRepMaxDisplay: Double,
    val rmRows: List<RmPredictionRow>,
    val percentageRows: List<PercentagePredictionRow>,
)

/**
 * 升级版 RM 计算器领域逻辑（纯 JVM，复用 [OneRepMaxCalculator] 与 [PlateCalculator]）：
 * - 输入重量与次数（支持 kg / lb 切换）计算 Brzycki 1RM；
 * - 输出 1RM–15RM 与 100%–50% 训练重量预测；
 * - 每一行预计算 0/1 DP 单边杠铃挂片方案（始终按 kg 杠铃片计算）。
 */
object RmToolCalculator {
    const val KG_PER_LB = 0.45359237
    val DEFAULT_PERCENTAGES: List<Int> = listOf(100, 95, 90, 85, 80, 75, 70, 60, 50)

    fun toKg(value: Double, unit: WeightUnit): Double = when (unit) {
        WeightUnit.KG -> value
        WeightUnit.LBS -> value * KG_PER_LB
    }

    fun fromKg(valueKg: Double, unit: WeightUnit): Double = when (unit) {
        WeightUnit.KG -> valueKg
        WeightUnit.LBS -> valueKg / KG_PER_LB
    }

    fun formatWeight(value: Double, unit: WeightUnit): String {
        val text = PlateBreakdown.formatKg(
            kotlin.math.round(value * 10.0) / 10.0,
        )
        return "$text ${unit.label}"
    }

    fun calculate(
        inputWeight: Double,
        reps: Int,
        unit: WeightUnit,
        barWeightKg: Double,
    ): RmCalculationResult {
        if (!inputWeight.isFinite() || inputWeight <= 0.0 || reps <= 0) {
            return RmCalculationResult(
                inputWeight = inputWeight,
                reps = reps,
                unit = unit,
                barWeightKg = barWeightKg,
                wasRepsClamped = false,
                oneRepMaxKg = 0.0,
                oneRepMaxDisplay = 0.0,
                rmRows = emptyList(),
                percentageRows = emptyList(),
            )
        }

        val inputKg = toKg(inputWeight, unit)
        val oneRmKg = OneRepMaxCalculator.brzycki(inputKg, reps)
        val oneRmDisplay = fromKg(oneRmKg, unit)
        val safeBar = if (barWeightKg.isFinite() && barWeightKg >= 0.0) barWeightKg else 20.0

        val rmRows = (1..OneRepMaxCalculator.MAX_BRZYCKI_REPS).map { targetReps ->
            val targetKg = if (targetReps == 1) {
                oneRmKg
            } else {
                oneRmKg * (37.0 - targetReps) / 36.0
            }
            RmPredictionRow(
                reps = targetReps,
                weightKg = targetKg,
                displayWeight = fromKg(targetKg, unit),
                plateBreakdown = PlateCalculator.solvePerSide(targetKg, safeBar),
            )
        }

        val pctRows = OneRepMaxCalculator.trainingPercentages(oneRmKg, DEFAULT_PERCENTAGES)
            .map { (pct, targetKg) ->
                PercentagePredictionRow(
                    percent = pct,
                    weightKg = targetKg,
                    displayWeight = fromKg(targetKg, unit),
                    plateBreakdown = PlateCalculator.solvePerSide(targetKg, safeBar),
                )
            }

        return RmCalculationResult(
            inputWeight = inputWeight,
            reps = reps,
            unit = unit,
            barWeightKg = safeBar,
            wasRepsClamped = reps > OneRepMaxCalculator.MAX_BRZYCKI_REPS,
            oneRepMaxKg = oneRmKg,
            oneRepMaxDisplay = oneRmDisplay,
            rmRows = rmRows,
            percentageRows = pctRows,
        )
    }

    fun formatPercent(percent: Int): String = String.format(Locale.US, "%d%%", percent)
}
