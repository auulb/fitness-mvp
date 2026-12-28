package com.fitness.feature.analytics

import java.time.LocalDate
import java.time.temporal.ChronoUnit

enum class AnalyticsGranularity(val label: String) {
    WEEK("周"),
    MONTH("月"),
    YEAR("年"),
    CUSTOM("自定时间"),
}

enum class TrendDisplayMode(val label: String) {
    TOTAL("总量图"),
    AVERAGE("均值线"),
}

enum class MuscleCompareMode(val label: String) {
    SETS("组数对比"),
    VOLUME("容量对比"),
}

enum class ReportPeriodType(val label: String) {
    MONTH("月报"),
    YEAR("年报"),
}

/**
 * 统计看板 6 大可持久化拖拽排序卡片。
 * `key` 与 `AppPreferences.analyticsCardOrder` 兼容（原有 5 键平滑扩展 `"pr"`）。
 */
enum class AnalyticsCardId(val key: String, val title: String) {
    SUMMARY("summary", "训练概况"),
    MUSCLES("muscles", "部位概览"),
    DURATION("duration", "运动时间"),
    VOLUME("volume", "部位容量"),
    LOAD("load", "组数与容量对比"),
    PR("pr", "最大重量与 PR"),
    ;

    companion object {
        val DEFAULT_ORDER: List<AnalyticsCardId> = listOf(
            SUMMARY,
            MUSCLES,
            DURATION,
            VOLUME,
            LOAD,
            PR,
        )

        fun fromKeyOrNull(key: String): AnalyticsCardId? =
            entries.firstOrNull { it.key == key }
    }
}

object AnalyticsCardOrderNormalizer {
    /**
     * 规范化卡片顺序：去重、忽略未知键、保留有效自定义顺序，并补齐缺失的默认卡片。
     */
    fun normalize(rawKeys: List<String>): List<AnalyticsCardId> {
        val result = mutableListOf<AnalyticsCardId>()
        for (raw in rawKeys) {
            val id = AnalyticsCardId.fromKeyOrNull(raw.trim()) ?: continue
            if (id !in result) {
                result.add(id)
            }
        }
        for (defaultId in AnalyticsCardId.DEFAULT_ORDER) {
            if (defaultId !in result) {
                result.add(defaultId)
            }
        }
        return result
    }
}

data class DateRange(
    val start: LocalDate,
    val end: LocalDate,
) {
    val dayCount: Long
        get() = ChronoUnit.DAYS.between(start, end) + 1L

    fun contains(date: LocalDate): Boolean = !date.isBefore(start) && !date.isAfter(end)
}

/** 环比上期结果：上期 ≤ 0 时 [percentChange] 为 `null`（严禁除零产生 NaN/Infinity）。 */
data class PeriodDelta(
    val current: Double,
    val previous: Double,
    val percentChange: Double?,
)

data class TrendBucket(
    val label: String,
    val x: Double,
    val value: Double,
    val movingAverage: Double,
)

data class WeeklyFrequencyPoint(
    val label: String,
    val sessions: Int,
    val x: Double,
)

/** 重点（1.0/组）vs 辅助（0.5/组）肌群负荷与组数/容量统计。 */
data class MuscleLoadItem(
    val bodyPart: String,
    val primaryLoad: Double,
    val secondaryLoad: Double,
    val workingSets: Double,
    val volumeKg: Double,
) {
    val totalLoad: Double get() = primaryLoad + secondaryLoad
}

data class PrMilestoneItem(
    val exerciseUuid: String,
    val exerciseName: String,
    val bodyPart: String,
    val maxWeightKg: Double,
    val maxVolumeKg: Double,
    val bestE1rmKg: Double,
    val dateEpochMs: Long,
)

data class AnalyticsDashboardData(
    val range: DateRange,
    val previousRange: DateRange,
    val granularity: AnalyticsGranularity,
    val includeCardio: Boolean,
    val sessionCount: Int,
    val trainingDays: Int,
    val totalVolumeKg: Double,
    val totalDurationMinutes: Double,
    val totalWorkingSets: Int,
    val hasUnavailableVolume: Boolean,
    val weeklyFrequency: List<WeeklyFrequencyPoint>,
    val durationBuckets: List<TrendBucket>,
    val durationDelta: PeriodDelta,
    val volumeBuckets: List<TrendBucket>,
    val volumeDelta: PeriodDelta,
    val selectedVolumeMuscle: String?,
    val muscleLoads: List<MuscleLoadItem>,
    val prMilestones: List<PrMilestoneItem>,
)

data class PeriodReportData(
    val type: ReportPeriodType,
    val label: String,
    val range: DateRange,
    val sessionCount: Int,
    val cardioCount: Int,
    val trainingDays: Int,
    val totalVolumeKg: Double,
    val totalDurationMinutes: Double,
    val totalWorkingSets: Int,
    val hasUnavailableVolume: Boolean,
    val topMuscles: List<MuscleLoadItem>,
    val topPrMilestones: List<PrMilestoneItem>,
    val weeklyFrequency: List<WeeklyFrequencyPoint>,
)
