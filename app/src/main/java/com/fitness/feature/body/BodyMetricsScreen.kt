package com.fitness.feature.body

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.fitness.core.database.entity.BodyMetricEntity
import com.fitness.core.ui.chart.ChartPoint
import com.fitness.core.ui.chart.ChartSeries
import com.fitness.core.ui.chart.LineTrendChart
import com.fitness.core.ui.chart.ReferenceLine
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

private data class EntryDialogTarget(
    val date: LocalDate,
    val existing: BodyMetricEntity? = null,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BodyMetricsScreen(
    onBack: () -> Unit,
    viewModel: BodyMetricsViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var entryDialogTarget by remember { mutableStateOf<EntryDialogTarget?>(null) }
    var showProfileDialog by remember { mutableStateOf(false) }

    val exportCsvLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/csv"),
    ) { uri -> if (uri != null) viewModel.exportCsvToUri(uri) }

    val importCsvLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri -> if (uri != null) viewModel.readCsvForPreview(uri) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("身体数据", fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                },
                actions = {
                    UnitQuickSwitcher(
                        selectedUnit = state.unit,
                        onSelect = viewModel::setUnit,
                    )
                },
            )
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (state.isBusy) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }

            state.message?.let { msg ->
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = msg,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = viewModel::clearMessage) {
                            Text("知道了")
                        }
                    }
                }
            }

            SummaryHeroCard(
                state = state,
                onEditProfile = { showProfileDialog = true },
            )

            // 操作按钮栏：记录 + CSV 导出/导入
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Button(
                    onClick = { entryDialogTarget = EntryDialogTarget(date = LocalDate.now()) },
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("记录")
                }
                OutlinedButton(
                    onClick = {
                        val fileName = "body_metrics_${LocalDate.now()}.csv"
                        exportCsvLauncher.launch(fileName)
                    },
                ) {
                    Icon(Icons.Filled.FileUpload, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("导出")
                }
                OutlinedButton(
                    onClick = { importCsvLauncher.launch(arrayOf("text/csv", "text/comma-separated-values", "text/plain", "*/*")) },
                ) {
                    Icon(Icons.Filled.FileDownload, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("导入")
                }
            }

            // 三视图切换：列表 / 趋势图 / 日历
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                BodyMetricsTab.entries.forEachIndexed { idx, tab ->
                    SegmentedButton(
                        selected = state.selectedTab == tab,
                        onClick = { viewModel.selectTab(tab) },
                        shape = SegmentedButtonDefaults.itemShape(index = idx, count = BodyMetricsTab.entries.size),
                        label = { Text(tab.label) },
                    )
                }
            }

            when (state.selectedTab) {
                BodyMetricsTab.LIST -> BodyMetricsListView(
                    state = state,
                    onEdit = { entry ->
                        val date = Instant.ofEpochMilli(entry.recordedAtEpochMs)
                            .atZone(ZoneId.systemDefault())
                            .toLocalDate()
                        entryDialogTarget = EntryDialogTarget(date = date, existing = entry)
                    },
                    onDelete = { viewModel.deleteEntry(it.id) },
                )

                BodyMetricsTab.CHART -> BodyMetricsChartView(state = state)

                BodyMetricsTab.CALENDAR -> BodyMetricsCalendarView(
                    state = state,
                    onChangeMonth = viewModel::changeCalendarMonth,
                    onDayClick = { cell ->
                        entryDialogTarget = EntryDialogTarget(date = cell.date, existing = cell.entry)
                    },
                )
            }

            Spacer(modifier = Modifier.height(16.dp))
        }
    }

    entryDialogTarget?.let { target ->
        BodyMetricEntryDialog(
            initialDate = target.date,
            existing = target.existing,
            unit = state.unit,
            defaultTargetWeightKg = state.targetWeightKg,
            onDismiss = { entryDialogTarget = null },
            onSave = { date, weight, targetW, bf, chest, waist, hip, arm, thigh, note ->
                viewModel.saveEntry(
                    existingId = target.existing?.id,
                    existingUuid = target.existing?.uuid,
                    date = date,
                    weightInput = weight,
                    targetWeightInput = targetW,
                    bodyFatInput = bf,
                    chestInput = chest,
                    waistInput = waist,
                    hipInput = hip,
                    armInput = arm,
                    thighInput = thigh,
                    note = note,
                )
                entryDialogTarget = null
            },
        )
    }

    if (showProfileDialog) {
        BodyProfileDialog(
            profile = state.profile,
            onDismiss = { showProfileDialog = false },
            onSave = { height, age, sex, activity ->
                viewModel.saveProfile(height, age, sex, activity)
                showProfileDialog = false
            },
        )
    }

    state.pendingImportPreview?.let { preview ->
        CsvImportPreviewDialog(
            preview = preview,
            onDismiss = viewModel::dismissImportPreview,
            onConfirm = viewModel::confirmCsvImport,
        )
    }
}

@Composable
private fun UnitQuickSwitcher(
    selectedUnit: BodyWeightUnit,
    onSelect: (BodyWeightUnit) -> Unit,
) {
    Row(
        modifier = Modifier.padding(end = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BodyWeightUnit.entries.forEach { unit ->
            val selected = unit == selectedUnit
            Surface(
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable { onSelect(unit) },
                color = if (selected) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.surfaceVariant
                },
                shape = RoundedCornerShape(8.dp),
            ) {
                Text(
                    text = unit.label,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                    color = if (selected) {
                        MaterialTheme.colorScheme.onPrimary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
            }
        }
    }
}

@Composable
private fun SummaryHeroCard(
    state: BodyMetricsUiState,
    onEditProfile: () -> Unit,
) {
    val unit = state.unit
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column {
                    Text(
                        text = "当前体重",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = state.latestWeightKg?.let { "${unit.formatKg(it)} ${unit.label}" } ?: "未记录",
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        text = "7 日均线",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = state.latest7DayAvgKg?.let { "${unit.formatKg(it)} ${unit.label}" } ?: "--",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.secondary,
                    )
                    state.targetWeightKg?.let { target ->
                        val gapText = state.latestWeightKg?.let { current ->
                            "距目标 ${unit.formatDeltaKg(current - target)}"
                        } ?: "目标 ${unit.formatKg(target)} ${unit.label}"
                        Text(
                            text = gapText,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            // 本地派生指标：LBM / BMI / BMR / TDEE
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                MetricMiniBox(
                    title = "去脂体重 (LBM)",
                    value = state.derived.leanBodyMassKg?.let { "${unit.formatKg(it)} ${unit.label}" } ?: "需体脂率",
                    modifier = Modifier.weight(1f),
                )
                MetricMiniBox(
                    title = "体脂率 / BMI",
                    value = buildString {
                        append(state.latestBodyFatPct?.let { String.format(Locale.US, "%.1f%%", it) } ?: "--")
                        append(" / ")
                        append(state.derived.bmi?.let { String.format(Locale.US, "%.1f", it) } ?: "--")
                    },
                    modifier = Modifier.weight(1f),
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                MetricMiniBox(
                    title = "BMR (Mifflin-St Jeor)",
                    value = state.derived.bmrKcal?.let { "${it.roundToInt()} kcal" } ?: "不可计算",
                    modifier = Modifier.weight(1f),
                )
                MetricMiniBox(
                    title = "TDEE (${state.profile.activityLevel.factor}x)",
                    value = state.derived.tdeeKcal?.let { "${it.roundToInt()} kcal" } ?: "不可计算",
                    modifier = Modifier.weight(1f),
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = state.derived.bmrUnavailableReason ?: "本地纯公式计算，无联网上传",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = onEditProfile) {
                    Icon(Icons.Filled.Person, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("身体档案")
                }
            }
        }
    }
}

@Composable
private fun MetricMiniBox(
    title: String,
    value: String,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier,
        color = MaterialTheme.colorScheme.surfaceVariant,
        shape = RoundedCornerShape(10.dp),
    ) {
        Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = value,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun BodyMetricsListView(
    state: BodyMetricsUiState,
    onEdit: (BodyMetricEntity) -> Unit,
    onDelete: (BodyMetricEntity) -> Unit,
) {
    if (state.entries.isEmpty()) {
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = "还没有身体数据记录",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = "点击「记录」录入体重后，自身加重 / 自重辅助动作即可启用严谨总容量计算。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
        }
        return
    }

    val formatter = remember { DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm") }
    val zoneId = remember { ZoneId.systemDefault() }
    val unit = state.unit

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        state.entries.forEach { entry ->
            val dateText = Instant.ofEpochMilli(entry.recordedAtEpochMs).atZone(zoneId).format(formatter)
            val deltaKg = state.deltasByIdKg[entry.id]

            Card(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = entry.weightKg?.let { "${unit.formatKg(it)} ${unit.label}" } ?: "围度记录",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                            )
                            if (deltaKg != null) {
                                Text(
                                    text = unit.formatDeltaKg(deltaKg),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (deltaKg <= 0.0) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.error
                                    },
                                )
                            }
                            entry.bodyFatPct?.let {
                                Text(
                                    text = "体脂 ${String.format(Locale.US, "%.1f%%", it)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }

                        val circumferences = buildList {
                            entry.chestCm?.let { add("胸${formatCm(it)}") }
                            entry.waistCm?.let { add("腰${formatCm(it)}") }
                            entry.hipCm?.let { add("臀${formatCm(it)}") }
                            entry.armCm?.let { add("臂${formatCm(it)}") }
                            entry.thighCm?.let { add("腿${formatCm(it)}") }
                        }
                        if (circumferences.isNotEmpty()) {
                            Text(
                                text = circumferences.joinToString(" · ") + " cm",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }

                        if (entry.note.isNotBlank()) {
                            Text(
                                text = entry.note,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                        }

                        Text(
                            text = dateText,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    IconButton(onClick = { onEdit(entry) }) {
                        Icon(
                            Icons.Filled.Edit,
                            contentDescription = "编辑",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    IconButton(onClick = { onDelete(entry) }) {
                        Icon(
                            Icons.Filled.Delete,
                            contentDescription = "删除",
                            tint = MaterialTheme.colorScheme.error,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun BodyMetricsChartView(state: BodyMetricsUiState) {
    val unit = state.unit
    val labelFmt = remember { DateTimeFormatter.ofPattern("MM/dd") }
    val rawPoints = remember(state.movingAveragePoints, unit) {
        state.movingAveragePoints.map { p ->
            ChartPoint(
                label = p.date.format(labelFmt),
                value = unit.fromKg(p.rawWeightKg),
                x = p.date.toEpochDay().toDouble(),
            )
        }
    }
    val avgPoints = remember(state.movingAveragePoints, unit) {
        state.movingAveragePoints.map { p ->
            ChartPoint(
                label = p.date.format(labelFmt),
                value = unit.fromKg(p.avg7DayKg),
                x = p.date.toEpochDay().toDouble(),
            )
        }
    }
    val targetLine = state.targetWeightKg?.let {
        ReferenceLine(
            value = unit.fromKg(it),
            label = "目标",
            color = MaterialTheme.colorScheme.tertiary,
            dashed = true,
        )
    }

    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = "体重趋势与 7 日移动平均 (${unit.label})",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            LineTrendChart(
                primarySeries = ChartSeries(
                    label = "当日体重",
                    points = rawPoints,
                    color = MaterialTheme.colorScheme.primary,
                    strokeWidthDp = 2f,
                    showMarkers = true,
                ),
                secondarySeries = if (avgPoints.size >= 2) {
                    ChartSeries(
                        label = "7 日均线",
                        points = avgPoints,
                        color = MaterialTheme.colorScheme.secondary,
                        strokeWidthDp = 2.8f,
                        showMarkers = false,
                    )
                } else {
                    null
                },
                referenceLine = targetLine,
                emptyText = "记录至少 1 次体重后绘制趋势图",
                valueFormatter = { unit.formatValue(it) },
            )
            if (state.movingAveragePoints.isNotEmpty()) {
                Text(
                    text = "共 ${state.movingAveragePoints.size} 个有效记录日 · 纯 Compose Canvas 本地绘制",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun BodyMetricsCalendarView(
    state: BodyMetricsUiState,
    onChangeMonth: (Long) -> Unit,
    onDayClick: (CalendarDayCell) -> Unit,
) {
    val zoneId = remember { ZoneId.systemDefault() }
    val grid = remember(state.calendarMonth, state.entries, state.weekStartDay) {
        BodyMetricsCalculator.buildMonthCalendar(state.calendarMonth, state.entries, state.weekStartDay, zoneId)
    }
    val headers = remember(state.weekStartDay) { BodyMetricsCalculator.weekdayHeaders(state.weekStartDay) }
    val today = remember { LocalDate.now() }
    val unit = state.unit

    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = { onChangeMonth(-1) }) {
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = "上个月")
                }
                Text(
                    text = "${state.calendarMonth.year}年${state.calendarMonth.monthValue}月",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
                IconButton(onClick = { onChangeMonth(1) }) {
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = "下个月")
                }
            }

            Row(modifier = Modifier.fillMaxWidth()) {
                headers.forEach { h ->
                    Text(
                        text = h,
                        modifier = Modifier.weight(1f),
                        textAlign = TextAlign.Center,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            val totalCells = grid.leadingEmptySlots + grid.days.size
            val rows = (totalCells + 6) / 7
            for (r in 0 until rows) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    for (c in 0 until 7) {
                        val slot = r * 7 + c
                        val dayIndex = slot - grid.leadingEmptySlots
                        if (dayIndex !in grid.days.indices) {
                            Spacer(modifier = Modifier.weight(1f).aspectRatio(1f))
                        } else {
                            val cell = grid.days[dayIndex]
                            val isToday = cell.date == today
                            val hasWeight = cell.latestWeightKg != null
                            val bg = when {
                                hasWeight -> MaterialTheme.colorScheme.primaryContainer
                                else -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)
                            }
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .aspectRatio(1f)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(bg)
                                    .then(
                                        if (isToday) {
                                            Modifier.border(
                                                width = 1.5.dp,
                                                color = MaterialTheme.colorScheme.primary,
                                                shape = RoundedCornerShape(8.dp),
                                            )
                                        } else {
                                            Modifier
                                        },
                                    )
                                    .clickable { onDayClick(cell) }
                                    .padding(2.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text(
                                        text = cell.date.dayOfMonth.toString(),
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = if (isToday || hasWeight) FontWeight.Bold else FontWeight.Normal,
                                        color = if (hasWeight) {
                                            MaterialTheme.colorScheme.onPrimaryContainer
                                        } else {
                                            MaterialTheme.colorScheme.onSurface
                                        },
                                    )
                                    if (cell.latestWeightKg != null) {
                                        Text(
                                            text = unit.formatKg(cell.latestWeightKg),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                                            maxLines = 1,
                                        )
                                    } else if (cell.entry != null) {
                                        Box(
                                            modifier = Modifier
                                                .size(5.dp)
                                                .clip(RoundedCornerShape(3.dp))
                                                .background(MaterialTheme.colorScheme.secondary),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            Text(
                text = "点击任意日期可快速补录或编辑当天身体数据",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun BodyMetricEntryDialog(
    initialDate: LocalDate,
    existing: BodyMetricEntity?,
    unit: BodyWeightUnit,
    defaultTargetWeightKg: Double?,
    onDismiss: () -> Unit,
    onSave: (
        date: LocalDate,
        weight: String,
        targetWeight: String,
        bodyFat: String,
        chest: String,
        waist: String,
        hip: String,
        arm: String,
        thigh: String,
        note: String,
    ) -> Unit,
) {
    var date by remember(initialDate) { mutableStateOf(initialDate) }
    var weight by remember(existing, unit) { mutableStateOf(existing?.weightKg?.let { unit.formatKg(it) }.orEmpty()) }
    var targetWeight by remember(existing, unit, defaultTargetWeightKg) {
        val initKg = existing?.targetWeightKg ?: defaultTargetWeightKg
        mutableStateOf(initKg?.let { unit.formatKg(it) }.orEmpty())
    }
    var bodyFat by remember(existing) { mutableStateOf(existing?.bodyFatPct?.let { formatCm(it) }.orEmpty()) }
    var chest by remember(existing) { mutableStateOf(existing?.chestCm?.let { formatCm(it) }.orEmpty()) }
    var waist by remember(existing) { mutableStateOf(existing?.waistCm?.let { formatCm(it) }.orEmpty()) }
    var hip by remember(existing) { mutableStateOf(existing?.hipCm?.let { formatCm(it) }.orEmpty()) }
    var arm by remember(existing) { mutableStateOf(existing?.armCm?.let { formatCm(it) }.orEmpty()) }
    var thigh by remember(existing) { mutableStateOf(existing?.thighCm?.let { formatCm(it) }.orEmpty()) }
    var note by remember(existing) { mutableStateOf(existing?.note.orEmpty()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (existing == null) "记录身体数据" else "编辑身体数据") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = { date = date.minusDays(1) }) {
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = "前一天")
                    }
                    Text(
                        text = date.toString(),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    IconButton(onClick = { date = date.plusDays(1) }) {
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = "后一天")
                    }
                }

                DecimalField(weight, { weight = it }, "体重 (${unit.label})")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    DecimalField(targetWeight, { targetWeight = it }, "目标体重 (${unit.label})", Modifier.weight(1f))
                    DecimalField(bodyFat, { bodyFat = it }, "体脂率 (%)", Modifier.weight(1f))
                }

                Text(
                    text = "选填围度 (cm)",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    DecimalField(waist, { waist = it }, "腰围", Modifier.weight(1f))
                    DecimalField(hip, { hip = it }, "臀围", Modifier.weight(1f))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    DecimalField(chest, { chest = it }, "胸围", Modifier.weight(1f))
                    DecimalField(arm, { arm = it }, "臂围", Modifier.weight(1f))
                    DecimalField(thigh, { thigh = it }, "腿围", Modifier.weight(1f))
                }

                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    label = { Text("备注（选填）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onSave(date, weight, targetWeight, bodyFat, chest, waist, hip, arm, thigh, note)
                },
            ) {
                Text("保存")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        },
    )
}

@Composable
private fun BodyProfileDialog(
    profile: BodyProfile,
    onDismiss: () -> Unit,
    onSave: (heightCm: String, age: String, sex: Sex?, activityLevel: ActivityLevel) -> Unit,
) {
    var height by remember(profile) { mutableStateOf(profile.heightCm?.let { formatCm(it) }.orEmpty()) }
    var age by remember(profile) { mutableStateOf(profile.ageYears?.toString().orEmpty()) }
    var sex by remember(profile) { mutableStateOf(profile.sex) }
    var activity by remember(profile) { mutableStateOf(profile.activityLevel) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("身体档案（选填）") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = "用于本地纯公式计算 BMI / BMR (Mifflin-St Jeor) / TDEE。留空则显示不可计算，绝不假定默认值。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    DecimalField(height, { height = it }, "身高 (cm)", Modifier.weight(1f))
                    OutlinedTextField(
                        value = age,
                        onValueChange = { age = it },
                        label = { Text("年龄") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f),
                    )
                }

                Text("性别", style = MaterialTheme.typography.labelMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Sex.entries.forEach { option ->
                        FilterChip(
                            selected = sex == option,
                            onClick = { sex = if (sex == option) null else option },
                            label = { Text(option.displayName) },
                        )
                    }
                }

                Text("活动水平（用于 TDEE）", style = MaterialTheme.typography.labelMedium)
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    ActivityLevel.entries.forEach { level ->
                        FilterChip(
                            selected = activity == level,
                            onClick = { activity = level },
                            label = { Text("${level.displayName} (×${level.factor})") },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = { onSave(height, age, sex, activity) }) { Text("保存") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        },
    )
}

@Composable
private fun CsvImportPreviewDialog(
    preview: BodyCsvImportPreview,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("CSV 导入预览") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text("总数据行：${preview.totalRows} 行")
                Text(
                    text = "可导入有效行：${preview.validRows.size} 行",
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.SemiBold,
                )
                if (preview.earliestDate != null && preview.latestDate != null) {
                    Text("时间跨度：${preview.earliestDate} ~ ${preview.latestDate}")
                }
                if (preview.errorRows.isNotEmpty()) {
                    Text(
                        text = "异常跳过行：${preview.errorRows.size} 行",
                        color = MaterialTheme.colorScheme.error,
                        fontWeight = FontWeight.SemiBold,
                    )
                    preview.errorRows.take(5).forEach { err ->
                        Text(
                            text = "第 ${err.rowNumber} 行：${err.reason}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (preview.errorRows.size > 5) {
                        Text(
                            text = "…其余 ${preview.errorRows.size - 5} 条异常已省略",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                enabled = preview.validRows.isNotEmpty(),
            ) {
                Text("确认导入")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        },
    )
}

@Composable
private fun DecimalField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        modifier = modifier.fillMaxWidth(),
    )
}

private fun formatCm(value: Double): String {
    val s = String.format(Locale.US, "%.1f", value)
    return if (s.endsWith(".0")) s.dropLast(2) else s
}
