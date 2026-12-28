package com.fitness.feature.workout.ui.detail

import com.fitness.core.database.entity.ExercisePrSnapshotEntity
import com.fitness.core.database.entity.MeasurementType
import com.fitness.core.database.entity.WorkoutExerciseEntity
import com.fitness.core.database.entity.WorkoutSessionEntity
import com.fitness.core.pr.SessionExerciseAggregate
import com.fitness.core.ui.chart.computeBarYRange
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ExerciseHistoryCalculatorTest {

    private val zone = ZoneId.of("UTC")

    private fun makeAggregate(
        uuid: String,
        year: Int,
        month: Int,
        day: Int,
        volume: Double,
        sets: Int,
        maxWeight: Double,
        e1rm: Double,
        isDraft: Boolean = false,
    ): SessionExerciseAggregate {
        val ms = LocalDate.of(year, month, day).atStartOfDay(zone).toInstant().toEpochMilli()
        return SessionExerciseAggregate(
            session = WorkoutSessionEntity(
                uuid = uuid,
                title = "训练 $uuid",
                startedAtEpochMs = ms,
                finishedAtEpochMs = if (isDraft) null else ms + 3_600_000L,
                isDraft = isDraft,
            ),
            workoutExercise = WorkoutExerciseEntity(uuid = "we-$uuid", sessionId = 1L, exerciseId = 1, orderIndex = 0),
            sets = emptyList(),
            measurementType = MeasurementType.STRENGTH,
            sessionDateEpochMs = if (isDraft) ms else ms + 3_600_000L,
            sessionVolumeKg = volume,
            hasUnavailableVolume = false,
            maxWeightKg = maxWeight,
            bestE1rmKg = e1rm,
            workingSetCount = sets,
        )
    }

    @Test
    fun `buildChartsData filters THIS_YEAR PAST_YEARS and ALL cleanly`() {
        val data = listOf(
            makeAggregate("y2024", 2024, 11, 1, volume = 900.0, sets = 3, maxWeight = 90.0, e1rm = 100.0),
            makeAggregate("y2025", 2025, 5, 10, volume = 1200.0, sets = 4, maxWeight = 100.0, e1rm = 112.5),
            makeAggregate("y2026a", 2026, 2, 14, volume = 1400.0, sets = 4, maxWeight = 110.0, e1rm = 125.0),
            makeAggregate("y2026b", 2026, 6, 1, volume = 1600.0, sets = 5, maxWeight = 115.0, e1rm = 130.0),
            makeAggregate("draft", 2026, 7, 1, volume = 9999.0, sets = 9, maxWeight = 999.0, e1rm = 999.0, isDraft = true),
        )

        val thisYear = ExerciseHistoryCalculator.buildChartsData(data, ExerciseChartRange.THIS_YEAR, currentYear = 2026, zoneId = zone)
        assertEquals(2, thisYear.volumeSeries.size)
        assertEquals(1400.0, thisYear.volumeSeries[0].value, 1e-6)
        assertEquals(1600.0, thisYear.volumeSeries[1].value, 1e-6)
        assertEquals(4.0, thisYear.setsSeries[0].value, 1e-6)
        assertEquals(5.0, thisYear.setsSeries[1].value, 1e-6)

        val pastYears = ExerciseHistoryCalculator.buildChartsData(data, ExerciseChartRange.PAST_YEARS, currentYear = 2026, zoneId = zone)
        assertEquals(2, pastYears.volumeSeries.size)
        assertEquals(900.0, pastYears.volumeSeries[0].value, 1e-6)
        assertEquals(1200.0, pastYears.volumeSeries[1].value, 1e-6)

        val all = ExerciseHistoryCalculator.buildChartsData(data, ExerciseChartRange.ALL, currentYear = 2026, zoneId = zone)
        assertEquals(4, all.volumeSeries.size)
        assertEquals(100.0, all.e1rmSeries.first().value, 1e-6)
        assertEquals(130.0, all.e1rmSeries.last().value, 1e-6)
    }

    @Test
    fun `buildHistoryEntries applies PR badges from snapshot and respects showPrBadges toggle`() {
        val aggs = listOf(
            makeAggregate("s-heavy", 2026, 3, 1, volume = 1000.0, sets = 2, maxWeight = 140.0, e1rm = 145.0),
            makeAggregate("s-vol", 2026, 4, 1, volume = 2000.0, sets = 5, maxWeight = 100.0, e1rm = 120.0),
        )
        val snapshot = ExercisePrSnapshotEntity(
            exerciseUuid = "ex-1",
            exerciseId = 1,
            maxWeightKg = 140.0,
            maxWeightSessionUuid = "s-heavy",
            maxVolumeKg = 2000.0,
            maxVolumeSessionUuid = "s-vol",
            bestE1rmKg = 145.0,
            bestE1rmSessionUuid = "s-heavy",
        )

        val withBadges = ExerciseHistoryCalculator.buildHistoryEntries(aggs, snapshot, showPrBadges = true)
        assertEquals("s-vol", withBadges[0].aggregate.session.uuid) // newest first
        assertTrue(withBadges[0].isMaxVolumePr)
        assertFalse(withBadges[0].isMaxWeightPr)
        assertEquals(listOf("最大容量"), withBadges[0].prBadges)
        assertEquals(listOf("最大重量", "预估1RM"), withBadges[1].prBadges)

        val hiddenBadges = ExerciseHistoryCalculator.buildHistoryEntries(aggs, snapshot, showPrBadges = false)
        assertTrue(hiddenBadges.all { !it.hasAnyPr })
    }

    @Test
    fun `computeBarYRange starts at zero and handles empty or zero data`() {
        val empty = computeBarYRange(emptyList())
        assertEquals(0.0, empty.min, 1e-6)
        assertTrue(empty.max > 0.0)

        val normal = computeBarYRange(listOf(3.0, 5.0, 10.0))
        assertEquals(0.0, normal.min, 1e-6)
        assertTrue(normal.max > 10.0)
    }
}
