package com.fitness.feature.body

import com.fitness.app.backup.WeekStartDay
import com.fitness.core.database.entity.BodyMetricEntity
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId

enum class Sex(val displayName: String) {
    MALE("男"),
    FEMALE("女"),
    ;

    companion object {
        fun fromNameOrNull(raw: String?): Sex? =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) }
    }
}

enum class ActivityLevel(val displayName: String, val factor: Double) {
    SEDENTARY("久坐（几乎不运动）", 1.2),
    LIGHT("轻度活动（每周 1–3 次）", 1.375),
    MODERATE("中度活动（每周 3–5 次）", 1.55),
    ACTIVE("高度活动（每周 6–7 次）", 1.725),
    VERY_ACTIVE("极高活动（体力劳动/双练）", 1.9),
    ;

    companion object {
        fun fromNameOrDefault(raw: String?): ActivityLevel =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: MODERATE
    }
}

/** 用于 BMR / TDEE / BMI 本地纯计算的可选身体档案（缺项绝不猜默认值）。 */
data class BodyProfile(
    val heightCm: Double? = null,
    val ageYears: Int? = null,
    val sex: Sex? = null,
    val activityLevel: ActivityLevel = ActivityLevel.MODERATE,
)

data class DerivedBodyMetrics(
    val leanBodyMassKg: Double? = null,
    val fatMassKg: Double? = null,
    val bmrKcal: Double? = null,
    val tdeeKcal: Double? = null,
    val bmi: Double? = null,
    val bmrUnavailableReason: String? = null,
)

data class MovingAveragePoint(
    val date: LocalDate,
    val rawWeightKg: Double,
    val avg7DayKg: Double,
    val windowCount: Int,
)

data class CalendarDayCell(
    val date: LocalDate,
    val entry: BodyMetricEntity?,
    val latestWeightKg: Double?,
)

data class MonthCalendarGrid(
    val yearMonth: YearMonth,
    val weekStartDay: WeekStartDay,
    val leadingEmptySlots: Int,
    val days: List<CalendarDayCell>,
)

/**
 * 身体数据纯本地计算器：
 * - LBM（去脂体重）与脂肪量（需体重 + 有效体脂率）
 * - BMR（Mifflin-St Jeor 公式，需体重 + 身高 + 年龄 + 性别；缺任一项明确返回 null 与原因）
 * - TDEE = BMR × 活动系数
 * - 7 日移动平均线（按自然日归并，同日以最新一条为准，按 [d-6, d] 窗口求均）
 * - 日历月网格（尊重周起始日）
 */
object BodyMetricsCalculator {

    private const val MIN_VALID_BODY_FAT = 1.0
    private const val MAX_VALID_BODY_FAT = 75.0

    fun computeDerived(
        weightKg: Double?,
        bodyFatPct: Double?,
        profile: BodyProfile,
    ): DerivedBodyMetrics {
        val validWeight = weightKg?.takeIf { it.isFinite() && it > 0.0 }
        val validFat = bodyFatPct?.takeIf { it.isFinite() && it in MIN_VALID_BODY_FAT..MAX_VALID_BODY_FAT }

        val lbm = if (validWeight != null && validFat != null) {
            validWeight * (1.0 - validFat / 100.0)
        } else {
            null
        }
        val fatMass = if (validWeight != null && lbm != null) {
            validWeight - lbm
        } else {
            null
        }

        val validHeight = profile.heightCm?.takeIf { it.isFinite() && it > 0.0 }
        val validAge = profile.ageYears?.takeIf { it > 0 }
        val bmi = if (validWeight != null && validHeight != null) {
            val hMeters = validHeight / 100.0
            validWeight / (hMeters * hMeters)
        } else {
            null
        }

        val missing = buildList {
            if (validWeight == null) add("体重")
            if (validHeight == null) add("身高")
            if (validAge == null) add("年龄")
            if (profile.sex == null) add("性别")
        }

        val bmr = if (missing.isEmpty()) {
            val base = 10.0 * validWeight!! + 6.25 * validHeight!! - 5.0 * validAge!!
            when (profile.sex!!) {
                Sex.MALE -> base + 5.0
                Sex.FEMALE -> base - 161.0
            }
        } else {
            null
        }

        val tdee = bmr?.let { it * profile.activityLevel.factor }
        val reason = if (missing.isNotEmpty()) {
            "补充${missing.joinToString("/")}后计算 BMR/TDEE"
        } else {
            null
        }

        return DerivedBodyMetrics(
            leanBodyMassKg = lbm,
            fatMassKg = fatMass,
            bmrKcal = bmr,
            tdeeKcal = tdee,
            bmi = bmi,
            bmrUnavailableReason = reason,
        )
    }

    /**
     * 计算 7 日移动平均线：
     * 1. 仅保留 `weightKg > 0` 且有限的记录；
     * 2. 按自然日归并，同日多条记录取 `recordedAtEpochMs` 最大（再按 `id` 最大）的一条覆盖；
     * 3. 对每个记录日 `d`，求 `[d - 6天, d]` 闭区间内所有有效记录日的算术平均。
     */
    fun compute7DayMovingAverage(
        entries: List<BodyMetricEntity>,
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): List<MovingAveragePoint> {
        val dailyLatest = entries
            .filter { it.weightKg != null && it.weightKg.isFinite() && it.weightKg > 0.0 }
            .groupBy { Instant.ofEpochMilli(it.recordedAtEpochMs).atZone(zoneId).toLocalDate() }
            .mapValues { (_, list) ->
                list.maxWith(compareBy<BodyMetricEntity> { it.recordedAtEpochMs }.thenBy { it.id })
            }
            .toSortedMap()

        if (dailyLatest.isEmpty()) return emptyList()

        val sortedPoints = dailyLatest.entries.toList()
        return sortedPoints.mapIndexed { idx, (date, entity) ->
            val windowStart = date.minusDays(6)
            var sum = 0.0
            var count = 0
            for (j in idx downTo 0) {
                val prevDate = sortedPoints[j].key
                if (prevDate.isBefore(windowStart)) break
                sum += sortedPoints[j].value.weightKg!!
                count++
            }
            MovingAveragePoint(
                date = date,
                rawWeightKg = entity.weightKg!!,
                avg7DayKg = sum / count,
                windowCount = count,
            )
        }
    }

    /**
     * 计算每条记录相较于上一条（按时间更早）有效体重记录的变化（kg）。
     * 输入按时间降序排列。
     */
    fun computeDeltaFromPreviousKg(metricsDescending: List<BodyMetricEntity>): Map<Long, Double?> {
        val ascending = metricsDescending.asReversed()
        val result = mutableMapOf<Long, Double?>()
        var lastValidWeight: Double? = null
        for (item in ascending) {
            val w = item.weightKg?.takeIf { it.isFinite() && it > 0.0 }
            if (w == null) {
                result[item.id] = null
            } else {
                result[item.id] = lastValidWeight?.let { w - it }
                lastValidWeight = w
            }
        }
        return result
    }

    /** 构建月历视图网格，同日多条记录取最新一条。 */
    fun buildMonthCalendar(
        yearMonth: YearMonth,
        entries: List<BodyMetricEntity>,
        weekStartDay: WeekStartDay,
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): MonthCalendarGrid {
        val firstOfMonth = yearMonth.atDay(1)
        val firstDow = firstOfMonth.dayOfWeek
        val leadingEmpty = when (weekStartDay) {
            WeekStartDay.MONDAY -> firstDow.value - 1
            WeekStartDay.SUNDAY -> if (firstDow == DayOfWeek.SUNDAY) 0 else firstDow.value
        }

        val entriesByDate = entries
            .groupBy { Instant.ofEpochMilli(it.recordedAtEpochMs).atZone(zoneId).toLocalDate() }
            .filterKeys { it.year == yearMonth.year && it.month == yearMonth.month }
            .mapValues { (_, list) ->
                val latestEntry = list.maxWith(compareBy<BodyMetricEntity> { it.recordedAtEpochMs }.thenBy { it.id })
                val latestWeight = list
                    .filter { it.weightKg != null && it.weightKg.isFinite() && it.weightKg > 0.0 }
                    .maxWithOrNull(compareBy<BodyMetricEntity> { it.recordedAtEpochMs }.thenBy { it.id })
                    ?.weightKg
                latestEntry to latestWeight
            }

        val days = (1..yearMonth.lengthOfMonth()).map { day ->
            val date = yearMonth.atDay(day)
            val pair = entriesByDate[date]
            CalendarDayCell(
                date = date,
                entry = pair?.first,
                latestWeightKg = pair?.second,
            )
        }

        return MonthCalendarGrid(
            yearMonth = yearMonth,
            weekStartDay = weekStartDay,
            leadingEmptySlots = leadingEmpty,
            days = days,
        )
    }

    fun weekdayHeaders(weekStartDay: WeekStartDay): List<String> = when (weekStartDay) {
        WeekStartDay.MONDAY -> listOf("一", "二", "三", "四", "五", "六", "日")
        WeekStartDay.SUNDAY -> listOf("日", "一", "二", "三", "四", "五", "六")
    }
}
