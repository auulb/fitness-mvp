package com.fitness.feature.analytics

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Assessment
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.DragHandle
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DateRangePicker
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDateRangePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.fitness.core.ui.chart.AreaTrendChart
import com.fitness.core.ui.chart.BarTrendChart
import com.fitness.core.ui.chart.ChartPoint
import com.fitness.core.ui.chart.ChartSeries
import com.fitness.core.ui.chart.LineTrendChart
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

private val periodDateFormatter = DateTimeFormatter.ofPattern("yyyy/MM/dd")

/**
 * v0.04a 纯 Compose Canvas 可排序统计看板（零三方图表库，100% 消费 `MaterialTheme.colorScheme.*`）。
 * 支持 `周 / 月 / 年 / 自定时间` 切换、6 大持久化拖拽排序卡片（含无障碍上/下移兜底）及 `月报 / 年报` 入口。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AnalyticsDashboardScreen(
    onOpenPeriodReport: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: AnalyticsViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val dashboard = state.dashboard
    var showCustomRangePicker by remember { mutableStateOf(false) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // 顶部粒度切换 + 月报/年报入口
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                AnalyticsGranularity.entries.forEach { granularity ->
                    FilterChip(
                        selected = state.filter.granularity == granularity,
                        onClick = {
                            if (granularity == AnalyticsGranularity.CUSTOM) {
                                viewModel.selectGranularity(granularity)
                                showCustomRangePicker = true
                            } else {
                                viewModel.selectGranularity(granularity)
                            }
                        },
                        label = { Text(granularity.label) },
                        modifier = Modifier.testTag("analytics_granularity_${granularity.name}"),
                    )
                }
            }
            Spacer(modifier = Modifier.width(8.dp))
            OutlinedButton(
                onClick = onOpenPeriodReport,
                modifier = Modifier.testTag("open_period_report_button"),
            ) {
                Icon(Icons.Filled.Assessment, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(4.dp))
                Text("月/年报")
            }
        }

        // 当前统计区间步进栏
        if (dashboard != null) {
            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    IconButton(onClick = { viewModel.shiftPeriod(-1) }) {
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = "上一区间")
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = "${dashboard.range.start.format(periodDateFormatter)} ~ ${dashboard.range.end.format(periodDateFormatter)}",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                        )
                        if (state.filter.granularity == AnalyticsGranularity.CUSTOM) {
                            IconButton(
                                onClick = { showCustomRangePicker = true },
                                modifier = Modifier.size(28.dp),
                            ) {
                                Icon(Icons.Filled.DateRange, contentDescription = "修改自定时间", modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                    IconButton(onClick = { viewModel.shiftPeriod(1) }) {
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = "下一区间")
                    }
                }
            }
        }

        if (dashboard != null) {
            val swapThresholdPx = with(LocalDensity.current) { 120.dp.toPx() }
            var draggingCardId by remember { mutableStateOf<AnalyticsCardId?>(null) }
            var dragOffsetY by remember { mutableFloatStateOf(0f) }

            Text(
                text = "按住卡片右侧拖柄或使用上下箭头自定义看板顺序（自动持久化）",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            state.cardOrder.forEachIndexed { index, cardId ->
                val isDragging = draggingCardId == cardId
                ReorderableAnalyticsCard(
                    cardId = cardId,
                    canMoveUp = index > 0,
                    canMoveDown = index < state.cardOrder.lastIndex,
                    onMoveUp = { viewModel.moveCardBy(cardId, -1) },
                    onMoveDown = { viewModel.moveCardBy(cardId, 1) },
                    dragOffsetY = if (isDragging) dragOffsetY else 0f,
                    isDragging = isDragging,
                    onDragStart = {
                        draggingCardId = cardId
                        dragOffsetY = 0f
                    },
                    onDragDelta = { deltaY ->
                        if (draggingCardId != cardId) return@ReorderableAnalyticsCard
                        dragOffsetY += deltaY
                        val currentIdx = state.cardOrder.indexOf(cardId)
                        if (dragOffsetY > swapThresholdPx && currentIdx < state.cardOrder.lastIndex) {
                            viewModel.moveCard(currentIdx, currentIdx + 1)
                            dragOffsetY -= swapThresholdPx
                        } else if (dragOffsetY < -swapThresholdPx && currentIdx > 0) {
                            viewModel.moveCard(currentIdx, currentIdx - 1)
                            dragOffsetY += swapThresholdPx
                        }
                    },
                    onDragEnd = {
                        draggingCardId = null
                        dragOffsetY = 0f
                    },
                ) {
                    when (cardId) {
                        AnalyticsCardId.SUMMARY -> SummaryCardContent(
                            data = dashboard,
                            onToggleCardio = viewModel::setIncludeCardio,
                        )
                        AnalyticsCardId.MUSCLES -> MuscleOverviewCardContent(data = dashboard)
                        AnalyticsCardId.DURATION -> DurationTrendCardContent(
                            data = dashboard,
                            mode = state.filter.durationTrendMode,
                            onModeChange = viewModel::setDurationTrendMode,
                        )
                        AnalyticsCardId.VOLUME -> VolumeTrendCardContent(
                            data = dashboard,
                            mode = state.filter.volumeTrendMode,
                            onModeChange = viewModel::setVolumeTrendMode,
                            onSelectMuscle = viewModel::selectVolumeMuscle,
                        )
                        AnalyticsCardId.LOAD -> LoadCompareCardContent(
                            data = dashboard,
                            mode = state.filter.muscleCompareMode,
                            onModeChange = viewModel::setMuscleCompareMode,
                        )
                        AnalyticsCardId.PR -> PrMilestonesCardContent(
                            milestones = dashboard.prMilestones,
                            showPrBadges = state.showPrBadges,
                        )
                    }
                }
            }
        } else {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(160.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text("正在汇总训练统计...", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }

        Spacer(modifier = Modifier.height(24.dp))
    }

    if (showCustomRangePicker) {
        CustomDateRangePickerDialog(
            initialRange = state.filter.customRange ?: dashboard?.range,
            onDismiss = { showCustomRangePicker = false },
            onConfirm = { start, end ->
                viewModel.setCustomRange(start, end)
                showCustomRangePicker = false
            },
        )
    }
}

@Composable
private fun ReorderableAnalyticsCard(
    cardId: AnalyticsCardId,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    dragOffsetY: Float,
    isDragging: Boolean,
    onDragStart: () -> Unit,
    onDragDelta: (Float) -> Unit,
    onDragEnd: () -> Unit,
    content: @Composable () -> Unit,
) {
    Card(
        colors = CardDefaults.cardColors(
            containerColor = if (isDragging) {
                MaterialTheme.colorScheme.surfaceVariant
            } else {
                MaterialTheme.colorScheme.surface
            },
        ),
        shape = RoundedCornerShape(16.dp),
        elevation = CardDefaults.cardElevation(defaultElevation = if (isDragging) 6.dp else 1.dp),
        modifier = Modifier
            .fillMaxWidth()
            .zIndex(if (isDragging) 1f else 0f)
            .graphicsLayer { translationY = dragOffsetY }
            .testTag("analytics_card_${cardId.key}"),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = cardId.title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = onMoveUp,
                        enabled = canMoveUp,
                        modifier = Modifier
                            .size(32.dp)
                            .testTag("analytics_move_up_${cardId.key}"),
                    ) {
                        Icon(
                            Icons.Filled.KeyboardArrowUp,
                            contentDescription = "上移${cardId.title}",
                            modifier = Modifier.size(18.dp),
                        )
                    }
                    IconButton(
                        onClick = onMoveDown,
                        enabled = canMoveDown,
                        modifier = Modifier
                            .size(32.dp)
                            .testTag("analytics_move_down_${cardId.key}"),
                    ) {
                        Icon(
                            Icons.Filled.KeyboardArrowDown,
                            contentDescription = "下移${cardId.title}",
                            modifier = Modifier.size(18.dp),
                        )
                    }
                    Icon(
                        imageVector = Icons.Filled.DragHandle,
                        contentDescription = "拖动排序${cardId.title}",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier
                            .size(28.dp)
                            .padding(2.dp)
                            .pointerInput(cardId) {
                                detectVerticalDragGestures(
                                    onDragStart = { onDragStart() },
                                    onVerticalDrag = { change, dragAmount ->
                                        change.consume()
                                        onDragDelta(dragAmount)
                                    },
                                    onDragEnd = { onDragEnd() },
                                    onDragCancel = { onDragEnd() },
                                )
                            },
                    )
                }
            }
            content()
        }
    }
}

@Composable
private fun SummaryCardContent(
    data: AnalyticsDashboardData,
    onToggleCardio: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        MiniStatPill(label = "场次", value = "${data.sessionCount}", modifier = Modifier.weight(1f))
        MiniStatPill(label = "天数", value = "${data.trainingDays}", modifier = Modifier.weight(1f))
        MiniStatPill(label = "容量(kg)", value = formatCompact(data.totalVolumeKg), modifier = Modifier.weight(1f))
    }
    if (data.hasUnavailableVolume) {
        Text(
            text = "部分自重动作缺少有效体重记录，未计入默认体重。",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text("统计有氧", style = MaterialTheme.typography.bodyMedium)
        Switch(
            checked = data.includeCardio,
            onCheckedChange = onToggleCardio,
            modifier = Modifier.testTag("analytics_include_cardio_switch"),
        )
    }
    BarTrendChart(
        title = "过去 ${data.weeklyFrequency.size} 周训练频次（场）",
        points = data.weeklyFrequency.map {
            ChartPoint(label = it.label, value = it.sessions.toDouble(), x = it.x)
        },
        chartHeight = 140.dp,
        emptyText = "暂无周频次数据",
    )
}

@Composable
private fun MuscleOverviewCardContent(data: AnalyticsDashboardData) {
    HorizontalStackedLoadChart(items = data.muscleLoads)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DurationTrendCardContent(
    data: AnalyticsDashboardData,
    mode: TrendDisplayMode,
    onModeChange: (TrendDisplayMode) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        PeriodDeltaBadge(delta = data.durationDelta)
        SingleChoiceSegmentedButtonRow {
            TrendDisplayMode.entries.forEachIndexed { idx, item ->
                SegmentedButton(
                    selected = mode == item,
                    onClick = { onModeChange(item) },
                    shape = SegmentedButtonDefaults.itemShape(index = idx, count = TrendDisplayMode.entries.size),
                    label = { Text(item.label, style = MaterialTheme.typography.labelSmall) },
                )
            }
        }
    }
    if (mode == TrendDisplayMode.TOTAL) {
        BarTrendChart(
            title = "运动时间（分钟）",
            points = data.durationBuckets.map { ChartPoint(label = it.label, value = it.value, x = it.x) },
            chartHeight = 160.dp,
            emptyText = "暂无运动时间记录",
            valueFormatter = { formatCompact(it) },
        )
    } else {
        LineTrendChart(
            primarySeries = ChartSeries(
                label = "单期总量(分)",
                points = data.durationBuckets.map { ChartPoint(label = it.label, value = it.value, x = it.x) },
                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.6f),
                showMarkers = true,
            ),
            secondarySeries = ChartSeries(
                label = "滑动均值线",
                points = data.durationBuckets.map { ChartPoint(label = it.label, value = it.movingAverage, x = it.x) },
                color = MaterialTheme.colorScheme.tertiary,
                showMarkers = false,
                dashed = true,
            ),
            chartHeight = 160.dp,
            emptyText = "暂无运动时间记录",
            valueFormatter = { formatCompact(it) },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun VolumeTrendCardContent(
    data: AnalyticsDashboardData,
    mode: TrendDisplayMode,
    onModeChange: (TrendDisplayMode) -> Unit,
    onSelectMuscle: (String?) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        FilterChip(
            selected = data.selectedVolumeMuscle == null,
            onClick = { onSelectMuscle(null) },
            label = { Text("全部") },
        )
        AnalyticsCalculator.STANDARD_BODY_PARTS.forEach { part ->
            FilterChip(
                selected = data.selectedVolumeMuscle == part,
                onClick = { onSelectMuscle(part) },
                label = { Text(part) },
            )
        }
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        PeriodDeltaBadge(delta = data.volumeDelta)
        SingleChoiceSegmentedButtonRow {
            TrendDisplayMode.entries.forEachIndexed { idx, item ->
                SegmentedButton(
                    selected = mode == item,
                    onClick = { onModeChange(item) },
                    shape = SegmentedButtonDefaults.itemShape(index = idx, count = TrendDisplayMode.entries.size),
                    label = { Text(item.label, style = MaterialTheme.typography.labelSmall) },
                )
            }
        }
    }

    if (mode == TrendDisplayMode.TOTAL) {
        AreaTrendChart(
            title = "${data.selectedVolumeMuscle ?: "全部部位"}容量（kg）",
            points = data.volumeBuckets.map { ChartPoint(label = it.label, value = it.value, x = it.x) },
            chartHeight = 160.dp,
            emptyText = "暂无容量趋势记录",
            valueFormatter = { formatCompact(it) },
        )
    } else {
        LineTrendChart(
            primarySeries = ChartSeries(
                label = "单期容量(kg)",
                points = data.volumeBuckets.map { ChartPoint(label = it.label, value = it.value, x = it.x) },
                color = MaterialTheme.colorScheme.secondary.copy(alpha = 0.65f),
                showMarkers = true,
            ),
            secondarySeries = ChartSeries(
                label = "滑动均值线",
                points = data.volumeBuckets.map { ChartPoint(label = it.label, value = it.movingAverage, x = it.x) },
                color = MaterialTheme.colorScheme.primary,
                showMarkers = false,
                dashed = true,
            ),
            chartHeight = 160.dp,
            emptyText = "暂无容量趋势记录",
            valueFormatter = { formatCompact(it) },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LoadCompareCardContent(
    data: AnalyticsDashboardData,
    mode: MuscleCompareMode,
    onModeChange: (MuscleCompareMode) -> Unit,
) {
    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
        MuscleCompareMode.entries.forEachIndexed { idx, item ->
            SegmentedButton(
                selected = mode == item,
                onClick = { onModeChange(item) },
                shape = SegmentedButtonDefaults.itemShape(index = idx, count = MuscleCompareMode.entries.size),
                label = { Text(item.label) },
            )
        }
    }
    MuscleCompareBarChart(items = data.muscleLoads, mode = mode)
}

@Composable
private fun PrMilestonesCardContent(
    milestones: List<PrMilestoneItem>,
    showPrBadges: Boolean,
) {
    if (!showPrBadges) {
        Text(
            text = "已在设置中隐藏 PR 徽章；开启后可在此查看预计算 PR 快照榜单。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        return
    }
    if (milestones.isEmpty()) {
        Text(
            text = "完成力量训练后会自动预计算动作最大重量、最大容量与预估 1RM 快照。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        return
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        milestones.take(6).forEach { pr ->
            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                        Icon(
                            Icons.Filled.EmojiEvents,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Column {
                            Text(pr.exerciseName, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                            Text(
                                text = "最大重量 ${formatCompact(pr.maxWeightKg)} kg · 容量 ${formatCompact(pr.maxVolumeKg)} kg",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer,
                        shape = RoundedCornerShape(8.dp),
                    ) {
                        Text(
                            text = "1RM ${formatCompact(pr.bestE1rmKg)}",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MiniStatPill(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant,
        shape = RoundedCornerShape(12.dp),
        modifier = modifier,
    ) {
        Column(
            modifier = Modifier.padding(vertical = 10.dp, horizontal = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(value, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CustomDateRangePickerDialog(
    initialRange: DateRange?,
    onDismiss: () -> Unit,
    onConfirm: (LocalDate, LocalDate) -> Unit,
) {
    val pickerState = rememberDateRangePickerState(
        initialSelectedStartDateMillis = initialRange?.start?.atStartOfDay(ZoneOffset.UTC)?.toInstant()?.toEpochMilli(),
        initialSelectedEndDateMillis = initialRange?.end?.atStartOfDay(ZoneOffset.UTC)?.toInstant()?.toEpochMilli(),
    )
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(
                onClick = {
                    val startMs = pickerState.selectedStartDateMillis
                    val endMs = pickerState.selectedEndDateMillis
                    if (startMs != null && endMs != null) {
                        val start = Instant.ofEpochMilli(startMs).atZone(ZoneOffset.UTC).toLocalDate()
                        val end = Instant.ofEpochMilli(endMs).atZone(ZoneOffset.UTC).toLocalDate()
                        onConfirm(start, end)
                    } else {
                        onDismiss()
                    }
                },
            ) {
                Text("确定")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消")
            }
        },
    ) {
        DateRangePicker(
            state = pickerState,
            title = {
                Text(
                    text = "选择自定时间区间",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(start = 24.dp, top = 16.dp),
                )
            },
            modifier = Modifier
                .fillMaxWidth()
                .height(420.dp),
        )
    }
}
