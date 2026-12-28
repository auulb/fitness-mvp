package com.fitness.feature.home.plan

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.fitness.core.database.plan.PlanFilter

@Composable
fun PlanDetailScreen(
    onBack: () -> Unit,
    onStartWorkout: (Int, Int) -> Unit,
    onShowPaywall: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: PlanDetailViewModel = hiltViewModel(),
    templateViewModel: TemplateOrganizationViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val templateState by templateViewModel.uiState.collectAsStateWithLifecycle()
    var showOrgDialog by remember { mutableStateOf(false) }
    var showDeleteDialog by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        viewModel.events.collect { event ->
            when (event) {
                is PlanDetailEvent.ShowPaywall -> onShowPaywall()
                is PlanDetailEvent.StartWorkout -> onStartWorkout(event.planId, event.dayIndex)
            }
        }
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        bottomBar = {
            if (!state.isLoading && state.plan != null) {
                Surface(color = MaterialTheme.colorScheme.surface) {
                    Column(modifier = Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = viewModel::onPrimaryCtaClick, modifier = Modifier.fillMaxWidth()) {
                            Text(state.mainCtaText, fontWeight = FontWeight.Bold)
                        }
                        state.trialButtonText?.let { label ->
                            OutlinedButton(onClick = viewModel::onTrialDayClick, modifier = Modifier.fillMaxWidth()) {
                                Text(label, color = if (state.isTrialAvailable) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondary)
                            }
                        }
                    }
                }
            }
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                }
                Text("计划详情", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                val activePlan = state.plan
                if (activePlan != null) {
                    IconButton(onClick = { showOrgDialog = true }) {
                        Icon(Icons.Filled.Palette, contentDescription = "设置分组与颜色")
                    }
                    if (activePlan.isCustom) {
                        IconButton(onClick = { showDeleteDialog = true }) {
                            Icon(Icons.Filled.Delete, contentDescription = "删除模板", tint = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }

            val plan = state.plan
            if (plan != null) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (plan.colorHex.isNotBlank()) {
                        Box(
                            modifier = Modifier
                                .size(12.dp)
                                .clip(CircleShape)
                                .background(TemplateColors.parseOrFallback(plan.colorHex, MaterialTheme.colorScheme.primary)),
                        )
                    }
                    Text(plan.name, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TagChip(plan.goal, MaterialTheme.colorScheme.primary)
                    TagChip(PlanFilter.equipmentLabelForLocation(plan.location).second)
                    TagChip(plan.difficulty)
                    val sourceLabel = when (PlanFilter.resolveSource(plan)) {
                        PlanFilter.SOURCE_TEMPLATE -> "个人模板"
                        PlanFilter.SOURCE_GENERATED -> "本地智能生成"
                        else -> "内置计划"
                    }
                    TagChip(sourceLabel, MaterialTheme.colorScheme.secondary)
                }
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("周期长度：${plan.durationWeeks} 周 · 每周 ${plan.sessionsPerWeek} 次")
                        Text("单次预计：约 ${plan.estimatedMinutes} 分钟")
                        Text("适合人群：${plan.targetAudience}", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }

                Text("训练日列表（点击展开动作编排）", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                state.resolvedDays.forEach { day ->
                    val expanded = day.dayIndex in state.expandedDays
                    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                        Column(modifier = Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth().clickable { viewModel.toggleDayExpanded(day.dayIndex) },
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text(day.title, fontWeight = FontWeight.SemiBold)
                                }
                                Icon(
                                    if (expanded) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown,
                                    contentDescription = if (expanded) "收起" else "展开",
                                )
                            }
                            if (expanded) {
                                day.items.forEachIndexed { index, item ->
                                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                        Text("${index + 1}. ${item.name}", color = MaterialTheme.colorScheme.onSurface)
                                        Text("${item.sets}组×${item.reps} · 休${item.restSeconds}s", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }
                                Spacer(modifier = Modifier.height(4.dp))
                                Button(onClick = { viewModel.onDayCtaClick(day.dayIndex) }, modifier = Modifier.fillMaxWidth()) {
                                    Text("开始 ${day.title} 跟练")
                                }
                            }
                        }
                    }
                }
                Spacer(modifier = Modifier.height(12.dp))
            }
        }
    }

    val planForDialog = state.plan
    if (showOrgDialog && planForDialog != null) {
        SaveSessionAsTemplateDialog(
            title = "设置分组与颜色标签",
            defaultName = planForDialog.name,
            folders = templateState.folders,
            initialFolderId = planForDialog.folderId,
            initialColorHex = planForDialog.colorHex.ifBlank { TemplateColors.DEFAULT_HEX },
            confirmLabel = "保存",
            onDismiss = { showOrgDialog = false },
            onConfirm = { _, folderId, colorHex ->
                templateViewModel.assignPlanOrganization(planForDialog.id, folderId, colorHex)
                showOrgDialog = false
            },
        )
    }

    if (showDeleteDialog && planForDialog != null) {
        AlertDialog(
            onDismissRequest = { showDeleteDialog = false },
            title = { Text("删除「${planForDialog.name}」？", fontWeight = FontWeight.Bold) },
            text = { Text("删除后将从个人计划库移除，不影响已记录的历史训练。") },
            confirmButton = {
                Button(
                    onClick = {
                        templateViewModel.deleteCustomPlan(planForDialog.id)
                        showDeleteDialog = false
                        onBack()
                    },
                ) {
                    Text("确认删除")
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteDialog = false }) { Text("取消") }
            },
        )
    }
}

@Composable
private fun TagChip(text: String, color: androidx.compose.ui.graphics.Color = MaterialTheme.colorScheme.onSurface) {
    Surface(color = MaterialTheme.colorScheme.surfaceVariant, shape = MaterialTheme.shapes.small) {
        Text(text, color = color, style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp))
    }
}
