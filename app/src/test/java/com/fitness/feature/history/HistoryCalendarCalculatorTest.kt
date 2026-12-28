package com.fitness.feature.history

import com.fitness.app.backup.WeekStartDay
import com.fitness.core.database.entity.ExerciseEntity
import com.fitness.core.database.entity.WorkoutExerciseEntity
import com.fitness.core.database.entity.WorkoutSessionEntity
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HistoryCalendarCalculatorTest {

    private val zone = ZoneId.of("UTC")

    private fun makeExercise(id: Int, bodyPart: String): ExerciseEntity = ExerciseEntity(
        id = id,
        slug = "ex-$id",
        nameZh = "动作$id",
        bodyPart = bodyPart,
        equipment = "杠铃",
        difficulty = 1,
        isFree = true,
        defaultSets = 3,
        defaultReps = 10,
        restSeconds = 90,
        stepsJson = "[]",
        mistakesJson = "[]",
        breathingTip = "",
        lottieAsset = "",
        thumbnailAsset = "",
        substitutionIdsJson = "[]",
        uuid = "uuid-ex-$id",
    )

    @Test
    fun `buildMonthGrid aligns Monday vs Sunday week start and populates muscle tags and template colors`() {
        // 2026-12-01 is Tuesday
        val ym = YearMonth.of(2026, 12)
        val dec5 = LocalDate.of(2026, 12, 5).atTime(18, 30).atZone(zone).toInstant().toEpochMilli()
        val session = WorkoutSessionEntity(
            id = 10L,
            uuid = "s10",
            title = "胸背训练",
            planId = 7,
            startedAtEpochMs = dec5,
            finishedAtEpochMs = dec5 + 3_600_000L,
            durationSec = 3600,
            isDraft = false,
        )
        val draft = WorkoutSessionEntity(
            id = 11L,
            uuid = "draft11",
            title = "草稿",
            planId = 8,
            startedAtEpochMs = dec5,
            finishedAtEpochMs = null,
            isDraft = true,
        )

        val mondayGrid = HistoryCalendarCalculator.buildMonthGrid(
            yearMonth = ym,
            weekStartDay = WeekStartDay.MONDAY,
            sessions = listOf(session, draft),
            exercisesBySessionId = mapOf(
                10L to listOf(
                    WorkoutExerciseEntity(uuid = "we1", sessionId = 10L, exerciseId = 1, orderIndex = 0),
                    WorkoutExerciseEntity(uuid = "we2", sessionId = 10L, exerciseId = 2, orderIndex = 1),
                ),
            ),
            exerciseMap = mapOf(1 to makeExercise(1, "胸部"), 2 to makeExercise(2, "背部")),
            planColorMap = mapOf(7 to "#4CAF50", 8 to "#FF0000"),
            today = LocalDate.of(2026, 12, 5),
            zoneId = zone,
        )
        assertEquals(DayOfWeek.MONDAY, mondayGrid.cells.first().date.dayOfWeek)
        assertEquals(listOf("一", "二", "三", "四", "五", "六", "日"), mondayGrid.weekdayHeaders)
        assertEquals(LocalDate.of(2026, 11, 30), mondayGrid.cells.first().date)

        val dec5Cell = mondayGrid.cells.first { it.date == LocalDate.of(2026, 12, 5) }
        assertTrue(dec5Cell.isToday)
        assertEquals(1, dec5Cell.sessionCount) // draft excluded
        assertEquals(listOf("胸部", "背部"), dec5Cell.muscleTags)
        assertEquals(listOf("#4CAF50"), dec5Cell.templateColorHexes)

        val sundayGrid = HistoryCalendarCalculator.buildMonthGrid(
            yearMonth = ym,
            weekStartDay = WeekStartDay.SUNDAY,
            sessions = listOf(session),
            exercisesBySessionId = emptyMap(),
            exerciseMap = emptyMap(),
            planColorMap = emptyMap(),
            today = LocalDate.of(2026, 12, 5),
            zoneId = zone,
        )
        assertEquals(DayOfWeek.SUNDAY, sundayGrid.cells.first().date.dayOfWeek)
        assertEquals(listOf("日", "一", "二", "三", "四", "五", "六"), sundayGrid.weekdayHeaders)
        assertEquals(LocalDate.of(2026, 11, 29), sundayGrid.cells.first().date)
        assertFalse(sundayGrid.cells.first().isCurrentMonth)
    }

    @Test
    fun `estimateLocalCaloriesKcal computes coarse positive estimates for active sessions and zero for rest`() {
        assertEquals(0, HistoryCalendarCalculator.estimateLocalCaloriesKcal(HistorySessionType.REST, 0, 0, 0.0))
        val strength = HistoryCalendarCalculator.estimateLocalCaloriesKcal(
            sessionType = HistorySessionType.STRENGTH,
            durationSec = 3600,
            totalSets = 20,
            totalVolumeKg = 8000.0,
            bodyweightKg = 70.0,
        )
        val cardio = HistoryCalendarCalculator.estimateLocalCaloriesKcal(
            sessionType = HistorySessionType.CARDIO,
            durationSec = 1800,
            totalSets = 0,
            totalVolumeKg = 0.0,
            bodyweightKg = 70.0,
        )
        val hiit = HistoryCalendarCalculator.estimateLocalCaloriesKcal(
            sessionType = HistorySessionType.HIIT,
            durationSec = 1200,
            totalSets = 0,
            totalVolumeKg = 0.0,
            bodyweightKg = 70.0,
        )
        assertEquals(300, strength)
        assertEquals(240, cardio)
        assertEquals(210, hiit)
        assertEquals("本地估算", DaySummaryKpis.CALORIE_LOCAL_ESTIMATE_LABEL)
    }

    @Test
    fun `shiftSessionToDate preserves local time of day and duration`() {
        val start = LocalDate.of(2026, 12, 1).atTime(LocalTime.of(19, 15)).atZone(zone).toInstant().toEpochMilli()
        val session = WorkoutSessionEntity(
            uuid = "shift-1",
            title = "晚练",
            startedAtEpochMs = start,
            finishedAtEpochMs = start + 2_700_000L, // 45 min
            durationSec = 2700,
            note = "状态很好",
            isDraft = false,
        )
        val target = LocalDate.of(2026, 12, 20)
        val shifted = HistoryCalendarCalculator.shiftSessionToDate(session, target, zone)
        val newStart = Instant.ofEpochMilli(shifted.startedAtEpochMs).atZone(zone)
        assertEquals(target, newStart.toLocalDate())
        assertEquals(19, newStart.hour)
        assertEquals(15, newStart.minute)
        assertEquals(2_700_000L, shifted.finishedAtEpochMs!! - shifted.startedAtEpochMs)
        assertEquals("状态很好", shifted.note)
    }
}
