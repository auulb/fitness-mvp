package com.fitness.core.tools

import org.junit.Assert.assertEquals
import org.junit.Test

class OneRepMaxCalculatorTest {

    @Test
    fun `single rep returns lifted weight unchanged`() {
        assertEquals(100.0, OneRepMaxCalculator.brzycki(100.0, 1), 1e-6)
    }

    @Test
    fun `standard Brzycki formula matches worked example`() {
        // 80 * 36 / (37 - 8) = 2880 / 29 = 99.3103448...
        assertEquals(99.310345, OneRepMaxCalculator.brzycki(80.0, 8), 1e-4)
        // 100 * 36 / (37 - 10) = 3600 / 27 = 133.3333...
        assertEquals(133.333333, OneRepMaxCalculator.brzycki(100.0, 10), 1e-4)
    }

    @Test
    fun `reps above 15 are clamped to 15`() {
        val at15 = OneRepMaxCalculator.brzycki(60.0, 15)
        val at25 = OneRepMaxCalculator.brzycki(60.0, 25)
        assertEquals(60.0 * 36.0 / 22.0, at15, 1e-6)
        assertEquals(at15, at25, 1e-6)
    }

    @Test
    fun `non-positive weight or reps returns zero`() {
        assertEquals(0.0, OneRepMaxCalculator.brzycki(0.0, 5), 1e-6)
        assertEquals(0.0, OneRepMaxCalculator.brzycki(-20.0, 5), 1e-6)
        assertEquals(0.0, OneRepMaxCalculator.brzycki(100.0, 0), 1e-6)
        assertEquals(0.0, OneRepMaxCalculator.brzycki(100.0, -3), 1e-6)
        assertEquals(0.0, OneRepMaxCalculator.brzycki(Double.NaN, 5), 1e-6)
    }

    @Test
    fun `training percentages derive expected weights`() {
        val table = OneRepMaxCalculator.trainingPercentages(100.0, listOf(50, 80, 100))
        assertEquals(listOf(50 to 50.0, 80 to 80.0, 100 to 100.0), table)
    }
}
