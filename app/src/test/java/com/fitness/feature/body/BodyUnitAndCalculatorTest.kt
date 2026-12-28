package com.fitness.feature.body

import com.fitness.app.backup.WeekStartDay
import com.fitness.core.database.entity.BodyMetricEntity
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BodyUnitAndCalculatorTest {

    private val utc = ZoneOffset.UTC

    private fun epochFor(year: Int, month: Int, day: Int, hour: Int = 8): Long =
        LocalDate.of(year, month, day).atTime(hour, 0).toInstant(utc).toEpochMilli()

    private fun metric(
        id: Long,
        year: Int,
        month: Int,
        day: Int,
        hour: Int = 8,
        weightKg: Double? = null,
        targetWeightKg: Double? = null,
        bodyFatPct: Double? = null,
    ) = BodyMetricEntity(
        id = id,
        uuid = "bm-$id",
        recordedAtEpochMs = epochFor(year, month, day, hour),
        weightKg = weightKg,
        targetWeightKg = targetWeightKg,
        bodyFatPct = bodyFatPct,
    )

    @Test
    fun `exact unit conversions for kg, jin, and lb`() {
        assertEquals(75.0, BodyWeightUnit.KG.toKg(75.0), 1e-9)
        assertEquals(75.0, BodyWeightUnit.KG.fromKg(75.0), 1e-9)

        // 1 jin = 0.5 kg
        assertEquals(75.0, BodyWeightUnit.JIN.toKg(150.0), 1e-9)
        assertEquals(150.0, BodyWeightUnit.JIN.fromKg(75.0), 1e-9)

        // 1 lb = 0.45359237 kg
        assertEquals(45.359237, BodyWeightUnit.LB.toKg(100.0), 1e-9)
        assertEquals(100.0, BodyWeightUnit.LB.fromKg(45.359237), 1e-9)

        // Round-trip
        val kg = 72.35
        assertEquals(kg, BodyWeightUnit.LB.toKg(BodyWeightUnit.LB.fromKg(kg)), 1e-9)
        assertEquals(kg, BodyWeightUnit.JIN.toKg(BodyWeightUnit.JIN.fromKg(kg)), 1e-9)

        assertEquals(BodyWeightUnit.JIN, BodyWeightUnit.fromToken("斤"))
        assertEquals(BodyWeightUnit.JIN, BodyWeightUnit.fromToken("jin"))
        assertEquals(BodyWeightUnit.LB, BodyWeightUnit.fromToken("lbs"))
        assertEquals(BodyWeightUnit.LB, BodyWeightUnit.fromToken("LB"))
        assertEquals(BodyWeightUnit.KG, BodyWeightUnit.fromToken("kg"))
        assertNull(BodyWeightUnit.fromToken("stone"))
    }

    @Test
    fun `derived metrics compute LBM, BMR (Mifflin-St Jeor), TDEE, and BMI accurately`() {
        val maleProfile = BodyProfile(
            heightCm = 178.0,
            ageYears = 30,
            sex = Sex.MALE,
            activityLevel = ActivityLevel.MODERATE,
        )
        val maleDerived = BodyMetricsCalculator.computeDerived(
            weightKg = 75.0,
            bodyFatPct = 15.0,
            profile = maleProfile,
        )
        // LBM = 75 * (1 - 0.15) = 63.75
        assertEquals(63.75, maleDerived.leanBodyMassKg!!, 0.001)
        assertEquals(11.25, maleDerived.fatMassKg!!, 0.001)
        // BMR male = 10*75 + 6.25*178 - 5*30 + 5 = 750 + 1112.5 - 150 + 5 = 1717.5
        assertEquals(1717.5, maleDerived.bmrKcal!!, 0.001)
        // TDEE = 1717.5 * 1.55 = 2662.125
        assertEquals(2662.125, maleDerived.tdeeKcal!!, 0.001)
        // BMI = 75 / 1.78^2 = 23.6712536...
        assertEquals(23.671, maleDerived.bmi!!, 0.005)
        assertNull(maleDerived.bmrUnavailableReason)

        val femaleProfile = maleProfile.copy(sex = Sex.FEMALE, activityLevel = ActivityLevel.LIGHT)
        val femaleDerived = BodyMetricsCalculator.computeDerived(
            weightKg = 60.0,
            bodyFatPct = 22.0,
            profile = femaleProfile,
        )
        // BMR female = 10*60 + 6.25*178 - 5*30 - 161 = 600 + 1112.5 - 150 - 161 = 1401.5
        assertEquals(1401.5, femaleDerived.bmrKcal!!, 0.001)
        assertEquals(1401.5 * 1.375, femaleDerived.tdeeKcal!!, 0.001)
    }

    @Test
    fun `derived metrics clearly report unavailable BMR and TDEE when profile incomplete`() {
        val incomplete = BodyProfile(heightCm = 175.0, ageYears = null, sex = Sex.MALE)
        val derived = BodyMetricsCalculator.computeDerived(
            weightKg = 70.0,
            bodyFatPct = null,
            profile = incomplete,
        )
        assertNull(derived.leanBodyMassKg)
        assertNull(derived.fatMassKg)
        assertNull(derived.bmrKcal)
        assertNull(derived.tdeeKcal)
        assertNotNull(derived.bmrUnavailableReason)
        assertTrue(derived.bmrUnavailableReason!!.contains("年龄"))
        // BMI only needs weight + height
        assertEquals(70.0 / (1.75 * 1.75), derived.bmi!!, 0.001)
    }

    @Test
    fun `7-day moving average handles fewer than 7 entries, calendar gaps, and same-day overwrite`() {
        val entries = listOf(
            // Dec 1 has TWO entries; later hour (70.0) overwrites earlier (72.0)
            metric(id = 1, year = 2026, month = 12, day = 1, hour = 7, weightKg = 72.0),
            metric(id = 2, year = 2026, month = 12, day = 1, hour = 9, weightKg = 70.0),
            // Dec 2 has null weight (e.g. circumference-only log) -> ignored
            metric(id = 3, year = 2026, month = 12, day = 2, weightKg = null),
            // Dec 3
            metric(id = 4, year = 2026, month = 12, day = 3, weightKg = 71.0),
            // Dec 7 (within 7-day window [Dec 1, Dec 7] -> includes Dec 1, Dec 3, Dec 7)
            metric(id = 5, year = 2026, month = 12, day = 7, weightKg = 72.0),
            // Dec 8 (7-day window [Dec 2, Dec 8] -> Dec 1 drops out! includes Dec 3, Dec 7, Dec 8)
            metric(id = 6, year = 2026, month = 12, day = 8, weightKg = 73.0),
            // Dec 20 (isolated after big gap -> window [Dec 14, Dec 20] has only Dec 20)
            metric(id = 7, year = 2026, month = 12, day = 20, weightKg = 69.0),
        )

        val avgPoints = BodyMetricsCalculator.compute7DayMovingAverage(entries.reversed(), zoneId = utc)
        assertEquals(5, avgPoints.size)

        // Dec 1: only 70.0 (72.0 overwritten)
        assertEquals(LocalDate.of(2026, 12, 1), avgPoints[0].date)
        assertEquals(70.0, avgPoints[0].rawWeightKg, 0.001)
        assertEquals(70.0, avgPoints[0].avg7DayKg, 0.001)
        assertEquals(1, avgPoints[0].windowCount)

        // Dec 3: avg(70.0, 71.0) = 70.5
        assertEquals(LocalDate.of(2026, 12, 3), avgPoints[1].date)
        assertEquals(70.5, avgPoints[1].avg7DayKg, 0.001)
        assertEquals(2, avgPoints[1].windowCount)

        // Dec 7: [Dec 1..Dec 7] -> avg(70.0, 71.0, 72.0) = 71.0
        assertEquals(LocalDate.of(2026, 12, 7), avgPoints[2].date)
        assertEquals(71.0, avgPoints[2].avg7DayKg, 0.001)
        assertEquals(3, avgPoints[2].windowCount)

        // Dec 8: [Dec 2..Dec 8] -> Dec 1 drops out! avg(71.0, 72.0, 73.0) = 72.0
        assertEquals(LocalDate.of(2026, 12, 8), avgPoints[3].date)
        assertEquals(72.0, avgPoints[3].avg7DayKg, 0.001)
        assertEquals(3, avgPoints[3].windowCount)

        // Dec 20: isolated
        assertEquals(LocalDate.of(2026, 12, 20), avgPoints[4].date)
        assertEquals(69.0, avgPoints[4].avg7DayKg, 0.001)
        assertEquals(1, avgPoints[4].windowCount)
    }

    @Test
    fun `delta from previous skips entries without weight`() {
        val desc = listOf(
            metric(id = 3, year = 2026, month = 12, day = 5, weightKg = 71.2),
            metric(id = 2, year = 2026, month = 12, day = 4, weightKg = null),
            metric(id = 1, year = 2026, month = 12, day = 1, weightKg = 71.5),
        )
        val deltas = BodyMetricsCalculator.computeDeltaFromPreviousKg(desc)
        assertEquals(-0.3, deltas[3L]!!, 0.001)
        assertNull(deltas[2L])
        assertNull(deltas[1L])
    }

    @Test
    fun `calendar grid respects weekStartDay and attaches latest entry per day`() {
        val entries = listOf(
            metric(id = 1, year = 2026, month = 12, day = 1, hour = 7, weightKg = 73.0),
            metric(id = 2, year = 2026, month = 12, day = 1, hour = 20, weightKg = 72.4),
        )
        // Dec 1, 2026 is Tuesday -> Monday-first grid has 1 leading empty cell
        val monGrid = BodyMetricsCalculator.buildMonthCalendar(YearMonth.of(2026, 12), entries, WeekStartDay.MONDAY, utc)
        assertEquals(1, monGrid.leadingEmptySlots)
        assertEquals(31, monGrid.days.size)
        assertEquals(2L, monGrid.days.first().entry?.id)

        // Sunday-first grid has 2 leading empty cells
        val sunGrid = BodyMetricsCalculator.buildMonthCalendar(YearMonth.of(2026, 12), entries, WeekStartDay.SUNDAY, utc)
        assertEquals(2, sunGrid.leadingEmptySlots)
    }
}
