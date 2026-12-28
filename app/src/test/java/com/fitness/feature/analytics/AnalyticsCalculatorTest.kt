package com.fitness.feature.analytics

import com.fitness.app.backup.WeekStartDay
import com.fitness.core.database.entity.BodyMetricEntity
import com.fitness.core.database.entity.ExerciseEntity
import com.fitness.core.database.entity.ExercisePrSnapshotEntity
import com.fitness.core.database.entity.MeasurementType
import com.fitness.core.database.entity.SetType
import com.fitness.core.database.entity.WorkoutExerciseEntity
import com.fitness.core.database.entity.WorkoutSessionEntity
import com.fitness.core.database.entity.WorkoutSetEntity
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AnalyticsCalculatorTest {

    private val zone: ZoneId = ZoneId.of("Asia/Shanghai")

    private fun epochAt(date: LocalDate, hour: Int = 18): Long =
        date.atTime(hour, 0).atZone(zone).toInstant().toEpochMilli()

    private fun exercise(
        id: Int,
        name: String,
        bodyPart: String,
        secondaryMuscles: List<String> = emptyList(),
        measurementType: MeasurementType = MeasurementType.STRENGTH,
    ): ExerciseEntity {
        val secJson = secondaryMuscles.joinToString(prefix = "[", postfix = "]") { "\"$it\"" }
        return ExerciseEntity(
            id = id,
            slug = "ex-$id",
            nameZh = name,
            bodyPart = bodyPart,
            equipment = "杠铃",
            difficulty = 1,
            isFree = true,
            defaultSets = 3,
            defaultReps = 10,
            restSeconds = 60,
            stepsJson = "[]",
            mistakesJson = "[]",
            breathingTip = "",
            lottieAsset = "",
            thumbnailAsset = "",
            substitutionIdsJson = "[]",
            secondaryMusclesJson = secJson,
            uuid = "uuid-ex-$id",
            measurementType = measurementType.name,
        )
    }

    private fun session(
        id: Long,
        date: LocalDate,
        durationSec: Int = 3600,
        sessionType: String = "STRENGTH",
        isDraft: Boolean = false,
        title: String = "训练",
    ): WorkoutSessionEntity {
        val ms = epochAt(date)
        return WorkoutSessionEntity(
            id = id,
            uuid = "uuid-s-$id",
            title = title,
            startedAtEpochMs = ms - durationSec * 1000L,
            finishedAtEpochMs = if (isDraft) null else ms,
            durationSec = durationSec,
            isDraft = isDraft,
            sessionType = sessionType,
        )
    }

    private fun workoutExercise(
        id: Long,
        sessionId: Long,
        exerciseId: Int,
        measurementType: MeasurementType = MeasurementType.STRENGTH,
    ): WorkoutExerciseEntity = WorkoutExerciseEntity(
        id = id,
        uuid = "uuid-we-$id",
        sessionId = sessionId,
        exerciseId = exerciseId,
        orderIndex = 0,
        measurementType = measurementType.name,
    )

    private fun workSet(
        id: Long,
        weId: Long,
        weightKg: Double? = 100.0,
        reps: Int? = 10,
        setType: SetType = SetType.WORKING,
        isDone: Boolean = true,
    ): WorkoutSetEntity = WorkoutSetEntity(
        id = id,
        uuid = "uuid-set-$id",
        workoutExerciseId = weId,
        setIndex = id.toInt(),
        setType = setType.name,
        weightKg = weightKg,
        reps = reps,
        isDone = isDone,
    )

    @Test
    fun `card order normalizer handles unknown missing duplicates and preserves custom order`() {
        val normalized = AnalyticsCardOrderNormalizer.normalize(
            listOf("volume", "unknown_key", "volume", "summary", "duration"),
        )
        assertEquals(
            listOf(
                AnalyticsCardId.VOLUME,
                AnalyticsCardId.SUMMARY,
                AnalyticsCardId.DURATION,
                AnalyticsCardId.MUSCLES,
                AnalyticsCardId.LOAD,
                AnalyticsCardId.PR,
            ),
            normalized,
        )

        // Legacy 5-key default from AppPreferences seamlessly expands to 6 cards including PR
        val fromLegacy = AnalyticsCardOrderNormalizer.normalize(
            listOf("summary", "duration", "volume", "muscles", "load"),
        )
        assertEquals(6, fromLegacy.size)
        assertEquals(AnalyticsCardId.PR, fromLegacy.last())
        assertEquals(AnalyticsCardId.DEFAULT_ORDER, AnalyticsCardOrderNormalizer.normalize(emptyList()))
    }

    @Test
    fun `resolveRanges handles week start day month cross-year year and custom range`() {
        // 2025-01-01 is Wednesday
        val jan1 = LocalDate.of(2025, 1, 1)

        val (monWeek, prevMonWeek) = AnalyticsCalculator.resolveRanges(
            granularity = AnalyticsGranularity.WEEK,
            anchorDate = jan1,
            weekStartDay = WeekStartDay.MONDAY,
            customRange = null,
        )
        assertEquals(LocalDate.of(2024, 12, 30), monWeek.start)
        assertEquals(LocalDate.of(2025, 1, 5), monWeek.end)
        assertEquals(LocalDate.of(2024, 12, 23), prevMonWeek.start)
        assertEquals(LocalDate.of(2024, 12, 29), prevMonWeek.end)

        val (sunWeek, prevSunWeek) = AnalyticsCalculator.resolveRanges(
            granularity = AnalyticsGranularity.WEEK,
            anchorDate = jan1,
            weekStartDay = WeekStartDay.SUNDAY,
            customRange = null,
        )
        assertEquals(LocalDate.of(2024, 12, 29), sunWeek.start)
        assertEquals(LocalDate.of(2025, 1, 4), sunWeek.end)
        assertEquals(LocalDate.of(2024, 12, 22), prevSunWeek.start)
        assertEquals(LocalDate.of(2024, 12, 28), prevSunWeek.end)

        val (janMonth, decPrevMonth) = AnalyticsCalculator.resolveRanges(
            granularity = AnalyticsGranularity.MONTH,
            anchorDate = jan1,
            weekStartDay = WeekStartDay.MONDAY,
            customRange = null,
        )
        assertEquals(LocalDate.of(2025, 1, 1), janMonth.start)
        assertEquals(LocalDate.of(2025, 1, 31), janMonth.end)
        assertEquals(LocalDate.of(2024, 12, 1), decPrevMonth.start)
        assertEquals(LocalDate.of(2024, 12, 31), decPrevMonth.end)

        val (year2025, year2024) = AnalyticsCalculator.resolveRanges(
            granularity = AnalyticsGranularity.YEAR,
            anchorDate = jan1,
            weekStartDay = WeekStartDay.MONDAY,
            customRange = null,
        )
        assertEquals(LocalDate.of(2025, 1, 1), year2025.start)
        assertEquals(LocalDate.of(2025, 12, 31), year2025.end)
        assertEquals(LocalDate.of(2024, 1, 1), year2024.start)
        assertEquals(LocalDate.of(2024, 12, 31), year2024.end)

        val (custom, prevCustom) = AnalyticsCalculator.resolveRanges(
            granularity = AnalyticsGranularity.CUSTOM,
            anchorDate = jan1,
            weekStartDay = WeekStartDay.MONDAY,
            customRange = DateRange(LocalDate.of(2025, 1, 10), LocalDate.of(2025, 1, 19)),
        )
        assertEquals(10, custom.dayCount)
        assertEquals(LocalDate.of(2024, 12, 31), prevCustom.start)
        assertEquals(LocalDate.of(2025, 1, 9), prevCustom.end)
    }

    @Test
    fun `computePeriodDelta guards previous zero without NaN or Infinity`() {
        val fromZero = AnalyticsCalculator.computePeriodDelta(current = 500.0, previous = 0.0)
        assertNull(fromZero.percentChange)

        val bothZero = AnalyticsCalculator.computePeriodDelta(current = 0.0, previous = 0.0)
        assertNull(bothZero.percentChange)

        val increase = AnalyticsCalculator.computePeriodDelta(current = 150.0, previous = 100.0)
        assertEquals(0.5, increase.percentChange!!, 1e-9)

        val decrease = AnalyticsCalculator.computePeriodDelta(current = 75.0, previous = 100.0)
        assertEquals(-0.25, decrease.percentChange!!, 1e-9)
    }

    @Test
    fun `computeMovingAverage calculates trailing window mean accurately`() {
        val values = listOf(10.0, 20.0, 30.0, 40.0, 50.0)
        val avg = AnalyticsCalculator.computeMovingAverage(values, windowSize = 3)
        assertEquals(listOf(10.0, 15.0, 20.0, 30.0, 40.0), avg)
        assertEquals(emptyList<Double>(), AnalyticsCalculator.computeMovingAverage(emptyList()))
    }

    @Test
    fun `dashboard toggles cardio excludes drafts and rest days and weights primary vs secondary muscles`() {
        val bench = exercise(id = 1, name = "杠铃卧推", bodyPart = "胸", secondaryMuscles = listOf("肱三头肌", "三角肌前束", "胸大肌"))
        val squat = exercise(id = 2, name = "深蹲", bodyPart = "腿臀", secondaryMuscles = listOf("核心"))
        val pullUp = exercise(
            id = 3,
            name = "引体向上",
            bodyPart = "背",
            measurementType = MeasurementType.WEIGHTED_BODYWEIGHT,
        )
        val exercisesById = listOf(bench, squat, pullUp).associateBy { it.id }

        val today = LocalDate.of(2025, 1, 15)
        val sStrength = session(id = 1, date = today, durationSec = 3600, sessionType = "STRENGTH")
        val sCardio = session(id = 2, date = today.minusDays(1), durationSec = 1800, sessionType = "CARDIO")
        val sDraft = session(id = 3, date = today, durationSec = 900, isDraft = true)
        val sRest = session(id = 4, date = today.minusDays(2), durationSec = 0, sessionType = "REST")
        // Previous month session (cross-year: Dec 2024)
        val sPrev = session(id = 5, date = LocalDate.of(2024, 12, 20), durationSec = 2400, sessionType = "STRENGTH")

        val we1 = workoutExercise(id = 10, sessionId = 1, exerciseId = 1)
        val we2 = workoutExercise(id = 11, sessionId = 1, exerciseId = 3, measurementType = MeasurementType.WEIGHTED_BODYWEIGHT)
        val wePrev = workoutExercise(id = 12, sessionId = 5, exerciseId = 2)

        val sets = listOf(
            workSet(id = 1, weId = 10, weightKg = 80.0, reps = 10), // 800 kg, working
            workSet(id = 2, weId = 10, weightKg = 80.0, reps = 10), // 800 kg, working
            workSet(id = 3, weId = 10, weightKg = 40.0, reps = 10, setType = SetType.WARMUP), // excluded
            workSet(id = 4, weId = 10, weightKg = 80.0, reps = 10, isDone = false), // excluded
            workSet(id = 5, weId = 11, weightKg = 10.0, reps = 8), // needs BW -> no fake default weight!
            workSet(id = 6, weId = 12, weightKg = 100.0, reps = 8), // prev month = 800 kg
        )

        val prSnapshots = listOf(
            ExercisePrSnapshotEntity(
                exerciseUuid = "uuid-ex-1",
                exerciseId = 1,
                maxWeightKg = 100.0,
                maxVolumeKg = 2400.0,
                bestE1rmKg = 120.0,
                bestE1rmDateEpochMs = epochAt(today),
            ),
            ExercisePrSnapshotEntity(
                exerciseUuid = "uuid-ex-2",
                exerciseId = 2,
                maxWeightKg = 140.0,
                maxVolumeKg = 3000.0,
                bestE1rmKg = 160.0,
                bestE1rmDateEpochMs = epochAt(LocalDate.of(2024, 12, 20)),
            ),
        )

        val withCardio = AnalyticsCalculator.computeDashboard(
            sessions = listOf(sStrength, sCardio, sDraft, sRest, sPrev),
            workoutExercises = listOf(we1, we2, wePrev),
            sets = sets,
            exercisesById = exercisesById,
            prSnapshots = prSnapshots,
            bodyweightHistory = emptyList<BodyMetricEntity>(),
            granularity = AnalyticsGranularity.MONTH,
            anchorDate = today,
            weekStartDay = WeekStartDay.MONDAY,
            customRange = null,
            includeCardio = true,
            selectedVolumeMuscle = null,
            zoneId = zone,
        )
        assertEquals(2, withCardio.sessionCount)
        assertEquals(2, withCardio.trainingDays)
        assertEquals(90.0, withCardio.totalDurationMinutes, 1e-6)
        assertEquals(1600.0, withCardio.totalVolumeKg, 1e-6)
        assertTrue(withCardio.hasUnavailableVolume)
        // Prev month: 800 kg -> +100%
        assertEquals(1.0, withCardio.volumeDelta.percentChange!!, 1e-6)
        // Prev month duration: 40 min vs 90 min -> +125%
        assertEquals(1.25, withCardio.durationDelta.percentChange!!, 1e-6)

        val chest = withCardio.muscleLoads.first { it.bodyPart == "胸" }
        val arms = withCardio.muscleLoads.first { it.bodyPart == "手臂" }
        val shoulders = withCardio.muscleLoads.first { it.bodyPart == "肩" }
        val back = withCardio.muscleLoads.first { it.bodyPart == "背" }
        // Bench has 2 working sets -> 胸 primary = 2.0, secondary does NOT double-count 胸大肌!
        assertEquals(2.0, chest.primaryLoad, 1e-6)
        assertEquals(0.0, chest.secondaryLoad, 1e-6)
        // 肱三头肌 -> 手臂 (0.5 * 2 = 1.0), 三角肌前束 -> 肩 (0.5 * 2 = 1.0)
        assertEquals(1.0, arms.secondaryLoad, 1e-6)
        assertEquals(1.0, shoulders.secondaryLoad, 1e-6)
        // Weighted pull-up still counts working set towards 背 primary load
        assertEquals(1.0, back.primaryLoad, 1e-6)

        // PR snapshots sorted by bestE1rmKg desc
        assertEquals("深蹲", withCardio.prMilestones.first().exerciseName)
        assertEquals("杠铃卧推", withCardio.prMilestones[1].exerciseName)

        // Turning off 统计有氧 excludes cardio session from counts and duration
        val noCardio = AnalyticsCalculator.computeDashboard(
            sessions = listOf(sStrength, sCardio, sDraft, sRest, sPrev),
            workoutExercises = listOf(we1, we2, wePrev),
            sets = sets,
            exercisesById = exercisesById,
            prSnapshots = prSnapshots,
            bodyweightHistory = emptyList(),
            granularity = AnalyticsGranularity.MONTH,
            anchorDate = today,
            weekStartDay = WeekStartDay.MONDAY,
            customRange = null,
            includeCardio = false,
            selectedVolumeMuscle = "胸",
            zoneId = zone,
        )
        assertEquals(1, noCardio.sessionCount)
        assertEquals(1, noCardio.trainingDays)
        assertEquals(60.0, noCardio.totalDurationMinutes, 1e-6)
        // Prev month had NO chest volume -> zero-denom guard returns null!
        assertNull(noCardio.volumeDelta.percentChange)
    }

    @Test
    fun `period report and Markdown or TXT export cover monthly and annual cross-year data`() {
        val bench = exercise(id = 1, name = "杠铃卧推", bodyPart = "胸", secondaryMuscles = listOf("肱三头肌"))
        val exercisesById = mapOf(1 to bench)
        val sDec = session(id = 1, date = LocalDate.of(2024, 12, 31), durationSec = 2400, sessionType = "STRENGTH")
        val sJan = session(id = 2, date = LocalDate.of(2025, 1, 2), durationSec = 3000, sessionType = "STRENGTH")
        val sCardio = session(id = 3, date = LocalDate.of(2025, 1, 3), durationSec = 1800, sessionType = "CARDIO")
        val we1 = workoutExercise(id = 10, sessionId = 1, exerciseId = 1)
        val we2 = workoutExercise(id = 11, sessionId = 2, exerciseId = 1)
        val sets = listOf(
            workSet(id = 1, weId = 10, weightKg = 80.0, reps = 10),
            workSet(id = 2, weId = 11, weightKg = 90.0, reps = 10),
        )
        val prs = listOf(
            ExercisePrSnapshotEntity(
                exerciseUuid = "uuid-ex-1",
                exerciseId = 1,
                maxWeightKg = 100.0,
                maxVolumeKg = 900.0,
                bestE1rmKg = 120.0,
                bestE1rmDateEpochMs = epochAt(LocalDate.of(2025, 1, 2)),
            ),
        )

        val monthReport = AnalyticsCalculator.computePeriodReport(
            type = ReportPeriodType.MONTH,
            yearMonth = YearMonth.of(2025, 1),
            sessions = listOf(sDec, sJan, sCardio),
            workoutExercises = listOf(we1, we2),
            sets = sets,
            exercisesById = exercisesById,
            prSnapshots = prs,
            bodyweightHistory = emptyList(),
            weekStartDay = WeekStartDay.MONDAY,
            zoneId = zone,
        )
        assertEquals("2025年1月 月报", monthReport.label)
        assertEquals(2, monthReport.sessionCount)
        assertEquals(1, monthReport.cardioCount)
        assertEquals(900.0, monthReport.totalVolumeKg, 1e-6)
        assertEquals(1, monthReport.topPrMilestones.size)

        val yearReport = AnalyticsCalculator.computePeriodReport(
            type = ReportPeriodType.YEAR,
            yearMonth = YearMonth.of(2024, 1),
            sessions = listOf(sDec, sJan, sCardio),
            workoutExercises = listOf(we1, we2),
            sets = sets,
            exercisesById = exercisesById,
            prSnapshots = prs,
            bodyweightHistory = emptyList(),
            weekStartDay = WeekStartDay.MONDAY,
            zoneId = zone,
        )
        assertEquals("2024年 年报", yearReport.label)
        assertEquals(1, yearReport.sessionCount)
        assertEquals(800.0, yearReport.totalVolumeKg, 1e-6)
        assertTrue(yearReport.topPrMilestones.isEmpty())

        val md = AnalyticsReportFormatter.formatMarkdown(monthReport)
        assertTrue(md.contains("# 2025年1月 月报"))
        assertTrue(md.contains("900"))
        assertTrue(md.contains("杠铃卧推"))
        assertTrue(md.contains("胸"))

        val txt = AnalyticsReportFormatter.formatPlainText(monthReport)
        assertTrue(txt.contains("2025年1月 月报"))
        assertTrue(txt.contains("总容量"))
        assertTrue(txt.contains("杠铃卧推"))
    }
}
