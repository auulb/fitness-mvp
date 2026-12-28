package com.fitness.feature.home

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.FastForward
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.fitness.app.AppNavigationSpec
import com.fitness.app.OverflowToolAction
import com.fitness.app.backup.WeekStartDay
import com.fitness.core.database.entity.TrainingPlanEntity
import com.fitness.core.database.plan.PlanFilter
import com.fitness.feature.home.adaptive.AdaptivePlanEntryCard
import com.fitness.feature.home.periodization.PeriodizationCenterSheet
import com.fitness.feature.home.periodization.PeriodizationViewModel
import com.fitness.feature.home.periodization.ScheduleType
import com.fitness.feature.home.plan.PlanGuideCard
import com.fitness.feature.home.plan.TemplateColors
import com.fitness.feature.home.plan.TemplateFolderManagerSheet
import com.fitness.feature.home.plan.TemplateOrganizationViewModel
import com.fitness.feature.settings.storage.BackupReminderBanner

@Composable
fun HomeScreen(
    onNavigateToProfile: () -> Unit = {},
    onNavigateToPlanLibrary: (String?) -> Unit = {},
    onOpenPlan: (Int) -> Unit = {},
    onStartWorkout: (Int, Int) -> Unit = { _, _ -> },
    onNavigateToStats: () -> Unit = {},
    onAdaptivePlanClick: () -> Unit = {},
    onOverflowToolClick: (OverflowToolAction) -> Unit = {},
    modifier: Modifier = Modifier,
    viewModel: HomeViewModel = hiltViewModel(),
    periodizationViewModel: PeriodizationViewModel = hiltViewModel(),
    templateViewModel: TemplateOrganizationViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val periodState by periodizationViewModel.uiState.collectAsStateWithLifecycle()
    val templateState by templateViewModel.uiState.collectAsStateWithLifecycle()

    var showOverflowMenu by remember { mutableStateOf(false) }
    var showPeriodizationSheet by remember { mutableStateOf(false) }
    var showFolderManagerSheet by remember { mutableStateOf(false) }
    var selectedPlanTab by remember { mutableIntStateOf(0) } // 0=内置计划(16), 1=个人模板, 2=本地智能生成

    val builtinPlans = remember(templateState.plans) {
        PlanFilter.filter(templateState.plans, null, null, null, source = PlanFilter.SOURCE_BUILTIN)
    }
    val personalTemplates = remember(templateState.plans) {
        PlanFilter.filter(templateState.plans, null, null, null, source = PlanFilter.SOURCE_TEMPLATE)
    }
    val generatedPlans = remember(templateState.plans) {
        PlanFilter.filter(templateState.plans, null, null, null, source = PlanFilter.SOURCE_GENERATED)
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("健身训练", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    shape = RoundedCornerShape(50),
                    modifier = Modifier.testTag("home_tier_badge"),
                ) {
                    Text(
                        text = "纯本地离线",
                        color = MaterialTheme.colorScheme.primary,
                        style = MaterialTheme.typography.labelLarge,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    )
                }
                Box {
                    IconButton(onClick = { showOverflowMenu = true }) {
                        Icon(Icons.Filled.MoreVert, contentDescription = "更多工具")
                    }
                    DropdownMenu(
                        expanded = showOverflowMenu,
                        onDismissRequest = { showOverflowMenu = false },
                    ) {
                        AppNavigationSpec.homeOverflowTools.forEach { tool ->
                            DropdownMenuItem(
                                text = { Text(tool.label) },
                                onClick = {
                                    showOverflowMenu = false
                                    onOverflowToolClick(tool.action)
                                },
                            )
                        }
                    }
                }
            }
        }

        // 非驻留本地备份提醒（零后台服务，打开首页或恢复前台时评估）
        BackupReminderBanner(onGoToBackup = onNavigateToProfile)

        // 今日训练卡片
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
            shape = RoundedCornerShape(20.dp),
        ) {
            Column(modifier = Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("今日训练", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelLarge)
                Text(state.todayTitle, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Text(state.todaySubtitle, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(modifier = Modifier.height(4.dp))
                val draft = state.draftSummary
                if (draft != null) {
                    Button(onClick = { onStartWorkout(draft.planId, draft.dayIndex) }, modifier = Modifier.fillMaxWidth()) {
                        Text("继续上次训练")
                    }
                } else {
                    val rec = state.recommendedPlan
                    if (state.totalWorkouts > 0 && rec != null) {
                        Button(onClick = { onStartWorkout(rec.id, 1) }, modifier = Modifier.fillMaxWidth()) {
                            Text("开始今日推荐训练")
                        }
                        OutlinedButton(onClick = { onNavigateToPlanLibrary(null) }, modifier = Modifier.fillMaxWidth()) {
                            Text("换一套计划")
                        }
                    } else {
                        Button(onClick = { onNavigateToPlanLibrary(null) }, modifier = Modifier.fillMaxWidth()) {
                            Text("去计划库选计划")
                        }
                    }
                }
            }
        }

        // 周期编排卡片（固定周 / N 天滚动 + 一键顺延 1 天）
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            shape = RoundedCornerShape(18.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Icon(
                            Icons.Filled.CalendarMonth,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp),
                        )
                        Text("周期编排", fontWeight = FontWeight.Bold)
                    }
                    TextButton(onClick = { showPeriodizationSheet = true }) {
                        Text(if (periodState.activeSchedule == null) "配置周期" else "周期中心 ›")
                    }
                }
                val activeSched = periodState.activeSchedule
                val todayRes = periodState.todayResolution
                if (activeSched == null || todayRes == null) {
                    Text(
                        "支持固定周循环（周一–周日）或自定义 N 天滚动循环，遇到临时事务可一键整体顺延 1 天。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    val schedType = ScheduleType.fromNameOrDefault(activeSched.scheduleType)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "${activeSched.name} · ${schedType.displayName}（${activeSched.cycleLengthDays}天）",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                text = "今日安排：${todayRes.displayLabel}",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                        val slotPlanId = todayRes.slot?.planId
                        if (!todayRes.isRestDay && slotPlanId != null) {
                            TextButton(onClick = { onStartWorkout(slotPlanId, todayRes.slot.dayIndex ?: 1) }) {
                                Text("开练")
                            }
                        }
                    }
                    OutlinedButton(
                        onClick = periodizationViewModel::postponeTodayByOneDay,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(Icons.Filled.FastForward, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.size(6.dp))
                        Text("今天跳过 / 整体顺延 1 天")
                    }
                }
            }
        }

        // 本周打卡 7 格圆点
        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("本周打卡 · 已练 ${state.weekCheckedCount} 天", fontWeight = FontWeight.SemiBold)
                    TextButton(onClick = onNavigateToStats) { Text("查看统计") }
                }
                WeekDotsRow(state.weekDots, state.weekStartDay)
            }
        }

        // 《怎么选计划》轻指南卡片
        PlanGuideCard()

        // 计划体系三分栏：内置计划 (16) / 个人模板 / 本地智能生成
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("训练计划", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                TextButton(onClick = { onNavigateToPlanLibrary(null) }) { Text("完整计划库 ›") }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = selectedPlanTab == 0,
                    onClick = { selectedPlanTab = 0 },
                    label = { Text("内置计划 (${builtinPlans.size})") },
                )
                FilterChip(
                    selected = selectedPlanTab == 1,
                    onClick = { selectedPlanTab = 1 },
                    label = { Text("个人模板 (${personalTemplates.size})") },
                )
                FilterChip(
                    selected = selectedPlanTab == 2,
                    onClick = { selectedPlanTab = 2 },
                    label = { Text("本地智能生成 (${generatedPlans.size})") },
                )
            }

            when (selectedPlanTab) {
                0 -> {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("增肌", "减脂", "塑形", "拉伸").forEach { goal ->
                            OutlinedButton(
                                onClick = { onNavigateToPlanLibrary(goal) },
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                            ) {
                                Text(goal)
                            }
                        }
                    }
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        items(builtinPlans.ifEmpty { state.recommendedPlans }, key = { it.id }) { plan ->
                            PlanSummaryCard(plan = plan, onClick = { onOpenPlan(plan.id) }, modifier = Modifier.width(220.dp))
                        }
                    }
                }
                1 -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "文件夹：${templateState.folders.size} 个",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        TextButton(onClick = { showFolderManagerSheet = true }) {
                            Icon(Icons.Filled.Folder, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.size(4.dp))
                            Text("管理文件夹")
                        }
                    }
                    if (personalTemplates.isEmpty()) {
                        Card(
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                text = "暂无个人模板。可在完训页或历史单日详情点击「存为模板」，并归类到文件夹与颜色标签。",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(14.dp),
                            )
                        }
                    } else {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            items(personalTemplates, key = { it.id }) { plan ->
                                PlanSummaryCard(plan = plan, onClick = { onOpenPlan(plan.id) }, modifier = Modifier.width(220.dp))
                            }
                        }
                    }
                }
                else -> {
                    AdaptivePlanEntryCard(onClick = onAdaptivePlanClick)
                    if (generatedPlans.isNotEmpty()) {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            items(generatedPlans, key = { it.id }) { plan ->
                                PlanSummaryCard(plan = plan, onClick = { onOpenPlan(plan.id) }, modifier = Modifier.width(220.dp))
                            }
                        }
                    }
                }
            }
        }
    }

    if (showPeriodizationSheet) {
        PeriodizationCenterSheet(
            state = periodState,
            onCreateWeekly = periodizationViewModel::createWeeklySchedule,
            onCreateRolling = periodizationViewModel::createRollingSchedule,
            onActivateSchedule = periodizationViewModel::activateSchedule,
            onDeleteSchedule = periodizationViewModel::deleteSchedule,
            onPostponeToday = periodizationViewModel::postponeTodayByOneDay,
            onResetOffset = periodizationViewModel::resetPostponeOffset,
            onUpdateSlot = periodizationViewModel::updateSlot,
            onDismiss = {
                periodizationViewModel.clearFeedback()
                showPeriodizationSheet = false
            },
        )
    }

    if (showFolderManagerSheet) {
        TemplateFolderManagerSheet(
            folders = templateState.folders,
            onCreateFolder = templateViewModel::createFolder,
            onRenameFolder = templateViewModel::renameFolder,
            onDeleteFolder = templateViewModel::deleteFolder,
            onDismiss = { showFolderManagerSheet = false },
        )
    }
}

@Composable
fun WeekDotsRow(
    weekDots: List<Boolean>,
    weekStartDay: WeekStartDay = WeekStartDay.MONDAY,
) {
    val labels = if (weekStartDay == WeekStartDay.SUNDAY) {
        listOf("日", "一", "二", "三", "四", "五", "六")
    } else {
        listOf("一", "二", "三", "四", "五", "六", "日")
    }
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        labels.forEachIndexed { index, label ->
            val checked = weekDots.getOrElse(index) { false }
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Box(
                    modifier = Modifier
                        .size(30.dp)
                        .background(
                            if (checked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
                            CircleShape,
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    if (checked) {
                        Icon(Icons.Filled.Star, contentDescription = "已打卡", tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(16.dp))
                    }
                }
                Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
fun PlanSummaryCard(plan: TrainingPlanEntity, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val tagColor = if (plan.colorHex.isNotBlank()) {
        TemplateColors.parseOrFallback(plan.colorHex, MaterialTheme.colorScheme.primary)
    } else {
        null
    }
    Card(
        onClick = onClick,
        modifier = modifier,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
        shape = RoundedCornerShape(16.dp),
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (tagColor != null) {
                        Box(
                            modifier = Modifier
                                .size(9.dp)
                                .clip(CircleShape)
                                .background(tagColor),
                        )
                    }
                    Text(plan.goal, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelMedium)
                }
                val sourceBadge = when (PlanFilter.resolveSource(plan)) {
                    PlanFilter.SOURCE_TEMPLATE -> "模板"
                    PlanFilter.SOURCE_GENERATED -> "智能"
                    else -> "内置"
                }
                Text(sourceBadge, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelSmall)
            }
            Text(plan.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, maxLines = 2)
            Text(
                "${PlanFilter.equipmentLabelForLocation(plan.location).second} · ${plan.difficulty}",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall,
            )
            Text("${plan.durationWeeks} 周 · 每周 ${plan.sessionsPerWeek} 次", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
        }
    }
}
