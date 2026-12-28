package com.fitness.feature.home.periodization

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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.FastForward
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.fitness.core.database.entity.PeriodizationScheduleEntity
import com.fitness.core.database.entity.TrainingPlanEntity
import com.fitness.feature.home.plan.TemplateColors
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt

private val shortDayFormatter = DateTimeFormatter.ofPattern("M/d")

/**
 * 周期中心底栏（Ticket 07 / Story 32）：
 * - 支持固定周循环（周一–周日）与自定义 N 天滚动循环（2–14 天）
 * - 实时展示未来 7 天滚动排期预览
 * - 一键「今天跳过 / 整体顺延 1 天」仅递增偏移并记录今日休息，不破坏槽位定义
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun PeriodizationCenterSheet(
    state: PeriodizationUiState,
    onCreateWeekly: (name: String, slots: List<ScheduleSlot>) -> Unit,
    onCreateRolling: (name: String, slots: List<ScheduleSlot>) -> Unit,
    onActivateSchedule: (Long) -> Unit,
    onDeleteSchedule: (Long) -> Unit,
    onPostponeToday: () -> Unit,
    onResetOffset: (Long) -> Unit,
    onUpdateSlot: (PeriodizationScheduleEntity, ScheduleSlot) -> Unit,
    onDismiss: () -> Unit,
) {
    var showCreateDialog by remember { mutableStateOf(false) }
    var editingSlotPair by remember { mutableStateOf<Pair<PeriodizationScheduleEntity, ScheduleSlot>?>(null) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "周期编排中心",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                )
                Button(onClick = { showCreateDialog = true }) {
                    Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.size(4.dp))
                    Text("新建周期")
                }
            }

            state.feedbackMessage?.let { msg ->
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = msg,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(10.dp),
                    )
                }
            }

            val active = state.activeSchedule
            if (active == null) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text("尚未启用训练周期", fontWeight = FontWeight.Bold)
                        Text(
                            "支持固定周循环（周一–周日）或自定义 N 天滚动循环（如 3天/4天/5天一轮），一键顺延不怕打断。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = {
                                    onCreateWeekly("标准周循环", PeriodizationCalculator.defaultWeeklySlots())
                                },
                                modifier = Modifier.weight(1f),
                            ) {
                                Text("启用固定周")
                            }
                            Button(
                                onClick = {
                                    onCreateRolling("4天推拉腿休", PeriodizationCalculator.defaultRollingSlots(4))
                                },
                                modifier = Modifier.weight(1f),
                            ) {
                                Text("启用 4 天滚动")
                            }
                        }
                    }
                }
            } else {
                val activeType = ScheduleType.fromNameOrDefault(active.scheduleType)
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = active.name,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                )
                                Text(
                                    text = "${activeType.displayName} · 周期 ${active.cycleLengthDays} 天 · 顺延偏移 ${active.postponeOffsetDays} 天",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            if (active.postponeOffsetDays != 0) {
                                IconButton(onClick = { onResetOffset(active.id) }) {
                                    Icon(Icons.Filled.Refresh, contentDescription = "重置顺延")
                                }
                            }
                        }

                        // 一键顺延按钮
                        Button(
                            onClick = onPostponeToday,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Icon(Icons.Filled.FastForward, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.size(6.dp))
                            Text("今天跳过 / 整体顺延 1 天", fontWeight = FontWeight.Bold)
                        }

                        // 未来 7 天滚动预览
                        Text(
                            text = "未来 7 天排期预览",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(state.upcomingDays, key = { it.date.toEpochDay() }) { res ->
                                val isToday = res.date == state.todayResolution?.date
                                val dotColor = TemplateColors.parseOrFallback(
                                    res.slot?.colorHex.orEmpty(),
                                    if (res.isRestDay) MaterialTheme.colorScheme.outline else MaterialTheme.colorScheme.primary,
                                )
                                Column(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(
                                            if (isToday) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
                                        )
                                        .border(
                                            width = if (isToday) 1.dp else 0.dp,
                                            color = if (isToday) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                                            shape = RoundedCornerShape(12.dp),
                                        )
                                        .padding(horizontal = 10.dp, vertical = 8.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    Text(
                                        text = if (isToday) "今天" else res.date.format(shortDayFormatter),
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = if (isToday) FontWeight.Bold else FontWeight.Medium,
                                        color = if (isToday) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    Box(
                                        modifier = Modifier
                                            .size(8.dp)
                                            .clip(CircleShape)
                                            .background(dotColor),
                                    )
                                    Text(
                                        text = if (res.isForcedRestToday) "顺延休" else (res.slot?.label?.take(4) ?: "未排"),
                                        style = MaterialTheme.typography.labelSmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        color = if (isToday) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                                    )
                                }
                            }
                        }

                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        Text(
                            text = "槽位编排（点击槽位可编辑名称/休息日/关联模板）",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        val slots = PeriodizationSlotsCodec.decode(active.slotsJson)
                        slots.forEach { slot ->
                            val slotTitlePrefix = if (activeType == ScheduleType.WEEKLY) {
                                PeriodizationCalculator.WEEKDAY_LABELS.getOrElse(slot.slotIndex) { "D${slot.slotIndex + 1}" }
                            } else {
                                "Day ${slot.slotIndex + 1}"
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(MaterialTheme.colorScheme.surface)
                                    .clickable { editingSlotPair = active to slot }
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(10.dp)
                                        .clip(CircleShape)
                                        .background(
                                            TemplateColors.parseOrFallback(
                                                slot.colorHex,
                                                if (slot.isRestDay) MaterialTheme.colorScheme.outline else MaterialTheme.colorScheme.primary,
                                            ),
                                        ),
                                )
                                Text(
                                    text = "$slotTitlePrefix · ${slot.label.ifBlank { if (slot.isRestDay) "休息日" else "训练日" }}",
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium,
                                    modifier = Modifier.weight(1f),
                                )
                                Text(
                                    text = if (slot.isRestDay) "休息" else "编辑",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            }
                        }
                    }
                }
            }

            if (state.schedules.size > 1) {
                Text(
                    text = "全部周期方案",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                )
                state.schedules.forEach { sched ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant)
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(sched.name, fontWeight = FontWeight.SemiBold)
                            Text(
                                "${ScheduleType.fromNameOrDefault(sched.scheduleType).displayName} · ${sched.cycleLengthDays} 天",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        if (!sched.isActive) {
                            TextButton(onClick = { onActivateSchedule(sched.id) }) {
                                Text("启用")
                            }
                        } else {
                            Text("当前", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                        }
                        IconButton(onClick = { onDeleteSchedule(sched.id) }) {
                            Icon(Icons.Filled.Delete, contentDescription = "删除周期", tint = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(20.dp))
        }
    }

    if (showCreateDialog) {
        CreatePeriodizationDialog(
            onDismiss = { showCreateDialog = false },
            onCreate = { name, type, cycleLen ->
                if (type == ScheduleType.WEEKLY) {
                    onCreateWeekly(name, PeriodizationCalculator.defaultWeeklySlots())
                } else {
                    onCreateRolling(name, PeriodizationCalculator.defaultRollingSlots(cycleLen))
                }
                showCreateDialog = false
            },
        )
    }

    editingSlotPair?.let { (sched, slot) ->
        EditScheduleSlotDialog(
            slot = slot,
            plans = state.allPlans,
            onDismiss = { editingSlotPair = null },
            onSave = { updated ->
                onUpdateSlot(sched, updated)
                editingSlotPair = null
            },
        )
    }
}

@Composable
private fun CreatePeriodizationDialog(
    onDismiss: () -> Unit,
    onCreate: (name: String, type: ScheduleType, cycleDays: Int) -> Unit,
) {
    var name by remember { mutableStateOf("") }
    var type by remember { mutableStateOf(ScheduleType.ROLLING) }
    var cycleDays by remember { mutableIntStateOf(4) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("新建周期方案", fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("方案名称") },
                    placeholder = { Text(if (type == ScheduleType.WEEKLY) "例如：标准一周分化" else "例如：4天推拉腿休") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ScheduleType.entries.forEach { option ->
                        FilterChip(
                            selected = type == option,
                            onClick = { type = option },
                            label = { Text(option.displayName) },
                        )
                    }
                }
                if (type == ScheduleType.ROLLING) {
                    Text("每轮天数：$cycleDays 天", style = MaterialTheme.typography.labelLarge)
                    Slider(
                        value = cycleDays.toFloat(),
                        onValueChange = { cycleDays = it.roundToInt().coerceIn(2, 14) },
                        valueRange = 2f..14f,
                        steps = 11,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(3, 4, 5).forEach { preset ->
                            FilterChip(
                                selected = cycleDays == preset,
                                onClick = { cycleDays = preset },
                                label = { Text("${preset}天") },
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val resolvedName = name.trim().ifBlank {
                        if (type == ScheduleType.WEEKLY) "标准周循环" else "${cycleDays}天滚动循环"
                    }
                    onCreate(resolvedName, type, cycleDays)
                },
            ) {
                Text("创建并启用")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EditScheduleSlotDialog(
    slot: ScheduleSlot,
    plans: List<TrainingPlanEntity>,
    onDismiss: () -> Unit,
    onSave: (ScheduleSlot) -> Unit,
) {
    var label by remember(slot) { mutableStateOf(slot.label) }
    var isRestDay by remember(slot) { mutableStateOf(slot.isRestDay) }
    var selectedPlanId by remember(slot) { mutableStateOf(slot.planId) }
    var colorHex by remember(slot) { mutableStateOf(slot.colorHex.ifBlank { TemplateColors.DEFAULT_HEX }) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("编辑槽位 #${slot.slotIndex + 1}", fontWeight = FontWeight.Bold) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("标记为休息日")
                    Switch(checked = isRestDay, onCheckedChange = { isRestDay = it })
                }
                OutlinedTextField(
                    value = label,
                    onValueChange = { label = it },
                    label = { Text("槽位标题（如 推日 / 腿臀）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (!isRestDay && plans.isNotEmpty()) {
                    Text("关联计划/模板（可选）", style = MaterialTheme.typography.labelLarge)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        FilterChip(
                            selected = selectedPlanId == null,
                            onClick = { selectedPlanId = null },
                            label = { Text("不绑定") },
                        )
                        plans.take(10).forEach { p ->
                            FilterChip(
                                selected = selectedPlanId == p.id,
                                onClick = {
                                    selectedPlanId = p.id
                                    if (label.isBlank()) label = p.name
                                    if (p.colorHex.isNotBlank()) colorHex = p.colorHex
                                },
                                label = { Text(p.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onSave(
                        slot.copy(
                            label = label.trim().ifBlank { if (isRestDay) "休息日" else "训练日" },
                            isRestDay = isRestDay,
                            planId = if (isRestDay) null else selectedPlanId,
                            colorHex = if (isRestDay) "" else colorHex,
                        ),
                    )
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
