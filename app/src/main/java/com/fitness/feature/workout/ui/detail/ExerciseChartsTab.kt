package com.fitness.feature.workout.ui.detail

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.fitness.core.database.entity.ExercisePrSnapshotEntity
import com.fitness.core.ui.chart.AreaTrendChart
import com.fitness.core.ui.chart.BarTrendChart
import com.fitness.core.ui.chart.ChartSeries
import com.fitness.core.ui.chart.LineTrendChart
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val kpiDateFormatter = DateTimeFormatter.ofPattern("yy/MM/dd")

/**
 * 动作详情页「图表」Tab：3 项 PR 纪录 KPI 卡 + 4 张纯 Compose Canvas 趋势图
 * （容量 / 组数 / 最大重量 / 1RM预估），支持 `当年 / 历年 / 全部` 范围切换。
 */
@Composable
fun ExerciseChartsTab(
    snapshot: ExercisePrSnapshotEntity?,
    chartsData: ExerciseChartsData,
    selectedRange: ExerciseChartRange,
    onSelectRange: (ExerciseChartRange) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .testTag("detail_charts_content"),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // 范围切换：当年 / 历年 / 全部
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ExerciseChartRange.entries.forEach { range ->
                FilterChip(
                    selected = selectedRange == range,
                    onClick = { onSelectRange(range) },
                    label = { Text(range.label) },
                    modifier = Modifier.testTag("chart_range_${range.name}"),
                )
            }
        }

        // 3 项纪录 KPI 卡（直接消费预计算 PR 快照）
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            PrKpiCard(
                label = "最大重量",
                valueText = if ((snapshot?.maxWeightKg ?: 0.0) > 0.0) "${formatWeight(snapshot!!.maxWeightKg)} kg" else "--",
                dateMs = snapshot?.maxWeightDateEpochMs ?: 0L,
                modifier = Modifier.weight(1f),
            )
            PrKpiCard(
                label = "最大容量",
                valueText = if ((snapshot?.maxVolumeKg ?: 0.0) > 0.0) "${formatWeight(snapshot!!.maxVolumeKg)} kg" else "--",
                dateMs = snapshot?.maxVolumeDateEpochMs ?: 0L,
                modifier = Modifier.weight(1f),
            )
            PrKpiCard(
                label = "预估 1RM",
                valueText = if ((snapshot?.bestE1rmKg ?: 0.0) > 0.0) "${formatWeight(snapshot!!.bestE1rmKg)} kg" else "--",
                dateMs = snapshot?.bestE1rmDateEpochMs ?: 0L,
                modifier = Modifier.weight(1f),
            )
        }

        // 4 张纯 Canvas 趋势图
        ChartSectionCard(title = "容量趋势（kg）") {
            AreaTrendChart(
                title = "单次容量 (kg)",
                points = chartsData.volumeSeries,
                lineColor = MaterialTheme.colorScheme.primary,
                emptyText = "当前区间暂无容量记录",
                valueFormatter = { formatWeight(it) },
            )
        }

        ChartSectionCard(title = "有效组数") {
            BarTrendChart(
                title = "有效组数 (组)",
                points = chartsData.setsSeries,
                peakBarColor = MaterialTheme.colorScheme.primary,
                emptyText = "当前区间暂无组数记录",
                valueFormatter = { "${it.toInt()}" },
            )
        }

        ChartSectionCard(title = "最大重量（kg）") {
            LineTrendChart(
                primarySeries = ChartSeries(
                    label = "单组最大重量 (kg)",
                    points = chartsData.maxWeightSeries,
                    color = MaterialTheme.colorScheme.secondary,
                ),
                chartHeight = 180.dp,
                emptyText = "当前区间暂无重量记录",
                valueFormatter = { formatWeight(it) },
            )
        }

        ChartSectionCard(title = "1RM 预估（kg）") {
            AreaTrendChart(
                title = "Brzycki 1RM 预估 (kg)",
                points = chartsData.e1rmSeries,
                lineColor = MaterialTheme.colorScheme.tertiary,
                emptyText = "当前区间暂无 1RM 估算数据",
                valueFormatter = { formatWeight(it) },
            )
        }
    }
}

@Composable
private fun PrKpiCard(
    label: String,
    valueText: String,
    dateMs: Long,
    modifier: Modifier = Modifier,
) {
    val dateLabel = if (dateMs > 0L) {
        Instant.ofEpochMilli(dateMs).atZone(ZoneId.systemDefault()).format(kpiDateFormatter)
    } else {
        "暂无"
    }
    Card(
        modifier = modifier,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
        shape = RoundedCornerShape(14.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = valueText,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = dateLabel,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
            )
        }
    }
}

@Composable
private fun ChartSectionCard(
    title: String,
    content: @Composable () -> Unit,
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
            )
            content()
        }
    }
}
