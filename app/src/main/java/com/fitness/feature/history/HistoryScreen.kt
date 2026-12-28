package com.fitness.feature.history

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.DirectionsRun
import androidx.compose.material.icons.automirrored.filled.DriveFileMove
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.FitnessCenter
import androidx.compose.material.icons.filled.LibraryAdd
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.fitness.feature.home.plan.SaveSessionAsTemplateDialog
import com.fitness.feature.home.plan.TemplateColors
import com.fitness.feature.home.plan.TemplateOrganizationViewModel
import com.fitness.feature.workout.ui.detail.formatWeight
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.launch

private val monthTitleFormatter = DateTimeFormatter.ofPattern("yyyy年M月")
private val selectedDateFormatter = DateTimeFormatter.ofPattern("yyyy年M月d日")

/**
 * 「历史」Tab 月历与单日补录全家桶（100% 消费 MaterialTheme.colorScheme.*，兼容全部 4 套主题）。
 * 预留 [onSaveAsTemplate] 回调槽位供 Ticket 07 接入「存为模板」。
 */
@Composable
fun HistoryScreen(
    onOpenStats: () -> Unit,
    onOpenPlanLibrary: () -> Unit,
    modifier: Modifier = Modifier,
    onStartStrength: ((LocalDate) -> Unit)? = null,
    onStartCardio: ((LocalDate) -> Unit)? = null,
    onSaveAsTemplate: ((sessionUuid: String) -> Unit)? = null,
    viewModel: HistoryViewModel = hiltViewModel(),
    templateViewModel: TemplateOrganizationViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val templateState by templateViewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    LaunchedEffect(uiState.feedbackMessage) {
        val msg = uiState.feedbackMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        viewModel.clearFeedback()
    }

    LaunchedEffect(templateState.feedbackMessage) {
        val msg = templateState.feedbackMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        templateViewModel.clearFeedback()
    }

    var showBackfillDialog by remember { mutableStateOf<HistorySessionType?>(null) }
    var noteEditingSession by remember { mutableStateOf<DaySessionDetail?>(null) }
    var copyTargetSession by remember { mutableStateOf<DaySessionDetail?>(null) }
    var moveTargetSession by remember { mutableStateOf<DaySessionDetail?>(null) }
    var deleteConfirmSession by remember { mutableStateOf<DaySessionDetail?>(null) }
    var saveTemplateTarget by remember { mutableStateOf<DaySessionDetail?>(null) }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 14.dp)
                .padding(bottom = 84.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // 顶部标题与快捷入口
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "训练历史",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onBackground,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(
                        selected = false,
                        onClick = viewModel::toggleWeekStartDay,
                        label = { Text("周始:${uiState.weekStartDay.displayName}") },
                        modifier = Modifier.testTag("history_week_start_toggle"),
                    )
                    TextButton(onClick = onOpenStats) {
                        Text("统计")
                    }
                }
            }

            // 月历主卡片
            MonthCalendarCard(
                grid = uiState.monthGrid,
                selectedDate = uiState.selectedDate,
                onPreviousMonth = viewModel::previousMonth,
                onNextMonth = viewModel::nextMonth,
                onGoToToday = viewModel::goToToday,
                onSelectDate = viewModel::selectDate,
            )

            // 选中日期标题栏
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = uiState.selectedDate.format(selectedDateFormatter),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onBackground,
                )
                if (uiState.selectedDaySessions.isNotEmpty()) {
                    TextButton(onClick = { showBackfillDialog = HistorySessionType.STRENGTH }) {
                        Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.size(4.dp))
                        Text("新增补录")
                    }
                }
            }

            if (uiState.selectedDaySessions.isEmpty()) {
                // 空日：4 个直达 CTA（力量 / 有氧 / 导入模板 / 休息日）
                EmptyDayQuickActionsCard(
                    onStrength = {
                        if (onStartStrength != null) {
                            onStartStrength(uiState.selectedDate)
                        } else {
                            showBackfillDialog = HistorySessionType.STRENGTH
                        }
                    },
                    onCardio = {
                        if (onStartCardio != null) {
                            onStartCardio(uiState.selectedDate)
                        } else {
                            showBackfillDialog = HistorySessionType.CARDIO
                        }
                    },
                    onImportTemplate = onOpenPlanLibrary,
                    onRestDay = viewModel::createRestDayForSelectedDate,
                )
            } else {
                // 有记录：4 KPI + 一键打勾 + 会话列表与完整操作
                DaySummaryKpiRow(kpis = uiState.selectedDayKpis)

                val totalUnchecked = uiState.selectedDaySessions.sumOf { it.uncheckedSetCount }
                if (totalUnchecked > 0) {
                    Button(
                        onClick = viewModel::markAllSetsDone,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("history_mark_all_done"),
                    ) {
                        Icon(Icons.Filled.CheckCircle, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.size(6.dp))
                        Text("一键打勾（完成全部 $totalUnchecked 组并重算 PR）")
                    }
                }

                uiState.selectedDaySessions.forEach { detail ->
                    DaySessionDetailCard(
                        detail = detail,
                        showPrBadges = uiState.showPrBadges,
                        onCopyToToday = { viewModel.copySessionToToday(detail.session.uuid) },
                        onCopyToDate = { copyTargetSession = detail },
                        onMoveToDate = { moveTargetSession = detail },
                        onEditNote = { noteEditingSession = detail },
                        onSaveAsTemplate = {
                            if (onSaveAsTemplate != null) {
                                onSaveAsTemplate(detail.session.uuid)
                            } else {
                                saveTemplateTarget = detail
                            }
                        },
                        onDelete = { deleteConfirmSession = detail },
                    )
                }
            }
        }

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 12.dp),
        )
    }

    // 新增补录弹窗
    showBackfillDialog?.let { initialType ->
        BackfillSessionDialog(
            date = uiState.selectedDate,
            initialType = initialType,
            onDismiss = { showBackfillDialog = null },
            onConfirm = { type, title, durationMin, note ->
                viewModel.addBackfill(type, title, durationMin, note)
                showBackfillDialog = null
            },
        )
    }

    // 编辑心得弹窗
    noteEditingSession?.let { target ->
        EditNoteDialog(
            initialNote = target.session.note,
            sessionTitle = target.session.title,
            onDismiss = { noteEditingSession = null },
            onConfirm = { note ->
                viewModel.updateSessionNote(target.session.uuid, note)
                noteEditingSession = null
            },
        )
    }

    // 复制到指定日期弹窗
    copyTargetSession?.let { target ->
        TargetDatePickerDialog(
            title = "复制到指定日期",
            initialDate = uiState.selectedDate,
            confirmLabel = "复制",
            onDismiss = { copyTargetSession = null },
            onConfirm = { picked ->
                viewModel.copySessionToDate(target.session.uuid, picked)
                copyTargetSession = null
            },
        )
    }

    // 移动到指定日期弹窗
    moveTargetSession?.let { target ->
        TargetDatePickerDialog(
            title = "移动到某天",
            initialDate = uiState.selectedDate,
            confirmLabel = "移动",
            onDismiss = { moveTargetSession = null },
            onConfirm = { picked ->
                viewModel.moveSessionToDate(target.session.uuid, picked)
                moveTargetSession = null
            },
        )
    }

    // 存为模板弹窗
    saveTemplateTarget?.let { target ->
        SaveSessionAsTemplateDialog(
            defaultName = target.session.title.ifBlank { "${target.sessionType.displayName}模板" },
            folders = templateState.folders,
            initialColorHex = target.planColorHex?.ifBlank { TemplateColors.DEFAULT_HEX } ?: TemplateColors.DEFAULT_HEX,
            onDismiss = { saveTemplateTarget = null },
            onConfirm = { name, folderId, colorHex ->
                templateViewModel.saveSessionAsTemplate(
                    sessionUuid = target.session.uuid,
                    templateName = name,
                    folderId = folderId,
                    colorHex = colorHex,
                )
                saveTemplateTarget = null
            },
        )
    }

    // 删除二次确认弹窗
    deleteConfirmSession?.let { target ->
        AlertDialog(
            onDismissRequest = { deleteConfirmSession = null },
            title = { Text("确认删除训练记录？") },
            text = {
                Text("将永久删除「${target.session.title}」及其全部动作与组记录，并自动重新计算 PR 快照。此操作无法撤销。")
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.deleteSession(target.session.uuid)
                        deleteConfirmSession = null
                    },
                ) {
                    Text("确认删除")
                }
            },
            dismissButton = {
                TextButton(onClick = { deleteConfirmSession = null }) {
                    Text("取消")
                }
            },
        )
    }
}

@Composable
private fun MonthCalendarCard(
    grid: CalendarMonthGrid,
    selectedDate: LocalDate,
    onPreviousMonth: () -> Unit,
    onNextMonth: () -> Unit,
    onGoToToday: () -> Unit,
    onSelectDate: (LocalDate) -> Unit,
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(18.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                IconButton(onClick = onPreviousMonth) {
                    Icon(Icons.Filled.ChevronLeft, contentDescription = "上个月")
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = grid.yearMonth.format(monthTitleFormatter),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    TextButton(onClick = onGoToToday) {
                        Text("今天", style = MaterialTheme.typography.labelMedium)
                    }
                }
                IconButton(onClick = onNextMonth) {
                    Icon(Icons.Filled.ChevronRight, contentDescription = "下个月")
                }
            }

            // 星期表头
            Row(modifier = Modifier.fillMaxWidth()) {
                grid.weekdayHeaders.forEach { label ->
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            // 日期网格（5 或 6 行 × 7 列）
            grid.cells.chunked(7).forEach { week ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    week.forEach { cell ->
                        CalendarDayTile(
                            cell = cell,
                            selected = cell.date == selectedDate,
                            onClick = { onSelectDate(cell.date) },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CalendarDayTile(
    cell: CalendarDayCell,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val bgColor = when {
        selected -> MaterialTheme.colorScheme.primaryContainer
        cell.sessionCount > 0 && cell.hasRestDay -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f)
        cell.sessionCount > 0 -> MaterialTheme.colorScheme.surfaceVariant
        else -> Color.Transparent
    }
    val borderColor = if (cell.isToday && !selected) {
        MaterialTheme.colorScheme.primary
    } else if (selected) {
        MaterialTheme.colorScheme.primary
    } else {
        Color.Transparent
    }
    val textColor = when {
        selected -> MaterialTheme.colorScheme.onPrimaryContainer
        cell.isCurrentMonth -> MaterialTheme.colorScheme.onSurface
        else -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
    }

    Column(
        modifier = modifier
            .height(56.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(bgColor)
            .border(
                width = if (borderColor != Color.Transparent) 1.dp else 0.dp,
                color = borderColor,
                shape = RoundedCornerShape(10.dp),
            )
            .clickable(onClick = onClick)
            .padding(vertical = 3.dp, horizontal = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = "${cell.date.dayOfMonth}",
            style = MaterialTheme.typography.labelMedium,
            fontWeight = if (cell.isToday || selected) FontWeight.Bold else FontWeight.Medium,
            color = textColor,
        )

        if (cell.muscleTags.isNotEmpty()) {
            Text(
                text = cell.muscleTags.joinToString("/"),
                style = MaterialTheme.typography.labelSmall,
                color = if (selected) {
                    MaterialTheme.colorScheme.onPrimaryContainer
                } else {
                    MaterialTheme.colorScheme.primary
                },
                maxLines = 1,
                overflow = TextOverflow.Clip,
            )
        } else {
            Spacer(modifier = Modifier.height(10.dp))
        }

        if (cell.templateColorHexes.isNotEmpty()) {
            Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                cell.templateColorHexes.forEach { hex ->
                    val parsedColor = parseHexColorOrFallback(hex, MaterialTheme.colorScheme.secondary)
                    Box(
                        modifier = Modifier
                            .size(5.dp)
                            .clip(CircleShape)
                            .background(parsedColor),
                    )
                }
            }
        } else {
            Spacer(modifier = Modifier.height(5.dp))
        }
    }
}

@Composable
private fun EmptyDayQuickActionsCard(
    onStrength: () -> Unit,
    onCardio: () -> Unit,
    onImportTemplate: () -> Unit,
    onRestDay: () -> Unit,
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("history_empty_day_ctas"),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = "当天暂无记录，快速开始或补录",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                QuickCtaButton(
                    icon = Icons.Filled.FitnessCenter,
                    label = "力量",
                    onClick = onStrength,
                    modifier = Modifier.weight(1f),
                )
                QuickCtaButton(
                    icon = Icons.AutoMirrored.Filled.DirectionsRun,
                    label = "有氧",
                    onClick = onCardio,
                    modifier = Modifier.weight(1f),
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                QuickCtaButton(
                    icon = Icons.Filled.LibraryAdd,
                    label = "导入模板",
                    onClick = onImportTemplate,
                    modifier = Modifier.weight(1f),
                )
                QuickCtaButton(
                    icon = Icons.Filled.Bedtime,
                    label = "休息日",
                    onClick = onRestDay,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun QuickCtaButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    OutlinedButton(
        onClick = onClick,
        modifier = modifier,
        shape = RoundedCornerShape(12.dp),
    ) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(16.dp))
        Spacer(modifier = Modifier.size(6.dp))
        Text(label, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun DaySummaryKpiRow(kpis: DaySummaryKpis) {
    val volumeText = when {
        kpis.totalVolumeKg > 0.0 -> "${formatWeight(kpis.totalVolumeKg)} kg"
        kpis.hasUnavailableVolume -> "待录体重"
        else -> "0 kg"
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            HistoryKpiTile(label = "总容量", value = volumeText, modifier = Modifier.weight(1f))
            HistoryKpiTile(
                label = "总时长",
                value = HistoryCalendarCalculator.formatDuration(kpis.durationSec),
                modifier = Modifier.weight(1f),
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            HistoryKpiTile(label = "总组数", value = "${kpis.totalSets} 组", modifier = Modifier.weight(1f))
            HistoryKpiTile(
                label = "热量粗估 · ${kpis.calorieLabel}",
                value = "${kpis.estimatedCaloriesKcal} kcal",
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun HistoryKpiTile(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
) {
    Card(
        modifier = modifier,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
        shape = RoundedCornerShape(14.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = value,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DaySessionDetailCard(
    detail: DaySessionDetail,
    showPrBadges: Boolean,
    onCopyToToday: () -> Unit,
    onCopyToDate: () -> Unit,
    onMoveToDate: () -> Unit,
    onEditNote: () -> Unit,
    onSaveAsTemplate: () -> Unit,
    onDelete: () -> Unit,
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("history_session_${detail.session.uuid}"),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (detail.planColorHex != null) {
                    Box(
                        modifier = Modifier
                            .size(10.dp)
                            .clip(CircleShape)
                            .background(parseHexColorOrFallback(detail.planColorHex, MaterialTheme.colorScheme.primary)),
                    )
                }
                Text(
                    text = detail.session.title.ifBlank { detail.sessionType.displayName },
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f),
                )
                Surface(
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    shape = RoundedCornerShape(8.dp),
                ) {
                    Text(
                        text = detail.sessionType.displayName,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                    )
                }
            }

            if (detail.session.durationSec > 0 || detail.totalSets > 0) {
                Text(
                    text = "${HistoryCalendarCalculator.formatDuration(detail.session.durationSec)} · ${detail.totalSets} 组 · ${detail.estimatedCaloriesKcal} kcal（${DaySummaryKpis.CALORIE_LOCAL_ESTIMATE_LABEL}）",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            if (detail.exercises.isNotEmpty()) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                detail.exercises.forEach { exDetail ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = exDetail.exercise?.nameZh ?: "动作 #${exDetail.workoutExercise.exerciseId}",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f),
                        )
                        if (showPrBadges && exDetail.hasPrMilestone) {
                            Icon(
                                imageVector = Icons.Filled.EmojiEvents,
                                contentDescription = "PR",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                        Text(
                            text = "${exDetail.sets.count { it.isDone }}/${exDetail.sets.size} 组",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            if (detail.session.note.isNotBlank()) {
                Text(
                    text = "心得：${detail.session.note}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            // 完整操作区：复制到今天 / 复制到指定日期 / 移动到某天 / 编辑心得 / 存为模板 / 删除
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                ActionChipButton("复制到今天", Icons.Filled.ContentCopy, onCopyToToday)
                ActionChipButton("复制到指定日期", Icons.Filled.ContentCopy, onCopyToDate)
                ActionChipButton("移动到某天", Icons.AutoMirrored.Filled.DriveFileMove, onMoveToDate)
                ActionChipButton("编辑心得", Icons.Filled.Edit, onEditNote)
                ActionChipButton("存为模板", Icons.Filled.LibraryAdd, onSaveAsTemplate)
                ActionChipButton("删除", Icons.Filled.Delete, onDelete, isDanger = true)
            }
        }
    }
}

@Composable
private fun ActionChipButton(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    onClick: () -> Unit,
    isDanger: Boolean = false,
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(10.dp),
        color = if (isDanger) {
            MaterialTheme.colorScheme.errorContainer
        } else {
            MaterialTheme.colorScheme.surfaceVariant
        },
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (isDanger) {
                    MaterialTheme.colorScheme.onErrorContainer
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                modifier = Modifier.size(14.dp),
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Medium,
                color = if (isDanger) {
                    MaterialTheme.colorScheme.onErrorContainer
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
            )
        }
    }
}

@Composable
private fun BackfillSessionDialog(
    date: LocalDate,
    initialType: HistorySessionType,
    onDismiss: () -> Unit,
    onConfirm: (HistorySessionType, String, Int, String) -> Unit,
) {
    var selectedType by remember { mutableStateOf(initialType) }
    var title by remember { mutableStateOf("") }
    var durationText by remember { mutableStateOf(if (initialType == HistorySessionType.REST) "0" else "45") }
    var note by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("补录 · $date") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(HistorySessionType.STRENGTH, HistorySessionType.CARDIO, HistorySessionType.REST).forEach { t ->
                        FilterChip(
                            selected = selectedType == t,
                            onClick = { selectedType = t },
                            label = { Text(t.displayName) },
                        )
                    }
                }
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("标题（可选）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (selectedType != HistorySessionType.REST) {
                    OutlinedTextField(
                        value = durationText,
                        onValueChange = { durationText = it.filter { ch -> ch.isDigit() } },
                        label = { Text("时长（分钟）") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    label = { Text("心得备注（可选）") },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val mins = durationText.toIntOrNull() ?: if (selectedType == HistorySessionType.REST) 0 else 45
                    onConfirm(selectedType, title, mins, note)
                },
            ) {
                Text("保存补录")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消")
            }
        },
    )
}

@Composable
private fun EditNoteDialog(
    initialNote: String,
    sessionTitle: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var text by remember { mutableStateOf(initialNote) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("编辑心得 · $sessionTitle") },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                label = { Text("训练心得 / 备注") },
                minLines = 3,
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            Button(onClick = { onConfirm(text) }) {
                Text("保存")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消")
            }
        },
    )
}

@Composable
private fun TargetDatePickerDialog(
    title: String,
    initialDate: LocalDate,
    confirmLabel: String,
    onDismiss: () -> Unit,
    onConfirm: (LocalDate) -> Unit,
) {
    var input by remember { mutableStateOf(initialDate.toString()) }
    val parsed = runCatching { LocalDate.parse(input.trim()) }.getOrNull()

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "请输入目标日期（格式：YYYY-MM-DD）",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it },
                    label = { Text("目标日期") },
                    isError = parsed == null,
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(
                        selected = parsed == LocalDate.now(),
                        onClick = { input = LocalDate.now().toString() },
                        label = { Text("今天") },
                    )
                    FilterChip(
                        selected = parsed == LocalDate.now().minusDays(1),
                        onClick = { input = LocalDate.now().minusDays(1).toString() },
                        label = { Text("昨天") },
                    )
                    FilterChip(
                        selected = parsed == LocalDate.now().plusDays(1),
                        onClick = { input = LocalDate.now().plusDays(1).toString() },
                        label = { Text("明天") },
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { if (parsed != null) onConfirm(parsed) },
                enabled = parsed != null,
            ) {
                Text(confirmLabel)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消")
            }
        },
    )
}

private fun parseHexColorOrFallback(raw: String, fallback: Color): Color {
    val clean = raw.trim()
    if (!clean.startsWith("#")) return fallback
    return runCatching {
        Color(android.graphics.Color.parseColor(clean))
    }.getOrDefault(fallback)
}
