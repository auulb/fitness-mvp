package com.fitness.feature.tools.rm

import com.fitness.core.database.entity.WeightUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RmCalculatorToolsTest {

    @Test
    fun `computes brzycki 1rm rm predictions and percentage rows in kg`() {
        // 100kg x 5 -> 100 * 36 / 32 = 112.5 kg
        val result = RmToolCalculator.calculate(
            inputWeight = 100.0,
            reps = 5,
            unit = WeightUnit.KG,
            barWeightKg = 20.0,
        )
        assertEquals(112.5, result.oneRepMaxKg, 1e-6)
        assertEquals(112.5, result.oneRepMaxDisplay, 1e-6)
        assertFalse(result.wasRepsClamped)

        assertEquals(15, result.rmRows.size)
        assertEquals(1, result.rmRows.first().reps)
        assertEquals(112.5, result.rmRows.first().weightKg, 1e-6)
        // 5RM inverse Brzycki must return exact original 100.0kg
        val fiveRm = result.rmRows.first { it.reps == 5 }
        assertEquals(100.0, fiveRm.weightKg, 1e-6)
        // 100kg on 20kg bar -> 25+15 per side = 40kg/side
        assertEquals(listOf(25.0, 15.0), fiveRm.plateBreakdown.platesPerSide)
        assertTrue(fiveRm.plateBreakdown.isExact)

        // Percentage rows 100% down to 50%
        val pct100 = result.percentageRows.first { it.percent == 100 }
        val pct80 = result.percentageRows.first { it.percent == 80 }
        val pct50 = result.percentageRows.first { it.percent == 50 }
        assertEquals(112.5, pct100.weightKg, 1e-6)
        assertEquals(90.0, pct80.weightKg, 1e-6)
        assertEquals(56.25, pct50.weightKg, 1e-6)
        assertEquals(listOf(25.0, 10.0), pct80.plateBreakdown.platesPerSide)
    }

    @Test
    fun `clamps reps above 15 and supports lbs unit conversion`() {
        val clamped = RmToolCalculator.calculate(
            inputWeight = 225.0,
            reps = 20,
            unit = WeightUnit.LBS,
            barWeightKg = 20.0,
        )
        assertTrue(clamped.wasRepsClamped)
        // 225 lb = 102.05828325 kg; Brzycki at 15 reps = * 36 / 22
        val expectedKg = 225.0 * RmToolCalculator.KG_PER_LB * 36.0 / 22.0
        assertEquals(expectedKg, clamped.oneRepMaxKg, 1e-4)
        assertEquals(225.0 * 36.0 / 22.0, clamped.oneRepMaxDisplay, 1e-3)
        // Plate breakdown always runs in kg
        assertEquals(20.0, clamped.rmRows.first().plateBreakdown.barWeightKg, 1e-6)
    }

    @Test
    fun `handles zero or invalid inputs cleanly`() {
        val zero = RmToolCalculator.calculate(0.0, 5, WeightUnit.KG, 20.0)
        assertEquals(0.0, zero.oneRepMaxKg, 1e-6)
        assertTrue(zero.rmRows.isEmpty())
        assertTrue(zero.percentageRows.isEmpty())
    }
}
