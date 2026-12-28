package com.fitness.feature.diet

import com.fitness.core.database.entity.CarbCycleTemplateEntity
import com.fitness.core.database.entity.CustomFoodEntity
import com.fitness.core.database.entity.DietEntryEntity
import com.fitness.core.database.entity.WaterLogEntity
import java.math.BigDecimal
import java.math.RoundingMode
import java.util.Locale
import kotlin.math.roundToInt

/**
 * 极简饮食纯领域计算器（零 Android 依赖）：
 * - 三大营养素热卡换算：P×4 + C×4 + F×9（半入圆整 + 负数与非有限值钳制为 0）
 * - 自定义食物收藏置顶排序与份数倍增
 * - 饮水进度汇总
 * - 三档碳循环模板估算（有有效体重时按 g/kg 估算；无体重时返回明确标注的可手动编辑初始值）
 */
object DietCalculator {

    private const val PROTEIN_KCAL_PER_G = 4.0
    private const val CARBS_KCAL_PER_G = 4.0
    private const val FAT_KCAL_PER_G = 9.0

    fun sanitizeGrams(value: Double): Double =
        if (value.isFinite() && value > 0.0) value else 0.0

    fun computeCaloriesKcal(proteinG: Double, carbsG: Double, fatG: Double): Int {
        val p = sanitizeGrams(proteinG)
        val c = sanitizeGrams(carbsG)
        val f = sanitizeGrams(fatG)
        val total = p * PROTEIN_KCAL_PER_G + c * CARBS_KCAL_PER_G + f * FAT_KCAL_PER_G
        return BigDecimal.valueOf(total)
            .setScale(0, RoundingMode.HALF_UP)
            .intValueExact()
    }

    fun sumMacros(entries: List<DietEntryEntity>): MacroTotals {
        var protein = 0.0
        var carbs = 0.0
        var fat = 0.0
        var kcal = 0
        for (entry in entries) {
            val p = sanitizeGrams(entry.proteinG)
            val c = sanitizeGrams(entry.carbsG)
            val f = sanitizeGrams(entry.fatG)
            protein += p
            carbs += c
            fat += f
            kcal += if (entry.caloriesKcal > 0) entry.caloriesKcal else computeCaloriesKcal(p, c, f)
        }
        return MacroTotals(
            proteinG = roundOneDecimal(protein),
            carbsG = roundOneDecimal(carbs),
            fatG = roundOneDecimal(fat),
            caloriesKcal = kcal,
        )
    }

    fun scaleCustomFood(food: CustomFoodEntity, multiplier: Double): MacroTotals {
        val factor = if (multiplier.isFinite() && multiplier > 0.0) multiplier else 0.0
        val p = roundOneDecimal(sanitizeGrams(food.proteinG) * factor)
        val c = roundOneDecimal(sanitizeGrams(food.carbsG) * factor)
        val f = roundOneDecimal(sanitizeGrams(food.fatG) * factor)
        return MacroTotals(
            proteinG = p,
            carbsG = c,
            fatG = f,
            caloriesKcal = computeCaloriesKcal(p, c, f),
        )
    }

    fun sortAndFilterCustomFoods(
        foods: List<CustomFoodEntity>,
        query: String = "",
    ): List<CustomFoodEntity> {
        val normalizedQuery = query.trim().lowercase(Locale.ROOT)
        return foods
            .filter {
                normalizedQuery.isEmpty() ||
                    it.name.lowercase(Locale.ROOT).contains(normalizedQuery) ||
                    it.servingDesc.lowercase(Locale.ROOT).contains(normalizedQuery)
            }
            .sortedWith(
                compareByDescending<CustomFoodEntity> { it.isFavorite }
                    .thenByDescending { it.updatedAtEpochMs }
                    .thenByDescending { it.id },
            )
    }

    fun computeWaterProgress(
        logs: List<WaterLogEntity>,
        targetMl: Int = WaterProgress.DEFAULT_WATER_TARGET_ML,
    ): WaterProgress {
        val total = logs.sumOf { it.amountMl.coerceAtLeast(0) }
        val safeTarget = targetMl.coerceAtLeast(1)
        return WaterProgress(totalMl = total, targetMl = safeTarget)
    }

    fun isValidBodyweight(weightKg: Double?): Boolean =
        weightKg != null && weightKg.isFinite() && weightKg > 0.0

    fun buildBasisLabel(weightKg: Double?): String =
        if (isValidBodyweight(weightKg)) {
            "基于最近有效体重 ${formatOneDecimal(weightKg!!)} kg 自动估算（可手动修改）"
        } else {
            "未记录有效体重，当前为可手动编辑的初始参考值"
        }

    fun suggestCarbCycleTier(
        tier: CarbCycleTier,
        weightKg: Double?,
    ): CarbCycleSuggestion {
        val hasWeight = isValidBodyweight(weightKg)
        val proteinG: Double
        val carbsG: Double
        val fatG: Double
        if (hasWeight) {
            val w = weightKg!!
            proteinG = (w * tier.proteinPerKg).roundToInt().toDouble()
            carbsG = (w * tier.carbsPerKg).roundToInt().toDouble()
            fatG = (w * tier.fatPerKg).roundToInt().toDouble()
        } else {
            proteinG = tier.manualProteinG
            carbsG = tier.manualCarbsG
            fatG = tier.manualFatG
        }
        return CarbCycleSuggestion(
            tier = tier,
            proteinG = proteinG,
            carbsG = carbsG,
            fatG = fatG,
            caloriesKcal = computeCaloriesKcal(proteinG, carbsG, fatG),
            isEstimatedFromWeight = hasWeight,
            basisLabel = buildBasisLabel(weightKg),
        )
    }

    fun buildCarbCycleTemplates(
        weightKg: Double?,
        existing: List<CarbCycleTemplateEntity> = emptyList(),
        nowEpochMs: Long = System.currentTimeMillis(),
    ): List<CarbCycleTemplateEntity> {
        val existingByTier = existing.associateBy { CarbCycleTier.fromToken(it.tier) }
        return CarbCycleTier.entries.map { tier ->
            val suggestion = suggestCarbCycleTier(tier, weightKg)
            val prev = existingByTier[tier]
            CarbCycleTemplateEntity(
                id = prev?.id ?: 0L,
                uuid = prev?.uuid ?: "carb-cycle-${tier.name.lowercase(Locale.ROOT)}",
                name = prev?.name?.takeIf { it.isNotBlank() } ?: tier.label,
                tier = tier.name,
                proteinG = suggestion.proteinG,
                carbsG = suggestion.carbsG,
                fatG = suggestion.fatG,
                caloriesKcal = suggestion.caloriesKcal,
                isActive = prev?.isActive ?: false,
                updatedAtEpochMs = nowEpochMs,
            )
        }
    }

    fun roundOneDecimal(value: Double): Double =
        if (!value.isFinite()) {
            0.0
        } else {
            BigDecimal.valueOf(value).setScale(1, RoundingMode.HALF_UP).toDouble()
        }

    fun formatMacroGrams(value: Double): String {
        val safe = sanitizeGrams(value)
        val rounded = roundOneDecimal(safe)
        return if (rounded % 1.0 == 0.0) {
            rounded.toInt().toString()
        } else {
            String.format(Locale.US, "%.1f", rounded)
        }
    }

    private fun formatOneDecimal(value: Double): String =
        String.format(Locale.US, "%.1f", value)
}
