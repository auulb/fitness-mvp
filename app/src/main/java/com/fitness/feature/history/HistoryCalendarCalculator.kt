package com.fitness.feature.history

import com.fitness.app.backup.WeekStartDay
import com.fitness.core.database.entity.ExerciseEntity
import com.fitness.core.database.entity.MeasurementType
import com.fitness.core.database.entity.WorkoutExerciseEntity
import com.fitness.core.database.entity.WorkoutSessionEntity
import com.fitness.core.database.stats.BodyweightVolumeCalculator
import com.fitness.core.database.stats.VolumeResult
import com.fitness.core.database.entity.WorkoutSetEntity
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZoneId
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * 纯 JVM 历史月历、单日 KPI 与日期迁移计算器（零 Android 依赖）。
 */
object HistoryCalendarCalculator {

    private val MONDAY_HEADERS = listOf("一", "二", "三", "四", "五", "六", "日")
    private val SUNDAY_HEADERS = listOf("日", "一", "二", "三", "四", "五", "六")

    fun weekdayHeaders(weekStartDay: WeekStartDay): List<String> = when (weekStartDay) {
        WeekStartDay.MONDAY -> MONDAY_HEADERS
        WeekStartDay.SUNDAY -> SUNDAY_HEADERS
    }

    fun sessionLocalDate(session: WorkoutSessionEntity, zoneId: ZoneId): LocalDate {
        val epochMs = session.finishedAtEpochMs ?: session.startedAtEpochMs
        return Instant.ofEpochMilli(epochMs).atZone(zoneId).toLocalDate()
    }

    fun buildMonthGrid(
        yearMonth: YearMonth,
        weekStartDay: WeekStartDay,
        sessions: List<WorkoutSessionEntity>,
        exercisesBySessionId: Map<Long, List<WorkoutExerciseEntity>>,
        exerciseMap: Map<Int, ExerciseEntity>,
        planColorMap: Map<Int, String>,
        today: LocalDate,
        volumeBySessionId: Map<Long, Double> = emptyMap(),
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): CalendarMonthGrid {
        val completedSessionsByDate = sessions
            .filter { !it.isDraft }
            .groupBy { sessionLocalDate(it, zoneId) }

        val firstOfMonth = yearMonth.atDay(1)
        val startOffset = when (weekStartDay) {
            WeekStartDay.MONDAY -> (firstOfMonth.dayOfWeek.value - DayOfWeek.MONDAY.value + 7) % 7
            WeekStartDay.SUNDAY -> firstOfMonth.dayOfWeek.value % 7
        }
        val gridStart = firstOfMonth.minusDays(startOffset.toLong())
        val daysInMonth = yearMonth.lengthOfMonth()
        val totalSlots = if (startOffset + daysInMonth > 35) 42 else 35

        val cells = (0 until totalSlots).map { idx ->
            val date = gridStart.plusDays(idx.toLong())
            val daySessions = completedSessionsByDate[date].orEmpty()
            val muscleTags = linkedSetOf<String>()
            val colorDots = linkedSetOf<String>()
            var hasRest = false
            var totalVol = 0.0

            for (s in daySessions) {
                val type = HistorySessionType.fromNameOrDefault(s.sessionType)
                if (type == HistorySessionType.REST) {
                    hasRest = true
                    muscleTags.add("休")
                } else if (type == HistorySessionType.CARDIO) {
                    muscleTags.add("有氧")
                } else if (type == HistorySessionType.HIIT) {
                    muscleTags.add("HIIT")
                } else {
                    val wes = exercisesBySessionId[s.id].orEmpty()
                    for (we in wes) {
                        val bodyPart = exerciseMap[we.exerciseId]?.bodyPart?.trim().orEmpty()
                        if (bodyPart.isNotEmpty()) {
                            muscleTags.add(bodyPart.take(2))
                        }
                    }
                }
                val color = s.planId?.let { planColorMap[it] }?.trim().orEmpty()
                if (color.isNotEmpty()) {
                    colorDots.add(color)
                }
                totalVol += volumeBySessionId[s.id] ?: 0.0
            }

            CalendarDayCell(
                date = date,
                isCurrentMonth = YearMonth.from(date) == yearMonth,
                isToday = date == today,
                sessionCount = daySessions.size,
                muscleTags = muscleTags.take(2),
                templateColorHexes = colorDots.take(3),
                hasRestDay = hasRest,
                totalVolumeKg = totalVol,
            )
        }

        return CalendarMonthGrid(
            yearMonth = yearMonth,
            weekStartDay = weekStartDay,
            weekdayHeaders = weekdayHeaders(weekStartDay),
            cells = cells,
        )
    }

    /**
     * 热量粗估（纯本地估算，无精准心率/代谢传感时必须搭配 `本地估算` 标签展示）。
     */
    fun estimateLocalCaloriesKcal(
        sessionType: HistorySessionType,
        durationSec: Int,
        totalSets: Int,
        totalVolumeKg: Double,
        bodyweightKg: Double? = null,
    ): Int {
        if (sessionType == HistorySessionType.REST) return 0
        val durationMin = (durationSec.coerceAtLeast(0)) / 60.0
        val bwScale = if (BodyweightVolumeCalculator.isValidBodyweight(bodyweightKg)) {
            (bodyweightKg!! / 70.0).coerceIn(0.65, 1.8)
        } else {
            1.0
        }
        val raw = when (sessionType) {
            HistorySessionType.STRENGTH -> {
                val timeBased = durationMin * 5.0
                val workBased = totalSets.coerceAtLeast(0) * 6.0 + totalVolumeKg.coerceAtLeast(0.0) * 0.015
                max(timeBased, workBased) * bwScale
            }
            HistorySessionType.CARDIO -> durationMin * 8.0 * bwScale
            HistorySessionType.HIIT -> durationMin * 10.5 * bwScale
            HistorySessionType.REST -> 0.0
        }
        return raw.roundToInt().coerceAtLeast(0)
    }

    fun computeDaySummaryKpis(
        sessions: List<DaySessionDetail>,
    ): DaySummaryKpis {
        var totalVol = 0.0
        var unavailable = false
        var totalDuration = 0
        var totalSets = 0
        var totalCalories = 0

        for (detail in sessions) {
            totalVol += detail.totalVolumeKg
            if (detail.hasUnavailableVolume) unavailable = true
            totalDuration += detail.session.durationSec.coerceAtLeast(0)
            totalSets += detail.totalSets
            totalCalories += detail.estimatedCaloriesKcal
        }

        return DaySummaryKpis(
            totalVolumeKg = totalVol,
            hasUnavailableVolume = unavailable,
            durationSec = totalDuration,
            totalSets = totalSets,
            estimatedCaloriesKcal = totalCalories,
        )
    }

    fun computeSessionVolume(
        exercises: List<WorkoutExerciseEntity>,
        setsByWeId: Map<Long, List<WorkoutSetEntity>>,
        bodyweightKg: Double?,
    ): Pair<Double, Boolean> {
        var total = 0.0
        var unavailable = false
        for (we in exercises) {
            val type = MeasurementType.fromNameOrDefault(we.measurementType)
            val sets = setsByWeId[we.id].orEmpty()
            for (set in sets) {
                when (val result = BodyweightVolumeCalculator.evaluate(type, set, bodyweightKg)) {
                    is VolumeResult.Computed -> total += result.volumeKg
                    is VolumeResult.NeedsBodyweight -> unavailable = true
                    VolumeResult.NotApplicable -> Unit
                }
            }
        }
        return total to unavailable
    }

    /**
     * 将会话日期平移至 [targetDate]，严格保留原有本地时刻（时:分:秒）与时长。
     */
    fun shiftSessionToDate(
        session: WorkoutSessionEntity,
        targetDate: LocalDate,
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): WorkoutSessionEntity {
        val originalStartTime: LocalTime = Instant.ofEpochMilli(session.startedAtEpochMs)
            .atZone(zoneId)
            .toLocalTime()
        val newStartedAt = targetDate.atTime(originalStartTime).atZone(zoneId).toInstant().toEpochMilli()
        val newFinishedAt = session.finishedAtEpochMs?.let { oldFinished ->
            val diff = (oldFinished - session.startedAtEpochMs).coerceAtLeast(0L)
            newStartedAt + diff
        }
        return session.copy(
            startedAtEpochMs = newStartedAt,
            finishedAtEpochMs = newFinishedAt,
            updatedAtEpochMs = System.currentTimeMillis(),
        )
    }

    fun formatDuration(durationSec: Int): String {
        val safe = durationSec.coerceAtLeast(0)
        val hours = safe / 3600
        val mins = (safe % 3600) / 60
        return when {
            hours > 0 && mins > 0 -> "${hours}h ${mins}m"
            hours > 0 -> "${hours}h"
            mins > 0 -> "${mins} 分钟"
            else -> "0 分钟"
        }
    }
}
