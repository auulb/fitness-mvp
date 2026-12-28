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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import java.util.Locale
import kotlin.math.abs

data class YAxisRange(
    val min: Double,
    val max: Double,
)

/**
 * 纯函数坐标轴缩放工具（复用给 Ticket 05 / 06 / 08 Canvas 图表）。
 */
object ChartScale {
    fun computeYRange(
        primaryValues: List<Double>,
        extraValues: List<Double> = emptyList(),
        paddingFraction: Double = 0.12,
    ): YAxisRange {
        val all = (primaryValues + extraValues).filter { it.isFinite() }
        if (all.isEmpty()) return YAxisRange(min = 0.0, max = 10.0)
        val rawMin = all.minOrNull()!!
        val rawMax = all.maxOrNull()!!
        val span = rawMax - rawMin
        if (span < 1e-6) {
            val pad = if (abs(rawMin) > 1.0) abs(rawMin) * 0.05 else 1.0
            return YAxisRange(min = rawMin - pad, max = rawMax + pad)
        }
        val pad = span * paddingFraction
        return YAxisRange(min = rawMin - pad, max = rawMax + pad)
    }

    fun normalize(value: Double, range: YAxisRange): Double {
        val span = range.max - range.min
        if (span <= 0.0) return 0.5
        return ((value - range.min) / span).coerceIn(0.0, 1.0)
    }
}

data class ChartPoint(
    val label: String,
    val value: Double,
    val x: Double,
)

data class ChartSeries(
    val label: String,
    val points: List<ChartPoint>,
    val color: Color? = null,
    val strokeWidthDp: Float = 2.5f,
    val showMarkers: Boolean = true,
    val dashed: Boolean = false,
)

data class ReferenceLine(
    val value: Double,
    val label: String? = null,
    val color: Color? = null,
    val dashed: Boolean = true,
)

/**
 * 可复用纯 Compose Canvas 折线趋势图（支持主折线 + 移动平均线 + 目标参考线，零三方图表库）。
 * 所有默认配色均消费 [MaterialTheme.colorScheme]，无缝适配浅色/深色/OLED 纯黑主题。
 */
@Composable
fun LineTrendChart(
    primarySeries: ChartSeries,
    modifier: Modifier = Modifier,
    secondarySeries: ChartSeries? = null,
    referenceLine: ReferenceLine? = null,
    chartHeight: Dp = 220.dp,
    emptyText: String = "暂无足够数据生成趋势图",
    valueFormatter: (Double) -> String = { String.format(Locale.US, "%.1f", it) },
) {
    val primaryColor = primarySeries.color ?: MaterialTheme.colorScheme.primary
    val secondaryColor = secondarySeries?.color ?: MaterialTheme.colorScheme.secondary
    val referenceColor = referenceLine?.color ?: MaterialTheme.colorScheme.tertiary
    val gridColor = MaterialTheme.colorScheme.outlineVariant
    val labelColor = MaterialTheme.colorScheme.onSurfaceVariant

    if (primarySeries.points.isEmpty()) {
        Box(
            modifier = modifier
                .fillMaxWidth()
                .height(chartHeight),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = emptyText,
                style = MaterialTheme.typography.bodyMedium,
                color = labelColor,
            )
        }
        return
    }

    val allValues = buildList {
        primarySeries.points.forEach { add(it.value) }
        secondarySeries?.points?.forEach { add(it.value) }
    }
    val extraValues = listOfNotNull(referenceLine?.value)
    val yRange = ChartScale.computeYRange(allValues, extraValues)

    val allXs = buildList {
        primarySeries.points.forEach { add(it.x) }
        secondarySeries?.points?.forEach { add(it.x) }
    }
    val minX = allXs.minOrNull() ?: 0.0
    val maxX = allXs.maxOrNull() ?: 1.0
    val xSpan = (maxX - minX).takeIf { it > 1e-6 } ?: 1.0

    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(chartHeight),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // 左侧 Y 轴刻度
            Column(
                modifier = Modifier
                    .height(chartHeight)
                    .padding(end = 6.dp, top = 4.dp, bottom = 4.dp),
                verticalArrangement = Arrangement.SpaceBetween,
                horizontalAlignment = Alignment.End,
            ) {
                val mid = (yRange.min + yRange.max) / 2.0
                Text(
                    text = valueFormatter(yRange.max),
                    style = MaterialTheme.typography.labelSmall,
                    color = labelColor,
                )
                Text(
                    text = valueFormatter(mid),
                    style = MaterialTheme.typography.labelSmall,
                    color = labelColor,
                )
                Text(
                    text = valueFormatter(yRange.min),
                    style = MaterialTheme.typography.labelSmall,
                    color = labelColor,
                )
            }

            // 纯 Canvas 绘图区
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

                // 水平辅助网格线
                listOf(0f, 0.5f, 1f).forEach { frac ->
                    val y = h * frac
                    drawLine(
                        color = gridColor,
                        start = Offset(0f, y),
                        end = Offset(w, y),
                        strokeWidth = 1.dp.toPx(),
                    )
                }

                // 目标参考线
                referenceLine?.let { ref ->
                    val ry = mapY(ref.value)
                    drawLine(
                        color = referenceColor,
                        start = Offset(0f, ry),
                        end = Offset(w, ry),
                        strokeWidth = 1.5.dp.toPx(),
                        pathEffect = if (ref.dashed) PathEffect.dashPathEffect(floatArrayOf(12f, 8f)) else null,
                    )
                }

                fun drawSeries(series: ChartSeries, color: Color) {
                    val pts = series.points.sortedBy { it.x }
                    if (pts.size >= 2) {
                        val path = Path().apply {
                            pts.forEachIndexed { idx, p ->
                                val px = mapX(p.x)
                                val py = mapY(p.value)
                                if (idx == 0) moveTo(px, py) else lineTo(px, py)
                            }
                        }
                        drawPath(
                            path = path,
                            color = color,
                            style = Stroke(
                                width = series.strokeWidthDp.dp.toPx(),
                                cap = StrokeCap.Round,
                                join = StrokeJoin.Round,
                                pathEffect = if (series.dashed) PathEffect.dashPathEffect(floatArrayOf(10f, 8f)) else null,
                            ),
                        )
                    }
                    if (series.showMarkers) {
                        pts.forEach { p ->
                            drawCircle(
                                color = color,
                                radius = 3.5.dp.toPx(),
                                center = Offset(mapX(p.x), mapY(p.value)),
                            )
                        }
                    }
                }

                // 先画主数据线，再画 7 日移动平均线覆盖在上方以便阅读
                drawSeries(primarySeries, primaryColor)
                secondarySeries?.let { drawSeries(it, secondaryColor) }
            }
        }

        // X 轴首尾日期标签
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 42.dp, top = 2.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = primarySeries.points.first().label,
                style = MaterialTheme.typography.labelSmall,
                color = labelColor,
            )
            if (primarySeries.points.size > 1) {
                Text(
                    text = primarySeries.points.last().label,
                    style = MaterialTheme.typography.labelSmall,
                    color = labelColor,
                )
            }
        }

        // 图例
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ChartLegendItem(color = primaryColor, text = primarySeries.label)
            secondarySeries?.let { ChartLegendItem(color = secondaryColor, text = it.label) }
            referenceLine?.label?.let {
                ChartLegendItem(color = referenceColor, text = "$it ${valueFormatter(referenceLine.value)}")
            }
        }
    }
}

@Composable
private fun ChartLegendItem(color: Color, text: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Surface(
            modifier = Modifier.size(8.dp),
            shape = CircleShape,
            color = color,
            content = {},
        )
        Spacer(modifier = Modifier.width(6.dp))
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontWeight = FontWeight.Medium,
        )
    }
}
