package com.fitness.feature.diet

import com.fitness.core.database.entity.CarbCycleTemplateEntity
import com.fitness.core.database.entity.CustomFoodEntity
import com.fitness.core.database.entity.DietEntryEntity
import com.fitness.core.database.entity.WaterLogEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DietCalculatorTest {

    @Test
    fun `computeCaloriesKcal uses P4 C4 F9 formula with rounding and non-negative clamping`() {
        // Exact integer result: 30*4 + 50*4 + 10*9 = 120 + 200 + 90 = 410
        assertEquals(410, DietCalculator.computeCaloriesKcal(30.0, 50.0, 10.0))

        // Rounding half-up check: 0.4*4 + 0*4 + 0*9 = 1.6 -> 2
        assertEquals(2, DietCalculator.computeCaloriesKcal(0.4, 0.0, 0.0))

        // 0.3*4 + 0*4 + 0*9 = 1.2 -> 1
        assertEquals(1, DietCalculator.computeCaloriesKcal(0.3, 0.0, 0.0))

        // 0.5*9 = 4.5 -> 5 (half-up)
        assertEquals(5, DietCalculator.computeCaloriesKcal(0.0, 0.0, 0.5))

        // Negative values clamped to 0 individually so one negative doesn't subtract from others
        assertEquals(200, DietCalculator.computeCaloriesKcal(-15.0, 50.0, -5.0))

        // Non-finite values clamped to 0
        assertEquals(90, DietCalculator.computeCaloriesKcal(Double.NaN, Double.POSITIVE_INFINITY, 10.0))
    }

    @Test
    fun `sumMacros aggregates entries and computes fallback kcal when stored kcal is zero`() {
        val entries = listOf(
            DietEntryEntity(
                uuid = "e1",
                dateEpochDay = 20000L,
                mealType = MealType.BREAKFAST.name,
                name = "鸡蛋燕麦",
                proteinG = 22.4,
                carbsG = 40.3,
                fatG = 10.2,
                caloriesKcal = 343,
            ),
            DietEntryEntity(
                uuid = "e2",
                dateEpochDay = 20000L,
                mealType = MealType.LUNCH.name,
                name = "鸡胸肉米饭",
                proteinG = 40.0,
                carbsG = 60.0,
                fatG = 5.0,
                caloriesKcal = 0, // fallback: 160 + 240 + 45 = 445
            ),
        )
        val totals = DietCalculator.sumMacros(entries)
        assertEquals(62.4, totals.proteinG, 0.001)
        assertEquals(100.3, totals.carbsG, 0.001)
        assertEquals(15.2, totals.fatG, 0.001)
        assertEquals(788, totals.caloriesKcal)
    }

    @Test
    fun `scaleCustomFood multiplies macros and recalculates kcal accurately`() {
        val food = CustomFoodEntity(
            uuid = "f1",
            name = "乳清蛋白粉",
            servingDesc = "1 勺",
            proteinG = 24.0,
            carbsG = 3.0,
            fatG = 1.5,
            caloriesKcal = 122,
            isFavorite = true,
        )
        val oneAndHalf = DietCalculator.scaleCustomFood(food, 1.5)
        assertEquals(36.0, oneAndHalf.proteinG, 0.001)
        assertEquals(4.5, oneAndHalf.carbsG, 0.001)
        assertEquals(2.3, oneAndHalf.fatG, 0.001) // 2.25 rounded half-up to 2.3
        // 36*4 + 4.5*4 + 2.3*9 = 144 + 18 + 20.7 = 182.7 -> 183
        assertEquals(183, oneAndHalf.caloriesKcal)

        // Negative or non-finite multiplier clamps safely to 0
        val zero = DietCalculator.scaleCustomFood(food, -2.0)
        assertEquals(0, zero.caloriesKcal)
        assertEquals(0.0, zero.proteinG, 0.001)
    }

    @Test
    fun `sortAndFilterCustomFoods pins favorites first then orders by recency and supports search`() {
        val foods = listOf(
            CustomFoodEntity(id = 1, uuid = "f1", name = "白米饭", isFavorite = false, updatedAtEpochMs = 5000L),
            CustomFoodEntity(id = 2, uuid = "f2", name = "鸡胸肉", isFavorite = true, updatedAtEpochMs = 1000L),
            CustomFoodEntity(id = 3, uuid = "f3", name = "牛排", isFavorite = true, updatedAtEpochMs = 3000L),
            CustomFoodEntity(id = 4, uuid = "f4", name = "全麦面包", isFavorite = false, updatedAtEpochMs = 2000L),
        )
        val sorted = DietCalculator.sortAndFilterCustomFoods(foods)
        assertEquals(listOf("f3", "f2", "f1", "f4"), sorted.map { it.uuid })

        val searched = DietCalculator.sortAndFilterCustomFoods(foods, query = "肉")
        assertEquals(listOf("f2"), searched.map { it.uuid })
    }

    @Test
    fun `computeWaterProgress sums logs and clamps ratio cleanly`() {
        val logs = listOf(
            WaterLogEntity(uuid = "w1", dateEpochDay = 20000L, amountMl = 250, loggedAtEpochMs = 1L),
            WaterLogEntity(uuid = "w2", dateEpochDay = 20000L, amountMl = 500, loggedAtEpochMs = 2L),
            WaterLogEntity(uuid = "w3", dateEpochDay = 20000L, amountMl = -100, loggedAtEpochMs = 3L),
        )
        val progress = DietCalculator.computeWaterProgress(logs, targetMl = 2000)
        assertEquals(750, progress.totalMl)
        assertEquals(1250, progress.remainingMl)
        assertEquals(0, progress.overTargetMl)
        assertEquals(0.375f, progress.ratio, 0.001f)

        val over = DietCalculator.computeWaterProgress(
            listOf(WaterLogEntity(uuid = "w4", dateEpochDay = 20000L, amountMl = 2600, loggedAtEpochMs = 4L)),
            targetMl = 2000,
        )
        assertEquals(1.0f, over.ratio, 0.001f)
        assertEquals(600, over.overTargetMl)
        assertEquals(0, over.remainingMl)
    }

    @Test
    fun `carb cycle estimation uses bodyweight g per kg and preserves active flag when updating`() {
        val existing = listOf(
            CarbCycleTemplateEntity(
                id = 10L,
                uuid = "u-high",
                name = "我的高碳",
                tier = CarbCycleTier.HIGH.name,
                isActive = true,
            ),
        )
        val templates = DietCalculator.buildCarbCycleTemplates(weightKg = 75.0, existing = existing, nowEpochMs = 999L)
        assertEquals(3, templates.size)

        val high = templates.first { it.tier == CarbCycleTier.HIGH.name }
        assertEquals(10L, high.id)
        assertEquals("u-high", high.uuid)
        assertEquals("我的高碳", high.name)
        assertTrue(high.isActive)
        // 75 * 2.0 = 150P, 75 * 4.0 = 300C, 75 * 0.6 = 45F -> 600 + 1200 + 405 = 2205
        assertEquals(150.0, high.proteinG, 0.001)
        assertEquals(300.0, high.carbsG, 0.001)
        assertEquals(45.0, high.fatG, 0.001)
        assertEquals(2205, high.caloriesKcal)

        val medium = templates.first { it.tier == CarbCycleTier.MEDIUM.name }
        // 75 * 2.0 = 150P, 75 * 2.5 = 188C (187.5 rounded), 75 * 0.8 = 60F -> 600 + 752 + 540 = 1892
        assertEquals(150.0, medium.proteinG, 0.001)
        assertEquals(188.0, medium.carbsG, 0.001)
        assertEquals(60.0, medium.fatG, 0.001)
        assertEquals(1892, medium.caloriesKcal)

        val low = templates.first { it.tier == CarbCycleTier.LOW.name }
        // 75 * 2.2 = 165P, 75 * 1.0 = 75C, 75 * 1.0 = 75F -> 660 + 300 + 675 = 1635
        assertEquals(165.0, low.proteinG, 0.001)
        assertEquals(75.0, low.carbsG, 0.001)
        assertEquals(75.0, low.fatG, 0.001)
        assertEquals(1635, low.caloriesKcal)

        val basis = DietCalculator.buildBasisLabel(75.0)
        assertTrue(basis.contains("75.0 kg"))
    }

    @Test
    fun `carb cycle falls back cleanly to labeled editable manual defaults without valid bodyweight`() {
        listOf<Double?>(null, 0.0, -5.0, Double.NaN).forEach { invalidWeight ->
            val suggestion = DietCalculator.suggestCarbCycleTier(CarbCycleTier.HIGH, invalidWeight)
            assertFalse(suggestion.isEstimatedFromWeight)
            assertEquals(150.0, suggestion.proteinG, 0.001)
            assertEquals(280.0, suggestion.carbsG, 0.001)
            assertEquals(50.0, suggestion.fatG, 0.001)
            // 600 + 1120 + 450 = 2170
            assertEquals(2170, suggestion.caloriesKcal)
            assertTrue(suggestion.basisLabel.contains("未记录有效体重"))
        }
    }
}
