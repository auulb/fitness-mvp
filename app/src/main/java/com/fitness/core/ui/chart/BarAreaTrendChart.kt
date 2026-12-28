package com.fitness.core.ui.chart

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import java.util.Locale
import kotlin.math.abs

/**
 * 柱状图零基线坐标范围计算（供 Ticket 06 动作组数图与 Ticket 08 统计看板复用）。
 */
fun computeBarYRange(
    values: List<Double>,
    paddingFraction: Double = 0.15,
): YAxisRange {
    val valid = values.filter { it.isFinite() && it >= 0.0 }
    if (valid.isEmpty()) return YAxisRange(min = 0.0, max = 4.0)
    val maxVal = valid.maxOrNull() ?: 0.0
    if (maxVal <= 1e-6) return YAxisRange(min = 0.0, max = 4.0)
    return YAxisRange(min = 0.0, max = maxVal * (1.0 + paddingFraction))
}

/**
 * 可复用纯 Compose Canvas 柱状趋势图（零三方图表库，100% 消费 MaterialTheme.colorScheme.*）。
 * 最大值柱以主色高亮，其余柱使用柔和主色，便于快速识别峰值训练日。
 */
@Composable
fun BarTrendChart(
    title: String,
    points: List<ChartPoint>,
    modifier: Modifier = Modifier,
    barColor: Color? = null,
    peakBarColor: Color? = null,
    chartHeight: Dp = 180.dp,
    emptyText: String = "暂无数据",
    valueFormatter: (Double) -> String = { String.format(Locale.US, "%.0f", it) },
) {
    val primary = peakBarColor ?: MaterialTheme.colorScheme.primary
    val regular = barColor ?: MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)
    val gridColor = MaterialTheme.colorScheme.outlineVariant
    val labelColor = MaterialTheme.colorScheme.onSurfaceVariant

    if (points.isEmpty()) {
        EmptyChartBox(chartHeight = chartHeight, emptyText = emptyText, modifier = modifier)
        return
    }

    val yRange = computeBarYRange(points.map { it.value })
    val peakValue = points.maxOfOrNull { it.value } ?: 0.0

    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(chartHeight),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(
                modifier = Modifier
                    .height(chartHeight)
                    .padding(end = 6.dp, top = 4.dp, bottom = 4.dp),
                verticalArrangement = Arrangement.SpaceBetween,
                horizontalAlignment = Alignment.End,
            ) {
                Text(valueFormatter(yRange.max), style = MaterialTheme.typography.labelSmall, color = labelColor)
                Text(valueFormatter((yRange.max + yRange.min) / 2.0), style = MaterialTheme.typography.labelSmall, color = labelColor)
                Text(valueFormatter(yRange.min), style = MaterialTheme.typography.labelSmall, color = labelColor)
            }

            Canvas(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxSize()
                    .padding(vertical = 8.dp, horizontal = 4.dp),
            ) {
                val w = size.width
                val h = size.height

                listOf(0f, 0.5f, 1f).forEach { frac ->
                    val y = h * frac
                    drawLine(
                        color = gridColor,
                        start = Offset(0f, y),
                        end = Offset(w, y),
                        strokeWidth = 1.dp.toPx(),
                    )
                }

                val slotWidth = w / points.size.coerceAtLeast(1)
                val barWidth = (slotWidth * 0.58f).coerceIn(4.dp.toPx(), 28.dp.toPx())
                val corner = CornerRadius(4.dp.toPx(), 4.dp.toPx())

                points.forEachIndexed { idx, pt ->
                    val norm = ChartScale.normalize(pt.value, yRange).toFloat()
                    val barHeight = (h * norm).coerceAtLeast(if (pt.value > 0) 2.dp.toPx() else 0f)
                    val left = slotWidth * idx + (slotWidth - barWidth) / 2f
                    val top = h - barHeight
                    val isPeak = pt.value > 0 && abs(pt.value - peakValue) < 1e-6
                    drawRoundRect(
                        color = if (isPeak) primary else regular,
                        topLeft = Offset(left, top),
                        size = Size(barWidth, barHeight),
                        cornerRadius = corner,
                    )
                }
            }
        }

        ChartAxisFooter(
            firstLabel = points.first().label,
            lastLabel = if (points.size > 1) points.last().label else null,
            legendColor = primary,
            legendText = title,
        )
    }
}

/**
 * 可复用纯 Compose Canvas 面积折线图（零三方图表库，100% 消费 MaterialTheme.colorScheme.*）。
 * 适用于容量、预估 1RM 等趋势曲线展示。
 */
@Composable
fun AreaTrendChart(
    title: String,
    points: List<ChartPoint>,
    modifier: Modifier = Modifier,
    lineColor: Color? = null,
    chartHeight: Dp = 180.dp,
    emptyText: String = "暂无数据",
    valueFormatter: (Double) -> String = { String.format(Locale.US, "%.1f", it) },
) {
    val primary = lineColor ?: MaterialTheme.colorScheme.primary
    val gridColor = MaterialTheme.colorScheme.outlineVariant
    val labelColor = MaterialTheme.colorScheme.onSurfaceVariant

    if (points.isEmpty()) {
        EmptyChartBox(chartHeight = chartHeight, emptyText = emptyText, modifier = modifier)
        return
    }

    val yRange = ChartScale.computeYRange(points.map { it.value })
    val minX = points.minOf { it.x }
    val maxX = points.maxOf { it.x }
    val xSpan = (maxX - minX).takeIf { it > 1e-6 } ?: 1.0
    val sorted = points.sortedBy { it.x }

    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(chartHeight),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(
                modifier = Modifier
                    .height(chartHeight)
                    .padding(end = 6.dp, top = 4.dp, bottom = 4.dp),
                verticalArrangement = Arrangement.SpaceBetween,
                horizontalAlignment = Alignment.End,
            ) {
                Text(valueFormatter(yRange.max), style = MaterialTheme.typography.labelSmall, color = labelColor)
                Text(valueFormatter((yRange.max + yRange.min) / 2.0), style = MaterialTheme.typography.labelSmall, color = labelColor)
                Text(valueFormatter(yRange.min), style = MaterialTheme.typography.labelSmall, color = labelColor)
            }

            Canvas(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxSize()
                    .padding(vertical = 8.dp, horizontal = 4.dp),
            ) {
                val w = size.width
                val h = size.height

                fun mapX(x: Double): Float {
                    if (abs(maxX - minX) < 1e-6) return w / 2f
                    return (((x - minX) / xSpan) * w).toFloat()
                }

                fun mapY(v: Double): Float {
                    val norm = ChartScale.normalize(v, yRange)
                    return (h - norm * h).toFloat()
                }

                listOf(0f, 0.5f, 1f).forEach { frac ->
                    val y = h * frac
                    drawLine(
                        color = gridColor,
                        start = Offset(0f, y),
                        end = Offset(w, y),
                        strokeWidth = 1.dp.toPx(),
                    )
                }

                if (sorted.size >= 2) {
                    val linePath = Path().apply {
                        sorted.forEachIndexed { idx, p ->
                            val px = mapX(p.x)
                            val py = mapY(p.value)
                            if (idx == 0) moveTo(px, py) else lineTo(px, py)
                        }
                    }
                    val fillPath = Path().apply {
                        addPath(linePath)
                        lineTo(mapX(sorted.last().x), h)
                        lineTo(mapX(sorted.first().x), h)
                        close()
                    }
                    drawPath(
                        path = fillPath,
                        brush = Brush.verticalGradient(
                            colors = listOf(primary.copy(alpha = 0.24f), Color.Transparent),
                            startY = 0f,
                            endY = h,
                        ),
                    )
                    drawPath(
                        path = linePath,
                        color = primary,
                        style = Stroke(
                            width = 2.5.dp.toPx(),
                            cap = StrokeCap.Round,
                            join = StrokeJoin.Round,
                        ),
                    )
                }

                sorted.forEach { p ->
                    drawCircle(
                        color = primary,
                        radius = 3.5.dp.toPx(),
                        center = Offset(mapX(p.x), mapY(p.value)),
                    )
                }
            }
        }

        ChartAxisFooter(
            firstLabel = sorted.first().label,
            lastLabel = if (sorted.size > 1) sorted.last().label else null,
            legendColor = primary,
            legendText = title,
        )
    }
}

@Composable
private fun EmptyChartBox(
    chartHeight: Dp,
    emptyText: String,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(chartHeight),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = emptyText,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun ChartAxisFooter(
    firstLabel: String,
    lastLabel: String?,
    legendColor: Color,
    legendText: String,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 42.dp, top = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = firstLabel,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (lastLabel != null) {
            Text(
                text = lastLabel,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Surface(
            modifier = Modifier.size(8.dp),
            shape = CircleShape,
            color = legendColor,
            content = {},
        )
        Spacer(modifier = Modifier.width(6.dp))
        Text(
            text = legendText,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontWeight = FontWeight.Medium,
        )
    }
}
