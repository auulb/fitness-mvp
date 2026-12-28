package com.fitness.core.database.stats

import com.fitness.core.database.entity.WorkoutRecordEntity
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters

/**
 * 本地打卡统计口径（规格 3.2 / 4.2，纯函数可注入固定时钟与 ZoneId）：
 * - 累计次数 totalCount：全部本地记录条数；
 * - 近 7 天 recent7DaysRecords：本地自然日 [今天-6, 今天]（含两端）内完成的记录，按完成时间倒序；
 * - 本周 7 格圆点 weekDots：本周一至本周日（下标 0=周一 … 6=周日），当天有任意一条记录即为 true；
 * - 连续打卡天数 streakDays：今天有记录则从今日起向前连续计数；今天暂无记录则从昨天起回溯（跨零点不清空当日已形成的连击）。
 */
data class WorkoutStats(
    val totalCount: Int,
    val recent7DaysCount: Int,
    val recent7DaysRecords: List<WorkoutRecordEntity>,
    val weekDots: List<Boolean>,
    val streakDays: Int,
    val currentMonthCount: Int,
)

object WorkoutStatsCalculator {

    fun compute(
        records: List<WorkoutRecordEntity>,
        nowEpochMs: Long,
        zoneId: ZoneId = ZoneId.systemDefault(),
        weekStartDay: DayOfWeek = DayOfWeek.MONDAY,
    ): WorkoutStats {
        val today: LocalDate = Instant.ofEpochMilli(nowEpochMs).atZone(zoneId).toLocalDate()
        val recentWindowStart = today.minusDays(6)
        val weekStart: LocalDate = today.with(TemporalAdjusters.previousOrSame(weekStartDay))

        val recordsByDate = records.groupBy { record ->
            Instant.ofEpochMilli(record.finishedAtEpochMs).atZone(zoneId).toLocalDate()
        }

        val recentRecords = records
            .filter { record ->
                val date = Instant.ofEpochMilli(record.finishedAtEpochMs).atZone(zoneId).toLocalDate()
                !date.isBefore(recentWindowStart) && !date.isAfter(today)
            }
            .sortedWith(compareByDescending<WorkoutRecordEntity> { it.finishedAtEpochMs }.thenByDescending { it.id })

        val weekDots = (0L until 7L).map { offset ->
            val date = weekStart.plusDays(offset)
            recordsByDate.containsKey(date)
        }

        val anchor: LocalDate? = when {
            recordsByDate.containsKey(today) -> today
            recordsByDate.containsKey(today.minusDays(1)) -> today.minusDays(1)
            else -> null
        }
        var streak = 0
        if (anchor != null) {
            var cursor: LocalDate = anchor
            while (recordsByDate.containsKey(cursor)) {
                streak++
                cursor = cursor.minusDays(1)
            }
        }

        val currentMonthCount = records.count { record ->
            val date = Instant.ofEpochMilli(record.finishedAtEpochMs).atZone(zoneId).toLocalDate()
            date.year == today.year && date.month == today.month
        }

        return WorkoutStats(
            totalCount = records.size,
            recent7DaysCount = recentRecords.size,
            recent7DaysRecords = recentRecords,
            weekDots = weekDots,
            streakDays = streak,
            currentMonthCount = currentMonthCount,
        )
    }
}
