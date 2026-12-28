package com.fitness.feature.workout.ui.detail

import com.fitness.core.database.entity.ExercisePrSnapshotEntity
import com.fitness.core.pr.SessionExerciseAggregate
import com.fitness.core.ui.chart.ChartPoint
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** 动作图表页时间范围切换：当年 / 历年 / 全部。 */
enum class ExerciseChartRange(val label: String) {
    THIS_YEAR("当年"),
    PAST_YEARS("历年"),
    ALL("全部"),
}

/** 单条动作历史记录（附带来自预计算 PR 快照的里程碑标记）。 */
data class ExerciseHistoryEntry(
    val aggregate: SessionExerciseAggregate,
    val isMaxWeightPr: Boolean,
    val isMaxVolumePr: Boolean,
    val isBestE1rmPr: Boolean,
) {
    val hasAnyPr: Boolean get() = isMaxWeightPr || isMaxVolumePr || isBestE1rmPr

    val prBadges: List<String>
        get() = buildList {
            if (isMaxWeightPr) add("最大重量")
            if (isMaxVolumePr) add("最大容量")
            if (isBestE1rmPr) add("预估1RM")
        }
}

/** 动作图表页 4 维纯 Canvas 趋势数据。 */
data class ExerciseChartsData(
    val range: ExerciseChartRange,
    val volumeSeries: List<ChartPoint>,
    val setsSeries: List<ChartPoint>,
    val maxWeightSeries: List<ChartPoint>,
    val e1rmSeries: List<ChartPoint>,
)

object ExerciseHistoryCalculator {
    private val shortDateFormatter = DateTimeFormatter.ofPattern("MM/dd")
    private val fullDateFormatter = DateTimeFormatter.ofPattern("yyyy/MM/dd")

    /**
     * 依据预计算 [snapshot] 组装倒序历史列表（渲染期零全表重算 PR）。
     * 当 `showPrBadges = false` 时直接关闭全部 PR 徽章标记。
     */
    fun buildHistoryEntries(
        aggregates: List<SessionExerciseAggregate>,
        snapshot: ExercisePrSnapshotEntity?,
        showPrBadges: Boolean = true,
    ): List<ExerciseHistoryEntry> = aggregates
        .filter { !it.session.isDraft }
        .sortedByDescending { it.sessionDateEpochMs }
        .map { agg ->
            val sid = agg.session.uuid
            val enable = showPrBadges && snapshot != null
            ExerciseHistoryEntry(
                aggregate = agg,
                isMaxWeightPr = enable && snapshot!!.maxWeightKg > 0.0 && snapshot.maxWeightSessionUuid == sid,
                isMaxVolumePr = enable && snapshot!!.maxVolumeKg > 0.0 && snapshot.maxVolumeSessionUuid == sid,
                isBestE1rmPr = enable && snapshot!!.bestE1rmKg > 0.0 && snapshot.bestE1rmSessionUuid == sid,
            )
        }

    fun filterByRange(
        aggregates: List<SessionExerciseAggregate>,
        range: ExerciseChartRange,
        currentYear: Int,
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): List<SessionExerciseAggregate> = aggregates
        .filter { !it.session.isDraft }
        .filter { agg ->
            val year = Instant.ofEpochMilli(agg.sessionDateEpochMs).atZone(zoneId).year
            when (range) {
                ExerciseChartRange.THIS_YEAR -> year == currentYear
                ExerciseChartRange.PAST_YEARS -> year < currentYear
                ExerciseChartRange.ALL -> true
            }
        }
        .sortedBy { it.sessionDateEpochMs }

    fun buildChartsData(
        aggregates: List<SessionExerciseAggregate>,
        range: ExerciseChartRange,
        currentYear: Int,
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): ExerciseChartsData {
        val filtered = filterByRange(aggregates, range, currentYear, zoneId)
        val formatter = if (range == ExerciseChartRange.THIS_YEAR) shortDateFormatter else fullDateFormatter

        val volumePoints = mutableListOf<ChartPoint>()
        val setsPoints = mutableListOf<ChartPoint>()
        val maxWeightPoints = mutableListOf<ChartPoint>()
        val e1rmPoints = mutableListOf<ChartPoint>()

        filtered.forEachIndexed { idx, agg ->
            val label = Instant.ofEpochMilli(agg.sessionDateEpochMs).atZone(zoneId).format(formatter)
            val x = idx.toDouble()
            volumePoints.add(ChartPoint(label = label, value = agg.sessionVolumeKg, x = x))
            setsPoints.add(ChartPoint(label = label, value = agg.workingSetCount.toDouble(), x = x))
            if (agg.maxWeightKg > 0.0) {
                maxWeightPoints.add(ChartPoint(label = label, value = agg.maxWeightKg, x = x))
            }
            if (agg.bestE1rmKg > 0.0) {
                e1rmPoints.add(ChartPoint(label = label, value = agg.bestE1rmKg, x = x))
            }
        }

        return ExerciseChartsData(
            range = range,
            volumeSeries = volumePoints,
            setsSeries = setsPoints,
            maxWeightSeries = maxWeightPoints,
            e1rmSeries = e1rmPoints,
        )
    }
}
