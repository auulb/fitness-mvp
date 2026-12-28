package com.fitness.core.ui.chart

import org.junit.Assert.assertEquals
import org.junit.Test

class ChartScaleTest {

    @Test
    fun `computeYRange adds padding and handles flat or single value series`() {
        val normal = ChartScale.computeYRange(listOf(70.0, 75.0))
        assertEquals(true, normal.min < 70.0)
        assertEquals(true, normal.max > 75.0)

        val flat = ChartScale.computeYRange(listOf(72.0, 72.0))
        assertEquals(true, flat.max > flat.min)
        assertEquals(72.0, (flat.min + flat.max) / 2.0, 1e-6)

        val withTarget = ChartScale.computeYRange(listOf(72.0, 73.0), extraValues = listOf(65.0))
        assertEquals(true, withTarget.min < 65.0)
        assertEquals(true, withTarget.max > 73.0)
    }

    @Test
    fun `computeYRange returns sensible fallback for empty input`() {
        val empty = ChartScale.computeYRange(emptyList())
        assertEquals(true, empty.max > empty.min)
    }

    @Test
    fun `normalize maps values accurately within bounds`() {
        val range = YAxisRange(min = 60.0, max = 80.0)
        assertEquals(0.0, ChartScale.normalize(60.0, range), 1e-6)
        assertEquals(0.5, ChartScale.normalize(70.0, range), 1e-6)
        assertEquals(1.0, ChartScale.normalize(80.0, range), 1e-6)
    }
}
