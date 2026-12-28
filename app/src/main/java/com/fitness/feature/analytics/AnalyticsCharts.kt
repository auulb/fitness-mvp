package com.fitness.feature.analytics

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.util.Locale
import kotlin.math.abs

/**
 * 环比上期徽章（上期 ≤ 0 时安全展示 `上期为 0`，不出现 NaN/Infinity）。
 */
@Composable
fun PeriodDeltaBadge(
    delta: PeriodDelta,
    modifier: Modifier = Modifier,
) {
    val pct = delta.percentChange
    val (label, containerColor, contentColor) = when {
        pct == null || !pct.isFinite() -> Triple(
            "环比：上期为 0",
            MaterialTheme.colorScheme.surfaceVariant,
            MaterialTheme.colorScheme.onSurfaceVariant,
        )
        abs(pct) < 1e-4 -> Triple(
            "环比：0.0%",
            MaterialTheme.colorScheme.surfaceVariant,
            MaterialTheme.colorScheme.onSurfaceVariant,
        )
        pct > 0.0 -> Triple(
            String.format(Locale.US, "环比：+%.1f%%", pct * 100.0),
            MaterialTheme.colorScheme.primaryContainer,
            MaterialTheme.colorScheme.onPrimaryContainer,
        )
        else -> Triple(
            String.format(Locale.US, "环比：%.1f%%", pct * 100.0),
            MaterialTheme.colorScheme.secondaryContainer,
            MaterialTheme.colorScheme.onSecondaryContainer,
        )
    }
    Surface(
        color = containerColor,
        shape = RoundedCornerShape(999.dp),
        modifier = modifier,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = contentColor,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
        )
    }
}

/**
 * 纯 Compose Canvas 横向堆叠条形图：展示各肌群 `重点（1.0/组）vs 辅助（0.5/组）` 负荷分布。
 */
@Composable
fun HorizontalStackedLoadChart(
    items: List<MuscleLoadItem>,
    modifier: Modifier = Modifier,
    emptyText: String = "当前区间暂无部位负荷记录",
) {
    val primaryColor = MaterialTheme.colorScheme.primary
    val secondaryColor = MaterialTheme.colorScheme.tertiary
    val trackColor = MaterialTheme.colorScheme.surfaceVariant
    val maxTotal = items.maxOfOrNull { it.totalLoad } ?: 0.0

    if (items.isEmpty() || maxTotal <= 0.0) {
        Box(
            modifier = modifier
                .fillMaxWidth()
                .height(96.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = emptyText,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        return
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        items.forEach { item ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = item.bodyPart,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.width(38.dp),
                )
                Canvas(
                    modifier = Modifier
                        .weight(1f)
                        .height(14.dp),
                ) {
                    val w = size.width
                    val h = size.height
                    val corner = CornerRadius(h / 2f, h / 2f)
                    drawRoundRect(
                        color = trackColor,
                        topLeft = Offset.Zero,
                        size = Size(w, h),
                        cornerRadius = corner,
                    )
                    val primaryWidth = ((item.primaryLoad / maxTotal) * w).toFloat().coerceIn(0f, w)
                    val secondaryWidth = ((item.secondaryLoad / maxTotal) * w).toFloat().coerceIn(0f, (w - primaryWidth))
                    if (primaryWidth > 0f) {
                        drawRoundRect(
                            color = primaryColor,
                            topLeft = Offset.Zero,
                            size = Size(primaryWidth, h),
                            cornerRadius = corner,
                        )
                    }
                    if (secondaryWidth > 0f) {
                        drawRoundRect(
                            color = secondaryColor,
                            topLeft = Offset(primaryWidth, 0f),
                            size = Size(secondaryWidth, h),
                            cornerRadius = corner,
                        )
                    }
                }
                Text(
                    text = "${formatCompact(item.primaryLoad)}/${formatCompact(item.secondaryLoad)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.width(56.dp),
                )
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ChartColorLegend(color = primaryColor, label = "重点肌群（×1.0）")
            ChartColorLegend(color = secondaryColor, label = "辅助肌群（×0.5）")
        }
    }
}

/**
 * 纯 Compose Canvas 横向对比条形图：支持 `组数对比 | 容量对比` 切换。
 */
@Composable
fun MuscleCompareBarChart(
    items: List<MuscleLoadItem>,
    mode: MuscleCompareMode,
    modifier: Modifier = Modifier,
) {
    val barColor = if (mode == MuscleCompareMode.SETS) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.secondary
    }
    val trackColor = MaterialTheme.colorScheme.surfaceVariant
    val values = items.map { if (mode == MuscleCompareMode.SETS) it.workingSets else it.volumeKg }
    val maxVal = values.maxOrNull() ?: 0.0

    if (items.isEmpty() || maxVal <= 0.0) {
        Box(
            modifier = modifier
                .fillMaxWidth()
                .height(96.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = if (mode == MuscleCompareMode.SETS) "暂无组数对比数据" else "暂无容量对比数据",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        return
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        items.forEachIndexed { idx, item ->
            val v = values[idx]
            val unitLabel = if (mode == MuscleCompareMode.SETS) "${formatCompact(v)} 组" else "${formatCompact(v)} kg"
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = item.bodyPart,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.width(38.dp),
                )
                Canvas(
                    modifier = Modifier
                        .weight(1f)
                        .height(14.dp),
                ) {
                    val w = size.width
                    val h = size.height
                    val corner = CornerRadius(h / 2f, h / 2f)
                    drawRoundRect(
                        color = trackColor,
                        topLeft = Offset.Zero,
                        size = Size(w, h),
                        cornerRadius = corner,
                    )
                    val filled = ((v / maxVal) * w).toFloat().coerceIn(0f, w)
                    if (filled > 0f) {
                        drawRoundRect(
                            color = barColor,
                            topLeft = Offset.Zero,
                            size = Size(filled, h),
                            cornerRadius = corner,
                        )
                    }
                }
                Text(
                    text = unitLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.width(64.dp),
                )
            }
        }
    }
}

@Composable
private fun ChartColorLegend(color: Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Surface(
            modifier = Modifier.size(8.dp),
            shape = CircleShape,
            color = color,
            content = {},
        )
        Spacer(modifier = Modifier.width(6.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

internal fun formatCompact(v: Double): String =
    if (abs(v % 1.0) < 1e-6) String.format(Locale.US, "%.0f", v) else String.format(Locale.US, "%.1f", v)
