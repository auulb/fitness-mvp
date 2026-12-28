package com.fitness.core.tools

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlateCalculatorTest {

    @Test
    fun `empty bar requires zero plates and is exact`() {
        val res = PlateCalculator.solvePerSide(targetTotalKg = 20.0, barWeightKg = 20.0)
        assertTrue(res.isEmptyBar)
        assertFalse(res.isBelowBarWeight)
        assertTrue(res.isExact)
        assertEquals(emptyList<Double>(), res.platesPerSide)
        assertEquals(20.0, res.achievedTotalKg, 1e-6)
        assertEquals(0.0, res.perSideKg, 1e-6)
        assertEquals(0.0, res.totalPlatesKg, 1e-6)
        assertTrue(res.perSideLabel.contains("单边片"))
        assertTrue(res.totalLabel.contains("杆"))
    }

    @Test
    fun `target below bar weight returns empty bar with below-bar flag`() {
        val res = PlateCalculator.solvePerSide(targetTotalKg = 15.0, barWeightKg = 20.0)
        assertTrue(res.isEmptyBar)
        assertTrue(res.isBelowBarWeight)
        assertFalse(res.isExact)
        assertEquals(20.0, res.achievedTotalKg, 1e-6)
        assertEquals(-5.0, res.remainderKg, 1e-6)
    }

    @Test
    fun `exact weight selects minimum plate count using DP`() {
        // 100kg on 20kg bar -> 40kg per side -> optimal min count: 25 + 15 (2 plates, not 20 + 20? Both 2 plates!)
        val res100 = PlateCalculator.solvePerSide(targetTotalKg = 100.0, barWeightKg = 20.0)
        assertTrue(res100.isExact)
        assertEquals(2, res100.platesPerSide.size)
        assertEquals(40.0, res100.platesPerSide.sum(), 1e-6)
        assertEquals(100.0, res100.achievedTotalKg, 1e-6)

        // 80kg on 20kg bar -> 30kg per side -> greedy gives 25 + 5 (2 plates), DP gives 15+15 or 25+5 (2 plates)
        val res80 = PlateCalculator.solvePerSide(targetTotalKg = 80.0, barWeightKg = 20.0)
        assertTrue(res80.isExact)
        assertEquals(2, res80.platesPerSide.size)
        assertEquals(30.0, res80.perSideKg, 1e-6)

        // 62.5kg on 20kg bar -> 21.25kg per side -> 20 + 1.25
        val res625 = PlateCalculator.solvePerSide(targetTotalKg = 62.5, barWeightKg = 20.0)
        assertTrue(res625.isExact)
        assertEquals(listOf(20.0, 1.25), res625.platesPerSide)
    }

    @Test
    fun `non-greedy optimal case picks fewest plates`() {
        // Available plates [25, 20, 15, 10, 5, 2.5, 1.25], target per side = 30 -> 2 plates
        // Custom plate rack [20, 15, 5, 2.5, 1.25] for 30kg/side: greedy=20+5+5 (3), DP=15+15 (2)
        val res = PlateCalculator.solvePerSide(
            targetTotalKg = 80.0,
            barWeightKg = 20.0,
            availablePlatesKg = listOf(20.0, 15.0, 5.0, 2.5, 1.25),
        )
        assertTrue(res.isExact)
        assertEquals(listOf(15.0, 15.0), res.platesPerSide)
    }

    @Test
    fun `non-divisible remainder reports closest lower achievable weight`() {
        // 23kg on 20kg bar -> 1.5kg per side -> cannot hit with 1.25kg min plate -> closest is 1.25/side = 22.5kg
        val res = PlateCalculator.solvePerSide(targetTotalKg = 23.0, barWeightKg = 20.0)
        assertFalse(res.isExact)
        assertEquals(listOf(1.25), res.platesPerSide)
        assertEquals(22.5, res.achievedTotalKg, 1e-6)
        assertEquals(0.5, res.remainderKg, 1e-6)
    }

    @Test
    fun `non-divisible weight smaller than smallest pair returns empty bar with remainder`() {
        // 21kg on 20kg bar -> 0.5kg per side < 1.25kg
        val res = PlateCalculator.solvePerSide(targetTotalKg = 21.0, barWeightKg = 20.0)
        assertFalse(res.isExact)
        assertTrue(res.isEmptyBar)
        assertFalse(res.isBelowBarWeight)
        assertEquals(20.0, res.achievedTotalKg, 1e-6)
        assertEquals(1.0, res.remainderKg, 1e-6)
    }

    @Test
    fun `supports standard bar weights 20 15 10 and 7_5 kg`() {
        assertEquals(listOf(20.0, 15.0, 10.0, 7.5), PlateCalculator.STANDARD_BAR_WEIGHTS_KG)
        val res75 = PlateCalculator.solvePerSide(targetTotalKg = 27.5, barWeightKg = 7.5)
        assertTrue(res75.isExact)
        assertEquals(listOf(10.0), res75.platesPerSide)
    }
}
